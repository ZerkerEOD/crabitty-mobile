import SwiftUI

/// A host's sessions (mobile.md 5.4): name, tabs and panes, size, attached clients, last
/// attach, dormant and tmux markers. Tap attaches (IOSTERM's terminal screen); "New session"
/// for read-write and admin pairings; an "Agents" entry (IOSAGENTS). A host whose key changed
/// is not contacted and the screen says how to pair again.
struct SessionListScreen: View {
    let status: AppModel.CoreStatus

    @EnvironmentObject private var router: AppRouter
    @StateObject private var model: SessionListModel
    @State private var askingName = false
    @State private var newName = ""

    init(hostID: String, core: SessionsCore?, status: AppModel.CoreStatus) {
        self.status = status
        _model = StateObject(wrappedValue: SessionListModel(hostID: hostID, core: core))
    }

    var body: some View {
        List {
            if status != .ready {
                Section {
                    CoreStatusBanner(status: status).appRow()
                }
            }
            if model.hostMissing {
                Section {
                    Text("This host is no longer paired with this phone.")
                        .foregroundStyle(AppPalette.chalk)
                        .appRow()
                    Button("Back to hosts") { router.popToRoot() }
                        .frame(minHeight: 44)
                        .appRow()
                }
            } else if model.keyChanged {
                keyChangedSection
            } else {
                Section {
                    NavigationLink(value: Route.agents(host: model.hostID)) {
                        Label("Agents", systemImage: "sparkles")
                            .foregroundStyle(AppPalette.chalk)
                    }
                    .appRow()
                }
                sessionsSection
            }
        }
        .appScreen()
        .navigationTitle(model.title)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if model.canCreate {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        newName = ""
                        askingName = true
                    } label: {
                        Image(systemName: "plus")
                    }
                    .accessibilityLabel("New session")
                }
            }
        }
        .task { await model.load() }
        .refreshable { await model.load() }
        .alert("New session", isPresented: $askingName) {
            TextField("Name (optional)", text: $newName)
                .accessibilityLabel("Session name, optional")
            Button("Create") {
                router.open(.newSession(host: model.hostID, name: SessionListModel.newSessionName(newName)))
            }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("Leave the name empty to let the host choose one.")
        }
    }

    private var sessionsSection: some View {
        Section {
            if let message = model.errorMessage {
                VStack(alignment: .leading, spacing: 8) {
                    Text(message)
                        .foregroundStyle(AppPalette.chalk)
                    Button("Try again") {
                        Task { await model.load() }
                    }
                    .frame(minHeight: 44)
                }
                .appRow()
            }
            if model.sessions.isEmpty {
                if model.loading {
                    HStack(spacing: 8) {
                        ProgressView()
                        Text("Loading sessions…")
                            .foregroundStyle(AppPalette.chalkDim)
                    }
                    .accessibilityElement(children: .combine)
                    .appRow()
                } else if model.loadedOnce && model.errorMessage == nil {
                    Text(model.canCreate
                         ? "No sessions on this host. Create one with the + button."
                         : "No sessions on this host.")
                        .foregroundStyle(AppPalette.chalkDim)
                        .appRow()
                }
            }
            ForEach(model.sessions, id: \.id) { session in
                NavigationLink(value: Route.terminal(host: model.hostID, session: session.id)) {
                    SessionRow(session: session)
                }
                .appRow()
            }
        } header: {
            Text("Sessions")
        }
    }

    private var keyChangedSection: some View {
        Section {
            VStack(alignment: .leading, spacing: 10) {
                Label {
                    Text("Key changed")
                        .font(.headline)
                        .foregroundStyle(AppPalette.chalk)
                } icon: {
                    Image(systemName: "exclamationmark.shield.fill")
                        .foregroundStyle(AppPalette.crimsonBright)
                }
                Text(UserMessage.keyChanged)
                    .foregroundStyle(AppPalette.chalk)
                Text("If you did not reinstall the host or change its key, someone may be intercepting the connection. Compare the fingerprint the host shows before pairing again.")
                    .font(.subheadline)
                    .foregroundStyle(AppPalette.chalkDim)
            }
            .padding(.vertical, 6)
            .accessibilityElement(children: .combine)
            .appRow()
            Button("Back to hosts") { router.popToRoot() }
                .frame(minHeight: 44)
                .appRow()
        }
    }
}

/// One session row.
struct SessionRow: View {
    let session: SessionSummary

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            HStack(spacing: 6) {
                Text(session.name)
                    .font(.headline)
                    .foregroundStyle(AppPalette.chalk)
                if session.dormant {
                    AppBadge(text: "Dormant")
                }
                if session.tmux {
                    AppBadge(text: "tmux")
                }
            }
            Text(SessionListModel.detail(session))
                .font(.caption)
                .foregroundStyle(AppPalette.chalkDim)
            if let last = session.lastAttachedMs {
                Text("Last attached \(TimeText.relative(ms: last))")
                    .font(.caption)
                    .foregroundStyle(AppPalette.chalkDim)
            }
        }
        .padding(.vertical, 4)
        .accessibilityElement(children: .combine)
    }
}
