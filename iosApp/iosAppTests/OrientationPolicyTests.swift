import UIKit
import XCTest

final class OrientationPolicyTests: XCTestCase {
    func testCompactWindowIsPortraitOnlyByDefault() {
        XCTAssertEqual(
            OrientationPolicy.mask(horizontalSizeClass: .compact, allowLandscape: false),
            .portrait
        )
    }

    func testCompactWindowRotatesFreelyWhenLandscapeIsAllowed() {
        XCTAssertEqual(
            OrientationPolicy.mask(horizontalSizeClass: .compact, allowLandscape: true),
            .all
        )
    }

    func testRegularWindowRotatesFreelyEvenWhenLandscapeIsNotAllowed() {
        XCTAssertEqual(
            OrientationPolicy.mask(horizontalSizeClass: .regular, allowLandscape: false),
            .all
        )
    }

    func testRegularWindowRotatesFreelyWhenLandscapeIsAllowed() {
        XCTAssertEqual(
            OrientationPolicy.mask(horizontalSizeClass: .regular, allowLandscape: true),
            .all
        )
    }

    func testWindowWithoutTraitsKeepsThePhoneBehavior() {
        XCTAssertEqual(
            OrientationPolicy.mask(horizontalSizeClass: .unspecified, allowLandscape: false),
            .portrait
        )
        XCTAssertEqual(
            OrientationPolicy.mask(horizontalSizeClass: .unspecified, allowLandscape: true),
            .all
        )
    }

    func testTentModeRotatesACompactWindowEvenWhenLandscapeIsNotAllowed() {
        XCTAssertEqual(
            OrientationPolicy.mask(horizontalSizeClass: .compact, allowLandscape: false, tent: true),
            .all
        )
        XCTAssertEqual(
            OrientationPolicy.mask(horizontalSizeClass: .unspecified, allowLandscape: false, tent: true),
            .all
        )
    }

    func testWithoutTentModeThePhoneBehaviorStays() {
        XCTAssertEqual(
            OrientationPolicy.mask(horizontalSizeClass: .compact, allowLandscape: false, tent: false),
            .portrait
        )
    }
}

final class TentModeTests: XCTestCase {
    private func tent(
        wasTent: Bool = false,
        outer: Bool = true,
        angle: CGFloat?,
        fullyOpen: Bool = false
    ) -> Bool {
        TentMode.isTent(wasTent: wasTent, onOuterDisplay: outer, hingeAngle: angle, hingeFullyOpen: fullyOpen)
    }

    func testAClosedPhoneIsNotInTentMode() {
        XCTAssertFalse(tent(angle: 0.0))
        XCTAssertFalse(tent(angle: 0.1))
    }

    func testAMeasuredTentAngleOnTheOuterDisplayIsTentMode() {
        // 0.8 rad, as measured on a real iPhone Duo standing on its long edges.
        XCTAssertTrue(tent(angle: 0.8))
    }

    func testTheEnterThresholdIsInclusive() {
        XCTAssertFalse(tent(angle: TentMode.enterAngle - 0.01))
        XCTAssertTrue(tent(angle: TentMode.enterAngle))
    }

    func testATentLeavesOnlyBelowTheLowerThreshold() {
        // Jitter between the two thresholds keeps the state that it has.
        let between = (TentMode.enterAngle + TentMode.leaveAngle) / 2
        XCTAssertFalse(tent(wasTent: false, angle: between))
        XCTAssertTrue(tent(wasTent: true, angle: between))
        XCTAssertTrue(tent(wasTent: true, angle: TentMode.leaveAngle))
        XCTAssertFalse(tent(wasTent: true, angle: TentMode.leaveAngle - 0.01))
    }

    func testAnUnknownHingeIsNotTentMode() {
        XCTAssertFalse(tent(angle: nil))
        XCTAssertFalse(tent(wasTent: true, angle: nil))
    }

    func testAFullyOpenHingeIsNotTentModeWhateverTheAngle() {
        XCTAssertFalse(tent(angle: 3.1, fullyOpen: true))
        XCTAssertFalse(tent(wasTent: true, angle: 3.1, fullyOpen: true))
    }

    func testThePartiallyOpenInnerDisplayIsNotTentMode() {
        // Opening the phone in the hand moves the app to the inner display.
        XCTAssertFalse(tent(outer: false, angle: 0.8))
    }

    func testTheOuterDisplayIsRecognizedInBothOrientations() {
        XCTAssertTrue(TentMode.isOuterDisplay(screenSize: CGSize(width: 466, height: 678)))
        XCTAssertTrue(TentMode.isOuterDisplay(screenSize: CGSize(width: 678, height: 466)))
        XCTAssertFalse(TentMode.isOuterDisplay(screenSize: CGSize(width: 951, height: 669)))
        XCTAssertFalse(TentMode.isOuterDisplay(screenSize: CGSize(width: 669, height: 951)))
    }
}
