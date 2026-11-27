import XCTest

/// The 4 KB limit holds for the real encoded payload (attributes and state together), whatever
/// the texts, the id and the thumbnail are. Every case goes through `fit` with the same encoder
/// ActivityKit's limit is measured with here, and checks the sum.
final class PlaybackActivityEncodingTests: XCTestCase {

    private func thumbnail(_ bytes: Int = PlaybackActivityLimits.maxThumbnailBytes) -> Data {
        var data = [UInt8](repeating: 0xAB, count: bytes)
        data[0] = 0xFF
        data[1] = 0xD8
        return Data(data)
    }

    private func state(
        title: String,
        subtitle: String?,
        player: String,
        thumbnail: Data?
    ) -> PlaybackActivityState {
        PlaybackActivityState(
            playerName: player, title: title, subtitle: subtitle,
            isPlaying: true, showsStop: true, canTogglePlayback: true, canSkipPrevious: true, canSkipNext: true,
            durationSec: 12345.678901234, elapsedSec: 9876.543210987, anchor: Date(), rate: 1.5,
            thumbnail: thumbnail
        )
    }

    private func assertFits(
        _ state: PlaybackActivityState,
        playerId: String,
        file: StaticString = #filePath,
        line: UInt = #line
    ) {
        let attributes = PlaybackActivityAttributes(playerId: PlaybackPlayerId.attributeId(for: playerId))
        let fitted = PlaybackActivityEncoding.fit(state, attributes: attributes)
        let size = PlaybackActivityEncoding.encodedSize(attributes: attributes, state: fitted)
        XCTAssertLessThanOrEqual(size, PlaybackActivityLimits.maxEncodedBytes, "encoded \(size) bytes", file: file, line: line)
        XCTAssertLessThanOrEqual(size, PlaybackActivityEncoding.targetBytes, file: file, line: line)
    }

    func testControlCharactersThatJsonEscapesToSixBytesStillFit() {
        // 0x01 is one byte of UTF-8 and six bytes of JSON (\u0001).
        let control = String(repeating: "\u{01}", count: 300)
        assertFits(state(title: control, subtitle: control, player: control, thumbnail: thumbnail()), playerId: "p")
    }

    func testQuotesAndBackslashesEscapeToTwoBytes() {
        let tricky = String(repeating: "\"\\", count: 200)
        assertFits(state(title: tricky, subtitle: tricky, player: tricky, thumbnail: thumbnail()), playerId: "p")
    }

    func testEmojiFit() {
        let emoji = String(repeating: "🎵", count: 300)
        assertFits(state(title: emoji, subtitle: emoji, player: emoji, thumbnail: thumbnail()), playerId: "p")
    }

    func testOrdinaryLongTextFitsAndKeepsTheThumbnail() {
        let long = String(repeating: "A very long title about nothing ", count: 40)
        let attributes = PlaybackActivityAttributes(playerId: "player-1")
        let fitted = PlaybackActivityEncoding.fit(
            state(title: long, subtitle: long, player: long, thumbnail: thumbnail()),
            attributes: attributes
        )
        XCTAssertNotNil(fitted.thumbnail, "ordinary text must not cost the artwork")
        assertFits(state(title: long, subtitle: long, player: long, thumbnail: thumbnail()), playerId: "player-1")
    }

    func testVeryLongPlayerIdIsHashedAndStillFits() {
        let id = String(repeating: "x", count: 5_000)
        let attributeId = PlaybackPlayerId.attributeId(for: id)
        XCTAssertLessThanOrEqual(attributeId.utf8.count, 40)
        XCTAssertTrue(PlaybackPlayerId.isHashed(attributeId))
        assertFits(state(title: "T", subtitle: "S", player: "P", thumbnail: thumbnail()), playerId: id)
    }

    func testLongIdWithEscapesStillFits() {
        let id = String(repeating: "\u{02}", count: 200)
        assertFits(state(title: "T", subtitle: "S", player: "P", thumbnail: thumbnail()), playerId: id)
    }

    func testOrdinaryIdIsKeptSoRoutingWorks() {
        let id = "up1a2b3c4d5e6f7a8b9c0d1e2f3a4b5c6||protocol||x"
        XCTAssertEqual(PlaybackPlayerId.attributeId(for: id), id)
    }

    func testSameLongIdAlwaysHashesTheSame() {
        let id = String(repeating: "y", count: 300)
        XCTAssertEqual(PlaybackPlayerId.attributeId(for: id), PlaybackPlayerId.attributeId(for: id))
        XCTAssertNotEqual(PlaybackPlayerId.attributeId(for: id), PlaybackPlayerId.attributeId(for: id + "z"))
    }

    func testRelevanceRanksPlayingOverPausedOverStaleAndBeatsTheDefault() {
        let playing = PlaybackActivityRelevance.score(isPlaying: true, isStale: false)
        let paused = PlaybackActivityRelevance.score(isPlaying: false, isStale: false)
        let stale = PlaybackActivityRelevance.score(isPlaying: true, isStale: true)
        XCTAssertEqual(playing, 100)
        XCTAssertEqual(paused, 50)
        XCTAssertEqual(stale, 10)
        XCTAssertGreaterThan(playing, paused)
        XCTAssertGreaterThan(paused, stale)
        XCTAssertGreaterThan(stale, 0, "the default of other apps is 0")
        XCTAssertEqual(PlaybackActivityRelevance.score(isPlaying: false, isStale: true), 10)
    }

    func testAnOverBudgetThumbnailIsTheFirstThingToGo() {
        // Texts at their byte limits, all escaped to six bytes: too big with the thumbnail, fine without it.
        let attributes = PlaybackActivityAttributes(playerId: "p")
        let candidate = state(
            title: String(repeating: "\u{01}", count: PlaybackActivityLimits.maxTitleBytes),
            subtitle: String(repeating: "\u{01}", count: PlaybackActivityLimits.maxSubtitleBytes),
            player: String(repeating: "\u{01}", count: PlaybackActivityLimits.maxPlayerNameBytes),
            thumbnail: thumbnail()
        )
        XCTAssertGreaterThan(
            PlaybackActivityEncoding.encodedSize(attributes: attributes, state: candidate),
            PlaybackActivityEncoding.targetBytes,
            "the premise: this state is over budget"
        )
        let fitted = PlaybackActivityEncoding.fit(candidate, attributes: attributes)
        XCTAssertNil(fitted.thumbnail)
        XCTAssertEqual(fitted.title, candidate.title, "the texts are cut only after the thumbnail went")
    }
}
