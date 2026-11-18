import Foundation
import LocalAuthentication

/// The outcome of one unlock attempt.
enum AppLockResult: Equatable {
    case success
    case cancelled
    /// The device cannot authenticate its owner (no passcode set): the lock cannot be enforced.
    case unavailable(String)
    case failed(String)
}

/// Authenticates the device owner. The real one uses `LAContext`; tests use a fake.
protocol AppLockAuthenticator {
    /// Whether biometrics or the passcode can be asked for now.
    func canAuthenticate() -> Bool
    func authenticate(reason: String) async -> AppLockResult
}

/// `LAContext` with `.deviceOwnerAuthentication`: Face ID or Touch ID, falling back to the
/// device passcode (mobile.md 5.8 "biometrics or the device passcode"). A fresh context per
/// attempt, so an earlier success is never reused.
struct DeviceOwnerAuthenticator: AppLockAuthenticator {
    func canAuthenticate() -> Bool {
        var error: NSError?
        return LAContext().canEvaluatePolicy(.deviceOwnerAuthentication, error: &error)
    }

    func authenticate(reason: String) async -> AppLockResult {
        let context = LAContext()
        var error: NSError?
        guard context.canEvaluatePolicy(.deviceOwnerAuthentication, error: &error) else {
            return Self.map(error) ?? .unavailable("Set a passcode on this phone to use app lock.")
        }
        do {
            let ok = try await context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: reason)
            return ok ? .success : .failed("Not unlocked. Try again.")
        } catch {
            return Self.map(error as NSError) ?? .failed("Not unlocked. Try again.")
        }
    }

    /// `LAError` codes to results (pure).
    static func map(_ error: NSError?) -> AppLockResult? {
        guard let error, error.domain == LAError.errorDomain else { return nil }
        switch LAError.Code(rawValue: error.code) {
        case .userCancel?, .appCancel?, .systemCancel?, .userFallback?:
            return .cancelled
        case .passcodeNotSet?:
            return .unavailable("Set a passcode on this phone to use app lock.")
        case .biometryLockout?:
            return .failed("Face ID or Touch ID is locked. Unlock the phone with its passcode, then try again.")
        case .authenticationFailed?:
            return .failed("Not recognised. Try again.")
        default:
            return .failed("Not unlocked. Try again.")
        }
    }
}

/// The app lock (mobile.md 5.8, 15.2 P1): locked on open and after the background timeout
/// when the setting is on. `AppModel` owns the one instance, applies `.appLockGate(_:)`
/// (AppLockView.swift) to the root view, which drives it from the scene phase, reads the
/// policy from `MobileCore.settings()` once the core started (`applyLaunchPolicy`), and the
/// settings screen updates it (`update(policy:)`, `confirmEnable()`).
@MainActor
final class AppLock: ObservableObject {
    @Published private(set) var locked: Bool
    @Published private(set) var authenticating = false
    /// A plain sentence after a failed attempt.
    @Published private(set) var message: String?

    private var policy: AppLockPolicy
    private var backgroundedAt: Date?
    private let authenticator: AppLockAuthenticator
    private let now: () -> Date

    static let reason = "Unlock to see your hosts and sessions."

    init(policy: AppLockPolicy,
         authenticator: AppLockAuthenticator = DeviceOwnerAuthenticator(),
         now: @escaping () -> Date = { Date() }) {
        self.policy = policy
        self.authenticator = authenticator
        self.now = now
        self.locked = policy.locksOnLaunch
    }

    /// The setting changed. Turning it off unlocks; turning it on does not lock the
    /// running session (it applies from the next background or launch).
    func update(policy: AppLockPolicy) {
        self.policy = policy
        if !policy.enabled {
            locked = false
            message = nil
        }
    }

    /// The policy read once the core has started (its settings arrive after launch): locks
    /// now when the policy locks on launch. Nothing private is on screen before the core runs.
    func applyLaunchPolicy(_ policy: AppLockPolicy) {
        self.policy = policy
        if policy.locksOnLaunch { locked = true }
    }

    func didEnterBackground() {
        if backgroundedAt == nil { backgroundedAt = now() }
    }

    func willEnterForeground() {
        if policy.locksOnReturn(backgroundedAt: backgroundedAt, now: now()) { locked = true }
        backgroundedAt = nil
    }

    /// Asks for Face ID, Touch ID or the passcode. On a phone without a passcode the lock
    /// cannot be enforced: it opens and says so.
    func unlock() async {
        guard locked, !authenticating else { return }
        authenticating = true
        defer { authenticating = false }
        switch await authenticator.authenticate(reason: Self.reason) {
        case .success:
            locked = false
            message = nil
        case .cancelled:
            message = nil
        case .unavailable(let text):
            locked = false
            message = text
        case .failed(let text):
            message = text
        }
    }

    /// Before settings turns the lock on: proves the owner can unlock, so nobody locks
    /// themselves out. Returns whether to turn it on, with a sentence when not.
    func confirmEnable() async -> (Bool, String?) {
        guard authenticator.canAuthenticate() else {
            return (false, "Set a passcode on this phone to use app lock.")
        }
        switch await authenticator.authenticate(reason: "Confirm to turn on app lock.") {
        case .success: return (true, nil)
        case .cancelled: return (false, nil)
        case .unavailable(let text), .failed(let text): return (false, text)
        }
    }
}
