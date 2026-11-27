import ActivityKit
import Foundation

/// The playback Live Activity of the app. Compiled into the app (which starts and updates it)
/// and into the widget extension (which draws it).
struct PlaybackActivityAttributes: ActivityAttributes {
    typealias ContentState = PlaybackActivityState

    /// The player that the activity shows, as `PlaybackPlayerId.attributeId(for:)` makes it. It
    /// never changes: another player gets a new activity. The buttons use it to find the player.
    var playerId: String

    /// The deep link that a tap on the activity opens: the players pager with this player selected.
    var openURL: URL? {
        var components = URLComponents()
        components.scheme = "musicassistant"
        components.host = "app"
        components.path = "/players"
        // A hashed id means nothing to the Kotlin side: open the pager for the selected player.
        if !PlaybackPlayerId.isHashed(playerId) {
            components.queryItems = [URLQueryItem(name: "player", value: playerId)]
        }
        return components.url
    }
}
