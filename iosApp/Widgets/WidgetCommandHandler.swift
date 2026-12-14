import ComposeApp
import Foundation

/// Connects the Now Playing widget buttons to the Kotlin command path. The App Intents
/// (`WidgetPlaybackIntents.swift`) run in the app process, possibly one that has just launched
/// in the background, and call this through `WidgetCommandRouter`.
enum WidgetCommandHandler {
    /// How long the intent waits for the snapshot that shows the result. WidgetKit reloads the
    /// widget when the intent returns, and the reload must find the new state.
    private static let publishWait: TimeInterval = 2

    private static let refreshWait: TimeInterval = 1

    /// Installs the handlers. Runs from `iOSApp.init`, after `bootstrapKmp()`.
    static func install() {
        WidgetCommandRouter.handler = { kind, playerId in
            guard KmpState.isReady else { return false }
            let started = Date()
            await MainActor.run { WidgetSnapshotWriter.shared.commandStarted() }
            // `sendWidgetCommand` wakes the session, waits for it and for fresh player data, and
            // sends the command: to the server for a remote player, through the local path for
            // the device's own player. The action comes from the fresh player state.
            let taken: Bool = await withCheckedContinuation { continuation in
                KmpHelper.shared.sendWidgetCommand(
                    playerId: playerId,
                    command: kind.kotlinCommand
                ) { continuation.resume(returning: $0.boolValue) }
            }
            await WidgetSnapshotWriter.shared.waitForSnapshot(after: started, timeout: publishWait)
            return taken
        }
        WidgetCommandRouter.refreshHandler = {
            guard KmpState.isReady else { return }
            let started = Date()
            await MainActor.run { WidgetSnapshotWriter.shared.commandStarted() }
            let fresh: Bool = await withCheckedContinuation { continuation in
                KmpHelper.shared.refreshNowPlaying { continuation.resume(returning: $0.boolValue) }
            }
            if fresh {
                await LiveActivityCoordinator.shared.refresh()
                await WidgetSnapshotWriter.shared.waitForSnapshot(after: started, timeout: refreshWait)
            }
            // Nothing is written if the app saw no change, or got no answer. The widget then asks the server.
            await WidgetSnapshotWriter.shared.expireSnapshot(writtenBefore: started)
        }
    }
}

extension WidgetCommandKind {
    var kotlinCommand: WidgetCommand {
        switch self {
        case .play: return .play
        case .pause: return .pause
        case .stop: return .stop
        case .next: return .next
        case .previous: return .previous
        }
    }
}
