import UIKit
import XCTest

/// The widget asks the server by itself while the app is suspended. These tests fail when the answers
/// would give a wrong track, a wrong start of the next one, or when the widget would overwrite the app.
final class WidgetServerClientTests: XCTestCase {
    private static let web = "http://192.168.1.10:8095/ma"
    private let now = Date(timeIntervalSince1970: 1_800_000_000)

    override func tearDown() {
        StubServer.answers = [:]
        StubServer.requests = []
        StubServer.serverId = "server-1"
        super.tearDown()
    }

    // MARK: - Fixtures

    private static func item(
        _ name: String, duration: Double? = 100, type: String = "track", extra: String = ""
    ) -> String {
        """
        {"queue_item_id":"\(name)","name":"Band - \(name)","duration":\(duration.map { "\($0)" } ?? "null"),
         "image":{"type":"thumb","path":"/covers/\(name).jpg","provider":"local","proxy_id":"id-\(name)"},
         "media_item":{"name":"\(name)","media_type":"\(type)","is_playable":true,"artists":[{"name":"Band \(name)"}]}\(extra)}
        """
    }

    private func player(
        state: String = "playing", source: String = "leader", title: String = "A", type: String = "track",
        itemId: String? = nil, extra: String = ""
    ) -> String {
        """
        {"player_id":"p","name":"Kitchen","available":true,"playback_state":"\(state)","active_source":"\(source)",
         "current_media":{"uri":"x","queue_item_id":"\(itemId ?? title)","title":"\(title)","artist":"Band \(title)","media_type":"\(type)","duration":300,
         "elapsed_time":7,"elapsed_time_last_updated":1799999990,
         "image_url":"http://10.0.0.2:8097/imageproxy/abc?size=512"}\(extra)}
        """
    }

    private func queue(
        repeatMode: String = "off", index: Int = 0, count: Int = 3, current: String = item("A"), extra: String = ""
    ) -> String {
        """
        {"queue_id":"leader","items":\(count),"repeat_mode":"\(repeatMode)","current_index":\(index),"ended":false,
         "elapsed_time":40,"elapsed_time_last_updated":1799999990,"playback_speed":1.0,"current_item":\(current)\(extra)}
        """
    }

    private var client: WidgetServerClient {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [StubServer.self]
        return WidgetServerClient(
            server: WidgetServer(webUrl: Self.web, token: "secret", serverId: "server-1"),
            session: URLSession(configuration: configuration)
        )
    }

    private func snapshot() async throws -> NowPlayingSnapshot {
        let state = try await client.state(playerId: "p")
        return try XCTUnwrap(state).snapshot(playerId: "p", webUrl: Self.web, now: now).snapshot
    }

    private func temporaryStore() throws -> NowPlayingSnapshotStore {
        let directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("widget-server-tests-\(UUID().uuidString)", isDirectory: true)
        addTeardownBlock { try? FileManager.default.removeItem(at: directory) }
        return NowPlayingSnapshotStore(directory: directory)
    }

    // MARK: - What plays

    func testTheTrackAndTheNextOnesComeFromTheServer() async throws {
        StubServer.answers = [
            "players/get": player(), "player_queues/get": queue(),
            "player_queues/items": "[\(Self.item("B")),\(Self.item("C"))]",
        ]
        let value = try await snapshot()
        XCTAssertEqual(value.title, "A")
        XCTAssertEqual(value.subtitle, "Band A")
        XCTAssertEqual(value.playerName, "Kitchen")
        XCTAssertTrue(value.isPlaying)
        XCTAssertEqual(value.upNext?.map(\.title), ["B", "C"])
        // 40 s of 100 s at 10 s before now: B starts 50 s from now.
        XCTAssertEqual(value.expectedEnd, now.addingTimeInterval(50))
        // The group leader owns the queue, and the first next item has the index after the current one.
        let items = try XCTUnwrap(StubServer.requests.last { $0.command == "player_queues/items" })
        XCTAssertEqual(items.args["queue_id"] as? String, "leader")
        XCTAssertEqual(items.args["offset"] as? Int, 1)
        XCTAssertEqual(items.authorization, "Bearer secret")
    }

    func testItemsThatTheServerSkipsAreLeftOut() async throws {
        StubServer.answers = [
            "players/get": player(), "player_queues/get": queue(),
            "player_queues/items": "[\(Self.item("B", extra: ",\"available\":false")),\(Self.item("C"))]",
        ]
        let value = try await snapshot()
        XCTAssertEqual(value.upNext?.map(\.title), ["C"])
    }

    func testRepeatOneStaysAndRepeatAllWraps() async throws {
        StubServer.answers = ["players/get": player(), "player_queues/get": queue(repeatMode: "one")]
        let one = try await snapshot()
        XCTAssertEqual(Set(one.upNext?.map(\.title) ?? []), ["A"])

        StubServer.answers["player_queues/get"] = queue(repeatMode: "all", index: 2)
        StubServer.answers["player_queues/items"] = "[]"
        StubServer.answers["player_queues/items@0"] = "[\(Self.item("A")),\(Self.item("B"))]"
        let all = try await snapshot()
        // The whole queue has three items, and it plays again and again.
        XCTAssertEqual(all.upNext?.prefix(2).map(\.title), ["A", "B"])

        StubServer.answers["player_queues/get"] = queue(repeatMode: "all", index: 1, count: 2)
        let short = try await snapshot()
        XCTAssertEqual(short.upNext?.prefix(4).map(\.title), ["A", "B", "A", "B"])
        XCTAssertEqual(short.upNext?.count, WidgetServerState.upNextLimit)
    }

    func testASleepTimer() async throws {
        StubServer.answers = [
            "players/get": player(extra: ",\"sleep_timer_expires_at\":1800000600,\"sleep_timer_mode\":\"duration\""),
            "player_queues/get": queue(), "player_queues/items": "[\(Self.item("B"))]",
        ]
        let timed = try await snapshot()
        XCTAssertEqual(timed.stopsAt, now.addingTimeInterval(600))

        StubServer.answers["players/get"] =
            player(extra: ",\"sleep_timer_expires_at\":1800000600,\"sleep_timer_mode\":\"end_of_item\"")
        let endOfItem = try await snapshot()
        XCTAssertNil(endOfItem.stopsAt)
        XCTAssertEqual(endOfItem.upNext, [])
        XCTAssertTrue(endOfItem.canSkipNext, "a skip by hand still works")
    }

    func testASkipBetweenTheTwoAnswersDoesNotMixTwoTracks() async throws {
        StubServer.answers = [
            "players/get": player(title: "Z"), "player_queues/get": queue(), "player_queues/items": "[]",
        ]
        let value = try await snapshot()
        XCTAssertEqual(value.title, "A")
        XCTAssertEqual(value.subtitle, "Band A")
        XCTAssertEqual(value.durationSec, 100)
    }

    func testAuthorsCanBePlainNames() async throws {
        let book = Self.item("Book", type: "audiobook")
            .replacingOccurrences(of: "\"artists\":[{\"name\":\"Band Book\"}]", with: "\"authors\":[\"Ann\",{\"name\":\"Bob\"}]")
        StubServer.answers = [
            "players/get": player(), "player_queues/get": queue(), "player_queues/items": "[\(book)]",
        ]
        let value = try await snapshot()
        XCTAssertEqual(value.upNext?.first?.subtitle, "Ann, Bob")
    }

    func testTheTokenDoesNotGoToAnotherServerAtTheSameAddress() async throws {
        StubServer.serverId = "somebody-else"
        StubServer.answers = ["players/get": player()]
        do {
            _ = try await client.state(playerId: "p")
            XCTFail("must not ask")
        } catch WidgetServerClient.Failure.otherServer {}
        XCTAssertTrue(StubServer.requests.isEmpty)
    }

    func testARadioStreamShowsItsSongAndPredictsNothing() async throws {
        StubServer.answers = [
            "players/get": player(title: "Song", type: "radio", itemId: "Station"),
            "player_queues/get": queue(current: Self.item("Station", duration: nil, type: "radio")),
            "player_queues/items": "[\(Self.item("B"))]",
        ]
        let value = try await snapshot()
        XCTAssertEqual(value.title, "Song")
        XCTAssertEqual(value.elapsedSec, 7)
        XCTAssertTrue(value.showsStop)
        XCTAssertEqual(value.upNext, [])
    }

    func testASourceInPlaceOfAQueueShowsTheMediaOfThePlayer() async throws {
        StubServer.answers = [
            "players/get": player(
                source: "spotify", title: "Elsewhere",
                extra: ",\"source_list\":[{\"id\":\"spotify\",\"can_play_pause\":true,\"can_next_previous\":false}]"
            ),
            "player_queues/get": "null",
        ]
        let value = try await snapshot()
        XCTAssertEqual(value.title, "Elsewhere")
        XCTAssertEqual(value.durationSec, 300)
        XCTAssertFalse(value.canSkipNext)
        XCTAssertFalse(value.showsStop)
    }

    func testAnEndedQueueIsNothingPlayingButKeepsThePlayer() async throws {
        StubServer.answers = [
            "players/get": player(state: "idle"),
            "player_queues/get": queue().replacingOccurrences(of: "\"ended\":false", with: "\"ended\":true"),
        ]
        let value = try await snapshot()
        XCTAssertTrue(value.nothing)
        XCTAssertEqual(value.playerId, "p", "the next refresh must be able to ask again")
    }

    // MARK: - Covers

    func testCoverUrlsAreTheOnesOfTheApp() {
        func image(_ path: String, remote: Bool = false, id: String? = nil) -> WidgetServerPayload.Image {
            .init(path: path, provider: "local", remotely_accessible: remote, proxy_id: id)
        }
        XCTAssertEqual(
            WidgetServerState.imageUrl(image("/a.jpg", id: "abc"), webUrl: Self.web),
            Self.web + "/imageproxy/abc?size=512&checksum="
        )
        XCTAssertEqual(
            WidgetServerState.imageUrl(image("https://cdn/a.jpg", remote: true, id: "abc"), webUrl: Self.web),
            "https://cdn/a.jpg"
        )
        XCTAssertEqual(
            WidgetServerState.rebased("http://10.0.0.2:8097/imageproxy/abc?size=512", webUrl: Self.web),
            Self.web + "/imageproxy/abc?size=512"
        )
    }

    // MARK: - Refresh

    private func oldSnapshot(age: TimeInterval = 600, isLocal: Bool = false) -> NowPlayingSnapshot {
        NowPlayingSnapshot(
            nothing: false, playerId: "p", playerName: "Kitchen", title: "Old", subtitle: nil, isPlaying: true,
            isLocal: isLocal, durationSec: 100, elapsedSec: 0, rate: 1, anchor: Date().addingTimeInterval(-age),
            showsStop: false, canTogglePlayback: true, canSkipNext: true, canSkipPrevious: true,
            artworkFileName: nil, writtenAt: Date().addingTimeInterval(-age)
        )
    }

    func testARefreshReplacesAnOldSnapshotAndLoadsTheCovers() async throws {
        let store = try temporaryStore()
        try store.write(oldSnapshot())
        let image = UIGraphicsImageRenderer(size: CGSize(width: 900, height: 900)).image { $0.fill(.infinite) }
        StubServer.cover = image.pngData()
        StubServer.answers = [
            "players/get": player(), "player_queues/get": queue(), "player_queues/items": "[\(Self.item("B"))]",
        ]
        await WidgetServerRefresh.refresh(store: store, client: client, isCurrent: { _ in true })
        let written = try XCTUnwrap(store.read())
        XCTAssertEqual(written.title, "A")
        for name in written.coverFileNames { XCTAssertTrue(store.hasArtwork(fileName: name)) }
        let path = try XCTUnwrap(store.artworkURL(fileName: written.artworkFileName)?.path)
        XCTAssertLessThanOrEqual(try XCTUnwrap(UIImage(contentsOfFile: path)?.cgImage?.width), 300)
    }

    func testAFailedRefreshKeepsTheSnapshot() async throws {
        let store = try temporaryStore()
        try store.write(oldSnapshot())
        await WidgetServerRefresh.refresh(store: store, client: client, isCurrent: { _ in true })
        XCTAssertEqual(store.read()?.title, "Old")
    }

    func testASignOutDuringTheRefreshWins() async throws {
        let store = try temporaryStore()
        try store.write(oldSnapshot())
        StubServer.answers = [
            "players/get": player(), "player_queues/get": queue(), "player_queues/items": "[]",
        ]
        await WidgetServerRefresh.refresh(store: store, client: client, isCurrent: { _ in false })
        XCTAssertEqual(store.read()?.title, "Old")
    }

    func testARefreshDoesNotOverwriteTheApp() async throws {
        let store = try temporaryStore()
        try store.write(oldSnapshot())
        StubServer.answers = [
            "players/get": player(), "player_queues/get": queue(), "player_queues/items": "[]",
        ]
        // The app writes while the server answers.
        var fromApp = oldSnapshot(age: 0)
        fromApp.title = "App"
        StubServer.beforeAnswer = { command in if command == "player_queues/items" { try? store.write(fromApp) } }
        defer { StubServer.beforeAnswer = nil }
        await WidgetServerRefresh.refresh(store: store, client: client, isCurrent: { _ in true })
        XCTAssertEqual(store.read()?.title, "App")
    }

    func testOnlyAnOldSnapshotOfARemotePlayerIsChecked() {
        XCTAssertTrue(WidgetServerRefresh.shouldAsk(oldSnapshot(), now: Date()))
        XCTAssertFalse(WidgetServerRefresh.shouldAsk(oldSnapshot(age: 3), now: Date()))
        XCTAssertFalse(WidgetServerRefresh.shouldAsk(oldSnapshot(isLocal: true), now: Date()))
        XCTAssertFalse(WidgetServerRefresh.shouldAsk(.nothingPlaying(writtenAt: .distantPast), now: Date()))
        XCTAssertTrue(WidgetServerRefresh.shouldAsk(.nothingPlaying(playerId: "p", writtenAt: .distantPast), now: Date()))
    }
}

/// Answers `POST /api` by command (`command@offset` first), and every other URL with `cover`.
private final class StubServer: URLProtocol {
    struct Request { let command: String; let args: [String: Any]; let authorization: String? }

    nonisolated(unsafe) static var answers: [String: String] = [:]
    nonisolated(unsafe) static var requests: [Request] = []
    nonisolated(unsafe) static var cover: Data?
    nonisolated(unsafe) static var serverId = "server-1"
    nonisolated(unsafe) static var beforeAnswer: ((String) -> Void)?

    override static func canInit(with request: URLRequest) -> Bool { true }
    override static func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}

    override func startLoading() {
        if request.url?.path.hasSuffix("/info") == true {
            return finish(200, Data("{\"server_id\":\"\(Self.serverId)\"}".utf8))
        }
        guard request.httpMethod == "POST" else { return finish(Self.cover == nil ? 404 : 200, Self.cover ?? Data()) }
        let body = request.httpBodyStream.map(Self.readAll) ?? request.httpBody ?? Data()
        let json = (try? JSONSerialization.jsonObject(with: body)) as? [String: Any] ?? [:]
        let command = json["command"] as? String ?? ""
        let args = json["args"] as? [String: Any] ?? [:]
        Self.requests.append(
            Request(command: command, args: args, authorization: request.value(forHTTPHeaderField: "Authorization"))
        )
        Self.beforeAnswer?(command)
        let answer = Self.answers["\(command)@\(args["offset"] as? Int ?? -1)"] ?? Self.answers[command]
        finish(answer == nil ? 500 : 200, Data((answer ?? "").utf8))
    }

    private func finish(_ status: Int, _ data: Data) {
        guard let url = request.url,
              let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        else { return }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: data)
        client?.urlProtocolDidFinishLoading(self)
    }

    private static func readAll(_ stream: InputStream) -> Data {
        stream.open()
        defer { stream.close() }
        var data = Data()
        var buffer = [UInt8](repeating: 0, count: 4096)
        while case let count = stream.read(&buffer, maxLength: buffer.count), count > 0 { data.append(contentsOf: buffer[0..<count]) }
        return data
    }
}
