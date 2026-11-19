package io.zerkersec.crabitty.ui.agents

import io.zerkersec.crabitty.core.AgentState
import io.zerkersec.crabitty.core.TranscriptKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentsLogicTest {
    // ------------------------------------------------------------ ordering

    @Test
    fun sessionsWithWaitingRequestsComeFirstThenByStateThenNewest() {
        val list = listOf(
            session("done", AgentState.FINISHED, updated = 900UL),
            session("old-work", AgentState.WORKING, updated = 100UL),
            session("new-work", AgentState.WORKING, updated = 500UL),
            session("attn", AgentState.ATTENTION, updated = 1UL),
            session("wait", AgentState.WAITING, updated = 2UL),
            session("ended", AgentState.ENDED, updated = 999UL),
            session("asks", AgentState.ENDED, updated = 0UL),
        )
        val ordered = orderSessions(list, listOf(request("r1", agentSession = "asks")))
        assertEquals(listOf("asks", "attn", "wait", "new-work", "old-work", "done", "ended"), ordered.map { it.id })
    }

    @Test
    fun equalSessionsKeepAStableOrderAndDuplicatesCollapse() {
        val list = listOf(session("b", updated = 5UL), session("a", updated = 5UL), session("b", updated = 7UL))
        val ordered = orderSessions(list, emptyList())
        assertEquals(listOf("b", "a"), ordered.map { it.id })
        assertEquals(7UL, ordered.first().updatedMs)
        assertEquals(ordered, orderSessions(ordered.reversed(), emptyList()))
    }

    @Test
    fun pendingRequestsRunOutFirstOnTopAndUpsertReplaces() {
        val p = orderPending(listOf(request("x", expires = 30UL), request("y", expires = 10UL), request("z", expires = 10UL)))
        assertEquals(listOf("y", "z", "x"), p.map { it.id })
        val q = upsertPending(p, request("x", expires = 5UL))
        assertEquals(listOf("x", "y", "z"), q.map { it.id })
        assertEquals(3, q.size)
    }

    // ------------------------------------------------------------ may-decide rule (section 9)

    @Test
    fun onlyAnAdminChannelAndAnAnswerableRequestMayDecide() {
        assertTrue(mayDecide(true, request("a", canAnswer = true)))
        assertFalse(mayDecide(true, request("a", canAnswer = false)))
        assertFalse(mayDecide(false, request("a", canAnswer = true)))
        assertFalse(mayDecide(false, request("a", canAnswer = false)))
    }

    @Test
    fun secondsLeftRoundsUpAndStopsAtZero() {
        assertEquals(2L, secondsLeft(10_001UL, 8_500))
        assertEquals(1L, secondsLeft(10_000UL, 9_999))
        assertEquals(0L, secondsLeft(10_000UL, 10_000))
        assertEquals(0L, secondsLeft(10_000UL, 20_000))
    }

    // ------------------------------------------------------------ transcript rows

    @Test
    fun rowKeysStayWhenOlderEntriesArePrepended() {
        val newer = listOf(entry(10UL), entry(10UL, "same time"), entry(11UL))
        val before = buildRows(newer).map { it.key }
        val after = buildRows(listOf(entry(1UL), entry(2UL)) + newer).map { it.key }
        assertEquals(before, after.takeLast(3))
        assertEquals(after.size, after.toSet().size)
    }

    @Test
    fun toolEntriesAreCollapsedWithAOneLinePreview() {
        val rows = buildRows(
            listOf(
                entry(1UL, "hello", TranscriptKind.TEXT),
                entry(2UL, "\n  first line  \nsecond", TranscriptKind.TOOL_CALL),
                entry(3UL, "x".repeat(500), TranscriptKind.TOOL_RESULT),
                entry(4UL, "hmm", TranscriptKind.THINKING),
            ),
        )
        assertEquals(listOf(false, true, true, true), rows.map { it.collapsible })
        assertEquals("first line", rows[1].preview)
        assertEquals(PREVIEW_CHARS, rows[2].preview.length)
        assertEquals("x".repeat(500), rows[2].text)
    }

    @Test
    fun rowsAreCappedToTheNewest() {
        val many = (1..(MAX_ROWS + 50)).map { entry(it.toULong()) }
        val rows = buildRows(many)
        assertEquals(MAX_ROWS, rows.size)
        assertEquals((MAX_ROWS + 50).toULong(), rows.last().timeMs)
        assertEquals(51UL, rows.first().timeMs)
    }

    @Test
    fun appendTakesNewEntriesAndSkipsResends() {
        val held = listOf(entry(5UL), entry(6UL))
        assertEquals(listOf(5UL, 6UL, 7UL, 8UL), appendNew(held, listOf(entry(7UL), entry(8UL))).map { it.timeMs })
        assertEquals(held, appendNew(held, listOf(entry(6UL))))
        assertEquals(held, appendNew(held, listOf(entry(5UL), entry(6UL))))
        assertEquals(listOf(5UL, 6UL, 7UL), appendNew(held, listOf(entry(6UL), entry(7UL))).map { it.timeMs })
        // Two different entries with the same time are both kept.
        assertEquals(3, appendNew(held, listOf(entry(6UL, "other"))).size)
        assertEquals(held, appendNew(emptyList(), held))
        assertEquals(held, appendNew(held, emptyList()))
    }

    @Test
    fun anOlderPageGoesInFront() {
        val held = listOf(entry(5UL), entry(6UL))
        assertEquals(listOf(1UL, 2UL, 5UL, 6UL), prependOlder(held, listOf(entry(1UL), entry(2UL))).map { it.timeMs })
        // An entry of the page already held is not repeated.
        assertEquals(listOf(4UL, 5UL, 6UL), prependOlder(held, listOf(entry(4UL), entry(5UL))).map { it.timeMs })
        assertEquals(held, prependOlder(emptyList(), held))
        assertTrue(isOlderPage(held, listOf(entry(1UL), entry(4UL))))
        assertFalse(isOlderPage(held, listOf(entry(1UL), entry(5UL))))
        assertFalse(isOlderPage(emptyList(), held))
    }

    @Test
    fun appendKeepsAtMostTheCap() {
        val held = (1..MAX_ROWS).map { entry(it.toULong()) }
        val merged = appendNew(held, listOf(entry((MAX_ROWS + 1).toULong())))
        assertEquals(MAX_ROWS, merged.size)
        assertEquals((MAX_ROWS + 1).toULong(), merged.last().timeMs)
    }

    @Test
    fun followOnlyWhileTheNewestRowIsInView() {
        assertTrue(shouldFollow(lastVisibleIndex = -1, rowCountBefore = 0))
        assertTrue(shouldFollow(lastVisibleIndex = 9, rowCountBefore = 10))
        assertTrue(shouldFollow(lastVisibleIndex = 8, rowCountBefore = 10))
        assertFalse(shouldFollow(lastVisibleIndex = 3, rowCountBefore = 10))
    }

    // ------------------------------------------------------------ text

    @Test
    fun everyStateHasASentence() {
        AgentState.values().forEach { assertTrue(AgentsText.state(it).isNotBlank()) }
        TranscriptKind.values().forEach { assertTrue(AgentsText.kind(it).isNotBlank()) }
    }
}
