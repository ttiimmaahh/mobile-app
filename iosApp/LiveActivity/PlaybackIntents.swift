import AppIntents
import Foundation

/// A button of the playback Live Activity.
enum PlaybackCommandKind: String, Sendable {
    case togglePlayback
    case next
    case previous
}

/// Where the intents send a command. The intents compile into the widget extension too, because
/// `Button(intent:)` needs the type there, but a `LiveActivityIntent` runs in the app process.
/// The app installs the handler (`LiveActivityCommandHandler`); the extension never has one.
enum PlaybackCommandRouter {
    private static let lock = NSLock()
    private nonisolated(unsafe) static var storedHandler: (@Sendable (PlaybackCommandKind, String) async -> Bool)?

    static var handler: (@Sendable (PlaybackCommandKind, String) async -> Bool)? {
        get { lock.lock(); defer { lock.unlock() }; return storedHandler }
        set { lock.lock(); defer { lock.unlock() }; storedHandler = newValue }
    }

    /// Runs the command. A freshly launched app process can run an intent before the app has
    /// installed its handler, so this waits a few seconds for it.
    static func run(_ kind: PlaybackCommandKind, playerId: String) async -> Bool {
        for _ in 0..<50 {
            if let handler { return await handler(kind, playerId) }
            try? await Task.sleep(nanoseconds: 100_000_000)
        }
        return false
    }
}

struct PlaybackTogglePlaybackIntent: LiveActivityIntent {
    static let title: LocalizedStringResource = "Play or pause"
    static let isDiscoverable = false

    @Parameter(title: "Player")
    var playerId: String

    init() { playerId = "" }
    init(playerId: String) { self.playerId = playerId }

    func perform() async throws -> some IntentResult {
        _ = await PlaybackCommandRouter.run(.togglePlayback, playerId: playerId)
        return .result()
    }
}

struct PlaybackNextIntent: LiveActivityIntent {
    static let title: LocalizedStringResource = "Next track"
    static let isDiscoverable = false

    @Parameter(title: "Player")
    var playerId: String

    init() { playerId = "" }
    init(playerId: String) { self.playerId = playerId }

    func perform() async throws -> some IntentResult {
        _ = await PlaybackCommandRouter.run(.next, playerId: playerId)
        return .result()
    }
}

struct PlaybackPreviousIntent: LiveActivityIntent {
    static let title: LocalizedStringResource = "Previous track"
    static let isDiscoverable = false

    @Parameter(title: "Player")
    var playerId: String

    init() { playerId = "" }
    init(playerId: String) { self.playerId = playerId }

    func perform() async throws -> some IntentResult {
        _ = await PlaybackCommandRouter.run(.previous, playerId: playerId)
        return .result()
    }
}
