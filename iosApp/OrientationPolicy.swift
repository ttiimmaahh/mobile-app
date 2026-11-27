import UIKit

/// Which interface orientations a phone-app window may use. Decided per window by its
/// horizontal size class, not per device: a compact window (any normal iPhone, the outer
/// display of a foldable) follows the "allow landscape" setting, and a regular window
/// (the inner display of a foldable, an iPad) always rotates freely.
enum OrientationPolicy {
    static func mask(
        horizontalSizeClass: UIUserInterfaceSizeClass,
        allowLandscape: Bool
    ) -> UIInterfaceOrientationMask {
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
