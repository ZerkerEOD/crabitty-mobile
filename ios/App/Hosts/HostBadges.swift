import Foundation

/// What a host row shows besides the name (mobile.md 5.2): a route badge, the role and the
/// warnings. Pure, so it is tested without a core.
struct HostBadges: Equatable {
    enum RouteBadge: Equatable {
        case direct
        case hosted
        case both

        var text: String {
            switch self {
            case .direct: return "Direct"
            case .hosted: return "Hosted"
            case .both: return "Direct and hosted"
            }
        }
    }

    enum Warning: Equatable {
        case keyChanged
        case hostedExpired
        case notificationsNotSetUp(reason: String?)
        case revoked

        var text: String {
            switch self {
            case .keyChanged: return "Key changed"
            case .hostedExpired: return "Hosted route expired"
            case .notificationsNotSetUp: return "Notifications not set up"
            case .revoked: return "Removed by the host"
            }
        }

        /// The longer sentence for VoiceOver and the row's detail.
        var detail: String {
            switch self {
            case .keyChanged:
                return UserMessage.keyChanged
            case .hostedExpired:
                return "The hosted route's ticket expired: the host cannot be reached through the hosted channel until it is renewed."
            case .notificationsNotSetUp(let reason):
                if let reason, !reason.isEmpty {
                    return "Notifications are not set up: \(reason)"
                }
                return "Notifications are not set up for this host."
            case .revoked:
                return "This phone was removed from the host's devices. Pair it again to reconnect."
            }
        }
    }

    let route: RouteBadge?
    let role: DeviceRole
    let warnings: [Warning]

    static func make(host: HostSummary, alert: HostAlert?, nowMs: UInt64) -> HostBadges {
        let route: RouteBadge?
        switch (!host.endpoints.isEmpty, host.hosted) {
        case (true, true): route = .both
        case (true, false): route = .direct
        case (false, true): route = .hosted
        case (false, false): route = nil
        }

        var warnings: [Warning] = []
        if host.keyChanged || alert == .keyChanged {
            warnings.append(.keyChanged)
        }
        if alert == .revoked {
            warnings.append(.revoked)
        }
        let ticketGone = host.ticketExpiresMs.map { $0 <= nowMs } ?? false
        if host.hosted && (ticketGone || alert == .ticketExpired) {
            warnings.append(.hostedExpired)
        }
        if case .failed(let reason) = host.push {
            warnings.append(.notificationsNotSetUp(reason: reason))
        } else if case .pushFailed(let reason)? = alert, host.push != .off {
            warnings.append(.notificationsNotSetUp(reason: reason))
        }
        return HostBadges(route: route, role: host.role, warnings: warnings)
    }

    static func roleText(_ role: DeviceRole) -> String {
        switch role {
        case .readOnly: return "View only"
        case .readWrite: return "Full access"
        case .admin: return "Admin"
        }
    }

    static func nowMs(_ date: Date = Date()) -> UInt64 {
        UInt64(max(0, date.timeIntervalSince1970 * 1000))
    }
}
