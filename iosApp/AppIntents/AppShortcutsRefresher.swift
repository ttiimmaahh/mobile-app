import AppIntents
import ComposeApp
import UIKit

/// Tells the system when the suggested parameters of the App Shortcuts changed, so a phrase like
/// "Switch Music Assistant to Kitchen" knows the current speakers. It runs once at launch, when
/// the list of speakers changes, and when the app becomes active (the suggested music changes
/// without an event). Calls are collapsed: one after a quiet second, and at most one in 30 s for
/// the activation trigger.
@MainActor
final class AppShortcutsRefresher {
    static let shared = AppShortcutsRefresher()

    private static let quietPeriod: UInt64 = 1_000_000_000
    private static let activationGap: TimeInterval = 30

    private var subscription: Cancellable?
    private var pending: Task<Void, Never>?
    private var activationObserver: NSObjectProtocol?
    private var lastRefresh: Date = .distantPast

    private init() {}

    /// Runs from `iOSApp.init`, after `bootstrapKmp()`.
    func start() {
        guard subscription == nil else { return }
        // Replays on subscribe, so the launch refresh comes from here.
        subscription = KmpHelper.shared.observeAppIntentSpeakers { [weak self] _ in
            Task { @MainActor in self?.schedule() }
        }
        activationObserver = NotificationCenter.default.addObserver(
            forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main
        ) { [weak self] _ in
            Task { @MainActor in
                guard let self, Date().timeIntervalSince(self.lastRefresh) > Self.activationGap else { return }
                self.schedule()
            }
        }
    }

    private func schedule() {
        pending?.cancel()
        pending = Task { [weak self] in
            try? await Task.sleep(nanoseconds: Self.quietPeriod)
            guard !Task.isCancelled, let self else { return }
            self.lastRefresh = Date()
            MusicAssistantShortcuts.updateAppShortcutParameters()
        }
    }
}
