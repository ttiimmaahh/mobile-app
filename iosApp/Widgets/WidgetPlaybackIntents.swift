import AppIntents
import Foundation

/// Where the widget intents send a command. Like `PlaybackCommandRouter` of the Live Activity,
/// but a separate route: the widget may control the device's own player, and its command does
/// not touch the Live Activity. The intents compile into the widget extension too, because
/// `Button(intent:)` needs the type there, but an `AudioPlaybackIntent` runs in the app process.
/// The app installs the handler (`WidgetCommandHandler`); the extension never has one.
enum WidgetCommandRouter {
    private static let lock = NSLock()
    private nonisolated(unsafe) static var storedHandler: (@Sendable (WidgetCommandKind, String) async -> Bool)?
    private nonisolated(unsafe) static var storedRefreshHandler: (@Sendable () async -> Void)?

    static var handler: (@Sendable (WidgetCommandKind, String) async -> Bool)? {
        get { lock.lock(); defer { lock.unlock() }; return storedHandler }
        set { lock.lock(); defer { lock.unlock() }; storedHandler = newValue }
    }

    static var refreshHandler: (@Sendable () async -> Void)? {
        get { lock.lock(); defer { lock.unlock() }; return storedRefreshHandler }
        set { lock.lock(); defer { lock.unlock() }; storedRefreshHandler = newValue }
    }

    /// Refreshes the app state, with the same wait for a freshly launched process as `run`.
    static func refresh() async {
        for _ in 0..<50 {
            if let refreshHandler { return await refreshHandler() }
            try? await Task.sleep(nanoseconds: 100_000_000)
        }
    }

    /// Runs the command. A freshly launched app process can run an intent before the app has
    /// installed its handler, so this waits a few seconds for it.
    static func run(_ kind: WidgetCommandKind, playerId: String) async -> Bool {
        for _ in 0..<50 {
            if let handler { return await handler(kind, playerId) }
            try? await Task.sleep(nanoseconds: 100_000_000)
        }
        return false
    }
}

/// The refresh button of the Now Playing widget and of the Live Activity. A `LiveActivityIntent` runs in the
/// app process, so the app wakes up and writes both. WidgetKit reloads the widget when the intent
/// returns, and the widget then asks the server if the app wrote nothing new. A reload after a button
/// costs no budget.
struct RefreshNowPlayingIntent: LiveActivityIntent {
    static let title: LocalizedStringResource = "Refresh"
    static let isDiscoverable = false

    func perform() async throws -> some IntentResult {
        await WidgetCommandRouter.refresh()
        return .result()
    }
}

/// The buttons of the Now Playing widget. An `AudioPlaybackIntent` may start audio, which the
/// built-in player needs when the button starts it. Each button is one action, the one that the
/// widget shows (see `WidgetCommandKind`).
struct WidgetPlayIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Play"
    static let isDiscoverable = false

    @Parameter(title: "Player")
    var playerId: String

    init() { playerId = "" }
    init(playerId: String) { self.playerId = playerId }

    func perform() async throws -> some IntentResult {
        _ = await WidgetCommandRouter.run(.play, playerId: playerId)
        return .result()
    }
}

struct WidgetPauseIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Pause"
    static let isDiscoverable = false

    @Parameter(title: "Player")
    var playerId: String

    init() { playerId = "" }
    init(playerId: String) { self.playerId = playerId }

    func perform() async throws -> some IntentResult {
        _ = await WidgetCommandRouter.run(.pause, playerId: playerId)
        return .result()
    }
}

struct WidgetStopIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Stop"
    static let isDiscoverable = false

    @Parameter(title: "Player")
    var playerId: String

    init() { playerId = "" }
    init(playerId: String) { self.playerId = playerId }

    func perform() async throws -> some IntentResult {
        _ = await WidgetCommandRouter.run(.stop, playerId: playerId)
        return .result()
    }
}

struct WidgetNextIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Next track"
    static let isDiscoverable = false

    @Parameter(title: "Player")
    var playerId: String

    init() { playerId = "" }
    init(playerId: String) { self.playerId = playerId }

    func perform() async throws -> some IntentResult {
        _ = await WidgetCommandRouter.run(.next, playerId: playerId)
        return .result()
    }
}

struct WidgetPreviousIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Previous track"
    static let isDiscoverable = false

    @Parameter(title: "Player")
    var playerId: String

    init() { playerId = "" }
    init(playerId: String) { self.playerId = playerId }

    func perform() async throws -> some IntentResult {
        _ = await WidgetCommandRouter.run(.previous, playerId: playerId)
        return .result()
    }
}
