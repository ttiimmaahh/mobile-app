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
        XCTAssertFalse(tent(angle: 0.349))
        XCTAssertTrue(tent(angle: 0.35))
    }

    func testATentLeavesOnlyBelowTheLowerThreshold() {
        // Jitter between the two thresholds keeps the state that it has.
        let between = 0.30
        XCTAssertFalse(tent(wasTent: false, angle: between))
        XCTAssertTrue(tent(wasTent: true, angle: between))
        XCTAssertTrue(tent(wasTent: true, angle: 0.25))
        XCTAssertFalse(tent(wasTent: true, angle: 0.249))
    }

    func testAnUprightPhoneNeverEntersTentMode() {
        // Closing an open phone in the hand passes the tent angles while it is upright.
        XCTAssertFalse(TentMode.isTent(
            wasTent: false, onOuterDisplay: true, hingeAngle: 0.8, hingeFullyOpen: false, posture: .portrait
        ))
    }

    func testAPhoneOnItsSideEntersTentMode() {
        XCTAssertTrue(TentMode.isTent(
            wasTent: false, onOuterDisplay: true, hingeAngle: 0.8, hingeFullyOpen: false, posture: .landscape
        ))
    }

    func testATentLeavesWhenThePhoneIsUprightAgain() {
        XCTAssertFalse(TentMode.isTent(
            wasTent: true, onOuterDisplay: true, hingeAngle: 0.8, hingeFullyOpen: false, posture: .portrait
        ))
    }

    func testAFlatOrUnknownPostureKeepsTheStateItHas() {
        XCTAssertTrue(TentMode.isTent(
            wasTent: true, onOuterDisplay: true, hingeAngle: 0.8, hingeFullyOpen: false, posture: .other
        ))
        XCTAssertFalse(TentMode.isTent(
            wasTent: false, onOuterDisplay: true, hingeAngle: 0.8, hingeFullyOpen: false, posture: .other
        ))
    }

    func testTheDeviceOrientationMapsToThePosture() {
        XCTAssertEqual(TentPosture(.landscapeLeft), .landscape)
        XCTAssertEqual(TentPosture(.landscapeRight), .landscape)
        XCTAssertEqual(TentPosture(.portrait), .portrait)
        XCTAssertEqual(TentPosture(.portraitUpsideDown), .portrait)
        XCTAssertEqual(TentPosture(.faceUp), .other)
        XCTAssertEqual(TentPosture(.unknown), .other)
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

/// The wait before a change counts (0.3 s), its cancellation, and the rules for a scene in the background.
final class TentTrackerTests: XCTestCase {
    private let tentReading = TentTracker.Reading(onOuterDisplay: true, hingeAngle: 0.8, hingeFullyOpen: false)
    private let closedReading = TentTracker.Reading(onOuterDisplay: true, hingeAngle: 0.0, hingeFullyOpen: false)
    private let uprightTentAngleReading = TentTracker.Reading(
        onOuterDisplay: true, hingeAngle: 0.8, hingeFullyOpen: false, posture: .portrait
    )

    func testClosingAnOpenPhoneUprightNeverStartsTentMode() {
        var tracker = TentTracker()
        XCTAssertEqual(tracker.evaluate(uprightTentAngleReading, now: 0), .idle)
        XCTAssertEqual(tracker.evaluate(uprightTentAngleReading, now: 1), .idle)
        XCTAssertFalse(tracker.isTent)
    }

    func testAChangeCommitsOnlyAfterItHeldForTheWait() {
        var tracker = TentTracker()

        XCTAssertEqual(tracker.evaluate(tentReading, now: 10.0), .settling(until: 10.3))
        XCTAssertEqual(tracker.evaluate(tentReading, now: 10.2), .settling(until: 10.3))
        XCTAssertFalse(tracker.isTent)
        XCTAssertEqual(tracker.evaluate(tentReading, now: 10.3), .commit(true))
        XCTAssertTrue(tracker.isTent)
        XCTAssertEqual(tracker.evaluate(tentReading, now: 10.4), .idle)
    }

    func testAReadingThatFlipsBackCancelsTheWaitAndTheNextChangeStartsANewOne() {
        var tracker = TentTracker()

        XCTAssertEqual(tracker.evaluate(tentReading, now: 10.0), .settling(until: 10.3))
        // The hinge jitters back to closed before the wait is over.
        XCTAssertEqual(tracker.evaluate(closedReading, now: 10.2), .idle)
        // The change comes again. The wait starts from here, not from 10.0, so 10.3 does not commit.
        XCTAssertEqual(tracker.evaluate(tentReading, now: 10.25), .settling(until: 10.55))
        XCTAssertEqual(tracker.evaluate(tentReading, now: 10.3), .settling(until: 10.55))
        XCTAssertFalse(tracker.isTent)
        XCTAssertEqual(tracker.evaluate(tentReading, now: 10.55), .commit(true))
    }

    func testLeavingTentModeWaitsToo() {
        var tracker = TentTracker()
        _ = tracker.evaluate(tentReading, now: 0.0)
        XCTAssertEqual(tracker.evaluate(tentReading, now: 0.3), .commit(true))

        XCTAssertEqual(tracker.evaluate(closedReading, now: 5.0), .settling(until: 5.3))
        XCTAssertTrue(tracker.isTent)
        XCTAssertEqual(tracker.evaluate(closedReading, now: 5.5), .commit(false))
    }

    func testTheBackgroundDropsTheWaitAndCommitsNothing() {
        var tracker = TentTracker()
        XCTAssertEqual(tracker.evaluate(tentReading, now: 10.0), .settling(until: 10.3))

        tracker.didEnterBackground()

        XCTAssertEqual(tracker.evaluate(tentReading, now: 10.4), .idle)
        XCTAssertFalse(tracker.isTent)
    }

    func testABackgroundSceneKeepsItsTentStateSoTheSameSessionContinues() {
        var tracker = TentTracker()
        _ = tracker.evaluate(tentReading, now: 0.0)
        _ = tracker.evaluate(tentReading, now: 0.3)
        XCTAssertTrue(tracker.isTent)

        tracker.didEnterBackground()
        // Nothing changes in the background, even if a reading says that the device is flat.
        XCTAssertEqual(tracker.evaluate(closedReading, now: 100.0), .idle)
        XCTAssertTrue(tracker.isTent)

        tracker.willEnterForeground()
        tracker.hingeUpdated()
        // The fold is still there, so there is no change and the state stays.
        XCTAssertEqual(tracker.evaluate(tentReading, now: 101.0), .idle)
        XCTAssertTrue(tracker.isTent)
    }

    func testTheForegroundWaitsForAFreshHingeReadingBeforeItCommits() {
        var tracker = TentTracker()
        _ = tracker.evaluate(tentReading, now: 0.0)
        _ = tracker.evaluate(tentReading, now: 0.3)
        tracker.didEnterBackground()
        tracker.willEnterForeground()

        // The old reading says closed, but it can be from before the fold: nothing happens yet.
        XCTAssertEqual(tracker.evaluate(closedReading, now: 50.0), .idle)
        XCTAssertTrue(tracker.isTent)

        tracker.hingeUpdated()
        XCTAssertEqual(tracker.evaluate(closedReading, now: 50.1), .settling(until: 50.4))
        XCTAssertEqual(tracker.evaluate(closedReading, now: 50.5), .commit(false))
    }

    func testAWindowThatLeavesResetsTheState() {
        var tracker = TentTracker()
        _ = tracker.evaluate(tentReading, now: 0.0)
        _ = tracker.evaluate(tentReading, now: 0.3)

        XCTAssertTrue(tracker.reset())
        XCTAssertFalse(tracker.isTent)
        XCTAssertFalse(tracker.reset())
    }
}
