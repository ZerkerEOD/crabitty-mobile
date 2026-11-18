import SwiftUI

/// Host → Agents (mobile.md 5.6): the agent sessions discovered on a host, the pending
/// permission requests at the top, and the transcript of a tapped session. Shown for
/// `Route.agents(host:)` inside the app's `NavigationStack`.
@MainActor
struct AgentsScreen: View {
    @StateObject private var model: AgentsViewModel
    @ObservedObject private var inbox = AgentsDeepLinkInbox.shared
    @Environment(\.scenePhase) private var scenePhase

    init(host: String, source: AgentsSource, deepLink: AgentsDeepLink? = nil) {
        _model = StateObject(wrappedValue: AgentsViewModel(host: host, source: source, deepLink: deepLink))
    }

    /// For tests and previews: a screen over an existing view model.
    init(model: AgentsViewModel) {
        _model = StateObject(wrappedValue: model)
    }

    var body: some View {
        List {
            statusSection
            if !model.pending.isEmpty {
                Section {
                    ForEach(model.pending, id: \.id) { request in
                        PermissionCardView(
                            request: request,
                            sessionTitle: model.session(request.agentSession).map(AgentsScreen.title(of:)),
                            mayDecide: model.mayDecide(request),
                            deciding: model.deciding.contains(request.id),
                            role: model.role,
                            onDecide: { allow in model.decide(request.id, allow: allow) }
                        )
                        .listRowBackground(AgentsPalette.ink)
                        .listRowSeparator(.hidden)
                    }
                } header: {
                    sectionHeader("Waiting for approval")
                }
            }
            Section {
                sessionRows
            } header: {
                sectionHeader("Agent sessions")
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background(AgentsPalette.ink.ignoresSafeArea())
        .navigationTitle("Agents")
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(AgentsPalette.ink1, for: .navigationBar)
        .toolbarColorScheme(.dark, for: .navigationBar)
        .preferredColorScheme(.dark)
        .refreshable { await model.refresh() }
        .navigationDestination(item: $model.selection) { id in
            AgentTranscriptView(model: model, sessionID: id)
        }
        .alert(
            "Could not complete that",
            isPresented: Binding(
                get: { model.actionError != nil },
                set: { if !$0 { model.actionError = nil } }
            ),
            presenting: model.actionError
        ) { _ in
            Button("OK", role: .cancel) { model.actionError = nil }
        } message: { text in
            Text(verbatim: text)
        }
        .task { await model.open() }
        .onReceive(inbox.$revision) { _ in
            if let link = inbox.take(host: model.host) { model.follow(link) }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { model.becameActive() }
        }
        .modifier(AgentsPrivacyCover(enabled: model.secureScreen))
    }

    // MARK: - Sections

    @ViewBuilder
    private var statusSection: some View {
        if let notice = model.notice {
            Section {
                HStack(alignment: .top, spacing: 10) {
                    Image(systemName: "info.circle")
                        .foregroundStyle(AgentsPalette.chalkDim)
                        .accessibilityHidden(true)
                    Text(verbatim: notice)
                        .font(.subheadline)
                        .foregroundStyle(AgentsPalette.chalk)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    Button {
                        model.notice = nil
                    } label: {
                        Image(systemName: "xmark")
                            .frame(minWidth: agentsMinTouch, minHeight: agentsMinTouch)
                    }
                    .buttonStyle(.plain)
                    .foregroundStyle(AgentsPalette.chalkDim)
                    .accessibilityLabel("Dismiss")
                }
                .listRowBackground(AgentsPalette.ink2)
            }
        }
        switch model.phase {
        case .failed(let sentence), .closed(let sentence):
            Section {
                VStack(alignment: .leading, spacing: 10) {
                    Text(verbatim: sentence)
                        .font(.body)
                        .foregroundStyle(AgentsPalette.chalk)
                    Button {
                        Task { await model.retry() }
                    } label: {
                        Text("Try again")
                            .font(.body.weight(.semibold))
                            .frame(minHeight: agentsMinTouch)
                    }
                    .buttonStyle(.bordered)
                    .tint(AgentsPalette.crimsonBright)
                    .accessibilityLabel("Try again to connect to the agents")
                }
                .padding(.vertical, 6)
                .listRowBackground(AgentsPalette.ink2)
            }
        case .idle, .opening, .open:
            EmptyView()
        }
    }

    @ViewBuilder
    private var sessionRows: some View {
        if model.sessions.isEmpty {
            Group {
                switch model.phase {
                case .idle, .opening:
                    HStack(spacing: 10) {
                        ProgressView().tint(AgentsPalette.chalkDim)
                        Text("Connecting to the host")
                            .foregroundStyle(AgentsPalette.chalkDim)
                    }
                    .accessibilityElement(children: .combine)
                case .open:
                    Text("No agent sessions on this host.")
                        .foregroundStyle(AgentsPalette.chalkDim)
                case .failed, .closed:
                    Text("Agent sessions appear here once the host is reachable.")
                        .foregroundStyle(AgentsPalette.chalkDim)
                }
            }
            .font(.body)
            .frame(minHeight: agentsMinTouch)
            .listRowBackground(AgentsPalette.ink)
        } else {
            ForEach(model.sessions, id: \.id) { session in
                Button {
                    model.selection = session.id
                } label: {
                    AgentSessionRow(
                        session: session,
                        pendingCount: model.pending(for: session.id).count
                    )
                }
                .buttonStyle(.plain)
                .listRowBackground(AgentsPalette.ink)
                .listRowSeparatorTint(AgentsPalette.ink4)
            }
        }
    }

    private func sectionHeader(_ title: String) -> some View {
        Text(title)
            .font(.footnote.weight(.semibold))
            .textCase(.uppercase)
            .foregroundStyle(AgentsPalette.chalkDim)
            .accessibilityAddTraits(.isHeader)
    }

    static func title(of session: AgentSession) -> String {
        session.title.isEmpty ? session.agent : session.title
    }
}

/// One agent session in the list: agent, title, working directory, state.
struct AgentSessionRow: View {
    let session: AgentSession
    let pendingCount: Int

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            VStack(alignment: .leading, spacing: 4) {
                Text(verbatim: AgentsScreen.title(of: session))
                    .font(.headline)
                    .foregroundStyle(AgentsPalette.chalk)
                    .lineLimit(2)
                Text(verbatim: session.agent)
                    .font(.subheadline)
                    .foregroundStyle(AgentsPalette.chalkDim)
                    .lineLimit(1)
                if !session.cwd.isEmpty {
                    Text(verbatim: session.cwd)
                        .font(.footnote.monospaced())
                        .foregroundStyle(AgentsPalette.chalkDim)
                        .lineLimit(1)
                        .truncationMode(.head)
                }
            }
            Spacer(minLength: 8)
            VStack(alignment: .trailing, spacing: 6) {
                AgentStateBadge(state: session.state)
                if pendingCount > 0 {
                    Text(pendingCount == 1 ? "1 request" : "\(pendingCount) requests")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(AgentsPalette.crimsonBright)
                }
            }
        }
        .padding(.vertical, 6)
        .frame(maxWidth: .infinity, minHeight: agentsMinTouch, alignment: .leading)
        .contentShape(Rectangle())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(accessibilityText)
        .accessibilityHint("Opens the transcript")
        .accessibilityAddTraits(.isButton)
    }

    private var accessibilityText: String {
        var parts = [AgentsScreen.title(of: session), session.agent, AgentsText.state(session.state)]
        if !session.cwd.isEmpty { parts.append("in \(session.cwd)") }
        if pendingCount > 0 {
            parts.append(pendingCount == 1 ? "1 permission request" : "\(pendingCount) permission requests")
        }
        if session.readOnly { parts.append("read-only") }
        return parts.joined(separator: ", ")
    }
}
