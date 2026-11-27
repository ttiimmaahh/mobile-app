import AppIntents
import Foundation

/// The intents for Shortcuts, Spotlight, the Action button and Siri phrases (see
/// `MusicAssistantShortcuts`). They run in the app process and are not part of the widget
/// extension. Each waits for the session like a widget button (`KmpHelper.sendWidgetCommand`),
/// and throws an `IntentFailure` that Siri or Shortcuts shows. A missing speaker means the player
/// that is selected in the app.

struct PlayIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Resume playback"
    static let description = IntentDescription("Resumes playback on a speaker.")

    @Parameter(title: "Speaker")
    var speaker: SpeakerEntity?

    static var parameterSummary: some ParameterSummary {
        Summary("Resume playback on \(\.$speaker)")
    }

    func perform() async throws -> some IntentResult {
        try await AppIntentBackendRegistry.current().playback(.play, speaker: speaker?.id)
        return .result()
    }
}

struct PauseIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Pause playback"
    static let description = IntentDescription("Pauses playback on a speaker.")

    @Parameter(title: "Speaker")
    var speaker: SpeakerEntity?

    static var parameterSummary: some ParameterSummary {
        Summary("Pause playback on \(\.$speaker)")
    }

    func perform() async throws -> some IntentResult {
        try await AppIntentBackendRegistry.current().playback(.pause, speaker: speaker?.id)
        return .result()
    }
}

struct NextTrackIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Next track"
    static let description = IntentDescription("Skips to the next track on a speaker.")

    @Parameter(title: "Speaker")
    var speaker: SpeakerEntity?

    static var parameterSummary: some ParameterSummary {
        Summary("Skip to the next track on \(\.$speaker)")
    }

    func perform() async throws -> some IntentResult {
        try await AppIntentBackendRegistry.current().playback(.next, speaker: speaker?.id)
        return .result()
    }
}

struct PreviousTrackIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Previous track"
    static let description = IntentDescription("Goes back to the previous track on a speaker.")

    @Parameter(title: "Speaker")
    var speaker: SpeakerEntity?

    static var parameterSummary: some ParameterSummary {
        Summary("Go to the previous track on \(\.$speaker)")
    }

    func perform() async throws -> some IntentResult {
        try await AppIntentBackendRegistry.current().playback(.previous, speaker: speaker?.id)
        return .result()
    }
}

/// How `PlayMediaIntent` plays. The cases map to `AppIntentPlayChoice` in Kotlin by a switch
/// (`KmpAppIntentBackend`), and `AppIntentSupportTest` lists the Kotlin names.
enum PlayModeEnum: String, AppEnum, CaseIterable {
    case playNow, playNext, addToQueue, shuffle

    static let typeDisplayRepresentation = TypeDisplayRepresentation(name: "How to play")
    static let caseDisplayRepresentations: [PlayModeEnum: DisplayRepresentation] = [
        .playNow: DisplayRepresentation(title: "Play now", image: .init(systemName: "play.fill")),
        .playNext: DisplayRepresentation(title: "Play next", image: .init(systemName: "text.insert")),
        .addToQueue: DisplayRepresentation(title: "Add to queue", image: .init(systemName: "text.append")),
        .shuffle: DisplayRepresentation(title: "Shuffle", image: .init(systemName: "shuffle")),
    ]
}

struct PlayMediaIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Play music"
    static let description = IntentDescription("Plays a playlist, album, artist, track, radio station, podcast or audiobook.")

    @Parameter(title: "Music", requestValueDialog: "What do you want to play?")
    var item: MediaItemEntity

    @Parameter(title: "Speaker")
    var speaker: SpeakerEntity?

    @Parameter(title: "How to play", default: .playNow)
    var mode: PlayModeEnum

    static var parameterSummary: some ParameterSummary {
        Summary("Play \(\.$item) on \(\.$speaker)") {
            \.$mode
        }
    }

    func perform() async throws -> some IntentResult & ProvidesDialog {
        try await AppIntentBackendRegistry.current().play(uri: item.id, speaker: speaker?.id, mode: mode)
        return .result(dialog: Self.dialog(for: mode, name: item.name))
    }

    static func dialog(for mode: PlayModeEnum, name: String) -> IntentDialog {
        switch mode {
        case .playNow: return "Playing \(name)."
        case .playNext: return "\(name) plays next."
        case .addToQueue: return "Added \(name) to the queue."
        case .shuffle: return "Shuffling \(name)."
        }
    }
}
