import SwiftUI

/// The transcript of one agent session (5.6): role-coloured entries, tool calls and results
/// (and thinking) collapsed by default, older entries paged in on request, new entries
/// streamed in while the screen follows the end. The session's pending requests sit at the
/// top; the prompt field at the bottom (read-write and admin).
///
/// Text is shown exactly as the interface delivers it (sanitised by the core, 11.1): plain
/// `Text(verbatim:)`, never Markdown or links.
@MainActor
struct AgentTranscriptView: View {
    @ObservedObject var model: AgentsViewModel
    let sessionID: String

    @State private var expanded: Set<TranscriptRowID> = []
    @State private var showWhole: Set<TranscriptRowID> = []
    @State private var draft = ""
    @State private var followEnd = true
    @FocusState private var promptFocused: Bool

    private let endID = "transcript-end"

    var body: some View {
        VStack(spacing: 0) {
            header
            let requests = model.pending(for: sessionID)
            if !requests.isEmpty {
                VStack(spacing: 8) {
                    ForEach(requests, id: \.id) { request in
                        PermissionCardView(
                            request: request,
                            sessionTitle: nil,
                            mayDecide: model.mayDecide(request),
                            deciding: model.deciding.contains(request.id),
                            role: model.role,
                            onDecide: { allow in model.decide(request.id, allow: allow) }
                        )
                    }
                }
                .padding(.horizontal, 12)
                .padding(.bottom, 8)
            }
            transcriptList
            promptBar
        }
        .background(AgentsPalette.ink.ignoresSafeArea())
        .navigationTitle(navigationTitle)
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(AgentsPalette.ink1, for: .navigationBar)
        .toolbarColorScheme(.dark, for: .navigationBar)
        .onAppear { model.focus(sessionID) }
        .onDisappear { model.unfocus(sessionID) }
        .modifier(AgentsPrivacyCover(enabled: model.secureScreen))
    }

    private var navigationTitle: String {
        model.session(sessionID).map(AgentsScreen.title(of:)) ?? "Transcript"
    }

    // MARK: - Header (status changes)

    @ViewBuilder
    private var header: some View {
        if let session = model.session(sessionID) {
            HStack(spacing: 10) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: session.agent)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(AgentsPalette.chalk)
                        .lineLimit(1)
                    if !session.cwd.isEmpty {
                        Text(verbatim: session.cwd)
                            .font(.caption.monospaced())
                            .foregroundStyle(AgentsPalette.chalkDim)
                            .lineLimit(1)
                            .truncationMode(.head)
                    }
                }
                Spacer(minLength: 8)
                AgentStateBadge(state: session.state)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(AgentsPalette.ink1)
            .accessibilityElement(children: .combine)
        } else if model.phase == .open {
            Text(AgentsText.sessionGone)
                .font(.subheadline)
                .foregroundStyle(AgentsPalette.chalkDim)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(12)
                .background(AgentsPalette.ink1)
        }
    }

    // MARK: - Transcript

    private var transcriptList: some View {
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 10) {
                    if model.transcript.more {
                        Button {
                            model.loadEarlier()
                        } label: {
                            HStack(spacing: 8) {
                                if model.loadingEarlier {
                                    ProgressView().tint(AgentsPalette.chalkDim)
                                }
                                Text(model.loadingEarlier ? "Loading earlier entries" : "Load earlier entries")
                                    .font(.subheadline.weight(.semibold))
                            }
                            .frame(maxWidth: .infinity, minHeight: agentsMinTouch)
                        }
                        .buttonStyle(.bordered)
                        .tint(AgentsPalette.chalkDim)
                        .disabled(model.loadingEarlier)
                        .accessibilityLabel(model.loadingEarlier ? "Loading earlier entries" : "Load earlier entries")
                    }
                    if model.transcript.isEmpty {
                        Text(emptyText)
                            .font(.body)
                            .foregroundStyle(AgentsPalette.chalkDim)
                            .frame(maxWidth: .infinity, minHeight: 120)
                    }
                    ForEach(model.transcript.rows) { row in
                        TranscriptRowView(
                            row: row,
                            expanded: expanded.contains(row.id),
                            showWhole: showWhole.contains(row.id),
                            onToggle: {
                                if expanded.contains(row.id) { expanded.remove(row.id) } else { expanded.insert(row.id) }
                            },
                            onShowWhole: { showWhole.insert(row.id) }
                        )
                        .id(row.id)
                    }
                    Color.clear
                        .frame(height: 1)
                        .id(endID)
                        .onAppear { followEnd = true }
                        .onDisappear { followEnd = false }
                        .accessibilityHidden(true)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
            }
            .scrollDismissesKeyboard(.interactively)
            .onAppear { proxy.scrollTo(endID, anchor: .bottom) }
            .onChange(of: model.transcript.rows.last?.id) { _, _ in
                // Streaming: keep following the end only when the user is there; paging in
                // older entries does not change the last row, so it never jumps.
                if followEnd { proxy.scrollTo(endID, anchor: .bottom) }
            }
        }
    }

    private var emptyText: String {
        switch model.phase {
        case .open: return "No entries yet."
        case .idle, .opening: return "Connecting to the host"
        case .failed(let sentence), .closed(let sentence): return sentence
        }
    }

    // MARK: - Prompt

    @ViewBuilder
    private var promptBar: some View {
        if let reason = model.promptBlockedReason(sessionID) {
            Text(verbatim: reason)
                .font(.footnote)
                .foregroundStyle(AgentsPalette.chalkDim)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(12)
                .background(AgentsPalette.ink1)
        } else {
            HStack(alignment: .bottom, spacing: 8) {
                TextField("Message the agent", text: $draft, axis: .vertical)
                    .lineLimit(1...5)
                    .textInputAutocapitalization(.sentences)
                    .focused($promptFocused)
                    .foregroundStyle(AgentsPalette.chalk)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 10)
                    .background(RoundedRectangle(cornerRadius: 10).fill(AgentsPalette.ink3))
                    .accessibilityLabel("Message to the agent")
                Button {
                    if model.sendPrompt(sessionID, text: draft) { draft = "" }
                } label: {
                    Image(systemName: "arrow.up.circle.fill")
                        .font(.title2)
                        .frame(minWidth: agentsMinTouch, minHeight: agentsMinTouch)
                }
                .foregroundStyle(AgentsPalette.crimsonBright)
                .disabled(draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                .accessibilityLabel("Send to the agent")
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(AgentsPalette.ink1)
        }
    }
}

/// One transcript entry. Plain messages show their text (long ones cut at `previewLimit`
/// characters with "Show the whole entry"); tool calls, tool results and thinking show a
/// one-line header and expand on tap.
struct TranscriptRowView: View {
    static let previewLimit = 4_000

    let row: TranscriptRow
    let expanded: Bool
    let showWhole: Bool
    let onToggle: () -> Void
    let onShowWhole: () -> Void

    private var entry: TranscriptEntry { row.entry }
    private var collapsible: Bool { entry.kind != .text }

    var body: some View {
        HStack(alignment: .top, spacing: 8) {
            RoundedRectangle(cornerRadius: 1.5)
                .fill(AgentsPalette.role(entry.role))
                .frame(width: 3)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 6) {
                if collapsible {
                    Button(action: onToggle) {
                        HStack(spacing: 6) {
                            Image(systemName: expanded ? "chevron.down" : "chevron.right")
                                .font(.caption.weight(.semibold))
                                .accessibilityHidden(true)
                            Text(AgentsText.kind(entry.kind))
                                .font(.subheadline.weight(.semibold))
                            if !expanded {
                                Text(verbatim: TranscriptRowView.firstLine(of: entry.text))
                                    .font(.footnote.monospaced())
                                    .foregroundStyle(AgentsPalette.chalkDim)
                                    .lineLimit(1)
                            }
                            Spacer(minLength: 0)
                        }
                        .foregroundStyle(AgentsPalette.chalk)
                        .frame(minHeight: agentsMinTouch)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("\(AgentsText.kind(entry.kind)), \(entry.role)")
                    .accessibilityHint(expanded ? "Collapses the entry" : "Expands the entry")
                    if expanded { bodyText(monospaced: true) }
                } else {
                    Text(verbatim: entry.role)
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(AgentsPalette.role(entry.role))
                    bodyText(monospaced: false)
                }
            }
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 8).fill(collapsible ? AgentsPalette.ink2 : AgentsPalette.ink1)
        )
    }

    @ViewBuilder
    private func bodyText(monospaced: Bool) -> some View {
        let long = TranscriptRowView.isLong(entry.text)
        Text(verbatim: long && !showWhole ? TranscriptRowView.preview(of: entry.text) : entry.text)
            .font(monospaced ? .footnote.monospaced() : .body)
            .foregroundStyle(AgentsPalette.chalk)
            .textSelection(.enabled)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityLabel(Text(verbatim: "\(entry.role): \(long && !showWhole ? TranscriptRowView.preview(of: entry.text) : entry.text)"))
        if long && !showWhole {
            Button(action: onShowWhole) {
                Text("Show the whole entry")
                    .font(.footnote.weight(.semibold))
                    .frame(minHeight: agentsMinTouch)
            }
            .buttonStyle(.plain)
            .foregroundStyle(AgentsPalette.crimsonBright)
            .accessibilityLabel("Show the whole entry")
        }
    }

    /// Cheap length test (UTF-8 count is O(1) for native strings) before any character work.
    static func isLong(_ text: String) -> Bool {
        text.utf8.count > previewLimit && text.count > previewLimit
    }

    static func preview(of text: String) -> String {
        String(text.prefix(previewLimit)) + " …"
    }

    static func firstLine(of text: String) -> String {
        let head = text.prefix(200)
        let line = head.split(separator: "\n", maxSplits: 1, omittingEmptySubsequences: true).first ?? ""
        return String(line)
    }
}
