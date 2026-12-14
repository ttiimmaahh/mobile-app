import XCTest

/// The snapshot is the contract between the app (writes) and the widget extension (reads). These
/// tests fail when the file format, the "stale playing" rule, the time math, the tap target or
/// the "widgets off" switch change in a way that would break the widget.
final class NowPlayingSnapshotTests: XCTestCase {
    private let anchor = Date(timeIntervalSince1970: 1_800_000_000)

    private func playing(
        duration: Double? = 200,
        elapsed: Double? = 50,
        rate: Double = 1,
        isPlaying: Bool = true
    ) -> NowPlayingSnapshot {
        NowPlayingSnapshot(
            nothing: false, playerId: "player-1", playerName: "Kitchen", title: "Song", subtitle: "Band",
            isPlaying: isPlaying, isLocal: false, durationSec: duration, elapsedSec: elapsed, rate: rate,
            anchor: anchor, showsStop: false, canTogglePlayback: true, canSkipNext: true, canSkipPrevious: false,
            artworkFileName: "artwork-0123456789abcdef.jpg", writtenAt: anchor
        )
    }

    private func temporaryStore() throws -> NowPlayingSnapshotStore {
        let directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("now-playing-tests-\(UUID().uuidString)", isDirectory: true)
        addTeardownBlock { try? FileManager.default.removeItem(at: directory) }
        return NowPlayingSnapshotStore(directory: directory)
    }

    // MARK: - Format

    func testSnapshotSurvivesTheFileRoundTrip() throws {
        let store = try temporaryStore()
        let snapshot = playing()
        try store.write(snapshot)
        XCTAssertEqual(store.read(), snapshot)
    }

    func testNothingPlayingSnapshotRoundTripsAndStaysEmpty() throws {
        let store = try temporaryStore()
        let snapshot = NowPlayingSnapshot.nothingPlaying(writtenAt: anchor)
        try store.write(snapshot)
        let read = try XCTUnwrap(store.read())
        XCTAssertTrue(read.nothing)
        XCTAssertNil(read.openURL, "nothing playing opens the app, not a player")
        XCTAssertFalse(read.effectiveIsPlaying(at: anchor))
    }

    func testMissingOrBrokenFileReadsAsNil() throws {
        let store = try temporaryStore()
        XCTAssertNil(store.read())
        try FileManager.default.createDirectory(at: store.directory, withIntermediateDirectories: true)
        try Data("not json".utf8).write(to: store.directory.appendingPathComponent(NowPlayingWidgetConstants.snapshotFileName))
        XCTAssertNil(store.read())
    }

    func testLaterWriteReplacesTheEarlierOne() throws {
        let store = try temporaryStore()
        try store.write(playing(isPlaying: true))
        try store.write(playing(isPlaying: false))
        XCTAssertEqual(store.read()?.isPlaying, false)
    }

    // MARK: - Stale playing

    func testPlayingSnapshotIsTrustedUntilItsExpectedEndPlusTheMargin() {
        // 150 s of media are left at the anchor, at rate 1.
        let snapshot = playing()
        let end = anchor.addingTimeInterval(150)
        XCTAssertEqual(snapshot.expectedEnd, end)
        XCTAssertTrue(snapshot.effectiveIsPlaying(at: anchor))
        XCTAssertTrue(snapshot.effectiveIsPlaying(at: end))
        XCTAssertTrue(snapshot.effectiveIsPlaying(at: end.addingTimeInterval(29)))
        XCTAssertFalse(snapshot.effectiveIsPlaying(at: end.addingTimeInterval(31)))
        XCTAssertEqual(snapshot.staleDate, end.addingTimeInterval(NowPlayingWidgetConstants.staleMargin))
    }

    func testStaleMarginFollowsThePlaybackRate() {
        // 150 s of media at 1.5x last 100 s.
        let snapshot = playing(rate: 1.5)
        XCTAssertEqual(snapshot.expectedEnd, anchor.addingTimeInterval(100))
        XCTAssertTrue(snapshot.effectiveIsPlaying(at: anchor.addingTimeInterval(129)))
        XCTAssertFalse(snapshot.effectiveIsPlaying(at: anchor.addingTimeInterval(131)))
    }

    func testStreamWithoutDurationHasNoStaleDate() {
        let stream = playing(duration: nil, elapsed: nil)
        XCTAssertNil(stream.staleDate)
        XCTAssertTrue(stream.effectiveIsPlaying(at: anchor.addingTimeInterval(86_400)))
    }

    func testPausedSnapshotNeverPlaysAndNeverGoesStale() {
        let paused = playing(isPlaying: false)
        XCTAssertNil(paused.staleDate)
        XCTAssertFalse(paused.effectiveIsPlaying(at: anchor))
        XCTAssertFalse(paused.effectiveIsPlaying(at: anchor.addingTimeInterval(10_000)))
    }

    // MARK: - Next items

    /// 150 s of the current item are left at the anchor, then 100 s of B, then C without a length.
    private func queue() -> NowPlayingSnapshot {
        var value = playing()
        value.upNext = [
            NowPlayingUpcoming(title: "B", subtitle: "Band B", durationSec: 100, artworkFileName: "artwork-bbbb.jpg"),
            NowPlayingUpcoming(title: "C", subtitle: nil, durationSec: nil, artworkFileName: nil),
        ]
        return value
    }

    func testTheNextItemShowsAtTheEndOfTheCurrentOneWithoutTheApp() throws {
        XCTAssertEqual(queue().resolved(at: anchor.addingTimeInterval(149)).title, "Song")

        let second = queue().resolved(at: anchor.addingTimeInterval(160))
        XCTAssertEqual(second.title, "B")
        XCTAssertEqual(second.subtitle, "Band B")
        XCTAssertEqual(second.artworkFileName, "artwork-bbbb.jpg")
        XCTAssertEqual(try XCTUnwrap(second.elapsed(at: anchor.addingTimeInterval(160))), 10, accuracy: 0.001)
        XCTAssertTrue(second.effectiveIsPlaying(at: anchor.addingTimeInterval(240)))

        let third = queue().resolved(at: anchor.addingTimeInterval(5_000))
        XCTAssertEqual(third.title, "C")
        XCTAssertNil(third.artworkFileName, "the cover of the item before would be wrong")
        XCTAssertNil(third.playbackInterval, "no length, no bar")
    }

    func testAPausedQueueDoesNotMove() {
        var paused = queue()
        paused.isPlaying = false
        XCTAssertEqual(paused.resolved(at: anchor.addingTimeInterval(5_000)), paused)
        XCTAssertEqual(paused.states(from: anchor, limit: 10).count, 1)
    }

    func testStatesStartAtEachTrackChange() {
        let states = queue().states(from: anchor, limit: 10)
        XCTAssertEqual(states.map(\.snapshot.title), ["Song", "B", "C"])
        XCTAssertEqual(states.map(\.date), [0, 150, 250].map { anchor.addingTimeInterval($0) })
        XCTAssertEqual(queue().states(from: anchor, limit: 2).count, 2)
    }

    func testAfterTheLastItemTheSnapshotIsNotTrusted() throws {
        var value = queue()
        value.upNext?.removeLast()
        let states = value.states(from: anchor, limit: 10)
        XCTAssertEqual(states.map(\.snapshot.title), ["Song", "B", "B"])
        let last = try XCTUnwrap(states.last)
        XCTAssertEqual(last.date, anchor.addingTimeInterval(250 + NowPlayingWidgetConstants.staleMargin + 1))
        XCTAssertFalse(last.snapshot.effectiveIsPlaying(at: last.date))
        // A timeline that is asked for after that has the one state, and does not loop.
        XCTAssertEqual(value.states(from: anchor.addingTimeInterval(9_000), limit: 10).count, 1)
    }

    func testAFileWithoutNextItemsStillReads() throws {
        let store = try temporaryStore()
        try store.write(playing())
        let url = store.directory.appendingPathComponent(NowPlayingWidgetConstants.snapshotFileName)
        XCTAssertFalse(try String(contentsOf: url, encoding: .utf8).contains("upNext"), "the format of an older version")
        XCTAssertEqual(store.read()?.title, "Song")
    }

    func testTheNextItemPlaysAtItsOwnSpeed() {
        var value = queue()
        value.rate = 2
        XCTAssertEqual(value.resolved(at: anchor.addingTimeInterval(76)).title, "B")
        XCTAssertEqual(value.resolved(at: anchor.addingTimeInterval(76)).expectedEnd, anchor.addingTimeInterval(175))
    }

    func testASleepTimerPausesTheWidgetAtItsEnd() throws {
        var value = queue()
        value.stopsAt = anchor.addingTimeInterval(200)
        let states = value.states(from: anchor, limit: 10)
        XCTAssertEqual(states.map(\.snapshot.title), ["Song", "B", "B"])
        let last = try XCTUnwrap(states.last)
        XCTAssertEqual(last.date, anchor.addingTimeInterval(200))
        XCTAssertFalse(last.snapshot.isPlaying)
        XCTAssertEqual(last.snapshot.elapsed(at: last.date.addingTimeInterval(500)), 50)
        // A timeline that is asked for later stays there.
        let later = value.states(from: anchor.addingTimeInterval(1000), limit: 10)
        XCTAssertEqual(later.map(\.snapshot.title), ["B"])
        XCTAssertEqual(later.first?.snapshot.isPlaying, false)
    }

    func testPublisherKeepsTheCoversOfTheNextItems() throws {
        let store = try temporaryStore()
        var publisher = NowPlayingPublisher(store: store)
        try store.writeArtwork(Data([1]), fileName: "artwork-bbbb.jpg")
        try store.writeArtwork(Data([1]), fileName: "artwork-old.jpg")
        try publisher.publish(queue())
        XCTAssertTrue(try exists(store, "artwork-bbbb.jpg"))
        XCTAssertFalse(try exists(store, "artwork-old.jpg"))
    }

    // MARK: - Time

    func testPositionAdvancesWhilePlayingByTheRate() throws {
        let snapshot = playing(rate: 2)
        let position = try XCTUnwrap(snapshot.elapsed(at: anchor.addingTimeInterval(10)))
        XCTAssertEqual(position, 70, accuracy: 0.001)
    }

    func testPausedPositionStaysAndPlayingPositionIsCappedAtTheDuration() throws {
        XCTAssertEqual(try XCTUnwrap(playing(isPlaying: false).elapsed(at: anchor.addingTimeInterval(500))), 50)
        // Inside the margin the position stops at the duration instead of running past it.
        let nearEnd = try XCTUnwrap(playing().elapsed(at: anchor.addingTimeInterval(160)))
        XCTAssertEqual(nearEnd, 200, accuracy: 0.001)
    }

    func testStalePlayingSnapshotStandsAtItsEnd() throws {
        let snapshot = playing()
        let position = try XCTUnwrap(snapshot.elapsed(at: anchor.addingTimeInterval(1_000)))
        XCTAssertEqual(position, 200, accuracy: 0.001)
    }

    func testPlaybackIntervalIsAbsoluteFromTheAnchor() throws {
        let interval = try XCTUnwrap(playing().playbackInterval)
        XCTAssertEqual(interval.lowerBound, anchor.addingTimeInterval(-50))
        XCTAssertEqual(interval.upperBound, anchor.addingTimeInterval(150))
        XCTAssertNil(playing(isPlaying: false).playbackInterval, "a paused bar is static")
        XCTAssertNil(playing(duration: nil).playbackInterval, "no length, no bar")
    }

    // MARK: - Tap target

    func testOpenURLEncodesAnAwkwardPlayerId() throws {
        let url = try XCTUnwrap(NowPlayingSnapshot.openURL(forPlayerId: "Living Room/A&B=1+2"))
        XCTAssertEqual(url.absoluteString, "musicassistant://app/players?player=Living%20Room%2FA%26B%3D1%2B2")
        let components = try XCTUnwrap(URLComponents(url: url, resolvingAgainstBaseURL: false))
        XCTAssertEqual(components.host, "app")
        XCTAssertEqual(components.path, "/players")
        XCTAssertEqual(components.queryItems?.first?.value, "Living Room/A&B=1+2", "the id decodes to itself")
    }

    func testOpenURLKeepsAPlainIdReadable() {
        XCTAssertEqual(
            NowPlayingSnapshot.openURL(forPlayerId: "ap1234abcd")?.absoluteString,
            "musicassistant://app/players?player=ap1234abcd"
        )
    }

    func testOpenURLWithoutAPlayerOpensThePager() {
        XCTAssertEqual(NowPlayingSnapshot.openURL(forPlayerId: "")?.absoluteString, "musicassistant://app/players")
    }

    // MARK: - Widgets off

    func testEmptyOrMissingAppGroupMeansWidgetsOff() {
        XCTAssertNil(NowPlayingSnapshotStore.appGroupIdentifier(in: nil))
        XCTAssertNil(NowPlayingSnapshotStore.appGroupIdentifier(in: [:]))
        XCTAssertNil(NowPlayingSnapshotStore.appGroupIdentifier(in: [NowPlayingWidgetConstants.appGroupInfoKey: ""]))
        XCTAssertNil(NowPlayingSnapshotStore.appGroupIdentifier(in: [NowPlayingWidgetConstants.appGroupInfoKey: "  "]))
        XCTAssertNil(NowPlayingSnapshotStore.appGroupIdentifier(in: [NowPlayingWidgetConstants.appGroupInfoKey: 3]))
    }

    func testAppGroupFromInfoPlistIsUsed() {
        let info: [String: Any] = [NowPlayingWidgetConstants.appGroupInfoKey: "group.com.example.music-assistant"]
        XCTAssertEqual(NowPlayingSnapshotStore.appGroupIdentifier(in: info), "group.com.example.music-assistant")
    }

    func testBundleWithoutAnAppGroupGivesNoStore() {
        // The test bundle has no MAAppGroup: the writer would not subscribe and the widget has no data.
        XCTAssertNil(NowPlayingSnapshotStore.forBundle(Bundle(for: NowPlayingSnapshotTests.self)))
    }

    // MARK: - Artwork

    func testArtworkNameFollowsTheKey() {
        let first = NowPlayingSnapshotStore.artworkFileName(forKey: "track-1|https://x/a.jpg")
        let second = NowPlayingSnapshotStore.artworkFileName(forKey: "track-2|https://x/b.jpg")
        XCTAssertEqual(first, NowPlayingSnapshotStore.artworkFileName(forKey: "track-1|https://x/a.jpg"))
        XCTAssertNotEqual(first, second)
    }

    private func exists(_ store: NowPlayingSnapshotStore, _ cover: String) throws -> Bool {
        FileManager.default.fileExists(atPath: try XCTUnwrap(store.artworkURL(fileName: cover)).path)
    }

    private func snapshot(cover: String?) -> NowPlayingSnapshot {
        var value = playing()
        value.artworkFileName = cover
        return value
    }

    func testPublisherWritesTheJsonBeforeItDeletesAnyCover() throws {
        let store = try temporaryStore()
        var publisher = NowPlayingPublisher(store: store)
        try store.writeArtwork(Data([1]), fileName: "artwork-aaaa.jpg")
        try publisher.publish(snapshot(cover: "artwork-aaaa.jpg"))
        try store.writeArtwork(Data([2]), fileName: "artwork-bbbb.jpg")

        // At the moment covers are deleted, the JSON on disk must already name the new cover.
        var namedAtRemoval: String?
        publisher.beforeRemovingCovers = { namedAtRemoval = store.read()?.artworkFileName }
        try publisher.publish(snapshot(cover: "artwork-bbbb.jpg"))

        XCTAssertEqual(namedAtRemoval, "artwork-bbbb.jpg")
    }

    func testPublisherKeepsTheCoverBeforeTheCurrentOneAndDeletesOlderOnes() throws {
        let store = try temporaryStore()
        var publisher = NowPlayingPublisher(store: store)
        for name in ["artwork-aaaa.jpg", "artwork-bbbb.jpg", "artwork-cccc.jpg"] {
            try store.writeArtwork(Data([1]), fileName: name)
            try publisher.publish(snapshot(cover: name))
        }
        // A widget that still draws the old JSON can name the previous cover: it must exist.
        XCTAssertTrue(try exists(store, "artwork-cccc.jpg"))
        XCTAssertTrue(try exists(store, "artwork-bbbb.jpg"))
        XCTAssertFalse(try exists(store, "artwork-aaaa.jpg"))
        XCTAssertNotNil(store.read(), "the snapshot is not a cover")
    }

    func testPublisherKeepsTheCoversWhenTheNextItemHasNone() throws {
        let store = try temporaryStore()
        var publisher = NowPlayingPublisher(store: store)
        try store.writeArtwork(Data([1]), fileName: "artwork-aaaa.jpg")
        try publisher.publish(snapshot(cover: "artwork-aaaa.jpg"))
        try publisher.publish(snapshot(cover: nil))
        XCTAssertTrue(try exists(store, "artwork-aaaa.jpg"))
    }

    func testNothingPlayingIsWrittenBeforeEveryCoverGoes() throws {
        let store = try temporaryStore()
        var publisher = NowPlayingPublisher(store: store)
        try store.writeArtwork(Data([1]), fileName: "artwork-aaaa.jpg")
        try publisher.publish(snapshot(cover: "artwork-aaaa.jpg"))

        var nothingAtRemoval: Bool?
        publisher.beforeRemovingCovers = { nothingAtRemoval = store.read()?.nothing }
        try publisher.publish(.nothingPlaying(writtenAt: anchor))

        XCTAssertEqual(nothingAtRemoval, true)
        XCTAssertFalse(try exists(store, "artwork-aaaa.jpg"))
        XCTAssertEqual(store.read()?.nothing, true)
    }

    // MARK: - Main button

    func testMainButtonSendsWhatItShows() {
        XCTAssertEqual(playing().mainCommand(at: anchor), .pause)
        XCTAssertEqual(playing(isPlaying: false).mainCommand(at: anchor), .play)
        var radio = playing(duration: nil, elapsed: nil)
        radio.showsStop = true
        XCTAssertEqual(radio.mainCommand(at: anchor), .stop)
        radio.isPlaying = false
        XCTAssertEqual(radio.mainCommand(at: anchor), .play)
    }

    func testStalePlayingSnapshotShowsPlayAndSoSendsPlayNeverPause() {
        let snapshot = playing()
        let stale = anchor.addingTimeInterval(150 + NowPlayingWidgetConstants.staleMargin + 1)
        XCTAssertEqual(snapshot.mainCommand(at: anchor.addingTimeInterval(10)), .pause)
        XCTAssertEqual(snapshot.mainCommand(at: stale), .play)
    }
}
