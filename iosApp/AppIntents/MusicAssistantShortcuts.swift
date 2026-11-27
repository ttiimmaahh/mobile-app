import AppIntents

/// The App Shortcuts: phrases for Siri, and tiles in Shortcuts and Spotlight. They need no
/// SiriKit entitlement. Every phrase has the app name, and there are fewer than the 10 that
/// Apple allows. A phrase with a parameter works for the suggested entities of its query, so
/// `AppShortcutsRefresher` calls `updateAppShortcutParameters()` when the speakers change.
///
/// The SiriKit media intents (`SiriIntentHandler`, official builds) have their own phrases
/// (`AppIntentVocabulary.plist`). "Play ... in Music Assistant" is in both. Which one Siri picks
/// on an official build is not documented, so this is checked on a device with the entitlement.
struct MusicAssistantShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: PauseIntent(),
            phrases: [
                "Pause \(.applicationName)",
                "Pause the music in \(.applicationName)",
            ],
            shortTitle: "Pause",
            systemImageName: "pause.fill"
        )
        AppShortcut(
            intent: PlayIntent(),
            phrases: [
                "Resume \(.applicationName)",
                "Resume the music in \(.applicationName)",
            ],
            shortTitle: "Resume",
            systemImageName: "play.fill"
        )
        AppShortcut(
            intent: NextTrackIntent(),
            phrases: [
                "Skip in \(.applicationName)",
                "Next song in \(.applicationName)",
            ],
            shortTitle: "Next track",
            systemImageName: "forward.fill"
        )
        AppShortcut(
            intent: PreviousTrackIntent(),
            phrases: [
                "Previous song in \(.applicationName)",
            ],
            shortTitle: "Previous track",
            systemImageName: "backward.fill"
        )
        AppShortcut(
            intent: PlayMediaIntent(),
            phrases: [
                "Play \(\.$item) in \(.applicationName)",
                // No parameter: works for any music, because Siri then asks for it.
                "Play music in \(.applicationName)",
            ],
            shortTitle: "Play music",
            systemImageName: "music.note.list"
        )
        AppShortcut(
            intent: SwitchSpeakerIntent(),
            phrases: [
                "Switch \(.applicationName) to \(\.$speaker)",
            ],
            shortTitle: "Switch speaker",
            systemImageName: "hifispeaker"
        )
        AppShortcut(
            intent: ChangeVolumeIntent(direction: .up),
            phrases: [
                "Turn up \(.applicationName)",
            ],
            shortTitle: "Volume up",
            systemImageName: "speaker.plus"
        )
        AppShortcut(
            intent: ChangeVolumeIntent(direction: .down),
            phrases: [
                "Turn down \(.applicationName)",
            ],
            shortTitle: "Volume down",
            systemImageName: "speaker.minus"
        )
    }
}
