import Foundation

/// The dynamic part of the playback Live Activity. It compiles into the app, the widget
/// extension and the tests, so it must stay free of ActivityKit and ComposeApp.
///
/// ActivityKit rejects an activity whose attributes and content state together encode to more
/// than 4 KB. The thumbnail dominates: JSON writes `Data` as base64, which is 4/3 of its size.
/// The text limits and the thumbnail limit below are chosen so that the worst case stays
/// under `PlaybackActivityLimits.maxEncodedBytes` (a unit test checks it).
struct PlaybackActivityState: Codable, Hashable {
    var playerName: String
    var title: String
    var subtitle: String?
    var isPlaying: Bool
    /// The main button stops instead of pausing (a radio stream cannot pause).
    var showsStop: Bool
    var canTogglePlayback: Bool
    var canSkipPrevious: Bool
    var canSkipNext: Bool
    /// Nil for a stream without a known length: no progress bar.
    var durationSec: Double?
    /// The position at `anchor`. The activity animates from there without further updates.
    var elapsedSec: Double?
    var anchor: Date
    /// Media seconds for each wall second while playing (an audiobook at 1.5x has 1.5).
    var rate: Double
    var thumbnail: Data?

    init(
        playerName: String,
        title: String,
        subtitle: String?,
        isPlaying: Bool,
        showsStop: Bool,
        canTogglePlayback: Bool,
        canSkipPrevious: Bool,
        canSkipNext: Bool,
        durationSec: Double?,
        elapsedSec: Double?,
        anchor: Date,
        rate: Double,
        thumbnail: Data?
    ) {
        self.playerName = playerName.truncatedUTF8(maxBytes: PlaybackActivityLimits.maxPlayerNameBytes)
        self.title = title.truncatedUTF8(maxBytes: PlaybackActivityLimits.maxTitleBytes)
        self.subtitle = subtitle?.truncatedUTF8(maxBytes: PlaybackActivityLimits.maxSubtitleBytes)
        self.isPlaying = isPlaying
        self.showsStop = showsStop
        self.canTogglePlayback = canTogglePlayback
        self.canSkipPrevious = canSkipPrevious
        self.canSkipNext = canSkipNext
        self.durationSec = durationSec
        self.elapsedSec = elapsedSec
        self.anchor = anchor
        self.rate = rate
        // Over the limit, a thumbnail would make ActivityKit refuse the whole update.
        self.thumbnail = thumbnail.flatMap {
            $0.count <= PlaybackActivityLimits.maxThumbnailBytes ? $0 : nil
        }
    }

    // Short keys: they are part of the 4 KB.
    private enum CodingKeys: String, CodingKey {
        case playerName = "pn", title = "t", subtitle = "s", isPlaying = "pl", showsStop = "st"
        case canTogglePlayback = "ct", canSkipPrevious = "cp", canSkipNext = "cn"
        case durationSec = "d", elapsedSec = "e", anchor = "a", rate = "r", thumbnail = "th"
    }

    /// The position at `date`, capped at the duration.
    func elapsed(at date: Date) -> Double? {
        guard let elapsedSec else { return nil }
        let advanced = isPlaying ? date.timeIntervalSince(anchor) * rate : 0
        let position = max(0, elapsedSec + advanced)
        return durationSec.map { min(position, $0) } ?? position
    }

    /// The wall-clock interval over which a playing bar fills, or nil without a known length.
    /// A rate other than 1 scales the interval, so the bar still tracks the media position.
    func progressInterval(at date: Date = Date()) -> ClosedRange<Date>? {
        guard isPlaying, let durationSec, durationSec > 0, rate > 0,
              let position = elapsed(at: date) else { return nil }
        let start = date.addingTimeInterval(-position / rate)
        let end = date.addingTimeInterval((durationSec - position) / rate)
        return start <= end ? start...end : nil
    }

    /// When the track is expected to end, or nil if that is not known or nothing plays.
    func expectedEnd(at date: Date = Date()) -> Date? {
        progressInterval(at: date)?.upperBound
    }
}

enum PlaybackActivityLimits {
    /// ActivityKit's limit for attributes and content state together.
    static let maxEncodedBytes = 4096
    static let maxTitleBytes = 80
    static let maxSubtitleBytes = 80
    static let maxPlayerNameBytes = 40
    /// 2400 raw bytes are 3200 as base64, which leaves room for the text and the keys.
    static let maxThumbnailBytes = 2400
}

extension String {
    /// The longest prefix with at most `maxBytes` of UTF-8, cut at a character boundary,
    /// with an ellipsis if it cut anything.
    func truncatedUTF8(maxBytes: Int) -> String {
        guard utf8.count > maxBytes else { return self }
        let ellipsis = "…"
        let budget = maxBytes - ellipsis.utf8.count
        var result = ""
        var used = 0
        for character in self {
            let size = String(character).utf8.count
            if used + size > budget { break }
            result.append(character)
            used += size
        }
        return result + ellipsis
    }
}
