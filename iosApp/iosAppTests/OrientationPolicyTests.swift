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
}
