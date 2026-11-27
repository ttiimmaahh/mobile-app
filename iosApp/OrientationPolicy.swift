import UIKit

/// Which interface orientations a phone-app window may use. Decided per window by its
/// horizontal size class, not per device: a compact window (any normal iPhone, the outer
/// display of a foldable) follows the "allow landscape" setting, and a regular window
/// (the inner display of a foldable, an iPad) always rotates freely.
enum OrientationPolicy {
    static func mask(
        horizontalSizeClass: UIUserInterfaceSizeClass,
        allowLandscape: Bool,
        tent: Bool = false
    ) -> UIInterfaceOrientationMask {
        // In tent mode the outer display stands sideways, so the window must rotate with it.
        if tent { return .all }
        switch horizontalSizeClass {
        case .regular:
            return .all
        case .compact, .unspecified:
            // An unspecified class means the window has no traits yet (not on screen),
            // so fall back to the conservative phone behavior.
            return allowLandscape ? .all : .portrait
        @unknown default:
            return allowLandscape ? .all : .portrait
        }
    }
}

/// Tent mode on a foldable: the phone stands on its long edges like a roof, partly folded, and the
/// person looks at the outer display, which is then sideways. The hinge still reports `closed`
/// there, but its angle is clearly above that of a closed phone (about 0.8 rad against 0.0).
/// Opening the phone in the hand is not tent mode: iOS then moves the app to the inner display.
enum TentMode {
    /// The hinge angle in radians from which the phone is in tent mode (about 20 degrees).
    static let enterAngle: CGFloat = 0.35
    /// The angle below which a phone in tent mode leaves it. The gap to `enterAngle` keeps jitter
    /// around the threshold from flipping the state.
    static let leaveAngle: CGFloat = 0.25
    /// How long a change must hold before the app follows it.
    static let settleSeconds: TimeInterval = 0.3
    /// A screen whose short side is below this is the outer display (466 x 678 pt on iPhone Duo; the
    /// inner display is 951 x 669 pt). The short side does not change when the interface rotates,
    /// but the size class does: the sideways outer display is 678 pt wide.
    static let outerDisplayShortSide: CGFloat = 600

    static func isOuterDisplay(screenSize: CGSize) -> Bool {
        min(screenSize.width, screenSize.height) < outerDisplayShortSide
    }

    /// `wasTent` selects the threshold. A nil angle means that the hinge is unknown.
    ///
    /// The posture keeps the hinge angle from meaning tent mode on its own: closing an open phone in the
    /// hand passes the same angles on the outer display while the phone is upright, and the app would
    /// show the tent screen for a moment. So the phone enters tent mode only while it lies on its side,
    /// and it leaves as soon as it is upright again. A flat or unknown posture keeps the state it has.
    static func isTent(
        wasTent: Bool,
        onOuterDisplay: Bool,
        hingeAngle: CGFloat?,
        hingeFullyOpen: Bool,
        posture: TentPosture = .landscape
    ) -> Bool {
        guard onOuterDisplay, !hingeFullyOpen, let hingeAngle else { return false }
        switch posture {
        case .landscape: break
        case .portrait: return false
        case .other: if !wasTent { return false }
        }
        return hingeAngle >= (wasTent ? leaveAngle : enterAngle)
    }
}

/// How the phone itself is turned, for tent mode. It comes from the device orientation, not from the
/// interface orientation, because the interface stays portrait until tent mode allows it to rotate.
enum TentPosture: Equatable {
    /// On its side, as a tent stands.
    case landscape
    /// Upright or upside down, as a hand holds it.
    case portrait
    /// Face up, face down, or unknown.
    case other

    init(_ orientation: UIDeviceOrientation) {
        switch orientation {
        case .landscapeLeft, .landscapeRight: self = .landscape
        case .portrait, .portraitUpsideDown: self = .portrait
        default: self = .other
        }
    }
}

/// What the hinge probe of one window knows, and the rules for following it. It has no UIKit, so a test
/// drives it with a clock. The probe asks `evaluate` after each reading and each timer, and follows its
/// answer. A change must hold for `TentMode.settleSeconds` before the tracker commits it.
struct TentTracker {
    struct Reading: Equatable {
        let onOuterDisplay: Bool
        let hingeAngle: CGFloat?
        let hingeFullyOpen: Bool
        var posture: TentPosture = .landscape
    }

    enum Step: Equatable {
        /// Nothing to do, and no timer is needed.
        case idle
        /// A change waits to settle. Ask again at this time.
        case settling(until: TimeInterval)
        /// The new tent state, which the probe now publishes.
        case commit(Bool)
    }

    private(set) var isTent = false
    private(set) var isForeground = true
    /// True from the moment the scene comes back to the foreground until the probe gets a new hinge reading,
    /// because the device can fold in the background and the last reading can be old.
    private(set) var awaitsFreshHinge = false
    private var pending: (value: Bool, since: TimeInterval)?

    mutating func evaluate(_ reading: Reading, now: TimeInterval) -> Step {
        guard isForeground, !awaitsFreshHinge else {
            pending = nil
            return .idle
        }
        let wanted = TentMode.isTent(
            wasTent: isTent,
            onOuterDisplay: reading.onOuterDisplay,
            hingeAngle: reading.hingeAngle,
            hingeFullyOpen: reading.hingeFullyOpen,
            posture: reading.posture
        )
        guard wanted != isTent else {
            pending = nil
            return .idle
        }
        // A reading that flips back drops the wait; a new change starts a new wait.
        if let pending, pending.value == wanted {
            if now - pending.since >= TentMode.settleSeconds {
                self.pending = nil
                isTent = wanted
                return .commit(wanted)
            }
            return .settling(until: pending.since + TentMode.settleSeconds)
        }
        pending = (wanted, now)
        return .settling(until: now + TentMode.settleSeconds)
    }

    /// A background scene does not commit. The wait is dropped, and the state stays as it was, so the
    /// tent session continues when the same fold is still there.
    mutating func didEnterBackground() {
        isForeground = false
        awaitsFreshHinge = false
        pending = nil
    }

    mutating func willEnterForeground() {
        isForeground = true
        awaitsFreshHinge = true
        pending = nil
    }

    mutating func hingeUpdated() {
        awaitsFreshHinge = false
    }

    /// The window is gone. Returns true if the tent state changed.
    mutating func reset() -> Bool {
        let changed = isTent
        self = TentTracker()
        return changed
    }
}

/// The tent state of each window scene, which the scene delegate reads for the orientation mask. The key is
/// the session id of the scene, so one scene never reads or clears the state of another.
@MainActor
enum TentState {
    private static var byScene: [String: Bool] = [:]

    static func isTent(in scene: UIScene) -> Bool {
        byScene[scene.session.persistentIdentifier] ?? false
    }

    static func set(_ value: Bool, in scene: UIScene) {
        byScene[scene.session.persistentIdentifier] = value ? true : nil
    }

    static func clear(_ scene: UIScene) {
        byScene[scene.session.persistentIdentifier] = nil
    }
}
