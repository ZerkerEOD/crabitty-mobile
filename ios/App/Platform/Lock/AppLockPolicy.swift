import Foundation

/// When the app lock applies (mobile.md 5.8, 15.2 P1). Pure (tested).
///
/// - Off by default; when on, the app is locked on open and after it has been in the
///   background for at least the timeout (immediately, 1, 5 or 15 minutes).
/// - A clock that went backwards locks (the safe answer).
struct AppLockPolicy: Equatable {
    var enabled: Bool
    var afterSeconds: UInt32

    /// The timeouts settings offers (seconds).
    static let timeouts: [UInt32] = [0, 60, 300, 900]

    static let off = AppLockPolicy(enabled: false, afterSeconds: 0)

    /// From the core's settings (`Settings.appLock`, `Settings.appLockAfterS`).
    init(enabled: Bool, afterSeconds: UInt32) {
        self.enabled = enabled
        self.afterSeconds = afterSeconds
    }

    /// Locked when the app starts.
    var locksOnLaunch: Bool { enabled }

    /// Whether returning to the foreground at `now`, after going to the background at
    /// `backgroundedAt`, locks the app.
    func locksOnReturn(backgroundedAt: Date?, now: Date) -> Bool {
        guard enabled, let backgroundedAt else { return false }
        let elapsed = now.timeIntervalSince(backgroundedAt)
        if elapsed < 0 { return true }
        return elapsed >= TimeInterval(afterSeconds)
    }

    /// The label of a timeout in settings.
    static func label(forTimeout seconds: UInt32) -> String {
        switch seconds {
        case 0: return "Immediately"
        case 60: return "After 1 minute"
        default:
            if seconds % 60 == 0 { return "After \(seconds / 60) minutes" }
            return "After \(seconds) seconds"
        }
    }
}
