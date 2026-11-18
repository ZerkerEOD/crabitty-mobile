import Combine
import UIKit
import UniformTypeIdentifiers

/// What the terminal screen attaches to: an existing session (`Route.terminal`) or a new one
/// (the session list's "New session", mobile.md 5.4).
enum TerminalTarget: Hashable {
    case existing(id: String)
    case new(name: String?)
}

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

/// An OSC 52 clipboard write waiting for the user (policy Ask).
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
    let target: TerminalTarget

    // Published screen state
    @Published private(set) var state: ConnState = .connecting
    @Published private(set) var stateReportedAt = Date()
    @Published private(set) var now = Date()
    @Published private(set) var layout: LayoutSummary?
    @Published private(set) var title = ""
    @Published private(set) var readOnly: Bool
    @Published private(set) var attaching = false
    @Published private(set) var hasSession = false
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
    @Published var readNewOutput: Bool {
        didSet {
            Self.defaults(set: readNewOutput, for: Self.readOutputKey)
            updateAnnouncer()
        }
    }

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
    private var backgroundTask: UIBackgroundTaskIdentifier = .invalid
    private var graceTimer: Timer?
    private var stopped = false
    private var detachedForBackground = false
    private var lastViewPane: UInt64?

    static let fullKeyboardKey = "terminal.fullKeyboard.v1"
    static let readOutputKey = "terminal.readNewOutput.v1"
    /// The grace while in the background on iOS (5.9: until the background task window ends,
    /// at most 25 s).
    static let backgroundGrace: TimeInterval = 25

    init(core: MobileCore, host: String, target: TerminalTarget) {
        self.core = core
        self.host = host
        self.target = target
        self.settings = core.settings()
        let role = core.host(id: host)?.role
        self.readOnly = role == .readOnly
        self.fullKeyboard = Self.defaultsBool(Self.fullKeyboardKey)
        self.readNewOutput = Self.defaultsBool(Self.readOutputKey)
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
        if session == nil { attach() }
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
        endBackgroundTask()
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
        let options = AttachOptions(
            target: attachTarget(),
            readOnly: readOnly,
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
                self.message = TerminalStrings.message(for: error)
                if case .KeyChanged? = error as? CoreError {
                    self.state = .ended(reason: TerminalStrings.fallback(.KeyChanged(host: host)))
                } else {
                    self.state = .detached
                }
            }
        }
    }

    private func attachTarget() -> AttachTarget {
        switch target {
        case .existing(let id):
            return .existing(id: id)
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
        } catch {
            message = TerminalStrings.message(for: error)
        }
    }

    /// The "Reconnect" button: a fresh attach.
    func reattach() {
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
            handleEnded(reason)
        }
        view?.terminalInput.connectionChanged(live: TerminalStrings.isLive(new))
    }

    func handleLayout(_ new: LayoutSummary) {
        layout = new
        if new.role == .readOnly, !readOnly {
            readOnly = true
            view?.terminalInput.applyReadOnly(true)
        }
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

    func handleClipboard(_ request: ClipboardRequest) {
        switch settings.osc52 {
        case .allow:
            Self.putOnClipboard(request.text, clearAfter: settings.clipboardClear)
            session?.allowClipboard(allow: true)
        case .never:
            session?.allowClipboard(allow: false)
        case .ask:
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

    var stateText: String {
        var left: Int?
        if case .reconnecting(_, let nextInMs) = state {
            left = ReconnectCountdown.secondsLeft(nextInMs: nextInMs, reportedAt: stateReportedAt, now: now)
        }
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

    /// 12.2: the renderer stops drawing; the attachment stays for the grace (5.9), held open
    /// by a background task; when the task's time runs out the detach is sent first.
    private func sceneDidEnterBackground() {
        guard !stopped else { return }
        view?.surfaceView.setVisible(false)
        view?.terminalInput.stopKeyRepeat()
        guard session != nil, backgroundTask == .invalid else { return }
        backgroundTask = UIApplication.shared.beginBackgroundTask(withName: "terminal.grace") { [weak self] in
            // The expiration handler runs on the main thread.
            MainActor.assumeIsolated { self?.graceEnded() }
        }
        let timer = Timer(timeInterval: Self.backgroundGrace, repeats: false) { [weak self] _ in
            MainActor.assumeIsolated { self?.graceEnded() }
        }
        RunLoop.main.add(timer, forMode: .common)
        graceTimer = timer
    }

    private func graceEnded() {
        if let session {
            session.detachSurface()
            session.detach()
            detachedForBackground = true
        }
        session = nil
        hasSession = false
        endBackgroundTask()
    }

    private func endBackgroundTask() {
        graceTimer?.invalidate()
        graceTimer = nil
        if backgroundTask != .invalid {
            UIApplication.shared.endBackgroundTask(backgroundTask)
            backgroundTask = .invalid
        }
    }

    /// Back within the grace: nothing to do. After a detach: attach again to the same
    /// session (12.3); the core sends a fresh snapshot.
    private func sceneWillEnterForeground() {
        guard !stopped else { return }
        endBackgroundTask()
        settings = core.settings()
        view?.terminalInput.settingsChanged()
        view?.surfaceView.retry()
        if detachedForBackground || session == nil {
            detachedForBackground = false
            attach()
        } else {
            // The core reconnects live links itself (12.2); if it reports this one detached
            // shortly after, attach again.
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.0) { [weak self] in
                MainActor.assumeIsolated {
                    guard let self, !self.stopped, self.isDetached, self.attachTask == nil else { return }
                    self.reattach()
                }
            }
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
