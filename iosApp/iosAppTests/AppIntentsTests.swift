import AppIntents
import XCTest

/// A backend that records what the intents ask for, and answers from a script.
private final class FakeBackend: AppIntentBackend, @unchecked Sendable {
    enum Call: Equatable {
        case playback(TransportButton, String?)
        case play(String, String?, PlayModeEnum)
        case setVolume(String?, Int)
        case changeVolume(String?, VolumeDirection, Int)
        case select(String)
    }

    var calls: [Call] = []
    var failure: IntentFailure?
    var speakerList: [SpeakerEntity] = []
    var searchResult: [MediaItemEntity] = []
    var lookupFailure: IntentFailure?
    var searched: [String] = []
    var resolved: [[String]] = []

    func speakers() async throws -> [SpeakerEntity] {
        if let lookupFailure { throw lookupFailure }
        return speakerList
    }

    func suggestedMedia() async throws -> [MediaItemEntity] {
        if let lookupFailure { throw lookupFailure }
        return searchResult
    }

    func searchMedia(_ query: String) async throws -> [MediaItemEntity] {
        searched.append(query)
        if let lookupFailure { throw lookupFailure }
        return searchResult
    }

    func media(for ids: [String]) async throws -> [MediaItemEntity] {
        resolved.append(ids)
        if let lookupFailure { throw lookupFailure }
        return searchResult
    }

    func playback(_ command: TransportButton, speaker: String?) async throws {
        calls.append(.playback(command, speaker))
        if let failure { throw failure }
    }

    func play(uri: String, speaker: String?, mode: PlayModeEnum) async throws {
        calls.append(.play(uri, speaker, mode))
        if let failure { throw failure }
    }

    func setVolume(speaker: String?, level: Int) async throws {
        calls.append(.setVolume(speaker, level))
        if let failure { throw failure }
    }

    func changeVolume(speaker: String?, direction: VolumeDirection, step: Int) async throws {
        calls.append(.changeVolume(speaker, direction, step))
        if let failure { throw failure }
    }

    func select(speaker: String) async throws {
        calls.append(.select(speaker))
        if let failure { throw failure }
    }
}

final class AppIntentsTests: XCTestCase {
    private var backend = FakeBackend()
    private let kitchen = SpeakerEntity(id: "kitchen-id", name: "Kitchen", kind: .speaker)

    override func setUp() {
        super.setUp()
        backend = FakeBackend()
        AppIntentBackendRegistry.backend = backend
    }

    override func tearDown() {
        AppIntentBackendRegistry.backend = nil
        super.tearDown()
    }

    private func text(_ resource: LocalizedStringResource) -> String { String(localized: resource) }

    // MARK: Entities

    func testSpeakerEntityKeepsTheIdAndShowsNameKindAndSymbol() {
        let entity = SpeakerEntity(id: "p1", name: "Office", kind: .group)
        XCTAssertEqual(entity.id, "p1")
        XCTAssertEqual(text(entity.displayRepresentation.title), "Office")
        XCTAssertEqual(entity.displayRepresentation.subtitle.map(text), "Group")
        XCTAssertEqual(SpeakerKind.thisDevice.symbol, "iphone")
        XCTAssertNotEqual(SpeakerKind.speaker.symbol, SpeakerKind.group.symbol)
    }

    func testSpeakerNameMatchIgnoresCaseAndAccents() {
        let list = [
            SpeakerEntity(id: "1", name: "Küche"),
            SpeakerEntity(id: "2", name: "Living Room"),
        ]
        XCTAssertEqual(SpeakerQuery.filter(list, matching: "kuche").map(\.id), ["1"])
        XCTAssertEqual(SpeakerQuery.filter(list, matching: "ROOM").map(\.id), ["2"])
        XCTAssertEqual(SpeakerQuery.filter(list, matching: "  ").map(\.id), ["1", "2"])
        XCTAssertTrue(SpeakerQuery.filter(list, matching: "garage").isEmpty)
    }

    func testSpeakerQueryResolvesByIdAndSuggestsTheBackendList() async throws {
        backend.speakerList = [kitchen, SpeakerEntity(id: "b", name: "Bedroom")]
        let byId = try await SpeakerQuery().entities(for: ["b", "missing"])
        XCTAssertEqual(byId.map(\.id), ["b"])
        let suggested = try await SpeakerQuery().suggestedEntities()
        XCTAssertEqual(suggested.count, 2)
        let matched = try await SpeakerQuery().entities(matching: "kit")
        XCTAssertEqual(matched, [kitchen])
    }

    func testASignedOutUserGetsTheSignInErrorFromEveryPicker() async {
        backend.lookupFailure = .notSignedIn
        do {
            _ = try await SpeakerQuery().suggestedEntities()
            XCTFail("expected a failure")
        } catch {
            XCTAssertEqual(error as? IntentFailure, .notSignedIn)
        }
        do {
            _ = try await MediaItemQuery().entities(matching: "jazz")
            XCTFail("expected a failure")
        } catch {
            XCTAssertEqual(error as? IntentFailure, .notSignedIn)
        }
    }

    func testMediaEntityIdIsTheUriAndTheSubtitleHasTypeThenArtist() {
        let entity = MediaItemEntity(id: "library://album/7", name: "Kind of Blue", subtitle: "Miles Davis", kind: .album)
        XCTAssertEqual(entity.id, "library://album/7")
        XCTAssertEqual(entity.subtitleLine, "Album · Miles Davis")
        XCTAssertEqual(text(entity.displayRepresentation.title), "Kind of Blue")
        XCTAssertEqual(MediaItemEntity(id: "x", name: "n", kind: .playlist).subtitleLine, "Playlist")
    }

    func testMediaQuerySearchesTheServerForTextAndSuggestsForNone() async throws {
        let song = MediaItemEntity(id: "u", name: "Song", kind: .track)
        backend.searchResult = [song]
        let found = try await MediaItemQuery().entities(matching: " jazz ")
        XCTAssertEqual(found, [song])
        XCTAssertEqual(backend.searched, ["jazz"])
        let blank = try await MediaItemQuery().entities(matching: " ")
        XCTAssertEqual(blank, [song])
        XCTAssertEqual(backend.searched, ["jazz"], "a blank search is a suggestion, not a server search")
        _ = try await MediaItemQuery().entities(for: ["u"])
        XCTAssertEqual(backend.resolved, [["u"]])
    }

    // MARK: Intents

    func testTransportIntentsSendTheirButtonToTheNamedOrSelectedSpeaker() async throws {
        let play = PlayIntent()
        play.speaker = kitchen
        _ = try await play.perform()
        _ = try await PauseIntent().perform()
        _ = try await NextTrackIntent().perform()
        _ = try await PreviousTrackIntent().perform()
        XCTAssertEqual(backend.calls, [
            .playback(.play, "kitchen-id"),
            .playback(.pause, nil),
            .playback(.next, nil),
            .playback(.previous, nil),
        ])
    }

    func testPlayMediaSendsTheUriSpeakerAndMode() async throws {
        let intent = PlayMediaIntent()
        intent.item = MediaItemEntity(id: "library://playlist/3", name: "Focus", kind: .playlist)
        intent.speaker = kitchen
        intent.mode = .shuffle
        _ = try await intent.perform()
        XCTAssertEqual(backend.calls, [.play("library://playlist/3", "kitchen-id", .shuffle)])
    }

    func testPlayMediaWithoutSpeakerUsesTheSelectedOneAndPlaysNowByDefault() async throws {
        let intent = PlayMediaIntent()
        intent.item = MediaItemEntity(id: "u", name: "Song")
        _ = try await intent.perform()
        XCTAssertEqual(backend.calls, [.play("u", nil, .playNow)])
    }

    func testPlayModeHasTheFourCasesThatKotlinMapsAndEachHasANameForThePicker() {
        XCTAssertEqual(PlayModeEnum.allCases.map(\.rawValue), ["playNow", "playNext", "addToQueue", "shuffle"])
        for mode in PlayModeEnum.allCases {
            XCTAssertNotNil(PlayModeEnum.caseDisplayRepresentations[mode])
        }
    }

    func testTheDialogNamesWhatHappens() {
        XCTAssertNotEqual(
            String(describing: PlayMediaIntent.dialog(for: .playNow, name: "X")),
            String(describing: PlayMediaIntent.dialog(for: .addToQueue, name: "X"))
        )
    }

    func testSetVolumeClampsBeforeItAsksTheBackend() async throws {
        let intent = SetVolumeIntent()
        intent.speaker = kitchen
        intent.level = 140
        _ = try await intent.perform()
        intent.level = -3
        _ = try await intent.perform()
        XCTAssertEqual(backend.calls, [.setVolume("kitchen-id", 100), .setVolume("kitchen-id", 0)])
    }

    func testChangeVolumeDefaultsToTenUpAndClampsTheStep() async throws {
        _ = try await ChangeVolumeIntent(direction: .down).perform()
        let intent = ChangeVolumeIntent()
        intent.step = 500
        _ = try await intent.perform()
        XCTAssertEqual(backend.calls, [.changeVolume(nil, .down, 10), .changeVolume(nil, .up, 100)])
    }

    func testSwitchSpeakerSelectsItsId() async throws {
        let intent = SwitchSpeakerIntent()
        intent.speaker = kitchen
        _ = try await intent.perform()
        XCTAssertEqual(backend.calls, [.select("kitchen-id")])
    }

    func testAFailureOfTheBackendReachesTheUserAsItsOwnMessage() async {
        backend.failure = .notSignedIn
        do {
            _ = try await PauseIntent().perform()
            XCTFail("expected a failure")
        } catch {
            XCTAssertEqual(error as? IntentFailure, .notSignedIn)
        }
    }

    func testEveryFailureHasADistinctMessage() {
        let all: [IntentFailure] = [
            .notSignedIn, .noSpeaker, .speakerUnavailable, .noVolumeControl, .notFound, .timeout, .failed, .appNotReady,
        ]
        let messages = Set(all.map { String(localized: $0.localizedStringResource) })
        XCTAssertEqual(messages.count, all.count)
        XCTAssertTrue(messages.allSatisfy { !$0.isEmpty })
    }
}
