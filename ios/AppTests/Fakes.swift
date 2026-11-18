import Foundation
@testable import App

/// Records and fixtures shared by the view-model tests (written, unrun: no Mac, O2).
enum Fixtures {
    static func host(
        id: String = "0123456789abcdef0123456789abcdef",
        name: String = "workstation",
        label: String? = nil,
        role: DeviceRole = .readWrite,
        endpoints: [String] = ["192.0.2.10:7443"],
        hosted: Bool = false,
        routePref: RoutePref = .auto,
        ticketExpiresMs: UInt64? = nil,
        keyChanged: Bool = false,
        push: PushState = .off,
        lastConnectedMs: UInt64? = nil
    ) -> HostSummary {
        HostSummary(
            id: id,
            name: name,
            label: label,
            fingerprint: "SHA256:AAAAAAAAAAAAAAAAAAAAAA",
            role: role,
            endpoints: endpoints,
            hosted: hosted,
            routePref: routePref,
            ticketExpiresMs: ticketExpiresMs,
            keyChanged: keyChanged,
            rotating: false,
            push: push,
            lastConnectedMs: lastConnectedMs
        )
    }

    static func session(
        id: String = "01",
        name: String = "main",
        tabs: UInt32 = 1,
        panes: UInt32 = 1,
        clients: UInt32 = 0,
        createdMs: UInt64 = 1_000,
        lastAttachedMs: UInt64? = nil
    ) -> SessionSummary {
        SessionSummary(
            id: id,
            name: name,
            tabs: tabs,
            panes: panes,
            cols: 80,
            rows: 24,
            clients: clients,
            createdMs: createdMs,
            lastAttachedMs: lastAttachedMs,
            dormant: false,
            tmux: false
        )
    }

    static func syncInfo(joined: Bool = false, themes: UInt32 = 0, lastRoundMs: UInt64? = nil, error: String? = nil) -> SyncInfo {
        SyncInfo(joined: joined, lastRoundMs: lastRoundMs, themes: themes, error: error)
    }
}

final class FakeHostsCore: HostsCore {
    var list: [HostSummary]
    var failure: CoreError?
    private(set) var labels: [(String, String?)] = []
    private(set) var routes: [(String, RoutePref)] = []
    private(set) var pushes: [(String, Bool)] = []
    private(set) var forgotten: [(String, Bool)] = []

    init(_ list: [HostSummary]) {
        self.list = list
    }

    func hosts() -> [HostSummary] { list }

    func setHostLabel(id: String, label: String?) throws {
        if let failure { throw failure }
        labels.append((id, label))
        list = list.map { host in
            var copy = host
            if host.id == id { copy.label = label }
            return copy
        }
    }

    func setRoutePref(id: String, pref: RoutePref) throws {
        if let failure { throw failure }
        routes.append((id, pref))
    }

    func setHostPush(host: String, on: Bool) throws {
        if let failure { throw failure }
        pushes.append((host, on))
    }

    func forgetHost(id: String, tellHost: Bool) async throws {
        if let failure { throw failure }
        forgotten.append((id, tellHost))
        list.removeAll { $0.id == id }
    }
}

final class FakeSessionsCore: SessionsCore {
    var hostSummary: HostSummary?
    var result: Result<[SessionSummary], CoreError>
    var markKeyChangedOnFailure = false
    private(set) var calls = 0

    init(host: HostSummary?, result: Result<[SessionSummary], CoreError>) {
        self.hostSummary = host
        self.result = result
    }

    private(set) var forgotten: [(id: String, tellHost: Bool)] = []

    func host(id: String) -> HostSummary? { hostSummary }

    func forgetHost(id: String, tellHost: Bool) async throws {
        forgotten.append((id, tellHost))
        hostSummary = nil
    }

    func sessions(host: String) async throws -> [SessionSummary] {
        calls += 1
        switch result {
        case .success(let list):
            return list
        case .failure(let error):
            if markKeyChangedOnFailure {
                hostSummary?.keyChanged = true
            }
            throw error
        }
    }
}

final class FakeSettingsCore: SettingsCore {
    var stored: Settings = SettingsModel.placeholder
    var refuseUpdate: CoreError?
    var relayFailure: CoreError?
    var info = Fixtures.syncInfo()
    var themeList: [ThemeInfo] = [ThemeInfo(name: "default", source: .bundled)]
    private(set) var relayCalls: [String?] = []
    private(set) var syncURLCalls: [String?] = []
    private(set) var joinCalls: [String] = []
    private(set) var fingerprintCalls = 0
    private(set) var forgotEverything = false

    func settings() -> Settings { stored }

    func updateSettings(settings: Settings) throws {
        if let refuseUpdate { throw refuseUpdate }
        stored = settings
    }

    func setRelayUrl(url: String?) async throws {
        if let relayFailure { throw relayFailure }
        relayCalls.append(url)
        stored.relayUrlRedacted = url == nil ? nil : "https://••••@relay.example"
    }

    func setSyncUrl(url: String?) async throws {
        syncURLCalls.append(url)
        stored.syncUrlRedacted = url == nil ? nil : "https://sync.example"
    }

    func themes() -> [ThemeInfo] { themeList }

    func syncInfo() -> SyncInfo { info }

    func syncJoin(uri: String) async throws -> SyncInfo {
        joinCalls.append(uri)
        info = Fixtures.syncInfo(joined: true, themes: 2)
        return info
    }

    func syncNow() async throws -> SyncInfo { info }

    func syncLeave() throws {
        info = Fixtures.syncInfo()
    }

    func deviceFingerprint() throws -> String {
        fingerprintCalls += 1
        return "SHA256:BBBBBBBBBBBBBBBBBBBBBB"
    }

    func deviceHardware() -> HardwareLevel { .secureEnclave }

    func forgetEverything() async throws {
        forgotEverything = true
    }
}

final class FakeDiagnosticsCore: DiagnosticsCore {
    func diagnostics() -> String { "backend metal\nhosts 2" }
}
