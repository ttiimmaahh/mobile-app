import ComposeApp
import Foundation

/// The App Intents backend over the Kotlin code (`KmpHelper`). Every call wakes the session, waits
/// for it and for fresh player data, and answers within the budget of Kotlin (15 s for a command,
/// 10 s for a lookup).
struct KmpAppIntentBackend: AppIntentBackend {
    /// Installs the backend. Runs from `iOSApp.init`, after `bootstrapKmp()`.
    static func install() {
        AppIntentBackendRegistry.backend = KmpAppIntentBackend()
    }

    // MARK: Lookups

    func speakers() async throws -> [SpeakerEntity] {
        let (items, outcome): ([AppIntentSpeaker]?, AppIntentOutcome) = await withCheckedContinuation { continuation in
            KmpHelper.shared.appIntentSpeakers { continuation.resume(returning: ($0, $1)) }
        }
        return try Self.lookup(items?.map(SpeakerEntity.init), outcome)
    }

    func suggestedMedia() async throws -> [MediaItemEntity] {
        let (items, outcome): ([AppIntentMedia]?, AppIntentOutcome) = await withCheckedContinuation { continuation in
            KmpHelper.shared.appIntentSuggestedMedia { continuation.resume(returning: ($0, $1)) }
        }
        return try Self.lookup(items?.map(MediaItemEntity.init), outcome)
    }

    func searchMedia(_ query: String) async throws -> [MediaItemEntity] {
        let (items, outcome): ([AppIntentMedia]?, AppIntentOutcome) = await withCheckedContinuation { continuation in
            KmpHelper.shared.appIntentSearchMedia(query: query) { continuation.resume(returning: ($0, $1)) }
        }
        return try Self.lookup(items?.map(MediaItemEntity.init), outcome)
    }

    func media(for ids: [String]) async throws -> [MediaItemEntity] {
        let (items, outcome): ([AppIntentMedia]?, AppIntentOutcome) = await withCheckedContinuation { continuation in
            KmpHelper.shared.appIntentResolveMedia(uris: ids) { continuation.resume(returning: ($0, $1)) }
        }
        return try Self.lookup(items?.map(MediaItemEntity.init), outcome)
    }

    /// A lookup that timed out or failed gives an empty list. A user who has to sign in gets the error.
    private static func lookup<T>(_ items: [T]?, _ outcome: AppIntentOutcome) throws -> [T] {
        if outcome == .notSignedIn { throw IntentFailure.notSignedIn }
        return items ?? []
    }

    // MARK: Commands

    func playback(_ command: TransportButton, speaker: String?) async throws {
        try await run { done in
            KmpHelper.shared.appIntentPlaybackCommand(playerId: speaker, command: command.kotlin, completion: done)
        }
    }

    func play(uri: String, speaker: String?, mode: PlayModeEnum) async throws {
        try await run { done in
            KmpHelper.shared.appIntentPlayMedia(uri: uri, playerId: speaker, choice: mode.kotlin, completion: done)
        }
    }

    func setVolume(speaker: String?, level: Int) async throws {
        try await run { done in
            KmpHelper.shared.appIntentSetVolume(playerId: speaker, level: Int32(level), completion: done)
        }
    }

    func changeVolume(speaker: String?, direction: VolumeDirection, step: Int) async throws {
        try await run { done in
            KmpHelper.shared.appIntentChangeVolume(
                playerId: speaker, up: direction == .up, step: Int32(step), completion: done
            )
        }
    }

    func select(speaker: String) async throws {
        try await run { done in
            KmpHelper.shared.appIntentSelectSpeaker(playerId: speaker, completion: done)
        }
    }

    private func run(_ start: (@escaping @Sendable (AppIntentOutcome) -> Void) -> Void) async throws {
        let outcome: AppIntentOutcome = await withCheckedContinuation { continuation in
            start { continuation.resume(returning: $0) }
        }
        if let failure = outcome.failure { throw failure }
    }
}

extension AppIntentOutcome {
    /// What the user hears for an outcome, or nil for success.
    var failure: IntentFailure? {
        switch self {
        case .done: return nil
        case .notSignedIn: return .notSignedIn
        case .noSpeaker: return .noSpeaker
        case .speakerUnavailable: return .speakerUnavailable
        case .notSupported: return .noVolumeControl
        case .notFound: return .notFound
        case .timeout: return .timeout
        default: return .failed
        }
    }
}

extension TransportButton {
    var kotlin: WidgetCommand {
        switch self {
        case .play: return .play
        case .pause: return .pause
        case .next: return .next
        case .previous: return .previous
        }
    }
}

extension PlayModeEnum {
    var kotlin: AppIntentPlayChoice {
        switch self {
        case .playNow: return .playNow
        case .playNext: return .playNext
        case .addToQueue: return .addToQueue
        case .shuffle: return .shuffle
        }
    }
}

extension SpeakerEntity {
    init(_ speaker: AppIntentSpeaker) {
        let kind: SpeakerKind
        switch speaker.kind {
        case .thisDevice: kind = .thisDevice
        case .group: kind = .group
        case .stereoPair: kind = .stereoPair
        default: kind = .speaker
        }
        self.init(id: speaker.id, name: speaker.name, kind: kind)
    }
}

extension MediaItemEntity {
    init(_ media: AppIntentMedia) {
        let kind: MediaKind
        switch media.kind {
        case .playlist: kind = .playlist
        case .album: kind = .album
        case .artist: kind = .artist
        case .track: kind = .track
        case .radio: kind = .radio
        case .podcast: kind = .podcast
        case .episode: kind = .episode
        case .audiobook: kind = .audiobook
        case .genre: kind = .genre
        default: kind = .other
        }
        self.init(id: media.uri, name: media.name, subtitle: media.subtitle, kind: kind)
    }
}
