import AppIntents
import Foundation

enum VolumeDirection: String, AppEnum, CaseIterable {
    case up, down

    static let typeDisplayRepresentation = TypeDisplayRepresentation(name: "Direction")
    static let caseDisplayRepresentations: [VolumeDirection: DisplayRepresentation] = [
        .up: DisplayRepresentation(title: "Up", image: .init(systemName: "speaker.plus")),
        .down: DisplayRepresentation(title: "Down", image: .init(systemName: "speaker.minus")),
    ]
}

/// Sets the volume of a speaker. Like the volume slider of the app: a group with bound members
/// takes the group volume, and the phone has no volume control (its buttons set it).
struct SetVolumeIntent: AppIntent {
    static let title: LocalizedStringResource = "Set volume"
    static let description = IntentDescription("Sets the volume of a speaker.")

    @Parameter(title: "Speaker")
    var speaker: SpeakerEntity?

    @Parameter(title: "Volume", default: 30, inclusiveRange: (0, 100))
    var level: Int

    static var parameterSummary: some ParameterSummary {
        Summary("Set the volume of \(\.$speaker) to \(\.$level)")
    }

    func perform() async throws -> some IntentResult & ProvidesDialog {
        let percent = min(max(level, 0), 100)
        try await AppIntentBackendRegistry.current().setVolume(speaker: speaker?.id, level: percent)
        return .result(dialog: "Volume set to \(percent) percent.")
    }
}

/// Turns the volume of a speaker up or down by a step in percent points.
struct ChangeVolumeIntent: AppIntent {
    static let title: LocalizedStringResource = "Change volume"
    static let description = IntentDescription("Turns the volume of a speaker up or down.")

    @Parameter(title: "Speaker")
    var speaker: SpeakerEntity?

    @Parameter(title: "Direction", default: .up)
    var direction: VolumeDirection

    @Parameter(title: "Step", default: 10, controlStyle: .stepper, inclusiveRange: (1, 100))
    var step: Int

    static var parameterSummary: some ParameterSummary {
        Summary("Turn \(\.$direction) the volume of \(\.$speaker)") {
            \.$step
        }
    }

    init() {}

    init(direction: VolumeDirection) {
        self.direction = direction
    }

    func perform() async throws -> some IntentResult {
        try await AppIntentBackendRegistry.current()
            .changeVolume(speaker: speaker?.id, direction: direction, step: min(max(step, 1), 100))
        return .result()
    }
}

/// Makes a speaker the one that the app and the widgets show and control.
struct SwitchSpeakerIntent: AppIntent {
    static let title: LocalizedStringResource = "Switch speaker"
    static let description = IntentDescription("Selects the speaker that Music Assistant controls.")

    @Parameter(title: "Speaker")
    var speaker: SpeakerEntity

    static var parameterSummary: some ParameterSummary {
        Summary("Switch to \(\.$speaker)")
    }

    func perform() async throws -> some IntentResult & ProvidesDialog {
        try await AppIntentBackendRegistry.current().select(speaker: speaker.id)
        return .result(dialog: "Now controlling \(speaker.name).")
    }
}
