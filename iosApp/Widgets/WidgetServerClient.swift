import Foundation
import ImageIO
import UniformTypeIdentifiers

// MARK: - Server payloads

/// The parts of the server answers that the widget reads. Every field is optional or has a default,
/// so another server version cannot break the decoding.
enum WidgetServerPayload {
    struct Player: Decodable {
        var name: String?
        var available: Bool?
        var playback_state: String?
        var active_source: String?
        var current_media: Media?
        var source_list: [Source]?
        var sleep_timer_expires_at: Double?
        var sleep_timer_mode: String?
    }

    struct Info: Decodable {
        var server_id: String?
    }

    struct Media: Decodable {
        var queue_item_id: String?
        var title: String?
        var artist: String?
        var image_url: String?
        var media_type: String?
        var duration: Double?
        var elapsed_time: Double?
        var elapsed_time_last_updated: Double?
    }

    struct Source: Decodable {
        var id: String
        var can_play_pause: Bool?
        var can_next_previous: Bool?
    }

    struct Queue: Decodable {
        var queue_id: String
        var items: Int?
        var repeat_mode: String?
        var is_dynamic: Bool?
        var current_index: Int?
        var ended: Bool?
        var elapsed_time: Double?
        var elapsed_time_last_updated: Double?
        var playback_speed: Double?
        var current_item: Item?
    }

    struct Item: Decodable {
        var queue_item_id: String?
        var name: String?
        var duration: Double?
        var available: Bool?
        var image: Image?
        var media_item: MediaItem?
        var streamdetails: Stream?
    }

    struct Stream: Decodable {
        var media_type: String?
    }

    struct MediaItem: Decodable {
        var name: String?
        var version: String?
        var media_type: String?
        var is_playable: Bool?
        var artists: [Named]?
        var authors: [Named]?
        var podcast: Named?
    }

    /// An artist or an author: an object with a name, or the name itself.
    struct Named: Decodable {
        var name: String?

        private enum CodingKeys: CodingKey { case name }

        init(from decoder: Decoder) throws {
            if let text = try? decoder.singleValueContainer().decode(String.self) {
                name = text
            } else {
                name = try? decoder.container(keyedBy: CodingKeys.self).decodeIfPresent(String.self, forKey: .name)
            }
        }
    }

    struct Image: Decodable {
        var path: String
        var provider: String?
        var remotely_accessible: Bool?
        var proxy_id: String?
    }
}

// MARK: - Mapping

/// Makes the snapshot from the server answers, with the rules of the app (`buildLiveActivityContent` and
/// `upcomingTracks` in Kotlin). The extension cannot load the Kotlin framework: it has too little memory.
struct WidgetServerState {
    /// How many items after the current one the widget asks for.
    static let upNextLimit = 24

    var player: WidgetServerPayload.Player
    /// The queue that the player plays, or nil while it plays a source in place of a queue.
    var queue: WidgetServerPayload.Queue?
    /// The items after the current one, in the order in which they play.
    var upcoming: [WidgetServerPayload.Item]

    /// The snapshot, and where to load the covers that it names.
    func snapshot(playerId: String, webUrl: String, now: Date) -> (snapshot: NowPlayingSnapshot, covers: [String: String]) {
        var covers: [String: String] = [:]
        func coverName(_ url: String?) -> String? {
            guard let url else { return nil }
            let name = NowPlayingSnapshotStore.artworkFileName(forKey: url)
            covers[name] = url
            return name
        }

        let item = queue?.ended == true ? nil : queue?.current_item
        // The player and the queue are two answers. A skip between them must not mix two tracks, so the
        // media of the player counts for its own queue item only.
        let media = queue == nil || player.current_media?.queue_item_id == item?.queue_item_id
            ? player.current_media : nil
        let type = item.flatMap(Self.mediaType) ?? media?.media_type
        let title = media?.title?.nonBlank ?? item.flatMap(Self.title)
        guard player.available != false, let title, queue == nil || item != nil else {
            return (.nothingPlaying(playerId: playerId, writtenAt: now), [:])
        }

        let isStream = Self.isLiveStream(type)
        // A radio stream reports the position in its song, not the queue. A source has no queue.
        let useMediaTime = queue == nil || isStream
        let elapsed = useMediaTime ? media?.elapsed_time : queue?.elapsed_time
        let updated = useMediaTime ? media?.elapsed_time_last_updated : queue?.elapsed_time_last_updated
        let duration = (useMediaTime ? media?.duration : item?.duration ?? media?.duration).flatMap { $0 > 0 ? $0 : nil }
        let speed = queue?.playback_speed.flatMap { $0 > 0 ? $0 : nil } ?? 1
        let source = queue == nil ? player.source_list?.first { $0.id == player.active_source } : nil
        let next = upNext(current: item, type: type, speed: speed, coverName: coverName)
        // Not from `next`: a skip by hand works with a sleep timer and past an item without a length.
        let hasNext = queue.map { queue in
            (queue.current_index ?? 0) + 1 < queue.items ?? 0 || queue.is_dynamic == true
                || (queue.repeat_mode ?? "off") != "off"
        } ?? false

        let snapshot = NowPlayingSnapshot(
            nothing: false,
            playerId: playerId,
            playerName: player.name ?? "",
            title: title,
            subtitle: media?.artist?.nonBlank ?? item.flatMap(Self.subtitle),
            isPlaying: player.playback_state == "playing",
            isLocal: false,
            durationSec: duration,
            elapsedSec: elapsed,
            rate: speed,
            anchor: updated.map { min(Date(timeIntervalSince1970: $0), now) } ?? now,
            showsStop: queue == nil ? source?.can_play_pause == false : isStream,
            canTogglePlayback: true,
            canSkipNext: queue == nil ? source?.can_next_previous == true : hasNext,
            canSkipPrevious: queue == nil ? source?.can_next_previous == true : true,
            artworkFileName: coverName(
                // The song of a stream has its own cover, the item has the one of the station.
                (isStream ? nil : Self.imageUrl(item?.image, webUrl: webUrl))
                    ?? Self.rebased(media?.image_url, webUrl: webUrl)
                    ?? Self.imageUrl(item?.image, webUrl: webUrl)
            ),
            writtenAt: now,
            upNext: next,
            stopsAt: player.sleep_timer_mode.map { $0 == "duration" } ?? true
                ? player.sleep_timer_expires_at.map(Date.init(timeIntervalSince1970:)) : nil
        )
        return (snapshot, covers)

        func upNext(
            current: WidgetServerPayload.Item?, type: String?, speed: Double, coverName: (String?) -> String?
        ) -> [NowPlayingUpcoming] {
            guard let current, !Self.isLiveStream(type) else { return [] }
            // The timer stops at the end of this item or chapter.
            if let mode = player.sleep_timer_mode, mode != "duration" { return [] }
            func track(_ item: WidgetServerPayload.Item, rate: Double) -> NowPlayingUpcoming {
                NowPlayingUpcoming(
                    title: Self.title(item) ?? "",
                    subtitle: Self.subtitle(item),
                    durationSec: Self.isLiveStream(Self.mediaType(item)) ? nil : item.duration.flatMap { $0 > 0 ? $0 : nil },
                    artworkFileName: coverName(Self.imageUrl(item.image, webUrl: webUrl)),
                    rate: rate
                )
            }
            if queue?.repeat_mode == "one" {
                return Array(repeating: track(current, rate: speed), count: Self.upNextLimit)
            }
            var rate = Self.hasSpeed(type) ? speed : 1
            var result: [NowPlayingUpcoming] = []
            for item in upcoming.prefix(Self.upNextLimit) {
                // The server skips these.
                guard item.available != false, let media = item.media_item, media.is_playable != false else { continue }
                // The server carries the speed from one spoken item to the next, and music plays at 1x.
                if !Self.hasSpeed(media.media_type) { rate = 1 }
                let next = track(item, rate: rate)
                result.append(next)
                if next.durationSec == nil { break }
            }
            return result
        }
    }

    // MARK: Fields

    private static func mediaType(_ item: WidgetServerPayload.Item) -> String? {
        item.media_item?.media_type ?? item.streamdetails?.media_type
    }

    private static func isLiveStream(_ type: String?) -> Bool { type == "radio" || type == "audio_source" }

    private static func hasSpeed(_ type: String?) -> Bool { type == "audiobook" || type == "podcast_episode" }

    private static func title(_ item: WidgetServerPayload.Item) -> String? {
        guard let media = item.media_item, let name = media.name?.nonBlank else { return item.name?.nonBlank }
        return media.version?.nonBlank.map { "\(name) (\($0))" } ?? name
    }

    private static func subtitle(_ item: WidgetServerPayload.Item) -> String? {
        let media = item.media_item
        let names = (media?.artists ?? media?.authors ?? []).compactMap(\.name)
        return names.joined(separator: ", ").nonBlank ?? media?.podcast?.name?.nonBlank
    }

    // MARK: Covers

    /// The URL that the app makes for the same image (`KtorServiceClient.resolveImageUrl`), so the file
    /// names agree and a cover that the app loaded is used again.
    static func imageUrl(_ image: WidgetServerPayload.Image?, webUrl: String) -> String? {
        guard let image else { return nil }
        if image.remotely_accessible == true, image.path.hasPrefix("https") { return image.path }
        if let id = image.proxy_id { return "\(webUrl)/imageproxy/\(id)?size=512&checksum=" }
        // Encoded twice, like the app: the server decodes the path once more.
        let allowed = CharacterSet.alphanumerics.intersection(CharacterSet(charactersIn: "\u{0}"..."\u{7F}"))
        guard let once = image.path.addingPercentEncoding(withAllowedCharacters: allowed),
              let path = once.addingPercentEncoding(withAllowedCharacters: allowed),
              let provider = (image.provider ?? "").addingPercentEncoding(withAllowedCharacters: allowed)
        else { return nil }
        return "\(webUrl)/imageproxy?path=\(path)&provider=\(provider)&checksum="
    }

    /// `image_url` names the server as it sees itself. Its image proxy is reachable at `webUrl`.
    static func rebased(_ url: String?, webUrl: String) -> String? {
        guard let url = url?.nonBlank else { return nil }
        guard let proxy = url.range(of: "/imageproxy") else { return url.hasPrefix("https://") ? url : nil }
        return webUrl + url[proxy.lowerBound...]
    }
}

private extension String {
    var nonBlank: String? { trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : self }
}

// MARK: - Requests

/// Sends commands to the HTTP API of the server (`POST /api`).
struct WidgetServerClient {
    enum Failure: Error {
        /// The server answered, but not with a result.
        case status(Int)
        /// Another server has this address now.
        case otherServer
    }

    /// A widget has little time, and the server is on the local network or behind a VPN.
    static let timeout: TimeInterval = 4
    private static let maxCoverBytes = 8 * 1024 * 1024

    let server: WidgetServer
    let session: URLSession

    init(server: WidgetServer, session: URLSession = Self.makeSession()) {
        self.server = server
        self.session = session
    }

    static func makeSession() -> URLSession {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = timeout
        configuration.timeoutIntervalForResource = timeout * 2
        configuration.urlCache = nil
        return URLSession(configuration: configuration)
    }

    /// What the player does now, or nil if the server does not know the player.
    func state(playerId: String) async throws -> WidgetServerState? {
        typealias Payload = WidgetServerPayload
        try await verifyServer()
        guard let player: Payload.Player = try await call("players/get", ["player_id": playerId]) else { return nil }
        // A player in a group plays the queue of its leader. An external source is not a queue: the
        // server then answers null or an error, and the media of the player is all there is.
        let queueId = player.active_source ?? playerId
        let queue: Payload.Queue?
        do {
            queue = try await call("player_queues/get", ["queue_id": queueId])
        } catch Failure.status {
            queue = nil
        }
        guard let queue, let index = queue.current_index, queue.ended != true, queue.repeat_mode != "one" else {
            return WidgetServerState(player: player, queue: queue, upcoming: [])
        }
        let limit = WidgetServerState.upNextLimit
        var items = try await self.items(queue.queue_id, offset: index + 1, limit: limit)
        if queue.repeat_mode == "all", items.count < limit, index + 1 + items.count >= queue.items ?? 0 {
            items += try await self.items(queue.queue_id, offset: 0, limit: min(limit - items.count, index + 1))
            // A short queue plays more than once in this time.
            if !items.isEmpty, items.count == queue.items {
                let pass = items
                while items.count < limit { items += pass }
            }
        }
        return WidgetServerState(player: player, queue: queue, upcoming: items)
    }

    /// The widget asks in the background, in any network that the phone joins, and there the same local
    /// address can be another device. TLS names the server. Without it, ask which server this is before
    /// the token goes out.
    private func verifyServer() async throws {
        guard !server.webUrl.lowercased().hasPrefix("https://") else { return }
        guard let url = URL(string: server.webUrl + "/info") else { throw URLError(.badURL) }
        let (data, _) = try await session.data(from: url)
        guard try JSONDecoder().decode(WidgetServerPayload.Info.self, from: data).server_id == server.serverId
        else { throw Failure.otherServer }
    }

    private func items(_ queueId: String, offset: Int, limit: Int) async throws -> [WidgetServerPayload.Item] {
        try await call("player_queues/items", ["queue_id": queueId, "offset": offset, "limit": limit]) ?? []
    }

    private func call<Result: Decodable>(_ command: String, _ args: [String: Any]) async throws -> Result? {
        guard let url = URL(string: server.webUrl + "/api") else { throw URLError(.badURL) }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("Bearer \(server.token)", forHTTPHeaderField: "Authorization")
        request.httpBody = try JSONSerialization.data(withJSONObject: [
            "message_id": "widget", "command": command, "args": args,
        ])
        let (data, response) = try await session.data(for: request)
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard status == 200 else { throw Failure.status(status) }
        return try JSONDecoder().decode(Result?.self, from: data)
    }

    // MARK: Covers

    /// The cover as a small JPEG, like the one that the app writes, or nil. The image is never decoded
    /// in full, because the extension has little memory. The image proxy needs no token.
    func cover(_ urlString: String) async -> Data? {
        // To a file, so a large image never is in memory.
        guard let url = URL(string: urlString), let (file, response) = try? await session.download(from: url)
        else { return nil }
        defer { try? FileManager.default.removeItem(at: file) }
        guard (response as? HTTPURLResponse)?.statusCode == 200,
              let size = try? file.resourceValues(forKeys: [.fileSizeKey]).fileSize, size <= Self.maxCoverBytes
        else { return nil }
        return Self.thumbnail(file)
    }

    static func thumbnail(_ file: URL, edge: Int = 300) -> Data? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: edge,
        ]
        let output = NSMutableData()
        guard let source = CGImageSourceCreateWithURL(file as CFURL, nil),
              let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary),
              let target = CGImageDestinationCreateWithData(output, UTType.jpeg.identifier as CFString, 1, nil)
        else { return nil }
        CGImageDestinationAddImage(target, image, [kCGImageDestinationLossyCompressionQuality: 0.8] as CFDictionary)
        return CGImageDestinationFinalize(target) ? output as Data : nil
    }
}

// MARK: - Refresh

/// Brings the snapshot on disk up to date with the server, if the app has not just written it. All
/// widgets of the app ask at the same time, so they share one run.
actor WidgetServerRefresh {
    static let shared = WidgetServerRefresh()

    /// A younger snapshot is good: the app runs and wrote it, or another widget has just asked.
    static let freshFor: TimeInterval = 20
    /// The covers of this many next items load with the state. The rest load with a later refresh.
    static let maxCovers = 6

    /// The time for the state, and then for the covers. WidgetKit gives a timeline only some seconds.
    static let stateTime: TimeInterval = 8
    static let coverTime: TimeInterval = 6

    private var running: Task<Void, Never>?

    func run(store: NowPlayingSnapshotStore, server: WidgetServer) async {
        if let running { return await running.value }
        let task = Task { await Self.refresh(store: store, client: WidgetServerClient(server: server)) }
        running = task
        await task.value
        running = nil
    }

    /// Whether the widget may ask the server about this snapshot. The built-in player is the app
    /// itself: it runs while it plays, and only it knows the real position.
    static func shouldAsk(_ snapshot: NowPlayingSnapshot, now: Date) -> Bool {
        let age = now.timeIntervalSince(snapshot.writtenAt)
        return !snapshot.isLocal && !snapshot.playerId.isEmpty && !(0..<freshFor).contains(age)
    }

    /// `isCurrent` says whether the app still has this server, see `WidgetServerStore`.
    static func refresh(
        store: NowPlayingSnapshotStore,
        client: WidgetServerClient,
        isCurrent: (WidgetServer) -> Bool = { WidgetServerStore.forBundle()?.read() == $0 }
    ) async {
        guard let old = store.read(), shouldAsk(old, now: Date()),
              let state = await within(stateTime, { try? await client.state(playerId: old.playerId) }) ?? nil
        else { return }
        let (snapshot, covers) = state.snapshot(playerId: old.playerId, webUrl: client.server.webUrl, now: Date())

        // The covers first, in the order in which they show, so that the timeline finds them.
        let names = ([snapshot.artworkFileName] + (snapshot.upNext ?? []).map(\.artworkFileName)).compactMap { $0 }
        var missing: [String] = []
        for name in names where !missing.contains(name) && !store.hasArtwork(fileName: name) { missing.append(name) }
        let wanted = missing.prefix(maxCovers).compactMap { name in covers[name].map { (name: name, url: $0) } }
        _ = await within(coverTime) {
            // One at a time: two decoded images are a lot for an extension.
            for cover in wanted where !Task.isCancelled {
                if let data = await client.cover(cover.url) { try? store.writeArtwork(data, fileName: cover.name) }
            }
        }

        // The app came back while this ran, and it knows better. Or the user signed out.
        guard store.read() == old, isCurrent(client.server) else { return }
        guard (try? store.write(snapshot)) != nil else { return }
        // Another widget may still draw the old snapshot, and the app may have written since.
        let latest = store.read()?.coverFileNames ?? []
        store.removeArtwork(keeping: snapshot.coverFileNames.union(old.coverFileNames).union(latest))
    }

    /// The result of `work`, or nil after `seconds`. The work is cancelled then.
    private static func within<Value: Sendable>(
        _ seconds: TimeInterval, _ work: @escaping @Sendable () async -> Value
    ) async -> Value? {
        await withTaskGroup(of: Value?.self) { group in
            group.addTask { await work() }
            group.addTask {
                try? await Task.sleep(nanoseconds: UInt64(seconds * 1_000_000_000))
                return nil
            }
            defer { group.cancelAll() }
            return await group.next() ?? nil
        }
    }
}
