import Foundation

/// Times shown in lists ("5 minutes ago"), from the core's milliseconds since the epoch.
enum TimeText {
    static func date(ms: UInt64) -> Date {
        Date(timeIntervalSince1970: TimeInterval(ms) / 1000)
    }

    static func relative(ms: UInt64, now: Date = Date()) -> String {
        let formatter = RelativeDateTimeFormatter()
        formatter.unitsStyle = .full
        let when = Self.date(ms: ms)
        // A clock a little ahead of the phone's still reads "now", not "in 3 seconds".
        return formatter.localizedString(for: min(when, now), relativeTo: now)
    }
}
