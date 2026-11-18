import AVFoundation
import LocalAuthentication
import XCTest
@testable import App

/// The app lock's policy and state, and the camera permission mapping (IOSPLAT; unrun: O2).
@MainActor
final class AppLockTests: XCTestCase {
    final class FakeAuthenticator: AppLockAuthenticator {
        var available = true
        var results: [AppLockResult] = []
        var asked = 0
        func canAuthenticate() -> Bool { available }
        func authenticate(reason: String) async -> AppLockResult {
            asked += 1
            return results.isEmpty ? .success : results.removeFirst()
        }
    }

    final class Clock {
        var now = Date(timeIntervalSince1970: 1_000_000)
    }

    func testPolicy() {
        let t0 = Date(timeIntervalSince1970: 1000)
        let off = AppLockPolicy.off
        XCTAssertFalse(off.locksOnLaunch)
        XCTAssertFalse(off.locksOnReturn(backgroundedAt: t0, now: t0.addingTimeInterval(3600)))

        let immediate = AppLockPolicy(enabled: true, afterSeconds: 0)
        XCTAssertTrue(immediate.locksOnLaunch)
        XCTAssertTrue(immediate.locksOnReturn(backgroundedAt: t0, now: t0))
        XCTAssertFalse(immediate.locksOnReturn(backgroundedAt: nil, now: t0))

        let oneMinute = AppLockPolicy(enabled: true, afterSeconds: 60)
        XCTAssertFalse(oneMinute.locksOnReturn(backgroundedAt: t0, now: t0.addingTimeInterval(59)))
        XCTAssertTrue(oneMinute.locksOnReturn(backgroundedAt: t0, now: t0.addingTimeInterval(60)))
        XCTAssertTrue(oneMinute.locksOnReturn(backgroundedAt: t0, now: t0.addingTimeInterval(-5)),
                      "a clock that went backwards locks")
    }

    func testTimeoutLabels() {
        XCTAssertEqual(AppLockPolicy.timeouts.map(AppLockPolicy.label(forTimeout:)),
                       ["Immediately", "After 1 minute", "After 5 minutes", "After 15 minutes"])
    }

    func testLockedOnLaunchAndUnlocks() async {
        let auth = FakeAuthenticator()
        let lock = AppLock(policy: AppLockPolicy(enabled: true, afterSeconds: 60), authenticator: auth)
        XCTAssertTrue(lock.locked)
        await lock.unlock()
        XCTAssertFalse(lock.locked)
        XCTAssertEqual(auth.asked, 1)
        await lock.unlock()
        XCTAssertEqual(auth.asked, 1, "no prompt when not locked")
    }

    func testBackgroundTimeout() {
        let clock = Clock()
        let lock = AppLock(policy: AppLockPolicy(enabled: true, afterSeconds: 300),
                           authenticator: FakeAuthenticator(), now: { clock.now })
        lock.update(policy: AppLockPolicy(enabled: false, afterSeconds: 300))
        XCTAssertFalse(lock.locked, "turning the lock off unlocks")
        lock.update(policy: AppLockPolicy(enabled: true, afterSeconds: 300))
        XCTAssertFalse(lock.locked, "turning it on does not lock the running session")

        lock.didEnterBackground()
        clock.now += 299
        lock.willEnterForeground()
        XCTAssertFalse(lock.locked)

        lock.didEnterBackground()
        clock.now += 300
        lock.willEnterForeground()
        XCTAssertTrue(lock.locked)
    }

    func testFailedAndCancelledStayLocked() async {
        let auth = FakeAuthenticator()
        auth.results = [.failed("Not recognised. Try again."), .cancelled]
        let lock = AppLock(policy: AppLockPolicy(enabled: true, afterSeconds: 0), authenticator: auth)
        await lock.unlock()
        XCTAssertTrue(lock.locked)
        XCTAssertEqual(lock.message, "Not recognised. Try again.")
        await lock.unlock()
        XCTAssertTrue(lock.locked)
        XCTAssertNil(lock.message)
    }

    func testNoPasscodeOpensWithANote() async {
        let auth = FakeAuthenticator()
        auth.results = [.unavailable("Set a passcode on this phone to use app lock.")]
        let lock = AppLock(policy: AppLockPolicy(enabled: true, afterSeconds: 0), authenticator: auth)
        await lock.unlock()
        XCTAssertFalse(lock.locked)
        XCTAssertNotNil(lock.message)
    }

    func testConfirmEnable() async {
        let auth = FakeAuthenticator()
        auth.available = false
        let lock = AppLock(policy: .off, authenticator: auth)
        let (refused, why) = await lock.confirmEnable()
        XCTAssertFalse(refused)
        XCTAssertNotNil(why)
        XCTAssertEqual(auth.asked, 0)
        auth.available = true
        let (ok, _) = await lock.confirmEnable()
        XCTAssertTrue(ok)
    }

    func testLAErrorMapping() {
        func mapped(_ code: LAError.Code) -> AppLockResult? {
            DeviceOwnerAuthenticator.map(NSError(domain: LAError.errorDomain, code: code.rawValue))
        }
        XCTAssertEqual(mapped(.userCancel), .cancelled)
        XCTAssertEqual(mapped(.systemCancel), .cancelled)
        if case .unavailable = mapped(.passcodeNotSet) {} else { XCTFail() }
        if case .failed = mapped(.authenticationFailed) {} else { XCTFail() }
        XCTAssertNil(DeviceOwnerAuthenticator.map(NSError(domain: "other", code: 1)))
    }

    func testCameraPermissionMapping() {
        XCTAssertEqual(CameraPermission.from(.authorized), .authorized)
        XCTAssertEqual(CameraPermission.from(.denied), .denied)
        XCTAssertEqual(CameraPermission.from(.restricted), .restricted)
        XCTAssertEqual(CameraPermission.from(.notDetermined), .notDetermined)
        XCTAssertNil(CameraPermission.authorized.refusal)
        XCTAssertNotNil(CameraPermission.denied.refusal)
        XCTAssertNotNil(CameraPermission.unavailable.refusal)
    }
}
