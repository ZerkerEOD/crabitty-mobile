import SwiftUI

/// The host list, the app's home (mobile.md 5.2): one row per paired host with its route,
/// role and warnings; open, rename, route preference, notifications and forget per row; an
/// empty state with the pairing entries; pull to refresh re-reads the core.
struct HostListScreen: View {
    let status: AppModel.CoreStatus

    @EnvironmentObject private var app: AppModel
    @EnvironmentObject private var router: AppRouter
    @StateObject private var model: HostListModel

    @State private var renaming: HostSummary?
    @State private var renameText = ""
    @State private var forgetting: HostSummary?

    init(core: HostsCore?, status: AppModel.CoreStatus) {
        self.status = status
        _model = StateObject(wrappedValue: HostListModel(core: core))
    }

    var body: some View {
        List {
            if status != .ready {
                Section {
                    CoreStatusBanner(status: status)
                        .appRow()
                }
            }
            if model.hosts.isEmpty {
                Section {
                    emptyState
                        .appRow()
                }
            } else {
                Section {
                    ForEach(model.hosts, id: \.id) { host in
                        row(host)
                    }
                }
            }
        }
        .appScreen()
        .navigationTitle("Hosts")
        .toolbar { toolbar }
        .refreshable { model.reload() }
        .onAppear { model.reload() }
        .onChange(of: app.hostsRevision) { _, _ in model.reload() }
        .overlay {
            if model.busy {
                ProgressView()
                    .padding(20)
                    .background(AppPalette.ink3, in: RoundedRectangle(cornerRadius: 12))
                    .accessibilityLabel("Working")
            }
        }
        .alert("Rename host", isPresented: renamingShown, presenting: renaming) { host in
            TextField("Name", text: $renameText)
                .textInputAutocapitalization(.words)
                .accessibilityLabel("Host name on this phone")
            Button("Save") { model.rename(host, to: renameText) }
            Button("Use the host's own name") { model.rename(host, to: "") }
            Button("Cancel", role: .cancel) {}
        } message: { host in
            Text("The name is kept on this phone only. The host calls itself “\(host.name)”.")
        }
        .confirmationDialog(
            "Forget this host?",
            isPresented: forgettingShown,
            titleVisibility: .visible,
            presenting: forgetting
        ) { host in
            Button("Forget and tell the host", role: .destructive) {
                Task { await forget(host, tellHost: true) }
            }
            Button("Forget on this phone only", role: .destructive) {
                Task { await forget(host, tellHost: false) }
            }
            Button("Cancel", role: .cancel) {}
        } message: { host in
            Text("The pairing with “\(HostListModel.displayName(host))”, its tickets and its notification settings are removed from this phone. To use it again, pair it again.")
        }
        .errorAlert($model.errorMessage)
    }

    // MARK: rows

    private func row(_ host: HostSummary) -> some View {
        let badges = HostBadges.make(
            host: host,
            alert: app.hostAlerts[host.id],
            nowMs: HostBadges.nowMs(),
            revoked: host.revoked || app.revokedHosts.contains(host.id)
        )
        return NavigationLink(value: Route.sessions(host: host.id)) {
            HostRow(name: HostListModel.displayName(host), badges: badges, lastConnectedMs: host.lastConnectedMs)
        }
        .appRow()
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            Button(role: .destructive) {
                forgetting = host
            } label: {
                Label("Forget", systemImage: "trash")
            }
            Button {
                startRename(host)
            } label: {
                Label("Rename", systemImage: "pencil")
            }
            .tint(AppPalette.ink4)
        }
        .contextMenu {
            Button {
                startRename(host)
            } label: {
                Label("Rename", systemImage: "pencil")
            }
            Picker(selection: routeBinding(host)) {
                ForEach(RoutePref.routeChoices, id: \.self) { pref in
                    Text(pref.routeChoiceText).tag(pref)
                }
            } label: {
                Label("Route", systemImage: "point.3.connected.trianglepath.dotted")
            }
            .pickerStyle(.menu)
            Toggle(isOn: notificationsBinding(host)) {
                Label("Notifications", systemImage: "bell")
            }
            Divider()
            Button(role: .destructive) {
                forgetting = host
            } label: {
                Label("Forget", systemImage: "trash")
            }
        }
    }

    private func routeBinding(_ host: HostSummary) -> Binding<RoutePref> {
        Binding(get: { host.routePref }, set: { model.setRoute(host, $0) })
    }

    private func notificationsBinding(_ host: HostSummary) -> Binding<Bool> {
        Binding(get: { host.push != .off }, set: { model.setNotifications(host, on: $0) })
    }

    private func startRename(_ host: HostSummary) {
        renameText = host.label ?? ""
        renaming = host
    }

    private func forget(_ host: HostSummary, tellHost: Bool) async {
        await model.forget(host, tellHost: tellHost)
        app.clearAlerts(host: host.id)
    }

    private var renamingShown: Binding<Bool> {
        Binding(get: { renaming != nil }, set: { if !$0 { renaming = nil } })
    }

    private var forgettingShown: Binding<Bool> {
        Binding(get: { forgetting != nil }, set: { if !$0 { forgetting = nil } })
    }

    // MARK: empty state and toolbar

    private var emptyState: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("Pair with a host")
                .font(.title3.weight(.semibold))
                .foregroundStyle(AppPalette.chalk)
            Text("On the host, start a pairing and show its code. Then scan the code, or type the short code with the host's address.")
                .font(.subheadline)
                .foregroundStyle(AppPalette.chalkDim)
            Button {
                router.open(.pairScan)
            } label: {
                Label("Scan the pairing code", systemImage: "qrcode.viewfinder")
            }
            .buttonStyle(AppPrimaryButtonStyle())
            .disabled(!model.hasCore)
            Button {
                router.open(.pairShortCode)
            } label: {
                Label("Type a short code", systemImage: "keyboard")
                    .frame(maxWidth: .infinity, minHeight: 44)
            }
            .buttonStyle(.bordered)
            .disabled(!model.hasCore)
            Button("Paste a pairing link") {
                router.open(.pairPaste)
            }
            .frame(maxWidth: .infinity, minHeight: 44)
            .disabled(!model.hasCore)
        }
        .padding(.vertical, 8)
    }

    @ToolbarContentBuilder
    private var toolbar: some ToolbarContent {
        ToolbarItem(placement: .topBarLeading) {
            Button {
                router.open(.settings)
            } label: {
                Image(systemName: "gearshape")
            }
            .accessibilityLabel("Settings")
        }
        ToolbarItem(placement: .topBarTrailing) {
            Menu {
                Button {
                    router.open(.pairScan)
                } label: {
                    Label("Scan the pairing code", systemImage: "qrcode.viewfinder")
                }
                Button {
                    router.open(.pairPaste)
                } label: {
                    Label("Paste a pairing link", systemImage: "doc.on.clipboard")
                }
                Button {
                    router.open(.pairShortCode)
                } label: {
                    Label("Type a short code", systemImage: "keyboard")
                }
            } label: {
                Image(systemName: "plus")
            }
            .accessibilityLabel("Pair with a host")
            .disabled(!model.hasCore)
        }
    }
}

/// One host row: name, badges, last connection.
struct HostRow: View {
    let name: String
    let badges: HostBadges
    let lastConnectedMs: UInt64?

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(name)
                .font(.headline)
                .foregroundStyle(AppPalette.chalk)
            FlowBadges(badges: badges)
            if let lastConnectedMs {
                Text("Last connected \(TimeText.relative(ms: lastConnectedMs))")
                    .font(.caption)
                    .foregroundStyle(AppPalette.chalkDim)
            }
            ForEach(badges.warnings, id: \.text) { warning in
                Text(warning.detail)
                    .font(.caption)
                    .foregroundStyle(AppPalette.chalkDim)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(.vertical, 4)
        .accessibilityElement(children: .combine)
    }
}

/// The badges of a row, wrapping onto a second line at large text sizes.
private struct FlowBadges: View {
    let badges: HostBadges

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 6) { content }
            VStack(alignment: .leading, spacing: 4) { content }
        }
    }

    @ViewBuilder
    private var content: some View {
        if let route = badges.route {
            AppBadge(text: route.text, style: .neutral)
        }
        // A host that no longer knows this phone grants no access: no role to show.
        if !badges.warnings.contains(.revoked) {
            AppBadge(text: HostBadges.roleText(badges.role), style: .accent)
        }
        ForEach(badges.warnings, id: \.text) { warning in
            AppBadge(text: warning.text, style: .warning, systemImage: "exclamationmark.triangle.fill")
        }
    }
}
