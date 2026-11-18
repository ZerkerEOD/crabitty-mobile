import XCTest
@testable import App

/// Unit test target (written, unrun: no Mac, O2). IOSAPP adds view-model tests here.
final class RouteTests: XCTestCase {
    func testRoutesWithDifferentHostsDiffer() {
        XCTAssertNotEqual(Route.sessions(host: "a"), Route.sessions(host: "b"))
    }
}
