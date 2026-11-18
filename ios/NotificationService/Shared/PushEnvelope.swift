import Foundation

// Pure push handling shared by the Notification Service Extension, the app (missed alerts,
// notification taps) and the PushTests target. Nothing in Shared/ links the Rust libraries:
// the extension and the app adapt the generated types to these (mobile.md 8.3, 19.7).

/// The relay's APNs envelope (mobile.md 18.5):
/// `{"aps":{"alert":{"loc-key":"PUSH_PLACEHOLDER"},"mutable-content":1,"sound":"default"},"h":"<base64url>"}`.
enum PushEnvelope {
    /// The member that carries the sealed payload, base64url without padding.
    static let fieldKey = "h"

    /// An APNs payload is at most 4096 bytes, so a longer field cannot come from the relay.
    static let maxFieldLength = 4096

    /// The `h` member when it is a non-empty base64url string of a plausible length; nil for
    /// anything else (missing, another type, padding, other characters, too long).
    static func field(from userInfo: [AnyHashable: Any]) -> String? {
        guard let value = userInfo[AnyHashable(fieldKey)] as? String else { return nil }
        return validated(value)
    }

    static func validated(_ value: String) -> String? {
        let bytes = value.utf8
        guard !bytes.isEmpty, bytes.count <= maxFieldLength else { return nil }
        guard bytes.allSatisfy(isBase64URL) else { return nil }
        return value
    }

    private static func isBase64URL(_ byte: UInt8) -> Bool {
        switch byte {
        case UInt8(ascii: "A")...UInt8(ascii: "Z"),
             UInt8(ascii: "a")...UInt8(ascii: "z"),
             UInt8(ascii: "0")...UInt8(ascii: "9"),
             UInt8(ascii: "-"), UInt8(ascii: "_"):
            return true
        default:
            return false
        }
    }
}

/// The opened push's fields (a copy of `NotificationContent` of 11.3, so this file does not
/// depend on the generated bindings).
struct PushFields: Equatable, Sendable {
    var host: String
    var hostName: String
    var kind: String
    var headline: String
    var session: String?
    var title: String
    var eventId: String
    var collapse: String?
}

/// `PushOpen` of 11.3 without the binding types.
enum OpenOutcome: Equatable, Sendable {
    case notification(PushFields)
    case duplicate
    case stale
    case unreadable
}

/// Extract, decode and open. `decode` is `decodeField(h:)` and `open` wraps `openPush` of
/// MobilePush in the extension; tests pass fakes. Every failure before `open` is
/// `.unreadable`, which keeps the placeholder (8.3).
struct PushPipeline {
    var decode: (String) -> Data?
    var open: (Data) -> OpenOutcome

    func run(userInfo: [AnyHashable: Any]) -> OpenOutcome {
        run(field: PushEnvelope.field(from: userInfo))
    }

    func run(field: String?) -> OpenOutcome {
        guard let field, let payload = decode(field), !payload.isEmpty else { return .unreadable }
        return open(payload)
    }
}

enum PushClock {
    /// Milliseconds since the epoch, as `open_push` takes them.
    static func nowMs(_ date: Date = Date()) -> UInt64 {
        let ms = date.timeIntervalSince1970 * 1000
        return ms > 0 ? UInt64(ms) : 0
    }
}
