import ComposeApp
import Foundation
import os

/// Connects the Live Activity buttons to the Kotlin command path. The App Intents
/// (`PlaybackIntents.swift`) run in the app process, possibly one that has just launched in the
/// background, and call this through `PlaybackCommandRouter`. The result is the real one: the
/// intent returns after the server took the command, or after the time budget ended.
enum LiveActivityCommandHandler {
    /// Names each press, for the optimistic state of the activity.
    private static let nextToken = OSAllocatedUnfairLock<UInt64>(initialState: 0)

    /// Installs the handler. Runs from `iOSApp.init`, after `bootstrapKmp()`.
    static func install() {
        PlaybackCommandRouter.handler = { kind, attributeId in
            guard KmpState.isReady else { return false }
            let playerId = PlaybackPlayerIdMap.resolve(attributeId)
            let token = nextToken.withLock { value -> UInt64 in
                value &+= 1
                return value
            }
            // Optimistic first: the user sees the button react while the session wakes up.
            await MainActor.run {
                LiveActivityCoordinator.shared.commandStarted()
                LiveActivityCoordinator.shared.applyOptimistic(kind, playerId: playerId, token: token)
            }
            // `sendLiveActivityCommand` wakes the session, waits for it and for fresh player
            // data, and sends the command through `MainDataSource.sendRemotePlayerAction`.
            let taken: Bool = await withCheckedContinuation { continuation in
                KmpHelper.shared.sendLiveActivityCommand(
                    playerId: playerId,
                    command: kind.kotlinCommand
                ) { continuation.resume(returning: $0.boolValue) }
            }
            await MainActor.run {
                LiveActivityCoordinator.shared.commandFinished(kind, taken: taken)
                if !taken { LiveActivityCoordinator.shared.revertOptimistic(token: token) }
            }
            return taken
        }
    }
}

/// Maps a hashed attribute id (`PlaybackPlayerId`) back to the player id. An ordinary id is its
/// own attribute id. The map lives in the app's defaults, because only the app needs it.
enum PlaybackPlayerIdMap {
    private static let key = "live_activity_hashed_player_ids"
    private static let maxEntries = 16

    /// Remembers the mapping of a player whose id is too long to go into the attributes.
    static func register(_ playerId: String) {
        let attributeId = PlaybackPlayerId.attributeId(for: playerId)
        guard PlaybackPlayerId.isHashed(attributeId) else { return }
        var map = UserDefaults.standard.dictionary(forKey: key) as? [String: String] ?? [:]
        guard map[attributeId] != playerId else { return }
        if map.count >= maxEntries { map.removeAll() }
        map[attributeId] = playerId
        UserDefaults.standard.set(map, forKey: key)
    }

    static func resolve(_ attributeId: String) -> String {
        guard PlaybackPlayerId.isHashed(attributeId) else { return attributeId }
        let map = UserDefaults.standard.dictionary(forKey: key) as? [String: String] ?? [:]
        return map[attributeId] ?? attributeId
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
