import Foundation

/// The splash's seen-once flag (mobile.md 5.1): a platform preference, key `splash.seen.v1`,
/// value true, written when the splash ends. Not a secret and not in the state directory, so
/// the splash shows before the core starts; a reinstall clears it.
struct SplashGate {
    static let seenKey = "splash.seen.v1"

    private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    var seen: Bool {
        defaults.bool(forKey: Self.seenKey)
    }

    func markSeen() {
        defaults.set(true, forKey: Self.seenKey)
    }
}

/// The splash's timing (5.1), in one place.
enum SplashTiming {
    /// The text block fades and rises in over this time.
    static let textIn: Double = 0.9
    /// The bottom progress bar fills over this time.
    static let progress: Double = 2.8
    /// The splash ends by itself after this time (or earlier on a tap).
    static let total: Double = 3.0
    /// The fade to the host list (`AppRouter.splashFinished`).
    static let fadeOut: Double = 0.45
}
