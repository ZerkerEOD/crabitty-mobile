import SwiftUI

/// The terminal screen (mobile.md 5.5), for the app's navigation: `Route.terminal(host:session:)`
/// maps to `TerminalScreen(core:host:session:)`; "New session" on the session list presents
/// `TerminalScreen(core:host:target: .new(name:))`.
///
/// Layout: a thin connection bar at the top, the "View only" banner on read-only
/// attachments, the search field when searching, and the surface filling the rest above the
/// keyboard and its key row. The app chrome is dark whatever the system theme (5.1).
struct TerminalScreen: View {
    @StateObject private var model: TerminalViewModel

    init(core: MobileCore, host: String, target: AttachTarget) {
        _model = StateObject(wrappedValue: TerminalViewModel(core: core, host: host, target: target))
    }

    init(core: MobileCore, host: String, session: String) {
        self.init(core: core, host: host, target: .existing(id: session))
    }

    var body: some View {
        VStack(spacing: 0) {
            TerminalStatusBar(model: model)
            if model.readOnly {
                TerminalBanner(text: TerminalStrings.viewOnly, detail: TerminalStrings.viewOnlyDetail)
            }
            if let message = model.message {
                TerminalMessageBar(text: message) { model.message = nil }
            }
            if model.searchActive {
                TerminalSearchBar(model: model)
            }
            ZStack {
                TerminalSurfaceRepresentable(model: model)
                    .accessibilityElement(children: .contain)
                if model.isEnded || (model.isDetached && !model.attaching) {
                    TerminalEndedOverlay(model: model)
                }
            }
        }
        .background(Color(rgb: Brand.Palette.ink).ignoresSafeArea())
        .navigationTitle(model.title.isEmpty ? (model.layout?.sessionName ?? "") : model.title)
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(Color(rgb: Brand.Palette.ink1), for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        .toolbarColorScheme(.dark, for: .navigationBar)
        .preferredColorScheme(.dark)
        .tint(Color(rgb: Brand.Palette.crimsonBright))
        .toolbar { toolbarContent }
        .onAppear { model.start() }
        .onDisappear { model.stop() }
        .sheet(item: $model.linkSheet) { sheet in
            TerminalLinkSheetView(link: sheet.link, model: model)
                .presentationDetents([.medium])
        }
        .sheet(isPresented: $model.showPicker) {
            TerminalPanePicker(model: model)
                .presentationDetents([.medium, .large])
        }
        .alert(
            model.pendingPaste.map { TerminalStrings.pasteLinesTitle($0.lines) } ?? "",
            isPresented: Binding(get: { model.pendingPaste != nil }, set: { if !$0 { model.pendingPaste = nil } }),
            presenting: model.pendingPaste
        ) { pending in
            Button(TerminalStrings.pasteAction) { model.confirmPaste(pending) }
            Button(TerminalStrings.cancel, role: .cancel) { model.pendingPaste = nil }
        } message: { _ in
            Text(TerminalStrings.pasteLinesDetail)
        }
        .alert(
            model.pendingPrompt?.prompt.title ?? "",
            isPresented: Binding(get: { model.pendingPrompt != nil }, set: { if !$0 { model.pendingPrompt = nil } }),
            presenting: model.pendingPrompt
        ) { pending in
            Button(pending.prompt.accept.isEmpty ? TerminalStrings.allow : pending.prompt.accept) {
                model.answerPrompt(pending, accept: true)
            }
            Button(TerminalStrings.promptDecline, role: .cancel) { model.answerPrompt(pending, accept: false) }
        } message: { pending in
            Text(verbatim: pending.prompt.detail)
        }
        .alert(
            TerminalStrings.clipboardTitle,
            isPresented: Binding(get: { model.pendingClipboard != nil }, set: { if !$0 { model.pendingClipboard = nil } }),
            presenting: model.pendingClipboard
        ) { pending in
            Button(TerminalStrings.allow) { model.answerClipboard(pending, allow: true) }
            Button(TerminalStrings.deny, role: .cancel) { model.answerClipboard(pending, allow: false) }
        } message: { _ in
            Text(TerminalStrings.clipboardDetail)
        }
    }

    @ToolbarContentBuilder
    private var toolbarContent: some ToolbarContent {
        ToolbarItemGroup(placement: .topBarTrailing) {
            Button {
                model.showPicker = true
            } label: {
                Image(systemName: "rectangle.split.2x1")
            }
            .accessibilityLabel(TerminalStrings.panes)
            .disabled(model.layout == nil)

            Menu {
                Button {
                    model.searchActive = true
                } label: {
                    Label(TerminalStrings.search, systemImage: "magnifyingglass")
                }
                if !model.readOnly {
                    Button {
                        model.paste()
                    } label: {
                        Label(TerminalStrings.pasteAction, systemImage: "doc.on.clipboard")
                    }
                    Button {
                        model.view?.terminalInput.showKeyboard()
                    } label: {
                        Label(TerminalStrings.showKeyboard, systemImage: "keyboard")
                    }
                    Button {
                        model.fullKeyboard.toggle()
                    } label: {
                        Label(
                            model.fullKeyboard ? TerminalStrings.fullKeyboardOff : TerminalStrings.fullKeyboardOn,
                            systemImage: "globe"
                        )
                    }
                }
                Button {
                    model.setReadNewOutput(!model.readNewOutput)
                } label: {
                    Label(
                        model.readNewOutput ? TerminalStrings.readOutputOff : TerminalStrings.readOutputOn,
                        systemImage: "speaker.wave.2"
                    )
                }
            } label: {
                Image(systemName: "ellipsis.circle")
            }
            .accessibilityLabel(TerminalStrings.more)
        }
    }
}

// MARK: - Connection bar

/// The thin bar with the connection state (5.5): connecting, live (direct or hosted),
/// reconnecting with a countdown, detached, ended.
private struct TerminalStatusBar: View {
    @ObservedObject var model: TerminalViewModel

    var body: some View {
        HStack(spacing: 8) {
            Circle()
                .fill(dotColor)
                .frame(width: 8, height: 8)
                .accessibilityHidden(true)
            Text(model.stateText)
                .font(.footnote)
                .foregroundStyle(Color(rgb: Brand.Palette.chalkDim))
                .lineLimit(1)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 4)
        .background(Color(rgb: Brand.Palette.ink1))
        .accessibilityElement(children: .combine)
    }

    private var dotColor: Color {
        switch model.state {
        case .live: return Color(red: 0.2, green: 0.75, blue: 0.35)
        case .connecting, .reconnecting: return Color(red: 0.95, green: 0.7, blue: 0.2)
        case .paused, .detached: return Color(rgb: Brand.Palette.chalkDim)
        case .ended: return Color(rgb: Brand.Palette.crimsonBright)
        }
    }
}

private struct TerminalBanner: View {
    let text: String
    let detail: String

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "eye")
                .accessibilityHidden(true)
            Text(text).font(.subheadline.weight(.semibold))
            Spacer(minLength: 0)
        }
        .foregroundStyle(Color(rgb: Brand.Palette.chalk))
        .padding(.horizontal, 12)
        .padding(.vertical, 6)
        .background(Color(rgb: Brand.Palette.crimsonDeep))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(text))
        .accessibilityHint(Text(detail))
    }
}

private struct TerminalMessageBar: View {
    let text: String
    let dismiss: () -> Void

    var body: some View {
        HStack(alignment: .top, spacing: 8) {
            Text(verbatim: text)
                .font(.footnote)
                .foregroundStyle(Color(rgb: Brand.Palette.chalk))
                .frame(maxWidth: .infinity, alignment: .leading)
            Button(action: dismiss) {
                Image(systemName: "xmark")
                    .frame(minWidth: 44, minHeight: 44)
            }
            .accessibilityLabel(TerminalStrings.close)
        }
        .padding(.leading, 12)
        .background(Color(rgb: Brand.Palette.ink3))
    }
}

// MARK: - Ended or detached

/// Ended: the reason and "Back". Detached: "Reconnect" and "Back". A host that no longer
/// knows this device, or whose key changed: the sentence and "Back" only (a retry would be
/// refused again; the session list offers pairing again).
private struct TerminalEndedOverlay: View {
    @ObservedObject var model: TerminalViewModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(spacing: 16) {
            Text(model.overlayText)
                .font(.headline)
                .multilineTextAlignment(.center)
                .foregroundStyle(Color(rgb: Brand.Palette.chalk))
            if model.canReconnect {
                Button(TerminalStrings.reattach) { model.reattach() }
                    .buttonStyle(.borderedProminent)
                    .frame(minHeight: 44)
            }
            Button(TerminalStrings.back) { dismiss() }
                .buttonStyle(.bordered)
                .frame(minHeight: 44)
        }
        .padding(24)
        .background(
            RoundedRectangle(cornerRadius: 12).fill(Color(rgb: Brand.Palette.ink3).opacity(0.95))
        )
        .padding(24)
    }
}

// MARK: - Search

private struct TerminalSearchBar: View {
    @ObservedObject var model: TerminalViewModel
    @FocusState private var focused: Bool

    var body: some View {
        HStack(spacing: 4) {
            TextField(TerminalStrings.searchPlaceholder, text: $model.searchQuery)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.search)
                .focused($focused)
                .onSubmit { model.runSearch(backwards: true) }
                .padding(8)
                .background(RoundedRectangle(cornerRadius: 8).fill(Color(rgb: Brand.Palette.ink3)))
                .foregroundStyle(Color(rgb: Brand.Palette.chalk))
            if let state = model.searchState {
                Text(TerminalStrings.searchCount(state))
                    .font(.footnote.monospacedDigit())
                    .foregroundStyle(Color(rgb: Brand.Palette.chalkDim))
            }
            Button { model.runSearch(backwards: true) } label: {
                Image(systemName: "chevron.up").frame(minWidth: 44, minHeight: 44)
            }
            .accessibilityLabel(TerminalStrings.searchPrevious)
            Button { model.runSearch(backwards: false) } label: {
                Image(systemName: "chevron.down").frame(minWidth: 44, minHeight: 44)
            }
            .accessibilityLabel(TerminalStrings.searchNext)
            Button { model.endSearch() } label: {
                Image(systemName: "xmark").frame(minWidth: 44, minHeight: 44)
            }
            .accessibilityLabel(TerminalStrings.searchClose)
        }
        .padding(.horizontal, 8)
        .background(Color(rgb: Brand.Palette.ink1))
        .onAppear { focused = model.searchQuery.isEmpty }
    }
}

// MARK: - Link sheet

/// 5.5: the full URL (never only the link text), "Open" for the schemes the core's policy
/// allows, "Copy" always.
private struct TerminalLinkSheetView: View {
    let link: LinkInfo
    @ObservedObject var model: TerminalViewModel

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(TerminalStrings.linkTitle)
                .font(.headline)
                .foregroundStyle(Color(rgb: Brand.Palette.chalk))
            ScrollView {
                Text(verbatim: link.url)
                    .font(.body.monospaced())
                    .foregroundStyle(Color(rgb: Brand.Palette.chalk))
                    .textSelection(.enabled)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            if !link.openable {
                Text(TerminalStrings.linkNotOpenable)
                    .font(.footnote)
                    .foregroundStyle(Color(rgb: Brand.Palette.chalkDim))
            }
            HStack {
                if link.openable {
                    Button(TerminalStrings.linkOpen) { model.openLink(link) }
                        .buttonStyle(.borderedProminent)
                        .frame(minHeight: 44)
                }
                Button(TerminalStrings.linkCopy) { model.copyLink(link) }
                    .buttonStyle(.bordered)
                    .frame(minHeight: 44)
                Spacer()
                Button(TerminalStrings.close) { model.linkSheet = nil }
                    .frame(minHeight: 44)
            }
        }
        .padding(20)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(Color(rgb: Brand.Palette.ink2).ignoresSafeArea())
        .preferredColorScheme(.dark)
    }
}

// MARK: - Tab and pane picker

private struct TerminalPanePicker: View {
    @ObservedObject var model: TerminalViewModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                ForEach(model.layout?.tabs ?? [], id: \.index) { tab in
                    Section {
                        ForEach(tab.panes, id: \.id) { pane in
                            Button {
                                if !tab.active { model.selectTab(tab.index) }
                                model.focusPane(pane.id)
                                dismiss()
                            } label: {
                                HStack {
                                    Text(verbatim: TerminalStrings.paneTitle(pane))
                                        .foregroundStyle(Color(rgb: Brand.Palette.chalk))
                                    Spacer()
                                    if pane.focused && tab.active {
                                        Image(systemName: "checkmark")
                                            .accessibilityLabel("Focused")
                                    }
                                }
                                .frame(minHeight: 44)
                            }
                        }
                    } header: {
                        Text(verbatim: TerminalStrings.tabTitle(tab))
                    }
                }
            }
            .scrollContentBackground(.hidden)
            .background(Color(rgb: Brand.Palette.ink2))
            .navigationTitle(TerminalStrings.panes)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(TerminalStrings.close) { dismiss() }
                }
            }
        }
        .preferredColorScheme(.dark)
    }
}
