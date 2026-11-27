import AppIntents
import Foundation

/// Why an App Intent did not do its job. The text is what Shortcuts and Siri show or say.
enum IntentFailure: Error, Equatable, CustomLocalizedStringResourceConvertible {
    case notSignedIn
    case noSpeaker
    case speakerUnavailable
    case noVolumeControl
    case notFound
    case timeout
    case failed
    case appNotReady

    var localizedStringResource: LocalizedStringResource {
        switch self {
        case .notSignedIn: return "Open Music Assistant and sign in to your server first."
        case .noSpeaker: return "Choose a speaker. Music Assistant has no speaker selected."
        case .speakerUnavailable: return "That speaker is not available right now."
        case .noVolumeControl:
            return "That speaker has no volume control in Music Assistant. The volume of this device is set with its buttons."
        case .notFound: return "Music Assistant found nothing to play."
        case .timeout: return "Music Assistant did not answer in time. Check the connection to your server."
        case .failed: return "Music Assistant could not do that."
        case .appNotReady: return "Music Assistant is not ready yet. Try again."
        }
    }
}

/// The transport buttons that an intent can press.
enum TransportButton: Equatable {
    case play, pause, next, previous
}

/// What the intents need from the app. The app implements it over the Kotlin code
/// (`KmpAppIntentBackend`), and the tests give a fake. A `nil` speaker is the player that is
/// selected in the app. A lookup that could not answer (offline, timeout) returns an empty list, so
/// the picker stays usable. A user who has to sign in gets `IntentFailure.notSignedIn` thrown, so
/// the picker says so instead of showing nothing.
protocol AppIntentBackend: Sendable {
    func speakers() async throws -> [SpeakerEntity]
    func suggestedMedia() async throws -> [MediaItemEntity]
    func searchMedia(_ query: String) async throws -> [MediaItemEntity]
    func media(for ids: [String]) async throws -> [MediaItemEntity]

    func playback(_ command: TransportButton, speaker: String?) async throws
    func play(uri: String, speaker: String?, mode: PlayModeEnum) async throws
    func setVolume(speaker: String?, level: Int) async throws
    func changeVolume(speaker: String?, direction: VolumeDirection, step: Int) async throws
    func select(speaker: String) async throws
}

/// Where the intents find the backend. A freshly launched app process can run an intent before
/// `iOSApp.init` has installed it, so `current()` waits a few seconds, like `WidgetCommandRouter`.
enum AppIntentBackendRegistry {
    private static let lock = NSLock()
    private nonisolated(unsafe) static var stored: AppIntentBackend?

    static var backend: AppIntentBackend? {
        get { lock.lock(); defer { lock.unlock() }; return stored }
        set { lock.lock(); defer { lock.unlock() }; stored = newValue }
    }

    /// The backend for a lookup. Without one (the app is still starting) a picker offers nothing.
    static func optional() async -> AppIntentBackend? {
        try? await current()
    }

    static func current() async throws -> AppIntentBackend {
        for _ in 0..<50 {
            if let backend { return backend }
            try? await Task.sleep(nanoseconds: 100_000_000)
        }
        throw IntentFailure.appNotReady
    }
}
