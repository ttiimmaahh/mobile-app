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
/// - The cover comes from the shared artwork pipeline (`NativeArtworkLoader`), as a JPEG of
///   300 px, and changes only when the media item changes. The JSON is always written before
///   older covers are deleted (`NowPlayingPublisher`).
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
    private var observers: [NSObjectProtocol] = []

    /// The latest content from Kotlin and when it arrived. The position inside it is as of the
    /// arrival, so the snapshot anchors at that date.
    private var latest: LiveActivityContent?
    private var latestIsLocal = false
    private var latestArrival = Date()

    /// The cover of the latest content. `artworkKey` names the media item it belongs to.
    /// `artworkRequest` identifies the newest load, so a late result of an older one is dropped.
    private var artworkKey: String?
    private var artworkFileName: String?
    private var artworkPending = false
    private var artworkLoad: ComposeApp.Cancellable?
    private var artworkRequest: UInt64 = 0

    private var reloadTask: Task<Void, Never>?
    private var lastReload = Date.distantPast
    private var lastWrite = Date.distantPast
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
                Task { @MainActor in self?.flushReload() }
            },
        ]
        subscription = KmpHelper.shared.observeNowPlayingWidget { [weak self] update in
            Task { @MainActor in self?.handle(update) }
        }
    }

    // MARK: - Input

    private func handle(_ update: NowPlayingWidgetUpdate) {
        guard let widget = update.content else {
            // Unknown, not absent: the session or the player list is not ready yet.
            guard update.isConfirmed else { return }
            clear()
            return
        }
        let content = widget.content
        latest = content
        latestIsLocal = widget.isLocal
        latestArrival = Date()
        loadArtwork(for: content)
        writeSnapshot()
    }

    /// Nothing plays: the widget shows its quiet state. The JSON goes first, then the covers.
    private func clear() {
        latest = nil
        cancelArtwork()
        artworkKey = nil
        artworkFileName = nil
        artworkPending = false
        publish(NowPlayingSnapshot.nothingPlaying())
    }

    // MARK: - Command

    /// A widget button starts. The first snapshot after it is reloaded at once.
    func commandStarted() {
        urgentUntil = Date().addingTimeInterval(Self.commandUrgency)
    }

    /// Waits until a snapshot that was written after `date` is on disk, or `timeout` ends. The
    /// intent returns after this, and WidgetKit reloads the widget when it returns.
    func waitForSnapshot(after date: Date, timeout: TimeInterval) async {
        let deadline = Date().addingTimeInterval(timeout)
        while lastWrite <= date, Date() < deadline {
            try? await Task.sleep(nanoseconds: 50_000_000)
        }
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
                artworkFileName: artworkFileName,
                writtenAt: Date()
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
        if Date() < urgentUntil {
            urgentUntil = .distantPast
            reloadNow()
        } else {
            scheduleReload()
        }
    }

    // MARK: - Artwork

    private func cancelArtwork() {
        artworkRequest &+= 1
        artworkLoad?.cancel()
        artworkLoad = nil
    }

    /// Loads the cover of a new media item. The cover of the item before stays out of the
    /// snapshot at once, because a wrong cover is worse than none. The same item keeps its file.
    private func loadArtwork(for content: LiveActivityContent) {
        let url = content.artworkUrl.flatMap { $0.isEmpty ? nil : $0 }
        let key = url.map { "\(content.mediaItemId)|\($0)" }
        guard key != artworkKey else { return }
        artworkKey = key
        artworkFileName = nil
        artworkPending = false
        cancelArtwork()
        guard let key, let url, let store = publisher?.store else { return }
        artworkPending = true
        let fileName = NowPlayingSnapshotStore.artworkFileName(forKey: key)
        let request = artworkRequest
        artworkLoad = NativeArtworkLoader.loadArtwork(urlString: url) { [weak self] image in
            guard let image else {
                Task { @MainActor in self?.artworkFailed(request: request) }
                return
            }
            // Resizing and encoding is real work. It does not belong on the main actor.
            Task.detached(priority: .utility) {
                let data = Self.jpegData(from: image)
                let written = data.flatMap { (try? store.writeArtwork($0, fileName: fileName)) != nil }
                await self?.artworkReady(fileName: written == true ? fileName : nil, request: request)
            }
        }
    }

    private func artworkFailed(request: UInt64) {
        guard request == artworkRequest else { return }
        artworkPending = false
    }

    private func artworkReady(fileName: String?, request: UInt64) {
        // A newer load, a new track or a clear has made this result stale.
        guard request == artworkRequest else { return }
        artworkPending = false
        guard let fileName else { return }
        artworkFileName = fileName
        // The JSON that names the cover goes first. The publisher deletes older covers after it.
        writeSnapshot()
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
    /// for the call.
    private func flushReload() {
        guard reloadTask != nil else { return }
        let task = UIApplication.shared.beginBackgroundTask(withName: "widget-reload")
        reloadNow()
        if task != .invalid { UIApplication.shared.endBackgroundTask(task) }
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
