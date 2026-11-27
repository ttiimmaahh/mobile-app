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
    static func isTent(
        wasTent: Bool,
        onOuterDisplay: Bool,
        hingeAngle: CGFloat?,
        hingeFullyOpen: Bool
    ) -> Bool {
        guard onOuterDisplay, !hingeFullyOpen, let hingeAngle else { return false }
        return hingeAngle >= (wasTent ? leaveAngle : enterAngle)
    }
}

/// The tent state that the window probe decided. The scene delegate reads it for the orientation mask.
@MainActor
final class TentState {
    static let shared = TentState()
    var isTent = false
}
