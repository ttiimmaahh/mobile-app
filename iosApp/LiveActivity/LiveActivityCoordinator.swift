import ActivityKit
import ComposeApp
import UIKit

/// Owns the playback Live Activity of the app: starts, updates and ends it from the content
/// that Kotlin computes (`KmpHelper.observeLiveActivity`). Kotlin decides *whether* and *what*
/// to show (which player, the paused timeout, the setting); this class renders it and handles
/// the ActivityKit rules.
///
/// - There is never more than one activity. The activity of another player is ended first.
/// - Updates are throttled to one a second. Kotlin already sends no position-only changes,
///   because the bar animates itself from the anchor in the state.
/// - A `nil` content ends the activity only after a short grace period. A process that an App
///   Intent launches in the background starts with `nil` until the session connects, and a
///   button press must not end its own activity.
/// - In the background, with no local playback, iOS suspends the app and the activity cannot
///   be updated. So the last update carries a stale date shortly after the expected end of the
///   track, and the activity then asks the user to open the app.
@MainActor
final class LiveActivityCoordinator {
    static let shared = LiveActivityCoordinator()

    private static let logTag = "LiveActivityCoordinator"
    private static let minUpdateInterval: TimeInterval = 1
    private static let endGrace: TimeInterval = 3
    private static let staleMargin: TimeInterval = 30

    private var subscription: ComposeApp.Cancellable?

    /// The latest content from Kotlin and when it arrived. The position inside it is as of
    /// the arrival, so the state anchors at that date.
    private var latest: LiveActivityContent?
    private var latestArrival = Date()

    /// The artwork of the latest content, keyed by its URL, as the JPEG thumbnail of the state.
    private var artworkUrl: String?
    private var thumbnail: Data?
    private var artworkLoad: ComposeApp.Cancellable?

    /// A button press shows its effect at once, before the server confirms it. New content from
    /// Kotlin replaces it; a failed command drops it.
    private var optimistic: PlaybackActivityState?

    private var isBackgrounded = false
    private var endTask: Task<Void, Never>?
    private var worker: Task<Void, Never>?
    private var applyPending = false
    private var bypassThrottle = false
    private var lastApply = Date.distantPast
    private var observers: [NSObjectProtocol] = []

    private func logInfo(_ message: String) { NativeLog.shared.info(tag: Self.logTag, message: message) }
    private func logError(_ message: String) { NativeLog.shared.error(tag: Self.logTag, message: message) }

    /// Subscribes to Kotlin. Requires the Kotlin graph, so it runs right after `bootstrapKmp()`.
    /// Idempotent.
    func start() {
        guard subscription == nil else { return }
        isBackgrounded = UIApplication.shared.applicationState == .background
        let center = NotificationCenter.default
        observers = [
            center.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { [weak self] _ in
                Task { @MainActor in self?.setBackgrounded(true) }
            },
            center.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main) { [weak self] _ in
                Task { @MainActor in self?.setBackgrounded(false) }
            },
        ]
        subscription = KmpHelper.shared.observeLiveActivity { [weak self] content in
            Task { @MainActor in self?.handle(content) }
        }
    }

    // MARK: - Input

    private func handle(_ content: LiveActivityContent?) {
        guard let content else {
            // The first value is `nil` until the session connects. Wait before ending anything.
            endTask?.cancel()
            endTask = Task { [weak self] in
                try? await Task.sleep(nanoseconds: UInt64(Self.endGrace * 1_000_000_000))
                guard !Task.isCancelled else { return }
                self?.endNow()
            }
            return
        }
        endTask?.cancel()
        endTask = nil
        latest = content
        latestArrival = Date()
        optimistic = nil
        loadArtworkIfNeeded(for: content)
        scheduleApply()
    }

    private func endNow() {
        latest = nil
        optimistic = nil
        artworkLoad?.cancel()
        artworkLoad = nil
        artworkUrl = nil
        thumbnail = nil
        scheduleApply(immediately: true)
    }

    private func setBackgrounded(_ value: Bool) {
        guard isBackgrounded != value else { return }
        isBackgrounded = value
        // Background: write the stale date once. Foreground: refresh the state and drop the date.
        scheduleApply(immediately: true)
    }

    private func loadArtworkIfNeeded(for content: LiveActivityContent) {
        let url = content.artworkUrl.flatMap { $0.isEmpty ? nil : $0 }
        guard url != artworkUrl else { return }
        artworkUrl = url
        thumbnail = nil
        artworkLoad?.cancel()
        artworkLoad = nil
        guard let url else { return }
        // The app's one artwork pipeline: repository freshness, disk cache, decoded-image cache.
        artworkLoad = NativeArtworkLoader.loadArtwork(urlString: url) { [weak self] image in
            Task { @MainActor in
                guard let self, self.artworkUrl == url else { return }
                self.thumbnail = image.flatMap { ArtworkThumbnail.jpegData(from: $0) }
                self.scheduleApply()
            }
        }
    }

    // MARK: - Button feedback

    /// Shows the effect of a play/pause press before the server answers, from the position now.
    func applyOptimistic(_ kind: PlaybackCommandKind, playerId: String) {
        guard kind == .togglePlayback, let content = latest, content.playerId == playerId else { return }
        let now = Date()
        var state = makeState(content)
        state.elapsedSec = state.elapsed(at: now)
        state.anchor = now
        state.isPlaying.toggle()
        optimistic = state
        scheduleApply(immediately: true)
    }

    /// The command failed: show what the server says again.
    func revertOptimistic() {
        guard optimistic != nil else { return }
        optimistic = nil
        scheduleApply(immediately: true)
    }

    // MARK: - Apply

    private func scheduleApply(immediately: Bool = false) {
        applyPending = true
        if immediately { bypassThrottle = true }
        guard worker == nil else { return }
        worker = Task { [weak self] in
            while let self, self.applyPending {
                await self.waitForThrottle()
                self.applyPending = false
                self.bypassThrottle = false
                await self.apply()
                self.lastApply = Date()
            }
            self?.worker = nil
        }
    }

    private func waitForThrottle() async {
        while !bypassThrottle {
            let wait = Self.minUpdateInterval - Date().timeIntervalSince(lastApply)
            if wait <= 0 { return }
            // Short slices, so an urgent request (a button press) is not held for a second.
            try? await Task.sleep(nanoseconds: UInt64(min(wait, 0.1) * 1_000_000_000))
        }
    }

    private func makeState(_ content: LiveActivityContent) -> PlaybackActivityState {
        PlaybackActivityState(
            playerName: content.playerName,
            title: content.title,
            subtitle: content.subtitle,
            isPlaying: content.isPlaying,
            showsStop: content.showsStop,
            canTogglePlayback: content.canTogglePlayback,
            canSkipPrevious: content.canSkipPrevious,
            canSkipNext: content.canSkipNext,
            durationSec: content.durationSec?.doubleValue,
            elapsedSec: content.elapsedSec?.doubleValue,
            anchor: latestArrival,
            rate: content.rate,
            thumbnail: thumbnail
        )
    }

    private func apply() async {
        typealias PlaybackActivity = Activity<PlaybackActivityAttributes>
        guard let content = latest else {
            await endAll(except: nil)
            return
        }
        guard ActivityAuthorizationInfo().areActivitiesEnabled else {
            await endAll(except: nil)
            return
        }
        let state = optimistic ?? makeState(content)
        // Only a playing track can run past its end unseen. A paused bar does not move.
        let staleDate = isBackgrounded
            ? state.expectedEnd().map { $0.addingTimeInterval(Self.staleMargin) }
            : nil
        let activityContent = ActivityContent(state: state, staleDate: staleDate)

        if let existing = PlaybackActivity.activities.first(where: {
            $0.attributes.playerId == content.playerId && $0.activityState == .active
        }) {
            await endAll(except: existing.id)
            await existing.update(activityContent)
            return
        }
        await endAll(except: nil)
        do {
            _ = try PlaybackActivity.request(
                attributes: PlaybackActivityAttributes(playerId: content.playerId),
                content: activityContent,
                pushType: nil
            )
            logInfo("Started the activity for player \(content.playerId)")
        } catch {
            // Typically: the app is not in the foreground, so iOS refuses to start it. The next
            // content change or foreground return tries again.
            logError("Could not start the activity: \(error)")
        }
    }

    private func endAll(except keepId: String?) async {
        for activity in Activity<PlaybackActivityAttributes>.activities where activity.id != keepId {
            await activity.end(nil, dismissalPolicy: .immediate)
        }
    }
}
