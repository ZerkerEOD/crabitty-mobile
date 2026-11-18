import Foundation

/// Holds the open channel outside the main actor, so `deinit` can close it.
final class AgentsChannelBox: @unchecked Sendable {
    private let lock = NSLock()
    private var channel: AgentsChannelProtocol?

    var current: AgentsChannelProtocol? {
        lock.lock()
        defer { lock.unlock() }
        return channel
    }

    /// Stores `channel` and closes the one it replaces.
    func set(_ channel: AgentsChannelProtocol?) {
        lock.lock()
        let old = self.channel
        self.channel = channel
        lock.unlock()
        if let old, old !== channel { old.closeChannel() }
    }

    func close() {
        set(nil)
    }
}

/// View model of the agents screens of one host (mobile.md 5.6, 9): the agent sessions, the
/// pending permission requests, and the transcript of the session on screen.
///
/// Rules it enforces for the screens:
/// - **May decide** (9): "Allow" and "Deny" exist only when the channel says this device may
///   decide (`canDecide()`, the plugin's `can_decide` for an admin peer) *and* the request says
///   so (`canAnswer`). Otherwise the card is read-only with `AgentsText.approvalsNeedAdmin`.
///   The core and the daemon refuse too (15.2 P11); this is not the only check.
/// - **Prompt** (5.6): read-write and admin devices, for a session that is not read-only and
///   has not ended.
/// - Every binding error becomes a plain sentence; with the Rust stubs ("not implemented") the
///   screen shows that sentence and a retry, and stays usable.
@MainActor
final class AgentsViewModel: ObservableObject {
    enum Phase: Equatable {
        case idle
        case opening
        case open
        case failed(String)
        case closed(String)
    }

    let host: String

    @Published private(set) var phase: Phase = .idle
    @Published private(set) var hostTitle: String?
    @Published private(set) var role: DeviceRole?
    @Published private(set) var secureScreen = true
    /// Sessions in display order (see `ordered(_:)`).
    @Published private(set) var sessions: [AgentSession] = []
    /// Pending requests, most urgent first.
    @Published private(set) var pending: [PermissionRequest] = []
    @Published private(set) var canDecide = false
    /// Requests answered here whose outcome has not arrived yet.
    @Published private(set) var deciding: Set<String> = []
    /// A transient information line (a request ended, a deep link's target is gone).
    @Published var notice: String?
    /// The last failed action, as a sentence.
    @Published var actionError: String?

    /// The session whose transcript is on screen (subscribed).
    @Published private(set) var focused: String?
    @Published private(set) var transcript = TranscriptStore()
    @Published private(set) var loadingEarlier = false

    /// Navigation: the session whose transcript is pushed (list taps and deep links).
    @Published var selection: String?

    private let source: AgentsSource
    private let box = AgentsChannelBox()
    private(set) var generation = 0
    private var deepLink: AgentsDeepLink?
    private var loadToken = 0
    /// A `load_more` is out for the focused session and its page has not arrived yet.
    private var olderPageRequested = false
    /// How long "Loading earlier entries" waits for the core before the button comes back.
    var loadEarlierTimeout: TimeInterval = 10

    init(host: String, source: AgentsSource, deepLink: AgentsDeepLink? = nil) {
        self.host = host
        self.source = source
        self.deepLink = deepLink
    }

    deinit {
        box.close()
    }

    // MARK: - Opening and closing

    /// Opens the host's agents channel; no-op while opening or open.
    func open() async {
        switch phase {
        case .opening, .open: return
        case .idle, .failed, .closed: break
        }
        generation += 1
        let gen = generation
        phase = .opening
        refreshHost()
        let bridge = AgentsEventsBridge(model: self, generation: gen)
        do {
            let channel = try await source.openAgents(host: host, events: bridge)
            guard gen == generation else {
                channel.closeChannel()
                return
            }
            box.set(channel)
            phase = .open
            canDecide = channel.canDecide()
            sessions = AgentsViewModel.ordered(channel.sessions())
            pending = AgentsViewModel.ordered(channel.pending())
            if let id = focused {
                // A new channel: read its snapshot once; its events then carry only new entries.
                olderPageRequested = false
                channel.subscribe(agentSession: id)
                transcript.replace(with: channel.transcript(agentSession: id), more: transcript.more)
            }
            resolveDeepLink(final: false)
        } catch {
            guard gen == generation else { return }
            phase = .failed(AgentsText.sentence(for: error))
        }
    }

    /// Retry after a failure or a closed channel.
    func retry() async {
        await open()
    }

    /// Pull to refresh: re-reads the open channel's state, or opens it again.
    func refresh() async {
        guard phase == .open, let channel = box.current else {
            await open()
            return
        }
        refreshHost()
        canDecide = channel.canDecide()
        sessions = AgentsViewModel.ordered(channel.sessions())
        pending = AgentsViewModel.ordered(channel.pending())
    }

    /// Closes the channel (the screen went away for good).
    func close() {
        generation += 1
        box.close()
        deciding.removeAll()
        loadingEarlier = false
        olderPageRequested = false
        phase = .idle
    }

    /// The app came back to the foreground: reopen a channel the core closed in the
    /// background (12.2) and re-read the host and the privacy setting.
    func becameActive() {
        refreshHost()
        if case .closed = phase {
            Task { await open() }
        }
    }

    private func refreshHost() {
        role = source.hostRole(host: host)
        hostTitle = source.hostName(host: host)
        secureScreen = source.secureScreen()
    }

    // MARK: - Events from the core

    func apply(_ event: AgentsEvent, generation gen: Int) {
        guard gen == generation else { return }
        switch event {
        case .sessions(let list):
            sessions = AgentsViewModel.ordered(list)
            resolveDeepLink(final: true)
        case .transcript(let id, let entries, let more):
            guard id == focused else { return }
            // The contract (11.2): new entries only, oldest first; the answer to `load_more`
            // comes first in a callback of its own. A page counts as the older one only while
            // a request is out and the page does end before what is shown (so a late or lost
            // answer never puts new entries in front).
            if olderPageRequested, TranscriptStore.isOlder(entries, than: transcript) {
                olderPageRequested = false
                loadingEarlier = false
                transcript.prepend(entries, more: more)
            } else {
                transcript.append(entries, more: more)
            }
        case .permission(let request):
            var list = pending.filter { $0.id != request.id }
            list.append(request)
            pending = AgentsViewModel.ordered(list)
            if let channel = box.current { canDecide = channel.canDecide() }
        case .permissionClosed(let id, let outcome):
            let tool = pending.first { $0.id == id }?.tool
            pending.removeAll { $0.id == id }
            let answeredHere = deciding.remove(id) != nil
            if tool != nil || answeredHere {
                notice = AgentsText.outcome(outcome, tool: tool)
            }
        case .result(let op, let ok, let message):
            guard !ok else { return }
            let base: String
            // `op` is exactly "decide" or "prompt" (11.2); anything else gets the plain sentence.
            switch op {
            case "decide":
                deciding.removeAll()
                base = AgentsText.decideFailed
            case "prompt":
                base = AgentsText.promptFailed
            default:
                base = AgentsText.genericFailure
            }
            actionError = message.isEmpty ? base : "\(base) \(message)"
        case .closed:
            box.set(nil)
            deciding.removeAll()
            loadingEarlier = false
            olderPageRequested = false
            phase = .closed(AgentsText.channelClosed)
        }
    }

    // MARK: - Sessions and transcript

    func session(_ id: String) -> AgentSession? {
        sessions.first { $0.id == id }
    }

    func pending(for agentSession: String) -> [PermissionRequest] {
        pending.filter { $0.agentSession == agentSession }
    }

    /// Follows `id`'s transcript (the transcript screen appeared).
    func focus(_ id: String) {
        guard focused != id else { return }
        if let old = focused { box.current?.unsubscribe(agentSession: old) }
        focused = id
        transcript = TranscriptStore()
        loadingEarlier = false
        olderPageRequested = false
        if let channel = box.current {
            channel.subscribe(agentSession: id)
            transcript.replace(with: channel.transcript(agentSession: id), more: false)
        }
    }

    /// Stops following `id` (the transcript screen went away); drops its entries.
    func unfocus(_ id: String) {
        guard focused == id else { return }
        box.current?.unsubscribe(agentSession: id)
        focused = nil
        transcript = TranscriptStore()
        loadingEarlier = false
        olderPageRequested = false
    }

    /// Asks the core for older entries of the focused session; one request at a time.
    func loadEarlier() {
        guard let id = focused, transcript.more, !loadingEarlier, let channel = box.current else { return }
        loadingEarlier = true
        olderPageRequested = true
        loadToken += 1
        let token = loadToken
        channel.loadMore(agentSession: id)
        let timeout = loadEarlierTimeout
        Task { [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(timeout * 1_000_000_000))
            guard let self, self.loadToken == token else { return }
            self.loadingEarlier = false
        }
    }

    // MARK: - Permission requests

    /// The may-decide rule of section 9.
    func mayDecide(_ request: PermissionRequest) -> Bool {
        phase == .open && canDecide && request.canAnswer
    }

    func decide(_ id: String, allow: Bool) {
        guard let request = pending.first(where: { $0.id == id }) else {
            notice = AgentsText.requestGone
            return
        }
        guard mayDecide(request) else {
            actionError = AgentsText.approvalsNeedAdmin
            return
        }
        guard !deciding.contains(id), let channel = box.current else { return }
        do {
            try channel.decide(id: id, allow: allow)
            deciding.insert(id)
        } catch {
            actionError = AgentsText.sentence(for: error)
        }
    }

    // MARK: - Prompt

    /// Whether this device may send text to the agent of `id` (5.6: read-write and admin).
    func canPrompt(_ id: String) -> Bool {
        promptBlockedReason(id) == nil
    }

    /// Why the prompt field is hidden, or nil when it is shown.
    func promptBlockedReason(_ id: String) -> String? {
        if role == .readOnly { return "This device is paired as view only." }
        guard phase == .open else { return "Not connected to the host." }
        guard let session = session(id) else { return AgentsText.sessionGone }
        if session.state == .ended { return "This agent session has ended." }
        if session.readOnly { return "This agent session is read-only." }
        return nil
    }

    /// Sends `text`; returns true when it was handed to the core (the field may be cleared).
    @discardableResult
    func sendPrompt(_ id: String, text: String) -> Bool {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return false }
        guard canPrompt(id), let channel = box.current else {
            actionError = promptBlockedReason(id) ?? AgentsText.promptFailed
            return false
        }
        do {
            try channel.prompt(agentSession: id, text: text)
            return true
        } catch {
            actionError = AgentsText.sentence(for: error)
            return false
        }
    }

    // MARK: - Deep links

    /// Follows a link posted while the screen is open (or before it opened).
    func follow(_ link: AgentsDeepLink) {
        guard link.host == host else { return }
        deepLink = link
        if phase == .open { resolveDeepLink(final: true) }
    }

    /// `final` is false for the snapshot read at open (the session may still arrive with the
    /// first `on_sessions`) and true afterwards.
    private func resolveDeepLink(final: Bool) {
        guard let link = deepLink else { return }
        if let id = link.agentSession {
            if session(id) != nil {
                deepLink = nil
                selection = id
                checkPermission(link)
            } else if final {
                deepLink = nil
                notice = AgentsText.sessionGone
            }
        } else {
            deepLink = nil
            checkPermission(link)
        }
    }

    private func checkPermission(_ link: AgentsDeepLink) {
        guard link.forPermission else { return }
        let waiting = pending.contains { request in
            link.agentSession.map { request.agentSession == $0 } ?? true
        }
        if !waiting { notice = AgentsText.requestGone }
    }

    // MARK: - Ordering (our choice; the spec is silent)

    /// Sessions still running (attention, waiting, working, unknown) before finished and
    /// ended ones; within each group the most recently updated first; then by id, so the
    /// order is total and does not flicker.
    static func ordered(_ sessions: [AgentSession]) -> [AgentSession] {
        sessions.sorted { a, b in
            let ga = a.state.agentsGroup, gb = b.state.agentsGroup
            if ga != gb { return ga < gb }
            if a.updatedMs != b.updatedMs { return a.updatedMs > b.updatedMs }
            return a.id < b.id
        }
    }

    /// Requests expiring first come first; then by id.
    static func ordered(_ requests: [PermissionRequest]) -> [PermissionRequest] {
        requests.sorted { a, b in
            a.expiresMs != b.expiresMs ? a.expiresMs < b.expiresMs : a.id < b.id
        }
    }
}

extension AgentState {
    /// 0 for sessions still running, 1 for finished or ended ones.
    var agentsGroup: Int {
        switch self {
        case .attention, .waiting, .working, .unknown: return 0
        case .finished, .ended: return 1
        }
    }
}
