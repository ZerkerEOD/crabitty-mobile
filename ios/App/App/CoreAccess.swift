/// The parts of `MobileCore` each IOSAPP view model uses (mobile.md 11.2), so the view models
/// are tested with small fakes. `MobileCore` (generated) already has every method with these
/// exact signatures, so its conformances are empty.

protocol HostsCore: AnyObject {
    func hosts() -> [HostSummary]
    func setHostLabel(id: String, label: String?) throws
    func setRoutePref(id: String, pref: RoutePref) throws
    func setHostPush(host: String, on: Bool) throws
    func forgetHost(id: String, tellHost: Bool) async throws
}

protocol SessionsCore: AnyObject {
    func host(id: String) -> HostSummary?
    func sessions(host: String) async throws -> [SessionSummary]
    /// "Remove host" of a host that no longer knows this device.
    func forgetHost(id: String, tellHost: Bool) async throws
}

protocol SettingsCore: AnyObject {
    func settings() -> Settings
    func updateSettings(settings: Settings) throws
    func setRelayUrl(url: String?) async throws
    func setSyncUrl(url: String?) async throws
    func themes() -> [ThemeInfo]
    func syncInfo() -> SyncInfo
    func syncJoin(uri: String) async throws -> SyncInfo
    func syncNow() async throws -> SyncInfo
    func syncLeave() throws
    func deviceFingerprint() throws -> String
    func deviceHardware() -> HardwareLevel
    func forgetEverything() async throws
}

protocol DiagnosticsCore: AnyObject {
    func diagnostics() -> String
}

extension MobileCore: HostsCore {}
extension MobileCore: SessionsCore {}
extension MobileCore: SettingsCore {}
extension MobileCore: DiagnosticsCore {}
