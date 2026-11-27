import ComposeApp
import Foundation

/// Connects the Now Playing widget buttons to the Kotlin command path. The App Intents
/// (`WidgetPlaybackIntents.swift`) run in the app process, possibly one that has just launched
/// in the background, and call this through `WidgetCommandRouter`.
enum WidgetCommandHandler {
    /// Installs the handler. Runs from `iOSApp.init`, after `bootstrapKmp()`.
    static func install() {
        WidgetCommandRouter.handler = { kind, playerId in
            guard KmpState.isReady else { return false }
            // `sendWidgetCommand` wakes the session, waits for it and for fresh player data, and
            // sends the command: to the server for a remote player, through the local path for
            // the device's own player.
            return await withCheckedContinuation { continuation in
                KmpHelper.shared.sendWidgetCommand(
                    playerId: playerId,
                    command: kind.kotlinCommand
                ) { continuation.resume(returning: $0.boolValue) }
            }
        }
    }
}
