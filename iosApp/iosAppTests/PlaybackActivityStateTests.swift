import XCTest
import UIKit

/// The Live Activity state has a hard 4 KB limit in ActivityKit, and the artwork thumbnail
/// must stay a valid JPEG within its own budget. These tests encode the worst case the way
/// ActivityKit does (JSON) and fail when a limit or a text field grows past the budget.
final class PlaybackActivityStateTests: XCTestCase {

    /// A JPEG at the size limit with a valid header, so the state keeps it.
    private func fullThumbnail() -> Data {
        var bytes = [UInt8](repeating: 0xAB, count: PlaybackActivityLimits.maxThumbnailBytes)
        bytes[0] = 0xFF
        bytes[1] = 0xD8
        return Data(bytes)
    }

    /// Four-byte characters are the worst case for UTF-8 length.
    private func worstCaseState() -> PlaybackActivityState {
        let emoji = String(repeating: "🎵", count: 200)
        return PlaybackActivityState(
            playerName: emoji,
            title: emoji,
            subtitle: emoji,
            isPlaying: true,
            showsStop: true,
            canTogglePlayback: true,
            canSkipPrevious: true,
            canSkipNext: true,
            durationSec: 12345.678901234,
            elapsedSec: 9876.543210987,
            anchor: Date(),
            rate: 1.5,
            thumbnail: fullThumbnail()
        )
    }

    func testWorstCaseStateWithAttributesEncodesUnderFourKilobytes() throws {
        let encoder = JSONEncoder()
        let state = try encoder.encode(worstCaseState())
        // A long player id, like the ones that provider plugins make.
        let attributes = try encoder.encode(
            PlaybackActivityAttributes(playerId: String(repeating: "a", count: 100))
        )
        let total = state.count + attributes.count
        XCTAssertLessThan(total, PlaybackActivityLimits.maxEncodedBytes, "state \(state.count) + attributes \(attributes.count)")
        // A guard against a vacuous test: the thumbnail really is in there.
        XCTAssertGreaterThan(state.count, PlaybackActivityLimits.maxThumbnailBytes)
    }

    func testTextIsCutAtTheUtf8LimitWithoutBreakingCharacters() {
        let state = worstCaseState()
        XCTAssertLessThanOrEqual(state.title.utf8.count, PlaybackActivityLimits.maxTitleBytes)
        XCTAssertLessThanOrEqual(state.subtitle?.utf8.count ?? 0, PlaybackActivityLimits.maxSubtitleBytes)
        XCTAssertLessThanOrEqual(state.playerName.utf8.count, PlaybackActivityLimits.maxPlayerNameBytes)
        XCTAssertTrue(state.title.hasSuffix("…"))
        // Whole emoji only: re-encoding the cut text does not change it.
        XCTAssertEqual(String(decoding: Array(state.title.utf8), as: UTF8.self), state.title)
    }

    func testShortTextIsKept() {
        XCTAssertEqual("Song".truncatedUTF8(maxBytes: 80), "Song")
    }

    func testOversizedThumbnailIsDroppedInsteadOfBreakingTheActivity() {
        var state = worstCaseState()
        state = PlaybackActivityState(
            playerName: state.playerName, title: state.title, subtitle: nil,
            isPlaying: true, showsStop: false, canTogglePlayback: true, canSkipPrevious: true, canSkipNext: true,
            durationSec: nil, elapsedSec: nil, anchor: Date(), rate: 1,
            thumbnail: Data(count: PlaybackActivityLimits.maxThumbnailBytes + 1)
        )
        XCTAssertNil(state.thumbnail)
    }

    func testStateSurvivesAnEncodeDecodeRoundTrip() throws {
        let state = worstCaseState()
        let decoded = try JSONDecoder().decode(PlaybackActivityState.self, from: JSONEncoder().encode(state))
        XCTAssertEqual(decoded, state)
    }

    func testProgressIntervalPutsTheBarAtThePositionAndScalesByRate() {
        let anchor = Date(timeIntervalSinceReferenceDate: 1_000)
        var state = worstCaseState()
        state.anchor = anchor
        state.elapsedSec = 100
        state.durationSec = 300
        state.rate = 2
        state.isPlaying = true
        // At the anchor, 100 of 300 media seconds are played, and 200 remain at double speed.
        let interval = state.progressInterval(at: anchor)
        XCTAssertEqual(interval?.lowerBound.timeIntervalSince(anchor) ?? 0, -50, accuracy: 0.001)
        XCTAssertEqual(interval?.upperBound.timeIntervalSince(anchor) ?? 0, 100, accuracy: 0.001)
        XCTAssertEqual(state.expectedEnd(at: anchor), anchor.addingTimeInterval(100))
    }

    func testPausedStateHasNoRunningBarAndKeepsItsPosition() {
        var state = worstCaseState()
        state.isPlaying = false
        state.elapsedSec = 42
        state.durationSec = 300
        let later = state.anchor.addingTimeInterval(60)
        XCTAssertNil(state.progressInterval(at: later))
        XCTAssertNil(state.expectedEnd(at: later))
        XCTAssertEqual(state.elapsed(at: later), 42)
    }

    func testStreamWithoutDurationHasNoBar() {
        var state = worstCaseState()
        state.durationSec = nil
        XCTAssertNil(state.progressInterval())
    }

    func testButtonIntentKeepsItsPlayerIdParameter() {
        // The id travels in the intent parameter. An id with URL-hostile characters must survive.
        let id = "up1a2b3c4d5e6f7a8b9c0d1e2f3a4b5c6||protocol||x y"
        XCTAssertEqual(PlaybackTogglePlaybackIntent(playerId: id).playerId, id)
        XCTAssertEqual(PlaybackNextIntent(playerId: id).playerId, id)
        XCTAssertEqual(PlaybackPreviousIntent(playerId: id).playerId, id)
    }

    func testOpenLinkEncodesThePlayerIdAsAQueryValue() {
        let url = PlaybackActivityAttributes(playerId: "a b&c").openURL
        XCTAssertEqual(url?.scheme, "musicassistant")
        XCTAssertEqual(url?.host, "app")
        XCTAssertEqual(url?.path, "/players")
        let query = URLComponents(url: url ?? URL(fileURLWithPath: "/"), resolvingAgainstBaseURL: false)?
            .queryItems?.first { $0.name == "player" }?.value
        XCTAssertEqual(query, "a b&c")
    }
}

final class ArtworkThumbnailTests: XCTestCase {

    private func isJpeg(_ data: Data) -> Bool {
        data.count > 3 && data[0] == 0xFF && data[1] == 0xD8 && data[data.count - 2] == 0xFF && data[data.count - 1] == 0xD9
    }

    private func gradientImage(size: CGSize) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: size, format: format).image { context in
            let colors = [UIColor.systemTeal.cgColor, UIColor.systemIndigo.cgColor] as CFArray
            let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors, locations: [0, 1])
            if let gradient {
                context.cgContext.drawLinearGradient(
                    gradient, start: .zero, end: CGPoint(x: size.width, y: size.height), options: []
                )
            }
        }
    }

    /// Noise is the worst case for JPEG: no detail can be dropped without a visible change.
    private func noiseImage(size: CGSize) -> UIImage {
        var generator = SystemRandomNumberGenerator()
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: size, format: format).image { context in
            for x in stride(from: 0, to: Int(size.width), by: 2) {
                for y in stride(from: 0, to: Int(size.height), by: 2) {
                    UIColor(
                        red: .random(in: 0...1, using: &generator),
                        green: .random(in: 0...1, using: &generator),
                        blue: .random(in: 0...1, using: &generator),
                        alpha: 1
                    ).setFill()
                    context.fill(CGRect(x: x, y: y, width: 2, height: 2))
                }
            }
        }
    }

    func testSmoothCoverFitsAndKeepsTheFullSize() throws {
        let data = try XCTUnwrap(ArtworkThumbnail.jpegData(from: gradientImage(size: CGSize(width: 600, height: 400))))
        XCTAssertLessThanOrEqual(data.count, PlaybackActivityLimits.maxThumbnailBytes)
        XCTAssertTrue(isJpeg(data))
        let image = try XCTUnwrap(UIImage(data: data))
        XCTAssertEqual(image.size.width, image.size.height, "the thumbnail is square")
        XCTAssertEqual(image.size.width * image.scale, 96, accuracy: 0.5)
    }

    func testNoisyCoverStillFitsTheBudgetAtASmallerSize() throws {
        let data = try XCTUnwrap(ArtworkThumbnail.jpegData(from: noiseImage(size: CGSize(width: 400, height: 400))))
        XCTAssertLessThanOrEqual(data.count, PlaybackActivityLimits.maxThumbnailBytes)
        XCTAssertTrue(isJpeg(data))
        XCTAssertNotNil(UIImage(data: data))
    }

    func testImpossibleBudgetGivesNilInsteadOfAnOversizedImage() {
        XCTAssertNil(ArtworkThumbnail.jpegData(from: noiseImage(size: CGSize(width: 200, height: 200)), maxBytes: 100))
    }

    func testEmptyImageGivesNil() {
        XCTAssertNil(ArtworkThumbnail.jpegData(from: UIImage()))
    }
}
