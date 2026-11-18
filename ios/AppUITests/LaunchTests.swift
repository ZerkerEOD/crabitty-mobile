import XCTest

/// UI test target (written, unrun: no Mac, O2). The XCUITest of splash, pairing by paste and
/// attach (mobile.md 20.3) goes here.
final class LaunchTests: XCTestCase {
    func testLaunches() {
        let app = XCUIApplication()
        app.launch()
        XCTAssertEqual(app.state, .runningForeground)
    }
}
