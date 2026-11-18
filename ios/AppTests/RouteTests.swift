import XCTest
@testable import App

/// Unit tests of the routes and the router (written, unrun: no Mac, O2).
final class RouteTests: XCTestCase {
    func testRoutesWithDifferentHostsDiffer() {
        XCTAssertNotEqual(Route.sessions(host: "a"), Route.sessions(host: "b"))
    }

    func testTerminalRoutesCarryTheirAttachTarget() {
        XCTAssertEqual(Route.terminal(host: "h", session: "0a").attachTarget, .existing(id: "0a"))
        XCTAssertEqual(Route.newSession(host: "h", name: "build").attachTarget, .new(name: "build"))
        XCTAssertEqual(Route.newSession(host: "h", name: nil).attachTarget, .new(name: nil))
        XCTAssertNil(Route.sessions(host: "h").attachTarget)
    }
}

@MainActor
final class AppRouterTests: XCTestCase {
    /// A fresh preferences domain per test, removed when the test ends.
    private func makeDefaults() -> UserDefaults {
        let suite = "router-tests-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        addTeardownBlock { defaults.removePersistentDomain(forName: suite) }
        return defaults
    }

    private func makeRouter() -> AppRouter {
        AppRouter(splashGate: SplashGate(defaults: makeDefaults()))
    }

    func testSplashShowsOnFirstOpenOnly() {
        let defaults = makeDefaults()
        let first = AppRouter(splashGate: SplashGate(defaults: defaults))
        XCTAssertTrue(first.showingSplash)
        first.splashFinished()
        XCTAssertFalse(first.showingSplash)

        let second = AppRouter(splashGate: SplashGate(defaults: defaults))
        XCTAssertFalse(second.showingSplash)
    }

    func testShowWelcomeScreenAgainFromAbout() {
        let defaults = makeDefaults()
        SplashGate(defaults: defaults).markSeen()
        let router = AppRouter(splashGate: SplashGate(defaults: defaults))
        router.open(.splash)
        XCTAssertTrue(router.showingSplash)
        XCTAssertTrue(router.path.isEmpty, "the splash is an overlay, never pushed")
    }

    func testSplashFinishedRunsTheHookOnce() {
        let router = makeRouter()
        var calls = 0
        router.onSplashFinished = { calls += 1 }
        router.splashFinished()
        router.splashFinished()
        XCTAssertEqual(calls, 1)
    }

    func testOpenPushesAndHostsPopsToRoot() {
        let router = makeRouter()
        router.open(.settings)
        router.open(.about)
        XCTAssertEqual(router.path, [.settings, .about])
        router.open(.hosts)
        XCTAssertEqual(router.path, [])
    }

    func testShowDropsRootAndSplash() {
        let router = makeRouter()
        router.show([.hosts, .splash, .sessions(host: "h")])
        XCTAssertEqual(router.path, [.sessions(host: "h")])
    }

    func testPairingFinishedOpensTheNewHost() {
        let router = makeRouter()
        router.open(.pairScan)
        router.pairingFinished(host: "h")
        XCTAssertEqual(router.path, [.sessions(host: "h")])
    }

    func testNotificationTargets() {
        let router = makeRouter()
        router.openNotification(host: "h", session: "0b", agents: false)
        XCTAssertEqual(router.path, [.sessions(host: "h"), .terminal(host: "h", session: "0b")])
        router.openNotification(host: "h", session: nil, agents: false)
        XCTAssertEqual(router.path, [.sessions(host: "h")])
        router.openNotification(host: "h", session: "0b", agents: true)
        XCTAssertEqual(router.path, [.sessions(host: "h"), .agents(host: "h")])
    }
}

final class SplashTests: XCTestCase {
    func testSeenFlagKeyAndValue() {
        let suite = "splash-tests-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let gate = SplashGate(defaults: defaults)
        XCTAssertFalse(gate.seen)
        gate.markSeen()
        XCTAssertTrue(gate.seen)
        XCTAssertEqual(SplashGate.seenKey, "splash.seen.v1")
        XCTAssertEqual(defaults.object(forKey: "splash.seen.v1") as? Bool, true)
    }

    func testTimingMatchesTheSpec() {
        XCTAssertEqual(SplashTiming.textIn, 0.9)
        XCTAssertEqual(SplashTiming.progress, 2.8)
        XCTAssertEqual(SplashTiming.total, 3.0)
        XCTAssertEqual(SplashTiming.fadeOut, 0.45)
    }

    func testNoPictureShipsUntilTheOwnerAddsIt() {
        // O9: without avatar.gif in the bundle the splash shows text only.
        XCTAssertNil(SplashArt.load(bundle: Bundle(for: SplashTests.self)))
    }

    func testUndecodableDataGivesNoPicture() {
        XCTAssertNil(SplashArt.animatedImage(from: Data([0x00, 0x01, 0x02])))
    }
}
