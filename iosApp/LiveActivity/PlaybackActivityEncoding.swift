import CryptoKit
import Foundation

/// Enforces the ActivityKit size limit on what is really sent: the attributes and the content
/// state, encoded together. Counting a byte limit per field is not enough, because JSON escapes
/// (a control character becomes six bytes) and base64 change the size.
enum PlaybackActivityEncoding {
    /// A margin under `PlaybackActivityLimits.maxEncodedBytes`, for an encoder that differs a
    /// little from the one here (the date format, for example).
    static let targetBytes = PlaybackActivityLimits.maxEncodedBytes - 128

    static func encodedSize(attributes: PlaybackActivityAttributes, state: PlaybackActivityState) -> Int {
        let encoder = JSONEncoder()
        guard let stateData = try? encoder.encode(state), let attributesData = try? encoder.encode(attributes) else {
            return Int.max
        }
        return stateData.count + attributesData.count
    }

    /// The state, made to fit. The order of loss: the thumbnail first (the activity then shows a
    /// placeholder), then the texts, cut shorter until the encoded payload fits.
    static func fit(_ state: PlaybackActivityState, attributes: PlaybackActivityAttributes) -> PlaybackActivityState {
        func fits(_ candidate: PlaybackActivityState) -> Bool {
            encodedSize(attributes: attributes, state: candidate) <= targetBytes
        }
        if fits(state) { return state }
        var result = state
        result.thumbnail = nil
        var limit = max(
            PlaybackActivityLimits.maxTitleBytes,
            PlaybackActivityLimits.maxSubtitleBytes,
            PlaybackActivityLimits.maxPlayerNameBytes
        )
        while !fits(result), limit > 4 {
            limit = limit * 3 / 4
            result.title = result.title.truncatedUTF8(maxBytes: limit)
            result.subtitle = result.subtitle?.truncatedUTF8(maxBytes: limit)
            result.playerName = result.playerName.truncatedUTF8(maxBytes: limit)
        }
        if !fits(result) {
            // Only reachable with an absurd attributes payload, which `PlaybackPlayerId` prevents.
            result.title = ""
            result.subtitle = nil
            result.playerName = ""
        }
        return result
    }
}

/// How relevant the activity is. ActivityKit uses the score to order the app's own activities on
/// the Lock Screen and to pick which of them goes to the Dynamic Island; it does not rank the app
/// against other apps, which the system decides alone. The app keeps one activity, so this is a
/// statement of intent for the system: high while playing, lower while paused, lowest once the
/// activity is stale and may show an old position.
enum PlaybackActivityRelevance {
    static let playing = 100.0
    static let paused = 50.0
    static let stale = 10.0

    static func score(isPlaying: Bool, isStale: Bool) -> Double {
        if isStale { return stale }
        return isPlaying ? playing : paused
    }
}

/// The player id that goes into the (static) attributes. The intents and the tap link carry it,
/// so it must stay usable to find the player. An ordinary id is kept as it is. An id that is
/// too long for the budget becomes `~` and a hash, and the app maps the hash back
/// (`PlaybackPlayerIdMap`), which only the app can do: the extension just passes it on.
enum PlaybackPlayerId {
    static let maxBytes = 128
    static let hashedPrefix = "~"

    static func attributeId(for playerId: String) -> String {
        guard playerId.utf8.count > maxBytes else { return playerId }
        let hash = SHA256.hash(data: Data(playerId.utf8))
        return hashedPrefix + hash.prefix(16).map { String(format: "%02x", $0) }.joined()
    }

    static func isHashed(_ attributeId: String) -> Bool { attributeId.hasPrefix(hashedPrefix) }
}
