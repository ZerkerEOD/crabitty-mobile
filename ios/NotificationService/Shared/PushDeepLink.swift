import Foundation

/// Where a tapped notification leads (mobile.md 5.7): the session named in it, or the host's
/// session list when it names none (or the session is gone; the app decides that), or the
/// Agents screen for `plugin:agents/*` kinds. Carried in the delivered notification's
/// `userInfo` under `userInfoKey`; the sealed `h` is not kept there.
struct PushDeepLink: Equatable, Sendable {
    enum Target: Equatable, Sendable {
        case sessions(host: String)
        case session(host: String, name: String)
        case agents(host: String)
    }

    static let userInfoKey = "link"
    static let agentsKindPrefix = "plugin:agents/"
    static let maxSessionLength = 256
    static let maxKindLength = 128

    let host: String
    /// The terminal session's name, or for `plugin:agents/*` kinds the agent session id
    /// (`<agent>:<id>`; `NotificationContent.session`, 11.3).
    let session: String?
    let kind: String

    /// Nil unless `host` is a daemon key id (32 lower-case hex digits, 11.1) and the other
    /// fields are within bounds. An empty session name counts as none.
    init?(host: String, session: String?, kind: String) {
        guard PushDeepLink.isHostID(host) else { return nil }
        guard kind.utf8.count <= PushDeepLink.maxKindLength else { return nil }
        let session = (session?.isEmpty ?? true) ? nil : session
        if let session, session.utf8.count > PushDeepLink.maxSessionLength { return nil }
        self.host = host
        self.session = session
        self.kind = kind
    }

    init?(fields: PushFields) {
        self.init(host: fields.host, session: fields.session, kind: fields.kind)
    }

    /// Reads the link back from a delivered notification's `userInfo`.
    init?(userInfo: [AnyHashable: Any]) {
        guard let entry = userInfo[AnyHashable(PushDeepLink.userInfoKey)] as? [String: Any],
              (entry["v"] as? Int) == 1,
              let host = entry["host"] as? String,
              let kind = entry["kind"] as? String
        else { return nil }
        self.init(host: host, session: entry["session"] as? String, kind: kind)
    }

    var userInfo: [AnyHashable: Any] {
        var entry: [String: Any] = ["v": 1, "host": host, "kind": kind]
        if let session { entry["session"] = session }
        return [AnyHashable(PushDeepLink.userInfoKey): entry]
    }

    var target: Target {
        if kind.hasPrefix(PushDeepLink.agentsKindPrefix) { return .agents(host: host) }
        if let session { return .session(host: host, name: session) }
        return .sessions(host: host)
    }

    static func isHostID(_ value: String) -> Bool {
        let bytes = value.utf8
        return bytes.count == 32 && bytes.allSatisfy { byte in
            (UInt8(ascii: "0")...UInt8(ascii: "9")).contains(byte)
                || (UInt8(ascii: "a")...UInt8(ascii: "f")).contains(byte)
        }
    }
}
