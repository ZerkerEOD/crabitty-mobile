/// Navigation routes (stubs, MSKEL), the same destinations as the Android app. IOSAPP wires
/// them into a NavigationStack; the owning package of each destination is named. `host` is
/// the daemon key id (32 lowercase hex), `session` the session id in hex (mobile.md 11.1).
enum Route: Hashable {
    case splash                                   // 5.1, IOSAPP
    case hosts                                    // 5.2, IOSAPP
    case pairScan                                 // 5.3, IOSPLAT
    case pairPaste                                // 5.3, IOSPLAT
    case pairShortCode                            // 5.3, IOSPLAT
    case sessions(host: String)                   // 5.4, IOSAPP
    case terminal(host: String, session: String)  // 5.5, IOSTERM
    case agents(host: String)                     // 5.6, IOSAGENTS
    case settings                                 // 5.8, IOSAPP
    case about                                    // 5.8, IOSAPP
}
