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
/// - Kotlin says "no content" in two ways. While the session and the player list are not ready
///   it means "unknown", and nothing is ended: a button press can start this process in the
///   background, and the session needs seconds to connect. Once they are ready it is a
///   confirmed absence, and the activity ends after a short grace period for transient values.
/// - An activity of the same player is updated whether it is active or stale. A request would
///   fail in the background, and iOS only starts an activity in the foreground.
/// - In the background, with no local playback, iOS suspends the app and the activity cannot
///   be updated. So the last update carries a stale date: the expected end of the track plus a
///   margin while it plays, the end of the pause timeout while it is paused. A stale activity
///   says that it may be out of date, and its refresh button wakes the app. Only the server (push) could end an activity while the app is
///   suspended, and the app does not use push, so a paused card can stay on screen past its
///   10 minutes until the app runs again.
@MainActor
final class LiveActivityCoordinator {
    static let shared = LiveActivityCoordinator()

    private static let logTag = "LiveActivityCoordinator"
    private static let minUpdateInterval: TimeInterval = 1
    private static let endGrace: TimeInterval = 1.5
    /// The grace while the app is in the background. iOS lets the app start an activity only from
    /// a foreground scene, so an end from the background cannot be undone until the app is opened.
    /// A track change or a session that wakes up can report "nothing to show" for some seconds.
    private static let backgroundEndGrace: TimeInterval = 20
    /// How long after a button command the activity is kept, while the player settles.
    private static let commandSettle: TimeInterval = 5
    private static let staleMargin: TimeInterval = 30
    private static let retryDelay: TimeInterval = 1.5
    private var retryScheduled = false

    private var subscription: ComposeApp.Cancellable?

    /// The latest content from Kotlin and when it arrived. The position inside it is as of
    /// the arrival, so the state anchors at that date.
    private var latest: LiveActivityContent?
    private var latestArrival = Date()
    /// When the pause timeout ends, from the arrival and the time left that Kotlin reports.
    private var pauseDeadline: Date?

    /// The artwork of the latest content as the JPEG thumbnail of the state. `artworkRequest`
    /// identifies the newest load, so a late result of an older one is dropped.
    private var artworkUrl: String?
    private var artworkMediaId: String?
    private var thumbnail: Data?
    private var artworkLoad: ComposeApp.Cancellable?
    private var artworkRequest: UInt64 = 0

    /// A button press shows its effect at once, before the server confirms it. `optimisticToken`
    /// names the press, so the failure of an older press cannot undo a newer one. New content
    /// from Kotlin replaces the optimistic state.
    private var optimistic: PlaybackActivityState?
    private var optimisticToken: UInt64?

    private var isBackgrounded = false
    private var endTask: Task<Void, Never>?
    private var worker: Task<Void, Never>?
    private var applyPending = false
    private var bypassThrottle = false
    private var lastApply = Date.distantPast
    private var observers: [NSObjectProtocol] = []
    /// No end before this time: a button command is running or has just finished.
    private var keepUntil = Date.distantPast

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
            // A request needs a foreground active scene. At launch that comes after the first
            // content, so a request that waited for it is made here.
            center.addObserver(forName: UIScene.didActivateNotification, object: nil, queue: .main) { [weak self] _ in
                Task { @MainActor in self?.scheduleApply(immediately: true) }
            },
        ]
        subscription = KmpHelper.shared.observeLiveActivity { [weak self] update in
            Task { @MainActor in self?.handle(update) }
        }
    }

    // MARK: - Input

    private func handle(_ update: LiveActivityUpdate) {
        guard let content = update.content else {
            // Unknown, not absent: the session or the player list is not ready yet.
            guard update.isConfirmed else { return }
            endTask?.cancel()
            let grace = isBackgrounded ? Self.backgroundEndGrace : Self.endGrace
            endTask = Task { [weak self] in
                try? await Task.sleep(nanoseconds: UInt64(grace * 1_000_000_000))
                // A button command keeps the activity until it settles.
                while let self, !Task.isCancelled, self.keepUntil > Date() {
                    try? await Task.sleep(nanoseconds: 500_000_000)
                }
                guard !Task.isCancelled, let self else { return }
                self.logInfo("Ending the activity: no remote player to show (background: \(self.isBackgrounded))")
                self.endNow()
            }
            return
        }
        endTask?.cancel()
        endTask = nil
        let isNewMedia = latest?.playerId != content.playerId || latest?.mediaItemId != content.mediaItemId
        latest = content
        latestArrival = Date()
        pauseDeadline = content.pauseRemainingMs.map { latestArrival.addingTimeInterval(Double(truncating: $0) / 1000) }
        optimistic = nil
        optimisticToken = nil
        PlaybackPlayerIdMap.register(content.playerId)
        loadArtwork(for: content, force: isNewMedia)
        scheduleApply()
    }

    private func endNow() {
        latest = nil
        pauseDeadline = nil
        optimistic = nil
        optimisticToken = nil
        cancelArtwork()
        artworkUrl = nil
        artworkMediaId = nil
        thumbnail = nil
        scheduleApply(immediately: true)
    }

    private func setBackgrounded(_ value: Bool) {
        guard isBackgrounded != value else { return }
        isBackgrounded = value
        if !value, let content = latest {
            // The artwork may have changed while the app was away.
            loadArtwork(for: content, force: true)
        }
        // Background: write the stale date once. Foreground: refresh the state and drop the date.
        scheduleApply(immediately: true)
    }

    // MARK: - Artwork

    private func cancelArtwork() {
        artworkRequest &+= 1
        artworkLoad?.cancel()
        artworkLoad = nil
    }

    /// Asks the shared artwork pipeline for the cover. It decides about freshness (repository
    /// token, disk cache, decoded-image cache), so a repeat request for the same URL is cheap
    /// and still picks up a replaced image. The thumbnail on screen stays until the new one
    /// is ready, if the URL is the same.
    private func loadArtwork(for content: LiveActivityContent, force: Bool) {
        let url = content.artworkUrl.flatMap { $0.isEmpty ? nil : $0 }
        let urlChanged = url != artworkUrl
        guard force || urlChanged else { return }
        artworkUrl = url
        artworkMediaId = content.mediaItemId
        if urlChanged { thumbnail = nil }
        cancelArtwork()
        guard let url else { return }
        let request = artworkRequest
        artworkLoad = NativeArtworkLoader.loadArtwork(urlString: url) { [weak self] image in
            guard let image else { return }
            // Resizing and encoding is real work. It does not belong on the main actor.
            Task.detached(priority: .utility) {
                let data = ArtworkThumbnail.jpegData(from: image)
                await self?.artworkReady(data, request: request)
            }
        }
    }

    private func artworkReady(_ data: Data?, request: UInt64) {
        // A newer load, a new track or an end has made this result stale.
        guard request == artworkRequest, data != thumbnail else { return }
        thumbnail = data
        scheduleApply()
    }

    // MARK: - Button feedback

    /// The refresh button: put the latest content on the activity now, with a new stale date. The
    /// content is fresh, because the session was woken before this.
    func refresh() {
        scheduleApply(immediately: true)
    }

    /// A button command starts: keep the activity until it finishes.
    func commandStarted() {
        keepUntil = .distantFuture
    }

    /// A button command finished: keep the activity a little longer while the player settles.
    func commandFinished(_ kind: PlaybackCommandKind, taken: Bool) {
        keepUntil = Date().addingTimeInterval(Self.commandSettle)
        logInfo("Button \(kind.rawValue) \(taken ? "went through" : "failed") (background: \(isBackgrounded))")
    }

    /// Shows the effect of a play/pause press before the server answers, from the position now.
    /// `token` names this press for `revertOptimistic`.
    func applyOptimistic(_ kind: PlaybackCommandKind, playerId: String, token: UInt64) {
        guard kind == .togglePlayback, let content = latest,
              PlaybackPlayerId.attributeId(for: content.playerId) == PlaybackPlayerId.attributeId(for: playerId)
        else { return }
        let now = Date()
        var state = makeState(content)
        state.elapsedSec = state.elapsed(at: now)
        state.anchor = now
        state.isPlaying.toggle()
        optimistic = state
        optimisticToken = token
        scheduleApply(immediately: true)
    }

    /// The command of press `token` failed: show what the server says again, unless a newer
    /// press has put its own state on screen since.
    func revertOptimistic(token: UInt64) {
        guard optimisticToken == token else { return }
        optimistic = nil
        optimisticToken = nil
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

    /// When iOS should mark the activity stale: the end of the pause timeout while paused; in the
    /// background, 30 s after the expected end of a playing track. Nil otherwise.
    private func staleDate(for state: PlaybackActivityState) -> Date? {
        if !state.isPlaying { return pauseDeadline }
        guard isBackgrounded else { return nil }
        return state.expectedEnd().map { $0.addingTimeInterval(Self.staleMargin) }
    }

    private func apply() async {
        typealias PlaybackActivity = Activity<PlaybackActivityAttributes>
        guard let content = latest, ActivityAuthorizationInfo().areActivitiesEnabled else {
            await endAll(except: nil)
            return
        }
        // A pause that outlived its timeout while the app was suspended: Kotlin has not run
        // the timer yet. End now instead of showing an old card.
        if let deadline = pauseDeadline, deadline <= Date() {
            await endAll(except: nil)
            return
        }
        let attributes = PlaybackActivityAttributes(playerId: PlaybackPlayerId.attributeId(for: content.playerId))
        let state = PlaybackActivityEncoding.fit(optimistic ?? makeState(content), attributes: attributes)
        let staleAt = staleDate(for: state)
        let isStale = staleAt.map { $0 <= Date() } ?? false
        let activityContent = ActivityContent(
            state: state,
            staleDate: staleAt,
            relevanceScore: PlaybackActivityRelevance.score(isPlaying: state.isPlaying, isStale: isStale)
        )

        // An activity that the app left stale (suspended past its stale date) is still ours.
        if let existing = PlaybackActivity.activities.first(where: {
            $0.attributes.playerId == attributes.playerId && ($0.activityState == .active || $0.activityState == .stale)
        }) {
            await endAll(except: existing.id)
            await existing.update(activityContent)
            return
        }
        await endAll(except: nil)
        // The ends above suspend. Check again what is wanted now, and that iOS lets the app
        // start an activity: a request from the background fails.
        guard latest?.playerId == content.playerId, pauseDeadline.map({ $0 > Date() }) ?? true else { return }
        // iOS refuses a request ("visibility") unless a scene is foreground active. The app being
        // "active" is not enough at launch, so wait for the scene (`UIScene.didActivateNotification`).
        let sceneState = Self.sceneStateDescription()
        guard Self.hasForegroundActiveScene() else {
            logInfo("Not requesting the activity yet: scene state is \(sceneState)")
            return
        }
        logInfo("Requesting the activity for player \(content.playerId): scene state is \(sceneState)")
        do {
            _ = try PlaybackActivity.request(attributes: attributes, content: activityContent, pushType: nil)
            logInfo("Started the activity for player \(content.playerId)")
        } catch {
            logError("Could not start the activity: \(error)")
            // The scene state can still lag behind what iOS checks. One retry covers that race.
            guard !retryScheduled else { return }
            retryScheduled = true
            Task { [weak self] in
                try? await Task.sleep(nanoseconds: UInt64(Self.retryDelay * 1_000_000_000))
                self?.retryScheduled = false
                self?.scheduleApply(immediately: true)
            }
        }
    }

    private static func hasForegroundActiveScene() -> Bool {
        UIApplication.shared.connectedScenes.contains {
            $0 is UIWindowScene && $0.activationState == .foregroundActive
        }
    }

    private static func sceneStateDescription() -> String {
        let states = UIApplication.shared.connectedScenes.compactMap { scene -> String? in
            guard scene is UIWindowScene else { return nil }
            switch scene.activationState {
            case .unattached: return "unattached"
            case .foregroundActive: return "foregroundActive"
            case .foregroundInactive: return "foregroundInactive"
            case .background: return "background"
            @unknown default: return "unknown"
            }
        }
        return states.isEmpty ? "no window scene" : states.joined(separator: ",")
    }

    private func endAll(except keepId: String?) async {
        for activity in Activity<PlaybackActivityAttributes>.activities where activity.id != keepId {
            await activity.end(nil, dismissalPolicy: .immediate)
        }
    }
}
