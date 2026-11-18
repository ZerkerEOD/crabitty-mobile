package io.zerkersec.hermitty.ui.agents

import io.zerkersec.hermitty.core.AgentState
import io.zerkersec.hermitty.core.CoreException
import io.zerkersec.hermitty.core.PermissionOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentsControllerTest {
    private val opener = FakeOpener()

    private fun opened(channel: FakeChannel, link: AgentsDeepLink? = null): AgentsController {
        opener.returns(channel)
        return controller(opener, link).also { it.open() }
    }

    // ------------------------------------------------------------ opening and error states

    @Test
    fun opensTheHostsChannelAndShowsItsState() {
        val ch = FakeChannel(
            admin = true,
            sessionList = listOf(session("a", AgentState.WORKING, 1UL), session("b", AgentState.ATTENTION, 2UL)),
            pendingList = listOf(request("p", agentSession = "a")),
        )
        val c = opened(ch)
        val s = c.state.value
        assertEquals(listOf(HOST), opener.hosts)
        assertEquals(ChannelStatus.Open, s.status)
        assertTrue(s.canDecide)
        assertEquals(listOf("a", "b"), s.sessions.map { it.id }) // "a" has a waiting request
        assertEquals(1, s.pendingCount("a"))
    }

    @Test
    fun aStubbedCoreShowsAPlainSentenceAndStaysUsable() {
        opener.fails(CoreException.NotImplemented())
        val c = controller(opener).also { it.open() }
        val status = c.state.value.status
        assertTrue(status is ChannelStatus.Failed)
        assertEquals(AgentsText.error(CoreException.NotImplemented()), (status as ChannelStatus.Failed).message)
        // Every action is harmless without a channel.
        c.select("a")
        c.decide("x", true)
        c.setDraft("hi")
        c.sendPrompt()
        c.loadOlder()
        assertEquals("a", c.state.value.selected)
        // Retry opens again and succeeds once the core does.
        val ch = FakeChannel(sessionList = listOf(session("a")))
        opener.returns(ch)
        c.open()
        assertEquals(ChannelStatus.Open, c.state.value.status)
        assertEquals(listOf("a"), ch.subscribed) // the transcript chosen meanwhile is followed
    }

    @Test
    fun errorsUseTheCoresSentenceWhereItHasOne() {
        assertEquals("No route to host.", AgentsText.error(CoreException.Unreachable("No route to host.")))
        assertEquals("The host could not be reached.", AgentsText.error(CoreException.Unreachable("")))
        assertTrue(AgentsText.error(CoreException.KeyChanged(HOST)).isNotBlank())
        assertTrue(AgentsText.error(IllegalStateException("boom")).isNotBlank())
        assertFalse(AgentsText.error(IllegalStateException("boom")).contains("boom"))
    }

    @Test
    fun aLateOpenResultOfAReplacedAttemptIsReleased() {
        val slow = opener.deferred()
        val c = controller(opener).also { it.open() }
        assertEquals(ChannelStatus.Opening, c.state.value.status)
        val fresh = FakeChannel(sessionList = listOf(session("new")))
        opener.returns(fresh)
        c.open()
        val stale = FakeChannel(sessionList = listOf(session("old")))
        slow.complete(stale)
        assertEquals(1, stale.closed)
        assertEquals(listOf("new"), c.state.value.sessions.map { it.id })
    }

    @Test
    fun callbacksOfAnOlderChannelAreDropped() {
        val first = FakeChannel()
        val c = opened(first)
        val oldEvents = opener.last
        opener.returns(FakeChannel())
        c.open()
        assertEquals(1, first.closed)
        oldEvents.onSessions(listOf(session("ghost")))
        oldEvents.onPermission(request("ghost"))
        assertTrue(c.state.value.sessions.isEmpty())
        assertTrue(c.state.value.pending.isEmpty())
    }

    @Test
    fun theCoreClosingTheChannelShowsReconnectAndForegroundReopens() {
        val ch = FakeChannel(admin = true, pendingList = listOf(request("p")))
        val c = opened(ch)
        opener.last.onClosed("background")
        val s = c.state.value
        assertTrue(s.status is ChannelStatus.Closed)
        assertTrue((s.status as ChannelStatus.Closed).message.endsWith("background"))
        assertTrue(s.pending.isEmpty())
        assertEquals(1, ch.closed)
        opener.returns(FakeChannel())
        c.onStart()
        assertEquals(ChannelStatus.Open, c.state.value.status)
        assertEquals(2, opener.hosts.size)
        c.onStart() // open: nothing to do
        assertEquals(2, opener.hosts.size)
    }

    @Test
    fun closingForGoodReleasesTheChannelAndIgnoresEverythingAfter() {
        val ch = FakeChannel()
        val c = opened(ch)
        c.select("a")
        c.close()
        assertEquals(1, ch.closed)
        assertEquals(listOf("a"), ch.unsubscribed)
        opener.last.onSessions(listOf(session("late")))
        assertTrue(c.state.value.sessions.isEmpty())
        c.open()
        assertEquals(1, opener.hosts.size)
    }

    // ------------------------------------------------------------ status changes

    @Test
    fun statusChangesReorderTheList() {
        val c = opened(FakeChannel(sessionList = listOf(session("a", AgentState.WORKING, 5UL), session("b", AgentState.WORKING, 1UL))))
        assertEquals(listOf("a", "b"), c.state.value.sessions.map { it.id })
        opener.last.onSessions(listOf(session("a", AgentState.WORKING, 5UL), session("b", AgentState.WAITING, 6UL)))
        assertEquals(listOf("b", "a"), c.state.value.sessions.map { it.id })
        assertEquals(AgentState.WAITING, c.state.value.sessions.first().state)
    }

    // ------------------------------------------------------------ the may-decide rule

    @Test
    fun aNonAdminDeviceCannotDecideAndTheCoreIsNotAsked() {
        val ch = FakeChannel(admin = false, pendingList = listOf(request("p", canAnswer = true)))
        val c = opened(ch)
        c.decide("p", true)
        assertTrue(ch.decisions.isEmpty())
        assertEquals(AgentsText.ADMIN_ONLY, c.state.value.notice)
        assertTrue(c.state.value.deciding.isEmpty())
    }

    @Test
    fun aRequestThatSaysItCannotBeAnsweredIsReadOnlyEvenOnAnAdminDevice() {
        val ch = FakeChannel(admin = true, pendingList = listOf(request("p", canAnswer = false)))
        val c = opened(ch)
        c.decide("p", false)
        assertTrue(ch.decisions.isEmpty())
    }

    @Test
    fun anAdminAnswerIsSentOnceAndTheOutcomeShown() {
        val ch = FakeChannel(admin = true, pendingList = listOf(request("p", tool = "Bash")))
        val c = opened(ch)
        c.decide("p", true)
        c.decide("p", true) // a second tap while sending
        assertEquals(listOf("p" to true), ch.decisions)
        assertEquals(setOf("p"), c.state.value.deciding)
        opener.last.onPermissionClosed("p", PermissionOutcome.ALLOW)
        val s = c.state.value
        assertTrue(s.pending.isEmpty())
        assertTrue(s.deciding.isEmpty())
        assertEquals(AgentsText.outcome("Bash", PermissionOutcome.ALLOW), s.notice)
    }

    @Test
    fun aRefusedAnswerIsShownAndCanBeRetried() {
        val ch = FakeChannel(admin = true, pendingList = listOf(request("p")))
        ch.decideError = CoreException.ReadOnly()
        val c = opened(ch)
        c.decide("p", false)
        assertEquals(AgentsText.error(CoreException.ReadOnly()), c.state.value.notice)
        assertTrue(c.state.value.deciding.isEmpty())
        ch.decideError = null
        c.decide("p", false)
        assertEquals(listOf("p" to false), ch.decisions)
        opener.last.onResult("decide", false, "")
        assertTrue(c.state.value.deciding.isEmpty())
        assertEquals(AgentsText.operationFailed("decide", ""), c.state.value.notice)
    }

    @Test
    fun resultsNameExactlyDecideOrPrompt() {
        val c = opened(FakeChannel(sessionList = listOf(session("a"))))
        opener.last.onResult("prompt", false, "Busy.")
        assertEquals("The message was not delivered. Busy.", c.state.value.notice)
        c.dismissNotice()
        opener.last.onResult("prompt", true, "")
        opener.last.onResult("other", false, "x")
        assertNull(c.state.value.notice)
    }

    @Test
    fun requestsArriveCloseAndExpireInOrder() {
        val c = opened(FakeChannel(admin = true))
        opener.last.onPermission(request("late", expires = 50UL))
        opener.last.onPermission(request("soon", expires = 10UL))
        opener.last.onPermission(request("late", expires = 40UL)) // a resend replaces
        assertEquals(listOf("soon", "late"), c.state.value.pending.map { it.id })
        opener.last.onPermissionClosed("soon", PermissionOutcome.TIMEOUT)
        assertEquals(listOf("late"), c.state.value.pending.map { it.id })
        opener.last.onPermissionClosed("unknown", PermissionOutcome.OTHER)
        assertEquals(AgentsText.outcome("Bash", PermissionOutcome.TIMEOUT), c.state.value.notice)
    }

    // ------------------------------------------------------------ transcript, streaming, pagination

    @Test
    fun selectingFollowsTheTranscriptAndBackStopsFollowing() {
        val ch = FakeChannel(sessionList = listOf(session("a"), session("b")))
        ch.transcripts["a"] = listOf(entry(1UL), entry(2UL))
        val c = opened(ch)
        c.select("a")
        assertEquals(listOf("a"), ch.subscribed)
        assertEquals(2, c.state.value.transcript!!.rows.size)
        c.select("b")
        assertEquals(listOf("a"), ch.unsubscribed)
        assertEquals(listOf("a", "b"), ch.subscribed)
        c.deselect()
        assertEquals(listOf("a", "b"), ch.unsubscribed)
        assertNull(c.state.value.transcript)
    }

    @Test
    fun streamingAppendsNewEntriesWithoutRereadingAndIgnoresOtherSessions() {
        val ch = FakeChannel(sessionList = listOf(session("a")))
        ch.transcripts["a"] = listOf(entry(1UL), entry(2UL))
        val c = opened(ch)
        c.select("a")
        assertEquals(1, ch.transcriptReads) // the snapshot, once, when the transcript opens
        opener.last.onTranscript("a", listOf(entry(3UL)), true)
        opener.last.onTranscript("a", listOf(entry(4UL), entry(5UL)), true)
        val t = c.state.value.transcript!!
        assertEquals(listOf(1UL, 2UL, 3UL, 4UL, 5UL), t.rows.map { it.timeMs })
        assertTrue(t.more)
        assertEquals(1, ch.transcriptReads)
        opener.last.onTranscript("other", listOf(entry(9UL)), false)
        assertEquals(5, c.state.value.transcript!!.rows.size)
        assertEquals(1, ch.transcriptReads)
    }

    @Test
    fun aFirstPageOverlappingTheSnapshotIsNotRepeated() {
        val ch = FakeChannel(sessionList = listOf(session("a")))
        ch.transcripts["a"] = listOf(entry(5UL), entry(6UL))
        val c = opened(ch)
        c.select("a")
        opener.last.onTranscript("a", listOf(entry(5UL), entry(6UL), entry(7UL)), true)
        assertEquals(listOf(5UL, 6UL, 7UL), c.state.value.transcript!!.rows.map { it.timeMs })
    }

    @Test
    fun afterLoadMoreTheOlderPageGoesInFrontThenNewEntriesAppend() {
        val ch = FakeChannel(sessionList = listOf(session("a")))
        val c = opened(ch)
        c.select("a")
        opener.last.onTranscript("a", listOf(entry(5UL), entry(6UL)), true)
        c.loadOlder()
        // The older page first, in its own callback; then newer output.
        opener.last.onTranscript("a", listOf(entry(1UL), entry(2UL)), false)
        opener.last.onTranscript("a", listOf(entry(7UL)), false)
        val t = c.state.value.transcript!!
        assertEquals(listOf(1UL, 2UL, 5UL, 6UL, 7UL), t.rows.map { it.timeMs })
        assertFalse(t.more)
        assertFalse(t.loadingOlder)
        assertEquals(0, ch.transcriptReads - 1) // only the snapshot read on opening
    }

    @Test
    fun loadOlderAsksOnceAndOnlyWhenMoreExists() {
        val ch = FakeChannel(sessionList = listOf(session("a")))
        val c = opened(ch)
        c.select("a")
        c.loadOlder()
        assertTrue(ch.loadMoreCalls.isEmpty()) // nothing older known yet
        opener.last.onTranscript("a", listOf(entry(5UL)), true)
        c.loadOlder()
        c.loadOlder()
        assertEquals(listOf("a"), ch.loadMoreCalls)
        assertTrue(c.state.value.transcript!!.loadingOlder)
        opener.last.onTranscript("a", listOf(entry(1UL)), false)
        assertFalse(c.state.value.transcript!!.loadingOlder)
        assertFalse(c.state.value.transcript!!.more)
    }

    @Test
    fun aReconnectKeepsTheOpenTranscript() {
        val ch = FakeChannel(sessionList = listOf(session("a")))
        val c = opened(ch)
        c.select("a")
        opener.last.onClosed("")
        val again = FakeChannel(sessionList = listOf(session("a")))
        again.transcripts["a"] = listOf(entry(1UL))
        opener.returns(again)
        c.onStart()
        assertEquals(listOf("a"), again.subscribed)
        assertEquals(1, c.state.value.transcript!!.rows.size)
    }

    @Test
    fun expandingTogglesARow() {
        val c = opened(FakeChannel())
        c.toggleExpanded("1/0")
        assertEquals(setOf("1/0"), c.state.value.expanded)
        c.toggleExpanded("1/0")
        assertTrue(c.state.value.expanded.isEmpty())
    }

    // ------------------------------------------------------------ prompt

    @Test
    fun promptsGoToTheOpenSessionAndClearTheDraft() {
        val ch = FakeChannel(sessionList = listOf(session("a")))
        val c = opened(ch)
        c.select("a")
        c.setDraft("  continue  ")
        c.sendPrompt()
        assertEquals(listOf("a" to "continue"), ch.prompts)
        assertEquals("", c.state.value.draft)
        c.sendPrompt() // empty draft: nothing sent
        assertEquals(1, ch.prompts.size)
    }

    @Test
    fun viewOnlyOrEndedSessionsTakeNoPrompt() {
        val ch = FakeChannel(sessionList = listOf(session("ro", readOnly = true), session("done", AgentState.ENDED)))
        val c = opened(ch)
        c.select("ro")
        c.setDraft("hi")
        assertFalse(c.state.value.canPrompt)
        c.sendPrompt()
        c.select("done")
        c.setDraft("hi")
        assertFalse(c.state.value.canPrompt)
        c.sendPrompt()
        assertTrue(ch.prompts.isEmpty())
    }

    @Test
    fun aFailedPromptKeepsTheDraftAndSaysWhy() {
        val ch = FakeChannel(sessionList = listOf(session("a")))
        ch.promptError = CoreException.NotImplemented()
        val c = opened(ch)
        c.select("a")
        c.setDraft("hi")
        c.sendPrompt()
        assertEquals("hi", c.state.value.draft)
        assertFalse(c.state.value.promptSending)
        assertEquals(AgentsText.error(CoreException.NotImplemented()), c.state.value.notice)
        c.dismissNotice()
        assertNull(c.state.value.notice)
    }

    // ------------------------------------------------------------ deep link from a notification

    @Test
    fun aNotificationLinkOpensItsSessionWhenTheListShowsIt() {
        val ch = FakeChannel()
        val c = opened(ch, AgentsDeepLink(HOST, "b", permission = true))
        assertNull(c.state.value.selected) // list not here yet
        opener.last.onSessions(listOf(session("a"), session("b")))
        assertEquals("b", c.state.value.selected)
        assertEquals(listOf("b"), ch.subscribed)
        assertEquals("b", c.state.value.permissionLink)
        // A later list does not pull the user back.
        c.deselect()
        opener.last.onSessions(listOf(session("a"), session("b")))
        assertNull(c.state.value.selected)
    }

    @Test
    fun aNotificationLinkToAGoneSessionSaysSo() {
        val c = opened(FakeChannel(sessionList = listOf(session("a"))), AgentsDeepLink(HOST, "gone", permission = false))
        assertNull(c.state.value.selected)
        assertEquals(AgentsText.SESSION_GONE, c.state.value.notice)
    }
}
