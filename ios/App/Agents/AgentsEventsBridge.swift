import Foundation

/// One callback of `AgentsEvents`, carried to the main thread.
enum AgentsEvent {
    case sessions([AgentSession])
    case transcript(agentSession: String, entries: [TranscriptEntry], more: Bool)
    case permission(PermissionRequest)
    case permissionClosed(id: String, outcome: PermissionOutcome)
    case result(op: String, ok: Bool, message: String)
    case closed(reason: String)
}

/// The `AgentsEvents` object handed to the core. Callbacks arrive on core threads (11.1);
/// each one is queued on the main queue in arrival order (`DispatchQueue.main` is FIFO, which
/// a `Task { @MainActor in }` per callback would not guarantee) and applied to the view model
/// there. It never blocks and never calls back into the core.
///
/// The bridge holds the view model weakly (the core holds the bridge until the channel is
/// dropped) and stamps every event with the generation of the channel it belongs to, so events
/// of a channel the screen already replaced are dropped.
final class AgentsEventsBridge: AgentsEvents, @unchecked Sendable {
    private weak var model: AgentsViewModel?
    private let generation: Int

    init(model: AgentsViewModel, generation: Int) {
        self.model = model
        self.generation = generation
    }

    func onSessions(sessions: [AgentSession]) {
        deliver(.sessions(sessions))
    }

    func onTranscript(agentSession: String, entries: [TranscriptEntry], more: Bool) {
        deliver(.transcript(agentSession: agentSession, entries: entries, more: more))
    }

    func onPermission(request: PermissionRequest) {
        deliver(.permission(request))
    }

    func onPermissionClosed(id: String, outcome: PermissionOutcome) {
        deliver(.permissionClosed(id: id, outcome: outcome))
    }

    func onResult(op: String, ok: Bool, message: String) {
        deliver(.result(op: op, ok: ok, message: message))
    }

    func onClosed(reason: String) {
        deliver(.closed(reason: reason))
    }

    private func deliver(_ event: AgentsEvent) {
        let generation = self.generation
        DispatchQueue.main.async { [weak model = self.model] in
            MainActor.assumeIsolated {
                model?.apply(event, generation: generation)
            }
        }
    }
}
