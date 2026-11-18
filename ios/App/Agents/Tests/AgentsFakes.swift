// Test doubles for the agents view model (AppTests target only; see the integration note at the
// top of AgentsViewModelTests.swift). Written, not run: no Mac (O2).
import Foundation
@testable import App

final class FakeAgentsChannel: AgentsChannelProtocol, @unchecked Sendable {
    var decideAllowed = false
    var sessionsValue: [AgentSession] = []
    var pendingValue: [PermissionRequest] = []
    var transcripts: [String: [TranscriptEntry]] = [:]
    var decideError: Error?
    var promptError: Error?

    private(set) var subscribed: [String] = []
    private(set) var unsubscribed: [String] = []
    private(set) var loadMoreCalls: [String] = []
    private(set) var decisions: [(id: String, allow: Bool)] = []
    private(set) var prompts: [(session: String, text: String)] = []
    private(set) var closeCount = 0

    func canDecide() -> Bool { decideAllowed }
    // INTERFACE-RENAME: the protocol's `close` (see App/App/BindingRenames.swift).
    func close() { closeCount += 1 }
    func decide(id: String, allow: Bool) throws {
        if let decideError { throw decideError }
        decisions.append((id, allow))
    }
    func loadMore(agentSession: String) { loadMoreCalls.append(agentSession) }
    func pending() -> [PermissionRequest] { pendingValue }
    func prompt(agentSession: String, text: String) throws {
        if let promptError { throw promptError }
        prompts.append((agentSession, text))
    }
    func sessions() -> [AgentSession] { sessionsValue }
    func subscribe(agentSession: String) { subscribed.append(agentSession) }
    func transcript(agentSession: String) -> [TranscriptEntry] { transcripts[agentSession] ?? [] }
    func unsubscribe(agentSession: String) { unsubscribed.append(agentSession) }
}

final class FakeAgentsSource: AgentsSource, @unchecked Sendable {
    var role: DeviceRole? = .admin
    var name: String? = "build box"
    var secure = true
    /// Thrown by the next `openAgents` calls while set (the Rust stubs: `.NotImplemented`).
    var openError: Error?
    var channel = FakeAgentsChannel()
    private(set) var openCount = 0
    private(set) var events: AgentsEvents?

    func hostRole(host: String) -> DeviceRole? { role }
    func hostName(host: String) -> String? { name }
    func secureScreen() -> Bool { secure }
    func openAgents(host: String, events: AgentsEvents) async throws -> AgentsChannelProtocol {
        openCount += 1
        self.events = events
        if let openError { throw openError }
        return channel
    }
}

enum AgentsFixtures {
    static func session(
        _ id: String,
        state: AgentState = .working,
        updated: UInt64 = 0,
        readOnly: Bool = false,
        title: String? = nil
    ) -> AgentSession {
        AgentSession(
            id: id, agent: "agent", title: title ?? "Session \(id)", cwd: "/work/\(id)",
            state: state, readOnly: readOnly, updatedMs: updated
        )
    }

    static func request(
        _ id: String,
        session: String = "s1",
        expires: UInt64 = 1_000,
        canAnswer: Bool = true
    ) -> PermissionRequest {
        PermissionRequest(
            id: id, agentSession: session, tool: "Bash", inputSummary: "ls -la",
            expiresMs: expires, canAnswer: canAnswer
        )
    }

    static func entry(_ text: String, at time: UInt64, role: String = "assistant", kind: TranscriptKind = .text) -> TranscriptEntry {
        TranscriptEntry(role: role, kind: kind, text: text, timeMs: time)
    }
}

/// Runs everything already queued on the main queue (the bridge delivers there).
@MainActor
func drainMainQueue() async {
    await withCheckedContinuation { (done: CheckedContinuation<Void, Never>) in
        DispatchQueue.main.async { done.resume() }
    }
}
