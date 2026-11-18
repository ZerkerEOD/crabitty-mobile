/// Navigation routes, the same destinations as the Android app (mobile.md 5). `host` is the
/// daemon key id (32 lowercase hex), `session` the session id in hex (11.1). The owning
/// package of each destination is named; `RouteDestination` maps each case to its screen
/// and `Seams` names the screens of the other packages.
///
/// `.splash` and `.hosts` are never pushed: `AppRouter.open` shows the splash as an overlay
/// and pops to the host list (the root) instead.
enum Route: Hashable {
    case splash                                   // 5.1, IOSAPP
    case hosts                                    // 5.2, IOSAPP
    case pairScan                                 // 5.3, IOSPLAT
    case pairPaste                                // 5.3, IOSPLAT
    case pairShortCode                            // 5.3, IOSPLAT
    case sessions(host: String)                   // 5.4, IOSAPP
    case terminal(host: String, session: String)  // 5.5, IOSTERM: attach to an existing session
    case newSession(host: String, name: String?)  // 5.4 "New session", IOSTERM: attach `.new(name:)`
    case agents(host: String)                     // 5.6, IOSAGENTS
    case settings                                 // 5.8, IOSAPP
    case about                                    // 5.8, IOSAPP

    /// The attach target of a terminal route (`nil` for every other route).
    var attachTarget: AttachTarget? {
        switch self {
        case .terminal(_, let session):
            return .existing(id: session)
        case .newSession(_, let name):
            return .new(name: name)
        default:
            return nil
        }
    }
}
