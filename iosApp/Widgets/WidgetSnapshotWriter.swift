import ComposeApp
import UIKit
import WidgetKit

/// Writes what the Now Playing widget shows into the App Group container, and asks WidgetKit to
/// draw it again. Kotlin decides *what* the widget shows (`KmpHelper.observeNowPlayingWidget`:
/// the selected player of the app, local or remote); this class renders it as a snapshot file.
///
/// - Without an App Group (`MAAppGroup` in Info.plist is empty, the default build), it does
///   nothing and never subscribes.
/// - Kotlin sends a value for a change of content, flags or play state and for a seek, not for
///   playback that goes on. The snapshot carries the position with an anchor date, and the widget
///   derives the rest.
/// - "No content" is "nothing playing" only when Kotlin confirms it (the list is ready, or the
///   user signed out). Before that it means "unknown", and the last snapshot stays.
/// - The snapshot carries the next items of the queue too, because iOS suspends the app soon after
///   it leaves the screen. The widget steps through them without the app.
/// - The covers come from the shared artwork pipeline (`NativeArtworkLoader`), as JPEGs of
///   300 px: the one of the current item first, then the ones of the next items. The JSON names
///   a cover before it is there, and the widget draws without it until then. The JSON is always
///   written before older covers are deleted (`NowPlayingPublisher`).
/// - `reloadTimelines` is called at most once every 2 s. Calls inside the window collapse into
///   one call at its end. Two cases do not wait: the app enters the background with a reload
///   pending, and the first write after a widget button (so the reload that WidgetKit does
///   after the intent finds the result).
@MainActor
final class WidgetSnapshotWriter {
    static let shared = WidgetSnapshotWriter()

    private static let logTag = "WidgetSnapshotWriter"
    private static let minReloadInterval: TimeInterval = 2
    /// A reload waits this long for the cover of a new media item, if no throttle window
    /// holds it already, so that the text and the cover go out in one reload.
    private static let artworkHold: TimeInterval = 0.5
    /// A widget button stays "urgent" this long, until a snapshot is written.
    private static let commandUrgency: TimeInterval = 20
    private static let artworkEdge: CGFloat = 300
    private static let artworkQuality: CGFloat = 0.8

    private var publisher: NowPlayingPublisher?
    private var subscription: ComposeApp.Cancellable?
    private var serverSubscription: ComposeApp.Cancellable?
    private var savedTokensSubscription: ComposeApp.Cancellable?
    private var observers: [NSObjectProtocol] = []

    /// The latest content from Kotlin and when it arrived. The position inside it is as of the
    /// arrival, so the snapshot anchors at that date.
    private var latest: LiveActivityContent?
    private var latestIsLocal = false
    private var latestUpNext: [UpcomingTrack] = []
    private var latestStopsAt: Date?
    private var latestArrival = Date()

    /// The cover URL of the latest content. `artworkKey` names the media item it belongs to, and
    /// `artworkPending` is true until its load ends.
    private var currentCover: String?
    private var artworkKey: String?
    private var artworkPending = false

    /// The cover URLs that wait, and the one that loads. `coverRequest` identifies the newest
    /// load, so a late result of an older one is dropped.
    private var coverQueue: [String] = []
    private var loadingCover: String?
    private var coverLoad: ComposeApp.Cancellable?
    private var coverRequest: UInt64 = 0
    /// Covers of next items were written since the last reload.
    private var upcomingCoversWritten = false
    private var backgroundTask = UIBackgroundTaskIdentifier.invalid

    private var reloadTask: Task<Void, Never>?
    private var lastReload = Date.distantPast
    private var lastWrite = Date.distantPast
    /// The `writtenAt` of the last snapshot of the app, to see that the widget has written another one.
    private var lastWrittenAt: Date?
    private var urgentUntil = Date.distantPast

    private func logInfo(_ message: String) { NativeLog.shared.info(tag: Self.logTag, message: message) }
    private func logError(_ message: String) { NativeLog.shared.error(tag: Self.logTag, message: message) }

    /// Subscribes to Kotlin. Requires the Kotlin graph, so it runs right after `bootstrapKmp()`.
    /// Idempotent. `store` is for tests; the app passes none and gets the one of its App Group.
    func start(store: NowPlayingSnapshotStore? = NowPlayingSnapshotStore.forBundle()) {
        guard subscription == nil, let store else { return }
        publisher = NowPlayingPublisher(store: store)
        logInfo("Writing the widget snapshot to \(store.directory.lastPathComponent)")
        observers = [
            NotificationCenter.default.addObserver(
                forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main
            ) { [weak self] _ in
                Task { @MainActor in self?.enteredBackground() }
            },
        ]
        // The widget asks the server by itself while the app is suspended (`WidgetServerRefresh`).
        if let serverStore = WidgetServerStore.forBundle() {
            serverSubscription = KmpHelper.shared.observeWidgetServer { [weak self] update in
                let server = update.server.map {
                    WidgetServer(webUrl: $0.webUrl, token: $0.token, serverId: $0.serverId)
                }
                if let kept = update.unlessServerId, serverStore.read()?.serverId == kept { return }
                let stored = serverStore.write(server)
                Task { @MainActor in
                    self?.logInfo("Widget server \(server == nil ? "removed" : "set") (stored: \(stored))")
                }
            }
        }
        if let serverStore = WidgetServerStore.forBundle() {
            // "Forget server" and "forget user" work without a session, so the session says nothing then.
            savedTokensSubscription = KmpHelper.shared.observeSavedTokens {
                guard let server = serverStore.read(),
                      !KmpHelper.shared.isTokenSaved(serverId: server.serverId, token: server.token)
                else { return }
                serverStore.write(nil)
            }
        }
        subscription = KmpHelper.shared.observeNowPlayingWidget { [weak self] update in
            Task { @MainActor in self?.handle(update) }
        }
    }

    // MARK: - Input

    private func handle(_ update: NowPlayingWidgetUpdate) {
        guard let widget = update.content else {
            // Unknown, not absent: the session or the player list is not ready yet.
            guard update.isConfirmed else { return }
            clear(playerId: update.playerId)
            return
        }
        let content = widget.content
        latest = content
        latestIsLocal = widget.isLocal
        latestUpNext = widget.upNext
        latestStopsAt = widget.stopsAtSec.map { Date(timeIntervalSince1970: $0.doubleValue) }
        latestArrival = Date()
        queueCovers(for: content, upNext: widget.upNext)
        // Before the covers: without a cover to load, the background task ends, and the reload of
        // this snapshot must go out first.
        writeSnapshot()
        loadNextCover()
    }

    /// Nothing plays: the widget shows its quiet state. The JSON goes first, then the covers.
    private func clear(playerId: String?) {
        latest = nil
        latestUpNext = []
        latestStopsAt = nil
        cancelCovers()
        currentCover = nil
        artworkKey = nil
        artworkPending = false
        upcomingCoversWritten = false
        publish(NowPlayingSnapshot.nothingPlaying(playerId: playerId ?? ""))
        finishBackgroundWork()
    }

    // MARK: - Command

    /// A widget button starts. The first snapshot after it is reloaded at once.
    func commandStarted() {
        urgentUntil = Date().addingTimeInterval(Self.commandUrgency)
    }

    /// Waits until a snapshot that was written after `date` is on disk, or `timeout` ends. The
    /// intent returns after this, and WidgetKit reloads the widget when it returns.
    func waitForSnapshot(after date: Date, timeout: TimeInterval) async {
        guard publisher != nil else { return }
        let deadline = Date().addingTimeInterval(timeout)
        while lastWrite <= date, Date() < deadline {
            try? await Task.sleep(nanoseconds: 50_000_000)
        }
    }

    /// The refresh button found nothing new in the app. The age of the snapshot must not keep the widget
    /// from asking the server then.
    func expireSnapshot(writtenBefore date: Date) {
        guard lastWrite <= date, let store = publisher?.store, var snapshot = store.read() else { return }
        snapshot.writtenAt = .distantPast
        guard (try? store.write(snapshot)) != nil else { return }
        lastWrittenAt = snapshot.writtenAt
    }

    // MARK: - Snapshot

    private func writeSnapshot() {
        guard let content = latest else { return }
        publish(
            NowPlayingSnapshot(
                nothing: false,
                playerId: content.playerId,
                playerName: content.playerName,
                title: content.title,
                subtitle: content.subtitle,
                isPlaying: content.isPlaying,
                isLocal: latestIsLocal,
                durationSec: content.durationSec?.doubleValue,
                elapsedSec: content.elapsedSec?.doubleValue,
                rate: content.rate,
                anchor: latestArrival,
                showsStop: content.showsStop,
                canTogglePlayback: content.canTogglePlayback,
                canSkipNext: content.canSkipNext,
                canSkipPrevious: content.canSkipPrevious,
                artworkFileName: Self.coverFileName(forUrl: currentCover),
                writtenAt: Date(),
                upNext: latestUpNext.map {
                    NowPlayingUpcoming(
                        title: $0.title,
                        subtitle: $0.subtitle,
                        durationSec: $0.durationSec?.doubleValue,
                        artworkFileName: Self.coverFileName(forUrl: $0.artworkUrl),
                        rate: $0.rate
                    )
                },
                stopsAt: latestStopsAt
            )
        )
    }

    private func publish(_ snapshot: NowPlayingSnapshot) {
        do {
            try publisher?.publish(snapshot)
        } catch {
            logError("Could not write the snapshot: \(error)")
            return
        }
        lastWrite = Date()
        lastWrittenAt = snapshot.writtenAt
        if Date() < urgentUntil {
            urgentUntil = .distantPast
            reloadNow()
        } else {
            scheduleReload()
        }
    }

    // MARK: - Artwork

    /// The name follows the URL, so the tracks of an album share one file, and a cover that was
    /// loaded for a next item is there when that item plays.
    private static func coverFileName(forUrl url: String?) -> String? {
        url.flatMap { $0.isEmpty ? nil : $0 }.map(NowPlayingSnapshotStore.artworkFileName(forKey:))
    }

    private func cancelCovers() {
        coverRequest &+= 1
        coverLoad?.cancel()
        coverLoad = nil
        loadingCover = nil
        coverQueue = []
    }

    /// Queues the covers that the snapshot names and that are not there yet: the current one first,
    /// then the ones of the next items in their order. The cover of a new media item always loads,
    /// because the image behind its URL can be a new one.
    private func queueCovers(for content: LiveActivityContent, upNext: [UpcomingTrack]) {
        guard let store = publisher?.store else { return }
        let current = content.artworkUrl.flatMap { $0.isEmpty ? nil : $0 }
        let key = current.map { "\(content.mediaItemId)|\($0)" }
        let isNewItem = key != artworkKey
        artworkKey = key
        currentCover = current

        var wanted: [String] = []
        if let current, isNewItem || artworkPending { wanted.append(current) }
        for url in upNext.compactMap(\.artworkUrl) where !url.isEmpty && !wanted.contains(url) {
            if let name = Self.coverFileName(forUrl: url), !store.hasArtwork(fileName: name) { wanted.append(url) }
        }
        artworkPending = current != nil && wanted.first == current
        // A running load goes on if it is still wanted, unless the current cover has to wait for it.
        if let loading = loadingCover, wanted.contains(loading), loading == wanted.first || !artworkPending {
            coverQueue = wanted.filter { $0 != loading }
        } else {
            cancelCovers()
            coverQueue = wanted
        }
    }

    /// One load at a time: the covers of the next items are not urgent.
    private func loadNextCover() {
        guard loadingCover == nil else { return }
        guard let store = publisher?.store, !coverQueue.isEmpty else {
            coversDone()
            return
        }
        let url = coverQueue.removeFirst()
        guard let fileName = Self.coverFileName(forUrl: url) else { return loadNextCover() }
        loadingCover = url
        coverRequest &+= 1
        let request = coverRequest
        coverLoad = NativeArtworkLoader.loadArtwork(urlString: url) { [weak self] image in
            // Resizing and encoding is real work. It does not belong on the main actor.
            Task.detached(priority: .utility) {
                let data = image.flatMap(Self.jpegData)
                let written = data.flatMap { try? store.writeArtwork($0, fileName: fileName) } != nil
                await self?.coverFinished(url: url, written: written, request: request)
            }
        }
    }

    private func coverFinished(url: String, written: Bool, request: UInt64) {
        // A newer load, a new track or a clear has made this result stale.
        guard request == coverRequest else { return }
        loadingCover = nil
        coverLoad = nil
        if url == currentCover {
            artworkPending = false
            if written { writeSnapshot() }
        } else if written {
            upcomingCoversWritten = true
        }
        loadNextCover()
    }

    /// Every cover is there, or failed. The snapshot names them already, so the widget only has to
    /// draw again, once for all of them.
    private func coversDone() {
        if upcomingCoversWritten {
            upcomingCoversWritten = false
            scheduleReload()
        }
        finishBackgroundWork()
    }

    private nonisolated static func jpegData(from image: UIImage) -> Data? {
        ArtworkThumbnail.squareImage(from: image, edge: artworkEdge)?.jpegData(compressionQuality: artworkQuality)
    }

    // MARK: - Reload

    private func reloadNow() {
        reloadTask?.cancel()
        reloadTask = nil
        WidgetCenter.shared.reloadTimelines(ofKind: NowPlayingWidgetConstants.kind)
        lastReload = Date()
    }

    /// The app goes to the background: a reload that still waits for its window goes out now,
    /// because a suspended app cannot do it later. The background task keeps the process alive
    /// for the call, and for the covers of the next items that are not there yet.
    private func enteredBackground() {
        // While the app was suspended, the widget wrote what the server said. The content of the app can
        // be the same as before that, so nothing was written since. Let the widget ask again.
        if let onDisk = publisher?.store.read()?.writtenAt, let lastWrittenAt,
           abs(onDisk.timeIntervalSince(lastWrittenAt)) > 1 {
            self.lastWrittenAt = onDisk
            scheduleReload()
        }
        guard reloadTask != nil || loadingCover != nil, backgroundTask == .invalid else { return }
        backgroundTask = UIApplication.shared.beginBackgroundTask(withName: "widget-snapshot") { [weak self] in
            // Called on the main thread, shortly before iOS suspends the app.
            MainActor.assumeIsolated { self?.finishBackgroundWork() }
        }
        if reloadTask != nil { reloadNow() }
        if loadingCover == nil { finishBackgroundWork() }
    }

    private func finishBackgroundWork() {
        guard backgroundTask != .invalid else { return }
        if reloadTask != nil || upcomingCoversWritten {
            upcomingCoversWritten = false
            reloadNow()
        }
        UIApplication.shared.endBackgroundTask(backgroundTask)
        backgroundTask = .invalid
    }

    /// Asks WidgetKit to draw the widget again, at most once every `minReloadInterval`. A call
    /// inside the window waits for its end, and the calls that come while it waits collapse into
    /// it. While the cover of a new item loads, a reload that no window holds waits a little for
    /// it (`artworkHold`), so one reload carries both.
    private func scheduleReload() {
        guard reloadTask == nil else { return }
        let window = max(0, Self.minReloadInterval - Date().timeIntervalSince(lastReload))
        let wait = artworkPending ? max(window, Self.artworkHold) : window
        reloadTask = Task { [weak self] in
            if wait > 0 { try? await Task.sleep(nanoseconds: UInt64(wait * 1_000_000_000)) }
            guard let self, !Task.isCancelled else { return }
            self.reloadNow()
        }
    }
}
