import ComposeApp
import Foundation

/// Connects the Live Activity buttons to the Kotlin command path. The App Intents
/// (`PlaybackIntents.swift`) run in the app process, possibly one that has just launched in the
/// background, and call this through `PlaybackCommandRouter`.
enum LiveActivityCommandHandler {
    /// Installs the handler. Runs from `iOSApp.init`, after `bootstrapKmp()`.
    static func install() {
        PlaybackCommandRouter.handler = { kind, playerId in
            guard KmpState.isReady else { return false }
            // Optimistic first: the user sees the button react while the session wakes up.
            await MainActor.run { LiveActivityCoordinator.shared.applyOptimistic(kind, playerId: playerId) }
            // `sendLiveActivityCommand` wakes the session, waits for it (10 s at most) and sends
            // the command through `MainDataSource.playerAction`, like the player buttons.
            let sent: Bool = await withCheckedContinuation { continuation in
                KmpHelper.shared.sendLiveActivityCommand(
                    playerId: playerId,
                    command: kind.kotlinCommand
                ) { continuation.resume(returning: $0.boolValue) }
            }
            if !sent {
                await MainActor.run { LiveActivityCoordinator.shared.revertOptimistic() }
            }
            return sent
        }
    }
}

private extension PlaybackCommandKind {
    var kotlinCommand: LiveActivityCommand {
        switch self {
        case .togglePlayback: return .togglePlayback
        case .next: return .next
        case .previous: return .previous
        }
    }
}
