import CryptoKit
import Foundation

/// What the Now Playing widget shows, as the app writes it into the App Group container
/// (`NowPlayingSnapshotStore`) and the widget extension reads it. It compiles into the app,
/// the widget extension and the tests, so it must stay free of ComposeApp and of ActivityKit.
enum NowPlayingWidgetConstants {
    /// The `kind` of the widget, for `WidgetCenter.reloadTimelines(ofKind:)`.
    static let kind = "NowPlaying"
    static let snapshotFileName = "now-playing.json"
    /// The key of Info.plist that carries the App Group id (`MA_APP_GROUP_ID`). It is empty
    /// unless the build has `MA_WIDGETS = YES`, and then the widgets are off.
    static let appGroupInfoKey = "MAAppGroup"
    /// Playing this long past the expected end of the media, a snapshot cannot be trusted any
    /// more: the app has not written a newer one, so the widget shows it as not playing.
    static let staleMargin: TimeInterval = 30
}

/// A button of the widget, as the widget renders it. A button names what it shows, never "toggle":
/// the widget can be out of date, and the app decides against the fresh state of the player
/// (`WidgetCommand` in Kotlin), so a widget that shows Play can never pause a playing player.
enum WidgetCommandKind: String, Sendable {
    case play
    case pause
    case stop
    case next
    case previous
}

/// The player that the app has selected, at `anchor`. The widget derives the position from the
/// anchor, so the app writes a new snapshot only when something other than the position changes.
struct NowPlayingSnapshot: Codable, Equatable {
    /// Nothing plays: no player selected, an idle one, or one without media. All other fields are
    /// empty then.
    var nothing: Bool
    var playerId: String
    var playerName: String
    var title: String
    var subtitle: String?
    var isPlaying: Bool
    /// The player is the built-in one of this device.
    var isLocal: Bool
    /// Nil for a stream without a known length: no progress bar.
    var durationSec: Double?
    /// The position at `anchor`.
    var elapsedSec: Double?
    /// Media seconds for each wall second while playing (an audiobook at 1.5x has 1.5).
    var rate: Double
    var anchor: Date
    /// The main button stops instead of pausing (a radio stream cannot pause).
    var showsStop: Bool
    var canTogglePlayback: Bool
    var canSkipNext: Bool
    var canSkipPrevious: Bool
    /// The file name of the cover in the container, or nil without one.
    var artworkFileName: String?
    var writtenAt: Date

    static func nothingPlaying(writtenAt: Date = Date()) -> NowPlayingSnapshot {
        NowPlayingSnapshot(
            nothing: true, playerId: "", playerName: "", title: "", subtitle: nil,
            isPlaying: false, isLocal: false, durationSec: nil, elapsedSec: nil, rate: 1, anchor: writtenAt,
            showsStop: false, canTogglePlayback: false, canSkipNext: false, canSkipPrevious: false,
            artworkFileName: nil, writtenAt: writtenAt
        )
    }

    // MARK: - Time

    /// The wall-clock interval over which the bar fills while the media plays, or nil without a
    /// known length. It is absolute, from the anchor, so it does not depend on when the widget
    /// draws. A rate other than 1 scales it, so the bar still tracks the media position.
    var playbackInterval: ClosedRange<Date>? {
        guard isPlaying, let durationSec, durationSec > 0, rate > 0, let elapsedSec else { return nil }
        let start = anchor.addingTimeInterval(-elapsedSec / rate)
        let end = anchor.addingTimeInterval((durationSec - elapsedSec) / rate)
        return start <= end ? start...end : nil
    }

    /// When the media is expected to end, or nil if that is not known or it does not play.
    var expectedEnd: Date? { playbackInterval?.upperBound }

    /// When a snapshot that says "playing" stops being believable: the expected end plus a margin.
    var staleDate: Date? { expectedEnd?.addingTimeInterval(NowPlayingWidgetConstants.staleMargin) }

    /// Whether the player plays at `date`. A snapshot that says it plays, past the expected end of
    /// the media and the margin, is not trusted: the app is not running to write the next track.
    func effectiveIsPlaying(at date: Date) -> Bool {
        guard isPlaying, !nothing else { return false }
        return staleDate.map { date <= $0 } ?? true
    }

    /// The command of the main button at `date`: what the button shows. A snapshot that says
    /// "playing" but is stale shows Play, so it sends Play.
    func mainCommand(at date: Date) -> WidgetCommandKind {
        switch (effectiveIsPlaying(at: date), showsStop) {
        case (true, true): .stop
        case (true, false): .pause
        case (false, _): .play
        }
    }

    /// The position at `date`, capped at the duration. Nil if it is not known.
    func elapsed(at date: Date) -> Double? {
        guard let elapsedSec else { return nil }
        let advanced = effectiveIsPlaying(at: date) ? date.timeIntervalSince(anchor) * rate : 0
        // A stale playing snapshot stands at its end, not at an old position.
        let position = isPlaying && !effectiveIsPlaying(at: date) ? (durationSec ?? elapsedSec) : elapsedSec + advanced
        let positive = max(0, position)
        return durationSec.map { min(positive, $0) } ?? positive
    }

    // MARK: - Tap target

    /// `musicassistant://app/players?player=<id>`: the players pager with this player selected.
    /// The id is encoded strictly: a player id can hold spaces, slashes, `&`, `+` or `=`.
    var openURL: URL? { nothing ? nil : Self.openURL(forPlayerId: playerId) }

    static func openURL(forPlayerId playerId: String) -> URL? {
        let allowed = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~")
        guard !playerId.isEmpty, let encoded = playerId.addingPercentEncoding(withAllowedCharacters: allowed) else {
            return URL(string: "musicassistant://app/players")
        }
        return URL(string: "musicassistant://app/players?player=\(encoded)")
    }
}

/// The App Group container folder that holds the snapshot and the cover. The directory is a
/// parameter, so a test uses a temporary one.
struct NowPlayingSnapshotStore {
    let directory: URL

    private static let artworkPrefix = "artwork-"
    private static let artworkSuffix = ".jpg"

    private static var encoder: JSONEncoder {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        encoder.outputFormatting = [.sortedKeys]
        return encoder
    }

    private static var decoder: JSONDecoder {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return decoder
    }

    /// The App Group id that a bundle's Info.plist carries, or nil if the key is missing or empty:
    /// the build has the widgets off.
    static func appGroupIdentifier(in info: [String: Any]?) -> String? {
        (info?[NowPlayingWidgetConstants.appGroupInfoKey] as? String)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .flatMap { $0.isEmpty ? nil : $0 }
    }

    /// The store of the App Group of `bundle`, or nil if the build has the widgets off, or the
    /// system gives the process no container for the group (the entitlement is missing).
    static func forBundle(_ bundle: Bundle = .main, fileManager: FileManager = .default) -> NowPlayingSnapshotStore? {
        guard let group = appGroupIdentifier(in: bundle.infoDictionary),
              let container = fileManager.containerURL(forSecurityApplicationGroupIdentifier: group)
        else { return nil }
        return NowPlayingSnapshotStore(directory: container.appendingPathComponent("NowPlaying", isDirectory: true))
    }

    private var snapshotURL: URL { directory.appendingPathComponent(NowPlayingWidgetConstants.snapshotFileName) }

    /// The snapshot, or nil if there is none or it cannot be read.
    func read() -> NowPlayingSnapshot? {
        guard let data = try? Data(contentsOf: snapshotURL) else { return nil }
        return try? Self.decoder.decode(NowPlayingSnapshot.self, from: data)
    }

    /// Writes the snapshot atomically, so the widget never reads half of it.
    func write(_ snapshot: NowPlayingSnapshot) throws {
        try createDirectory()
        try Self.encoder.encode(snapshot).write(
            to: snapshotURL,
            options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication]
        )
    }

    // MARK: - Artwork

    /// A name that follows the cover: the same key gives the same name, another cover another one,
    /// so the widget never pairs a new snapshot with an old image of the same name.
    static func artworkFileName(forKey key: String) -> String {
        let digest = SHA256.hash(data: Data(key.utf8)).prefix(8).map { String(format: "%02x", $0) }.joined()
        return artworkPrefix + digest + artworkSuffix
    }

    func writeArtwork(_ data: Data, fileName: String) throws {
        try createDirectory()
        try data.write(
            to: directory.appendingPathComponent(fileName),
            options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication]
        )
    }

    func artworkURL(fileName: String?) -> URL? {
        fileName.map { directory.appendingPathComponent($0) }
    }

    /// Deletes every cover file but the ones in `keeping`.
    func removeArtwork(keeping: Set<String> = []) {
        let files = (try? FileManager.default.contentsOfDirectory(atPath: directory.path)) ?? []
        for name in files where name.hasPrefix(Self.artworkPrefix) && !keeping.contains(name) {
            try? FileManager.default.removeItem(at: directory.appendingPathComponent(name))
        }
    }

    private func createDirectory() throws {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    }
}

/// Publishes snapshots in the order that keeps the widget safe: the JSON first, then the cleanup of
/// the covers. The widget can read the old JSON at any time, so a cover that it may still name
/// must exist until a newer JSON is on disk: the cover of this snapshot and the one before stay,
/// older covers go. "Nothing playing" is written before every cover is deleted.
struct NowPlayingPublisher {
    let store: NowPlayingSnapshotStore
    /// The last two covers that a snapshot named, newest first.
    private(set) var recentCovers: [String] = []
    /// Called after the JSON is written and before covers are deleted. For tests.
    var beforeRemovingCovers: (() -> Void)?

    init(store: NowPlayingSnapshotStore) {
        self.store = store
    }

    mutating func publish(_ snapshot: NowPlayingSnapshot) throws {
        try store.write(snapshot)
        beforeRemovingCovers?()
        if snapshot.nothing {
            recentCovers = []
            store.removeArtwork()
            return
        }
        if let cover = snapshot.artworkFileName {
            recentCovers = Array(([cover] + recentCovers.filter { $0 != cover }).prefix(2))
        }
        store.removeArtwork(keeping: Set(recentCovers))
    }
}
