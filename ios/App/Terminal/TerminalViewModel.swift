import Combine
import UIKit
import UniformTypeIdentifiers

/// A link tapped on the surface (5.5: the sheet shows the full URL).
struct TerminalLinkSheet: Identifiable, Equatable {
    let id = UUID()
    let link: LinkInfo
}

/// "Paste N lines?" waiting for the user.
struct TerminalPendingPaste: Identifiable, Equatable {
    let id = UUID()
    let text: String
    let lines: UInt32
}

/// A confirm request from the daemon, shown on admin devices only.
struct TerminalPendingPrompt: Identifiable, Equatable {
    var id: UInt64 { prompt.id }
    let prompt: PromptInfo
}

/// An OSC 52 clipboard write waiting for the user (policy Ask: `request.allowed` is false).
struct TerminalPendingClipboard: Identifiable, Equatable {
    let id = UUID()
    let request: ClipboardRequest
}

/// The terminal screen's state and every call into `TerminalSession` (mobile.md 5.5, 12).
/// Main actor only; the core's callbacks reach it through `TerminalEventsBridge`.
@MainActor
final class TerminalViewModel: ObservableObject {

    let core: MobileCore
    let host: String
    /// What the screen attaches to: the interface's own `AttachTarget` (iOS integration: one
    /// enum for it), `.existing(id:)` for `Route.terminal` and `.new(name:)` for
    /// `Route.newSession` (the session list's "New session", mobile.md 5.4).
    let target: AttachTarget

    // Published screen state
    @Published private(set) var state: ConnState = .connecting
    @Published private(set) var stateReportedAt = Date()
    @Published private(set) var now = Date()
    @Published private(set) var layout: LayoutSummary?
    @Published private(set) var title = ""
    @Published private(set) var readOnly: Bool
    @Published private(set) var attaching = false
    @Published private(set) var hasSession = false
    /// Why the screen cannot attach and "Reconnect" would not help: the host no longer knows
    /// this device (`HostRevoked`), or its key changed (6.5). Nil otherwise.
    @Published private(set) var failure: TerminalFailure?
    @Published var message: String?
    @Published var linkSheet: TerminalLinkSheet?
    @Published var pendingPaste: TerminalPendingPaste?
    @Published var pendingPrompt: TerminalPendingPrompt?
    @Published var pendingClipboard: TerminalPendingClipboard?
    @Published var showPicker = false
    @Published var searchActive = false
    @Published var searchQuery = ""
    @Published private(set) var searchState: SearchState?
    @Published var fullKeyboard: Bool {
        didSet {
            Self.defaults(set: fullKeyboard, for: Self.fullKeyboardKey)
            view?.terminalInput.applyKeyboardType(full: fullKeyboard)
        }
    }
    /// "Read new output" (14.4): the core's setting `Settings.readNewOutput`, shared with the
    /// Settings screen; change it with `setReadNewOutput(_:)`.
    @Published private(set) var readNewOutput: Bool

    /// The attached session, once `attach` returned.
    private(set) var session: TerminalSession?
    /// Settings as last read (font size, key row, privacy, OSC 52 policy).
    private(set) var settings: Settings
    /// The cursor in view points, for IME candidate placement (`on_cursor`).
    private(set) var cursorRect: CGRect?
    /// The selection the core reported, in surface pixels.
    private(set) var selection: SelectionInfo?

    /// The UIKit side (surface and input views); set by the representable.
    weak var view: TerminalContainerView?

    private var surface: RenderSurface?
    private var bridge: TerminalEventsBridge?
    private var attachTask: Task<Void, Never>?
    private var countdown: Timer?
    private var announcer: Timer?
    private var lastAnnounced = ""
    private var observers: [NSObjectProtocol] = []
    private var stopped = false
    private var detachedForBackground = false
    private var lastViewPane: UInt64?

    static let fullKeyboardKey = "terminal.fullKeyboard.v1"

    init(core: MobileCore, host: String, target: AttachTarget) {
        self.core = core
        self.host = host
        self.target = target
        let settings = core.settings()
        self.settings = settings
        let role = core.host(id: host)?.role
        self.readOnly = role == .readOnly
        self.fullKeyboard = Self.defaultsBool(Self.fullKeyboardKey)
        self.readNewOutput = settings.readNewOutput
        observeLifecycle()
    }

    deinit {
        // Main-actor objects are released on the main thread here (the screen's StateObject).
        for o in observers { NotificationCenter.default.removeObserver(o) }
    }

    // MARK: - Attach and detach

    /// Attaches when the screen appears (idempotent).
    func start() {
        stopped = false
        CoreLifecycleBridge.shared.install(core: core)
        // A failure that a retry cannot fix (revoked, key changed) is not dialled again.
        if session == nil && failure == nil { attach() }
        updateAnnouncer()
    }

    /// Detaches when the screen goes away (back navigation).
    func stop() {
        stopped = true
        attachGeneration &+= 1
        attachTask?.cancel()
        attachTask = nil
        countdown?.invalidate()
        countdown = nil
        announcer?.invalidate()
        announcer = nil
        if let session {
            session.detachSurface()
            session.detach()
        }
        session = nil
        hasSession = false
        bridge?.disconnect()
        bridge = nil
        PrivacyCover.hide()
    }

    /// Attaches (first time, after a detach, or from the "Reconnect" button).
    func attach() {
        guard attachTask == nil, !stopped else { return }
        let bridge = TerminalEventsBridge(model: self)
        self.bridge?.disconnect()
        self.bridge = bridge
        // The role is the host's effective role and can change without pairing: read it for
        // every attach, so a role raised on the host types again after a fresh attach.
        setReadOnly(core.host(id: host)?.role == .readOnly)
        // Never asked read-only from the stored role: it may be stale (raised on the host
        // since), and a read-only request pins the attachment. The core and the daemon apply
        // the effective role; the layout says which it is (`handleLayout`).
        let options = AttachOptions(
            target: attachTarget(),
            readOnly: false,
            follow: true,
            detachOthers: false
        )
        attaching = true
        state = .connecting
        stateReportedAt = Date()
        let core = self.core
        let host = self.host
        attachGeneration &+= 1
        let generation = attachGeneration
        attachTask = Task { [weak self] in
            do {
                let attached = try await core.attach(host: host, options: options, events: bridge)
                // A stale attach (the screen left, or "Reconnect" started another): drop it.
                guard let self, !self.stopped, generation == self.attachGeneration else {
                    attached.detach()
                    return
                }
                self.attached(attached)
            } catch {
                guard let self, generation == self.attachGeneration else { return }
                self.attaching = false
                self.attachTask = nil
                TerminalDiagnostics.log("attach failed: \(TerminalDiagnostics.describe(error))")
                if HostRevoked.isRevokedError(error) {
                    // Not retried: the overlay says so and leads back (no "Reconnect").
                    self.message = nil
                    self.failure = .revoked
                    self.state = .ended(reason: HostRevoked.coreSentence)
                } else if case .KeyChanged? = error as? CoreError {
                    self.message = nil
                    self.failure = .keyChanged
                    self.state = .ended(reason: TerminalStrings.fallback(.KeyChanged(host: host)))
                } else {
                    self.message = TerminalStrings.message(for: error)
                    self.state = .detached
                }
            }
        }
    }

    private func attachTarget() -> AttachTarget {
        switch target {
        case .existing:
            return target
        case .new(let name):
            // After the first attach of a new session, re-attach goes to the session it made
            // (the core records it as the last view, 6.3).
            if hasAttachedOnce, let last = core.lastView(), last.host == host {
                lastViewPane = last.pane
                return .existing(id: last.session)
            }
            return .new(name: name)
        }
    }

    private var hasAttachedOnce = false
    /// Counts attach attempts; only the newest one's result is used.
    private var attachGeneration: UInt64 = 0

    private func attached(_ attached: TerminalSession) {
        attachTask = nil
        attaching = false
        session = attached
        hasSession = true
        hasAttachedOnce = true
        detachedForBackground = false
        message = nil
        attached.setFontSize(points: TerminalGestureState.clampFontSize(settings.fontSize))
        if let surface {
            attachSurface(surface, to: attached)
        }
        handleLayout(attached.layout())
        handleState(attached.state())
        // View only: the terminal keeps a hardware keyboard's focus so typing is swallowed
        // there and does not reach the top bar (no soft keyboard shows).
        if readOnly { view?.terminalInput.focusViewOnly() }
        if let pane = lastViewPane {
            attached.focusPane(pane: pane)
            lastViewPane = nil
        }
    }

    /// The surface view made its render surface.
    func surfaceCreated(_ surface: RenderSurface) {
        self.surface = surface
        if let session { attachSurface(surface, to: session) }
    }

    func surfaceFailed(_ error: Error) {
        TerminalDiagnostics.log("renderer: surface failed: \(TerminalDiagnostics.describe(error))")
        message = TerminalStrings.message(for: error)
    }

    /// The surface view is going away.
    func surfaceReleased() {
        session?.detachSurface()
        surface = nil
    }

    private func attachSurface(_ surface: RenderSurface, to session: TerminalSession) {
        do {
            try session.attachSurface(surface: surface)
            TerminalDiagnostics.log("renderer: backend \(surface.backend())")
        } catch {
            TerminalDiagnostics.log("renderer: attach failed: \(TerminalDiagnostics.describe(error))")
            message = TerminalStrings.message(for: error)
        }
    }

    /// The "Reconnect" button: a fresh attach. Offered only while the attachment is detached
    /// and the core is not resuming it (see `sceneWillEnterForeground`).
    func reattach() {
        guard failure == nil else { return }
        if let session {
            session.detachSurface()
            session.detach()
        }
        session = nil
        hasSession = false
        attachTask?.cancel()
        attachTask = nil
        attach()
    }

    // MARK: - Events (on the main thread, from the bridge)

    func handleState(_ new: ConnState) {
        state = new
        stateReportedAt = Date()
        now = stateReportedAt
        if case .reconnecting = new {
            startCountdown()
        } else {
            countdown?.invalidate()
            countdown = nil
        }
        if case .ended(let reason) = new {
            if HostRevoked.matches(reason) { failure = .revoked }
            handleEnded(reason)
        }
        view?.terminalInput.connectionChanged(live: TerminalStrings.isLive(new))
    }

    func handleLayout(_ new: LayoutSummary) {
        layout = new
        // Follows the role mid-session: lowered on the host, the screen turns view only at
        // once (banner, no keyboard or key row, typing swallowed); a raised role arrives with
        // the layout of a fresh attach.
        setReadOnly(new.role == .readOnly)
    }

    private func setReadOnly(_ on: Bool) {
        guard on != readOnly else { return }
        readOnly = on
        view?.terminalInput.applyReadOnly(on)
    }

    func handleTitle(_ new: String) { title = new }

    func handleBell() {
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }

    func handleCursor(_ rect: Rect) {
        cursorRect = TerminalGestureState.toView(rect, scale: view?.scale ?? 1)
        view?.terminalInput.cursorMoved()
    }

    func handleSelection(_ new: SelectionInfo?) {
        selection = new
        view?.terminalInput.showSelection(new)
    }

    /// OSC 52 (5.5): the core fires this under the policies Allow and Ask, never under Never.
    /// Allow (`allowed`): write at once, ask nothing, answer nothing. Ask: one question; the
    /// core drops a second write while one is open.
    func handleClipboard(_ request: ClipboardRequest) {
        if request.allowed {
            Self.putOnClipboard(request.text, clearAfter: settings.clipboardClear)
        } else {
            pendingClipboard = TerminalPendingClipboard(request: request)
        }
    }

    func answerClipboard(_ pending: TerminalPendingClipboard, allow: Bool) {
        if allow { Self.putOnClipboard(pending.request.text, clearAfter: settings.clipboardClear) }
        session?.allowClipboard(allow: allow)
        pendingClipboard = nil
    }

    func handlePrompt(_ prompt: PromptInfo) {
        // 5.5: shown only on admin devices (the daemon sends them to admin peers anyway).
        guard layout?.role == .admin else {
            session?.answerPrompt(id: prompt.id, accept: false)
            return
        }
        pendingPrompt = TerminalPendingPrompt(prompt: prompt)
    }

    func answerPrompt(_ pending: TerminalPendingPrompt, accept: Bool) {
        session?.answerPrompt(id: pending.prompt.id, accept: accept)
        pendingPrompt = nil
    }

    func handleEnded(_ reason: String) {
        if case .ended = state {} else {
            state = .ended(reason: reason)
            stateReportedAt = Date()
        }
        countdown?.invalidate()
        countdown = nil
        view?.terminalInput.resignFirstResponder()
    }

    var isEnded: Bool {
        if case .ended = state { return true }
        return false
    }

    var isDetached: Bool {
        if case .detached = state { return true }
        return false
    }

    /// "Reconnect" is offered for a detached attachment only: an ended session cannot be
    /// re-attached, and a failure (`failure`) would be refused again.
    var canReconnect: Bool { isDetached && failure == nil }

    /// The overlay's sentence (ended, detached or failed); the bar keeps the short state.
    var overlayText: String {
        switch failure {
        case .revoked?:
            return TerminalStrings.revoked
        case .keyChanged?:
            return TerminalStrings.fallback(.KeyChanged(host: host))
        case nil:
            if case .ended(let reason) = state { return TerminalStrings.endedText(reason) }
            return stateText
        }
    }

    var stateText: String {
        var left: Int?
        if case .reconnecting(_, let nextInMs) = state {
            left = ReconnectCountdown.secondsLeft(nextInMs: nextInMs, reportedAt: stateReportedAt, now: now)
        }
        if failure == .keyChanged { return TerminalStrings.keyChanged }
        return TerminalStrings.state(state, secondsLeft: left)
    }

    private func startCountdown() {
        guard countdown == nil else { return }
        let timer = Timer(timeInterval: 1, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated { self?.now = Date() }
        }
        RunLoop.main.add(timer, forMode: .common)
        countdown = timer
    }

    // MARK: - Input (from TerminalInputView)

    func sendKey(_ code: KeyCode, _ mods: Modifiers, repeat isRepeat: Bool = false, release: Bool = false, hardware: Bool) {
        guard !readOnly, let session else { return }
        _ = session.key(event: KeyEvent(code: code, modifiers: mods, repeat: isRepeat, release: release, hardware: hardware))
    }

    func sendText(_ text: String) {
        guard !readOnly, let session, !text.isEmpty else { return }
        session.text(text: text)
    }

    func compose(_ preedit: String, cursor: UInt32) {
        guard !readOnly, let session else { return }
        session.compose(preedit: preedit, cursor: cursor)
    }

    func deleteBackward() {
        guard !readOnly, let session else { return }
        session.deleteBackward(chars: 1)
    }

    /// Paste from the key row, the edit menu or Command-V (5.5).
    func paste() {
        guard !readOnly, let session else { return }
        guard let text = UIPasteboard.general.string, !text.isEmpty else {
            message = TerminalStrings.nothingToPaste
            return
        }
        switch session.paste(text: text) {
        case .sent:
            break
        case .needsConfirm(let lines):
            pendingPaste = TerminalPendingPaste(text: text, lines: lines)
        case .refused(let reason):
            message = reason.isEmpty ? TerminalStrings.fallback(.ReadOnly) : reason
        }
    }

    func confirmPaste(_ pending: TerminalPendingPaste) {
        session?.pasteConfirmed(text: pending.text)
        pendingPaste = nil
    }

    func scroll(pixels: Float) {
        guard pixels != 0 else { return }
        session?.scroll(pixels: pixels)
    }

    /// View-only sessions with a hardware keyboard: the up and down arrows scroll the local
    /// history by lines (positive: towards older output), Page Up and Page Down by screens.
    func scrollLines(_ lines: Int) {
        let scale = view?.scale ?? 2
        let lineHeight = max(cursorRect?.height ?? 0, 12)
        scroll(pixels: Float(CGFloat(lines) * lineHeight * scale))
    }

    func scrollPages(_ pages: Int) {
        let scale = view?.scale ?? 2
        let height = max(view?.bounds.height ?? 0, 100)
        scroll(pixels: Float(CGFloat(pages) * height * 0.9 * scale))
    }

    /// A tap: what the core decided (a click, the keyboard, a link).
    func tap(at point: CGPoint) -> TapOutcome? {
        guard let session else { return nil }
        let outcome = session.tap(at: surfacePoint(point))
        if case .link(let link) = outcome {
            linkSheet = TerminalLinkSheet(link: link)
        }
        return outcome
    }

    func doubleTap(at point: CGPoint) { session?.doubleTap(at: surfacePoint(point)) }
    func longPress(at point: CGPoint) { session?.longPress(at: surfacePoint(point)) }
    func moveHandle(_ handle: SelectionHandle, to point: CGPoint) {
        session?.moveHandle(handle: handle, to: surfacePoint(point))
    }
    func clearSelection() { session?.clearSelection() }
    func selectAll() { session?.selectAll() }
    func nextPane(forward: Bool) { session?.nextPane(forward: forward) }
    func selectTab(_ index: UInt32) { session?.selectTab(index: index) }
    func focusPane(_ id: UInt64) { session?.focusPane(pane: id) }

    /// Copy: plain text to the clipboard, local only, with the 2-minute expiry when the
    /// setting is on (5.5, 15.2 P4).
    func copySelection() {
        guard let text = session?.selectionText(), !text.isEmpty else { return }
        Self.putOnClipboard(text, clearAfter: settings.clipboardClear)
        UIAccessibility.post(notification: .announcement, argument: TerminalStrings.copiedAnnouncement)
        session?.clearSelection()
    }

    /// "Search" from the selection menu: opens the search field with the selected text.
    func searchSelection() {
        let text = session?.selectionText() ?? ""
        searchQuery = String(text.prefix(200))
        searchActive = true
        session?.clearSelection()
        if !searchQuery.isEmpty { runSearch(backwards: true) }
    }

    func runSearch(backwards: Bool) {
        guard let session, !searchQuery.isEmpty else { return }
        searchState = session.search(query: searchQuery, backwards: backwards)
    }

    func endSearch() {
        session?.searchEnd()
        searchActive = false
        searchQuery = ""
        searchState = nil
    }

    func openLink(_ link: LinkInfo) {
        linkSheet = nil
        // The core's link policy decides `openable` (https, http, mailto, 5.5).
        guard link.openable, let url = URL(string: link.url) else {
            message = TerminalStrings.linkNotOpenable
            return
        }
        UIApplication.shared.open(url)
    }

    func copyLink(_ link: LinkInfo) {
        Self.putOnClipboard(link.url, clearAfter: settings.clipboardClear)
        linkSheet = nil
    }

    func visibleText() -> String {
        session?.visibleText() ?? ""
    }

    private func surfacePoint(_ p: CGPoint) -> Point {
        TerminalGestureState.toSurface(p, scale: view?.scale ?? 1)
    }

    // MARK: - Font size (pinch; persisted per device in the settings, 5.5)

    var fontSize: Float { TerminalGestureState.clampFontSize(settings.fontSize) }

    func previewFontSize(_ size: Float) {
        session?.setFontSize(points: size)
    }

    func commitFontSize(_ size: Float) {
        var updated = core.settings()
        updated.fontSize = size
        do {
            try core.updateSettings(settings: updated)
            settings = updated
        } catch {
            settings.fontSize = size
            message = TerminalStrings.message(for: error)
        }
    }

    // MARK: - Key row

    var keyRowItems: [KeyRowItem] {
        settings.keyRow.isEmpty ? TerminalKeyMapping.defaultKeyRow : settings.keyRow
    }

    // MARK: - Clipboard

    static func putOnClipboard(_ text: String, clearAfter: Bool) {
        var options: [UIPasteboard.OptionsKey: Any] = [.localOnly: true]
        if clearAfter {
            options[.expirationDate] = Date().addingTimeInterval(120)
        }
        UIPasteboard.general.setItems([[UTType.utf8PlainText.identifier: text]], options: options)
    }

    // MARK: - Accessibility: "Read new output" (14.4)

    /// The terminal menu's switch: saves the core's setting (the Settings screen shows the
    /// same one).
    func setReadNewOutput(_ on: Bool) {
        var updated = core.settings()
        updated.readNewOutput = on
        do {
            try core.updateSettings(settings: updated)
            settings = updated
            readNewOutput = on
        } catch {
            message = TerminalStrings.message(for: error)
        }
        updateAnnouncer()
    }

    private func updateAnnouncer() {
        announcer?.invalidate()
        announcer = nil
        guard readNewOutput, !stopped else { return }
        lastAnnounced = visibleText()
        let timer = Timer(timeInterval: OutputAnnouncer.minInterval, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated { self?.announceNewOutput() }
        }
        RunLoop.main.add(timer, forMode: .common)
        announcer = timer
    }

    private func announceNewOutput() {
        guard UIAccessibility.isVoiceOverRunning, session != nil else { return }
        let current = visibleText()
        let fresh = OutputAnnouncer.newOutput(old: lastAnnounced, new: current)
        lastAnnounced = current
        if !fresh.isEmpty {
            UIAccessibility.post(notification: .announcement, argument: fresh)
        }
    }

    // MARK: - Lifecycle (12.2, 15.2 P3)

    private func observeLifecycle() {
        let nc = NotificationCenter.default
        func on(_ name: Notification.Name, _ body: @escaping @MainActor (TerminalViewModel, Notification) -> Void) {
            observers.append(nc.addObserver(forName: name, object: nil, queue: .main) { [weak self] note in
                MainActor.assumeIsolated {
                    guard let self else { return }
                    body(self, note)
                }
            })
        }
        on(UIScene.willDeactivateNotification) { m, _ in m.sceneWillResignActive() }
        on(UIScene.didActivateNotification) { m, _ in m.sceneDidBecomeActive() }
        on(UIScene.didEnterBackgroundNotification) { m, _ in m.sceneDidEnterBackground() }
        on(UIScene.willEnterForegroundNotification) { m, _ in m.sceneWillEnterForeground() }
        on(.coreGraceEnded) { m, note in m.graceEnded(early: CoreLifecycleBridge.isEarly(note)) }
        on(UIScreen.capturedDidChangeNotification) { m, _ in m.captureChanged() }
    }

    /// The app switcher snapshot is taken after this: cover now (15.2 P3; default on).
    private func sceneWillResignActive() {
        guard !stopped, settings.secureScreen else { return }
        PrivacyCover.show(on: view?.window)
        view?.surfaceView.setVisible(false)
    }

    private func sceneDidBecomeActive() {
        guard !stopped else { return }
        if isCaptured && settings.secureScreen { return }
        PrivacyCover.hide()
        view?.surfaceView.setVisible(true)
    }

    private func captureChanged() {
        guard !stopped, settings.secureScreen else { return }
        if isCaptured {
            PrivacyCover.show(on: view?.window)
            view?.surfaceView.setVisible(false)
        } else if UIApplication.shared.applicationState == .active {
            PrivacyCover.hide()
            view?.surfaceView.setVisible(true)
        }
    }

    private var isCaptured: Bool {
        view?.window?.windowScene?.screen.isCaptured ?? false
    }

    /// 12.2: the renderer stops drawing; the attachment stays for the grace (5.9). The one
    /// background task that holds the process open for it is `CoreLifecycleBridge`'s.
    private func sceneDidEnterBackground() {
        guard !stopped else { return }
        view?.surfaceView.setVisible(false)
        view?.terminalInput.stopKeyRepeat()
    }

    /// The grace ended (`.coreGraceEnded`, posted before the background task ends).
    /// - On time: the core's own grace (the same 25 s, started a moment earlier) has detached
    ///   the attachment; the core re-attaches it by itself on the foreground (12.3). Nothing
    ///   to do: a `detach()` here would stop that re-attach.
    /// - Early (iOS is ending the background task before the grace ran out): the core does not
    ///   know, so the detach is sent here before the task ends (12.2). After this shell-side
    ///   detach the core does not re-attach; the foreground attaches again.
    private func graceEnded(early: Bool) {
        guard !stopped, early else { return }
        if let session {
            session.detachSurface()
            session.detach()
            detachedForBackground = true
        }
        session = nil
        hasSession = false
    }

    /// Back within the grace: nothing to do. After the core's grace detach: the core
    /// re-attaches by itself on `onForeground` (12.3, its lifecycle contract) and reports
    /// through the same attachment's events; this screen does NOT re-attach too, which would
    /// detach the attachment the core is resuming and dial a second one (the defect the Android
    /// app had). The shell attaches itself only after its own detach (an early end of the
    /// background task, `graceEnded(early: true)`), after which the core does not re-attach.
    /// If the core's re-attach fails, the state stays detached and the overlay offers
    /// "Reconnect".
    private func sceneWillEnterForeground() {
        guard !stopped else { return }
        settings = core.settings()
        if readNewOutput != settings.readNewOutput {
            readNewOutput = settings.readNewOutput
            updateAnnouncer()
        }
        view?.terminalInput.settingsChanged()
        view?.surfaceView.retry()
        if detachedForBackground {
            detachedForBackground = false
            attach()
        }
    }

    // MARK: - Preferences of this screen (not secrets; per device)

    private static func defaultsBool(_ key: String) -> Bool {
        UserDefaults.standard.bool(forKey: key)
    }

    private static func defaults(set value: Bool, for key: String) {
        UserDefaults.standard.set(value, forKey: key)
    }
}
