// View-model tests of the agents screens (mobile.md 5.6, 9). Written, not run: no Mac (O2).
//
// These files live in the package's own directory (`ios/App/Agents/Tests/`). They belong to
// the AppTests target only: `ios/project.yml` excludes `Agents/Tests/**` from App.
import XCTest
@testable import App

@MainActor
final class AgentsViewModelTests: XCTestCase {
    // XCTest makes a new instance per test method, so these are fresh for every test.
    private let source = FakeAgentsSource()
    private var channel: FakeAgentsChannel { source.channel }

    private func openModel(deepLink: AgentsDeepLink? = nil) async -> AgentsViewModel {
        let model = AgentsViewModel(host: "h1", source: source, deepLink: deepLink)
        await model.open()
        return model
    }

    // MARK: - Error states while the Rust side is stubs

    func testNotImplementedShowsSentenceAndStaysUsable() async {
        source.openError = CoreError.NotImplemented
        let model = await openModel()
        XCTAssertEqual(model.phase, .failed(AgentsText.notAvailable))
        XCTAssertTrue(model.sessions.isEmpty)
        XCTAssertTrue(model.pending.isEmpty)
        XCTAssertFalse(model.canPrompt("s1"))
        // Actions are harmless without a channel.
        model.decide("r1", allow: true)
        XCTAssertEqual(model.notice, AgentsText.requestGone)
        model.loadEarlier()
        XCTAssertFalse(model.loadingEarlier)
        // Retry reaches the core again and succeeds once the core does.
        source.openError = nil
        await model.retry()
        XCTAssertEqual(source.openCount, 2)
        XCTAssertEqual(model.phase, .open)
    }

    func testCoreMessagesAreShownAndOthersGetOwnSentences() {
        XCTAssertEqual(AgentsText.sentence(for: CoreError.unreachable("The host cannot be reached.")),
                       "The host cannot be reached.")
        XCTAssertEqual(AgentsText.sentence(for: CoreError.refused("")), AgentsText.genericFailure)
        XCTAssertEqual(AgentsText.sentence(for: CoreError.internalFailure("panic at api.rs:12")),
                       AgentsText.genericFailure)
        XCTAssertEqual(AgentsText.sentence(for: CoreError.NotImplemented), AgentsText.notAvailable)
        XCTAssertEqual(AgentsText.sentence(for: CoreError.NotPaired(host: "h1")), "This host is no longer paired.")
        struct Other: Error {}
        XCTAssertEqual(AgentsText.sentence(for: Other()), AgentsText.genericFailure)
    }

    func testUnreachableOpenFailsWithCoreSentence() async {
        source.openError = CoreError.unreachable("The host cannot be reached.")
        let model = await openModel()
        XCTAssertEqual(model.phase, .failed("The host cannot be reached."))
    }

    // MARK: - Ordering

    func testSessionsRunningFirstThenNewestThenId() async {
        channel.sessionsValue = [
            AgentsFixtures.session("done-new", state: .finished, updated: 900),
            AgentsFixtures.session("b", state: .working, updated: 100),
            AgentsFixtures.session("a", state: .waiting, updated: 100),
            AgentsFixtures.session("old", state: .attention, updated: 50),
            AgentsFixtures.session("ended", state: .ended, updated: 950),
            AgentsFixtures.session("new", state: .unknown, updated: 500),
        ]
        let model = await openModel()
        XCTAssertEqual(model.sessions.map(\.id), ["new", "a", "b", "old", "ended", "done-new"])
    }

    func testSessionsEventReordersOnStatusChange() async {
        channel.sessionsValue = [
            AgentsFixtures.session("s1", state: .working, updated: 10),
            AgentsFixtures.session("s2", state: .working, updated: 20),
        ]
        let model = await openModel()
        XCTAssertEqual(model.sessions.map(\.id), ["s2", "s1"])
        source.events?.onSessions(sessions: [
            AgentsFixtures.session("s1", state: .attention, updated: 30),
            AgentsFixtures.session("s2", state: .finished, updated: 40),
        ])
        await drainMainQueue()
        XCTAssertEqual(model.sessions.map(\.id), ["s1", "s2"])
        XCTAssertEqual(model.session("s1")?.state, .attention)
    }

    func testPendingOrderedByExpiryAndReplacedById() async {
        channel.decideAllowed = true
        channel.pendingValue = [AgentsFixtures.request("r2", expires: 300), AgentsFixtures.request("r1", expires: 200)]
        let model = await openModel()
        XCTAssertEqual(model.pending.map(\.id), ["r1", "r2"])
        source.events?.onPermission(request: AgentsFixtures.request("r3", expires: 100))
        source.events?.onPermission(request: AgentsFixtures.request("r2", expires: 50))
        await drainMainQueue()
        XCTAssertEqual(model.pending.map(\.id), ["r2", "r3", "r1"])
        source.events?.onPermissionClosed(id: "r3", outcome: .timeout)
        await drainMainQueue()
        XCTAssertEqual(model.pending.map(\.id), ["r2", "r1"])
        XCTAssertEqual(model.notice, AgentsText.outcome(.timeout, tool: "Bash"))
    }

    func testEventsKeepArrivalOrder() async {
        let model = await openModel()
        source.events?.onPermission(request: AgentsFixtures.request("r1"))
        source.events?.onPermissionClosed(id: "r1", outcome: .allow)
        await drainMainQueue()
        XCTAssertTrue(model.pending.isEmpty, "a close that follows its request must not be applied first")
    }

    // MARK: - The may-decide rule (section 9)

    func testNoDecisionWhenChannelSaysNotAdmin() async {
        source.role = .readWrite
        channel.decideAllowed = false
        channel.pendingValue = [AgentsFixtures.request("r1", canAnswer: true)]
        let model = await openModel()
        XCTAssertFalse(model.mayDecide(model.pending[0]))
        model.decide("r1", allow: true)
        XCTAssertTrue(channel.decisions.isEmpty)
        XCTAssertEqual(model.actionError, AgentsText.approvalsNeedAdmin)
    }

    func testNoDecisionWhenRequestSaysCannotAnswer() async {
        channel.decideAllowed = true
        channel.pendingValue = [AgentsFixtures.request("r1", canAnswer: false)]
        let model = await openModel()
        XCTAssertFalse(model.mayDecide(model.pending[0]))
        model.decide("r1", allow: false)
        XCTAssertTrue(channel.decisions.isEmpty)
    }

    func testDecisionWhenBothSayAdmin() async {
        channel.decideAllowed = true
        channel.pendingValue = [AgentsFixtures.request("r1")]
        let model = await openModel()
        XCTAssertTrue(model.mayDecide(model.pending[0]))
        model.decide("r1", allow: true)
        model.decide("r1", allow: true) // a second tap while the first is in flight is ignored
        XCTAssertEqual(channel.decisions.count, 1)
        XCTAssertEqual(channel.decisions.first?.id, "r1")
        XCTAssertEqual(channel.decisions.first?.allow, true)
        XCTAssertTrue(model.deciding.contains("r1"))
        source.events?.onPermissionClosed(id: "r1", outcome: .allow)
        await drainMainQueue()
        XCTAssertFalse(model.deciding.contains("r1"))
        XCTAssertTrue(model.pending.isEmpty)
        XCTAssertEqual(model.notice, AgentsText.outcome(.allow, tool: "Bash"))
    }

    func testDecideRefusedLocallyShowsSentence() async {
        channel.decideAllowed = true
        channel.decideError = CoreError.ReadOnly
        channel.pendingValue = [AgentsFixtures.request("r1")]
        let model = await openModel()
        model.decide("r1", allow: true)
        XCTAssertEqual(model.actionError, "This device is paired as view only.")
        XCTAssertFalse(model.deciding.contains("r1"))
    }

    func testFailedDecideResultClearsDeciding() async {
        channel.decideAllowed = true
        channel.pendingValue = [AgentsFixtures.request("r1")]
        let model = await openModel()
        model.decide("r1", allow: false)
        source.events?.onResult(op: "decide", ok: false, message: "")
        await drainMainQueue()
        XCTAssertTrue(model.deciding.isEmpty)
        XCTAssertEqual(model.actionError, AgentsText.decideFailed)
    }

    func testCanDecideIsReadAgainOnNewRequests() async {
        channel.decideAllowed = false
        let model = await openModel()
        XCTAssertFalse(model.canDecide)
        channel.decideAllowed = true
        source.events?.onPermission(request: AgentsFixtures.request("r1"))
        await drainMainQueue()
        XCTAssertTrue(model.canDecide)
    }

    // MARK: - Transcript, streaming and pagination

    func testFocusSubscribesAndLoadsOrderedTranscript() async {
        channel.sessionsValue = [AgentsFixtures.session("s1")]
        channel.transcripts["s1"] = [AgentsFixtures.entry("b", at: 2), AgentsFixtures.entry("a", at: 1)]
        let model = await openModel()
        model.focus("s1")
        XCTAssertEqual(channel.subscribed, ["s1"])
        XCTAssertEqual(model.transcript.entries.map(\.text), ["a", "b"])
        model.unfocus("s1")
        XCTAssertEqual(channel.unsubscribed, ["s1"])
        XCTAssertTrue(model.transcript.isEmpty)
    }

    func testStreamingEventsAppendNewEntries() async {
        channel.sessionsValue = [AgentsFixtures.session("s1")]
        let model = await openModel()
        model.focus("s1")
        source.events?.onTranscript(agentSession: "s1", entries: [AgentsFixtures.entry("one", at: 1)], more: false)
        source.events?.onTranscript(agentSession: "s1", entries: [AgentsFixtures.entry("two", at: 2)], more: false)
        await drainMainQueue()
        XCTAssertEqual(model.transcript.entries.map(\.text), ["one", "two"])
    }

    func testEventsDoNotReReadTheChannel() async {
        channel.sessionsValue = [AgentsFixtures.session("s1")]
        channel.transcripts["s1"] = [AgentsFixtures.entry("x", at: 1)]
        let model = await openModel()
        model.focus("s1")
        // The channel's snapshot changes behind the view model; only the event's entries count.
        channel.transcripts["s1"] = [AgentsFixtures.entry("x", at: 1), AgentsFixtures.entry("ignored", at: 2),
                                     AgentsFixtures.entry("y", at: 3)]
        source.events?.onTranscript(agentSession: "s1", entries: [AgentsFixtures.entry("y", at: 3)], more: true)
        await drainMainQueue()
        XCTAssertEqual(model.transcript.entries.map(\.text), ["x", "y"])
        XCTAssertTrue(model.transcript.more)
    }

    func testFirstEventRepeatingTheSnapshotIsNotDoubled() async {
        channel.sessionsValue = [AgentsFixtures.session("s1")]
        channel.transcripts["s1"] = [AgentsFixtures.entry("x", at: 1), AgentsFixtures.entry("y", at: 2)]
        let model = await openModel()
        model.focus("s1")
        source.events?.onTranscript(agentSession: "s1",
                                    entries: [AgentsFixtures.entry("x", at: 1), AgentsFixtures.entry("y", at: 2)],
                                    more: false)
        await drainMainQueue()
        XCTAssertEqual(model.transcript.entries.map(\.text), ["x", "y"])
    }

    func testTranscriptOfAnotherSessionIsIgnored() async {
        channel.sessionsValue = [AgentsFixtures.session("s1"), AgentsFixtures.session("s2")]
        let model = await openModel()
        model.focus("s1")
        source.events?.onTranscript(agentSession: "s2", entries: [AgentsFixtures.entry("other", at: 1)], more: true)
        await drainMainQueue()
        XCTAssertTrue(model.transcript.isEmpty)
        XCTAssertFalse(model.transcript.more)
    }

    func testLoadEarlierOneRequestAtATime() async {
        channel.sessionsValue = [AgentsFixtures.session("s1")]
        let model = await openModel()
        model.focus("s1")
        model.loadEarlier()
        XCTAssertTrue(channel.loadMoreCalls.isEmpty, "nothing older exists until the core says so")

        source.events?.onTranscript(agentSession: "s1", entries: [AgentsFixtures.entry("new", at: 10)], more: true)
        await drainMainQueue()
        model.loadEarlier()
        model.loadEarlier()
        XCTAssertEqual(channel.loadMoreCalls, ["s1"])
        XCTAssertTrue(model.loadingEarlier)

        source.events?.onTranscript(agentSession: "s1", entries: [AgentsFixtures.entry("old", at: 1)], more: false)
        await drainMainQueue()
        XCTAssertFalse(model.loadingEarlier)
        XCTAssertFalse(model.transcript.more)
        XCTAssertEqual(model.transcript.entries.map(\.text), ["old", "new"])
        model.loadEarlier()
        XCTAssertEqual(channel.loadMoreCalls.count, 1)
    }

    func testNewEntriesWhileLoadMoreIsOutStillAppend() async {
        channel.sessionsValue = [AgentsFixtures.session("s1")]
        let model = await openModel()
        model.focus("s1")
        source.events?.onTranscript(agentSession: "s1", entries: [AgentsFixtures.entry("mid", at: 10)], more: true)
        await drainMainQueue()
        model.loadEarlier()
        // A new entry was already on its way before the older page.
        source.events?.onTranscript(agentSession: "s1", entries: [AgentsFixtures.entry("new", at: 20)], more: true)
        source.events?.onTranscript(agentSession: "s1", entries: [AgentsFixtures.entry("old", at: 1)], more: false)
        source.events?.onTranscript(agentSession: "s1", entries: [AgentsFixtures.entry("newest", at: 30)], more: false)
        await drainMainQueue()
        XCTAssertEqual(model.transcript.entries.map(\.text), ["old", "mid", "new", "newest"])
        XCTAssertFalse(model.loadingEarlier)
    }

    func testLoadEarlierGivesUpAfterTimeout() async throws {
        channel.sessionsValue = [AgentsFixtures.session("s1")]
        let model = await openModel()
        model.loadEarlierTimeout = 0.05
        model.focus("s1")
        source.events?.onTranscript(agentSession: "s1", entries: [AgentsFixtures.entry("new", at: 10)], more: true)
        await drainMainQueue()
        model.loadEarlier()
        XCTAssertTrue(model.loadingEarlier)
        try await Task.sleep(nanoseconds: 300_000_000)
        XCTAssertFalse(model.loadingEarlier)
    }

    func testReopenResubscribesFocusedSession() async {
        channel.sessionsValue = [AgentsFixtures.session("s1")]
        let model = await openModel()
        model.focus("s1")
        source.events?.onClosed(reason: "background")
        await drainMainQueue()
        XCTAssertEqual(model.phase, .closed(AgentsText.channelClosed))
        await model.retry()
        XCTAssertEqual(model.phase, .open)
        XCTAssertEqual(channel.subscribed, ["s1", "s1"])
    }

    // MARK: - Prompt

    func testPromptRules() async {
        channel.sessionsValue = [
            AgentsFixtures.session("s1"),
            AgentsFixtures.session("ro", readOnly: true),
            AgentsFixtures.session("gone", state: .ended),
        ]
        source.role = .readWrite
        let model = await openModel()
        XCTAssertTrue(model.canPrompt("s1"))
        XCTAssertFalse(model.canPrompt("ro"))
        XCTAssertFalse(model.canPrompt("gone"))
        XCTAssertFalse(model.canPrompt("missing"))

        XCTAssertFalse(model.sendPrompt("s1", text: "   \n"))
        XCTAssertTrue(model.sendPrompt("s1", text: "continue"))
        XCTAssertEqual(channel.prompts.map(\.text), ["continue"])
        XCTAssertFalse(model.sendPrompt("ro", text: "hello"))
        XCTAssertEqual(channel.prompts.count, 1)
    }

    func testViewOnlyDeviceCannotPrompt() async {
        channel.sessionsValue = [AgentsFixtures.session("s1")]
        source.role = .readOnly
        let model = await openModel()
        XCTAssertFalse(model.canPrompt("s1"))
        XCTAssertEqual(model.promptBlockedReason("s1"), "This device is paired as view only.")
    }

    func testPromptErrorShowsSentence() async {
        channel.sessionsValue = [AgentsFixtures.session("s1")]
        channel.promptError = CoreError.unreachable("The host cannot be reached.")
        let model = await openModel()
        XCTAssertFalse(model.sendPrompt("s1", text: "go"))
        XCTAssertEqual(model.actionError, "The host cannot be reached.")
    }

    // MARK: - Channel lifecycle

    func testEventsOfAReplacedChannelAreDropped() async {
        let model = await openModel()
        let oldEvents = source.events
        source.events?.onClosed(reason: "")
        await drainMainQueue()
        await model.retry()
        oldEvents?.onSessions(sessions: [AgentsFixtures.session("stale")])
        await drainMainQueue()
        // Both opens hand out a bridge; the first one's generation is stale now.
        XCTAssertFalse(oldEvents === source.events)
        XCTAssertTrue(model.sessions.isEmpty)
    }

    func testCloseClosesChannelOnce() async {
        let model = await openModel()
        model.close()
        model.close()
        XCTAssertEqual(channel.closeCount, 1)
        XCTAssertEqual(model.phase, .idle)
    }

    // MARK: - Deep links from a push

    func testDeepLinkOpensNamedSession() async {
        channel.sessionsValue = [AgentsFixtures.session("s1")]
        let model = await openModel(deepLink: AgentsDeepLink(host: "h1", agentSession: "s1", forPermission: false))
        XCTAssertEqual(model.selection, "s1")
        XCTAssertNil(model.notice)
    }

    func testDeepLinkWaitsForFirstSessionsEvent() async {
        let model = await openModel(deepLink: AgentsDeepLink(host: "h1", agentSession: "s9", forPermission: false))
        XCTAssertNil(model.selection)
        XCTAssertNil(model.notice)
        source.events?.onSessions(sessions: [AgentsFixtures.session("s9")])
        await drainMainQueue()
        XCTAssertEqual(model.selection, "s9")
    }

    func testDeepLinkToVanishedSessionSaysSo() async {
        let model = await openModel(deepLink: AgentsDeepLink(host: "h1", agentSession: "s9", forPermission: true))
        source.events?.onSessions(sessions: [AgentsFixtures.session("s1")])
        await drainMainQueue()
        XCTAssertNil(model.selection)
        XCTAssertEqual(model.notice, AgentsText.sessionGone)
    }

    func testPermissionDeepLinkWithoutWaitingRequestSaysSo() async {
        channel.sessionsValue = [AgentsFixtures.session("s1")]
        let model = await openModel(deepLink: AgentsDeepLink(host: "h1", agentSession: "s1", forPermission: true))
        XCTAssertEqual(model.selection, "s1")
        XCTAssertEqual(model.notice, AgentsText.requestGone)
    }

    func testPermissionDeepLinkWithWaitingRequest() async {
        channel.sessionsValue = [AgentsFixtures.session("s1")]
        channel.pendingValue = [AgentsFixtures.request("r1", session: "s1")]
        let model = await openModel(deepLink: AgentsDeepLink(host: "h1", agentSession: "s1", forPermission: true))
        XCTAssertNil(model.notice)
    }

    func testFollowIgnoresOtherHosts() async {
        channel.sessionsValue = [AgentsFixtures.session("s1")]
        let model = await openModel()
        model.follow(AgentsDeepLink(host: "h2", agentSession: "s1", forPermission: false))
        XCTAssertNil(model.selection)
        model.follow(AgentsDeepLink(host: "h1", agentSession: "s1", forPermission: false))
        XCTAssertEqual(model.selection, "s1")
    }

    func testDeepLinkFromNotificationFields() {
        XCTAssertNil(AgentsDeepLink(host: "h1", kind: "command.finished", session: "x"))
        let link = AgentsDeepLink(host: "h1", kind: "plugin:agents/permission", session: "s1")
        XCTAssertEqual(link, AgentsDeepLink(host: "h1", agentSession: "s1", forPermission: true))
        let waiting = AgentsDeepLink(host: "h1", kind: "plugin:agents/waiting", session: "")
        XCTAssertEqual(waiting, AgentsDeepLink(host: "h1", agentSession: nil, forPermission: false))
    }

    func testInboxHandsLinkToItsHostOnce() {
        let inbox = AgentsDeepLinkInbox()
        let before = inbox.revision
        inbox.post(AgentsDeepLink(host: "h1", agentSession: nil, forPermission: false))
        XCTAssertNotEqual(inbox.revision, before)
        XCTAssertNil(inbox.take(host: "h2"))
        XCTAssertNotNil(inbox.take(host: "h1"))
        XCTAssertNil(inbox.take(host: "h1"))
    }
}
