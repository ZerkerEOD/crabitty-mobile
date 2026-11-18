package io.zerkersec.hermitty.ui.pair

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM test of scan and paste (mobile.md 5.3 items 1 and 2): nothing is sent before "Pair". */
class InvitationFlowTest {
    private val core = FakeCore()
    private val flow = InvitationFlow(core)
    private val invitation = Invitation("desk", "SHA256:AAAAAAAAAAAAAAAAAAAAAA", PairRole.FULL_ACCESS, 1_000, listOf("192.0.2.1:7300"), hosted = true, joinsSync = true)

    @Test
    fun invitationShowsItsSheetAndPairsOnlyOnPair() = runBlocking {
        core.parsed = PairInput.Pairing("uri-secret", invitation)
        assertTrue(flow.offer("uri-secret"))
        assertEquals(InviteState.Preview(invitation), flow.state.value)
        assertEquals(listOf("parse"), core.calls)
        // A second scan while the sheet is up is ignored.
        assertFalse(flow.offer("other"))
        flow.pair()
        assertEquals(InviteState.Paired(PairedHost("host-1", "desk")), flow.state.value)
        assertEquals(listOf("parse", "pair uri-secret"), core.calls)
    }

    @Test
    fun cancelSendsNothing() = runBlocking {
        core.parsed = PairInput.Pairing("uri-secret", invitation)
        flow.offer("uri-secret")
        flow.dismiss()
        assertEquals(InviteState.Empty, flow.state.value)
        flow.pair()
        assertEquals(listOf("parse"), core.calls)
    }

    @Test
    fun failureShowsTheSentenceAndRetryReturnsToTheSheet() = runBlocking {
        core.parsed = PairInput.Pairing("uri-secret", invitation)
        flow.offer("uri-secret")
        core.failNext = "The invitation expired."
        flow.pair()
        assertEquals(InviteState.Failed("The invitation expired.", retry = true), flow.state.value)
        flow.retry()
        assertEquals(InviteState.Preview(invitation), flow.state.value)
        flow.pair()
        assertTrue(flow.state.value is InviteState.Paired)
    }

    @Test
    fun syncJoinCodeOffersThemeSync() = runBlocking {
        core.parsed = PairInput.SyncJoin("join-secret")
        flow.offer("join-secret")
        assertEquals(InviteState.SyncOffer, flow.state.value)
        flow.pair() // not an invitation: nothing happens
        assertEquals(InviteState.SyncOffer, flow.state.value)
        flow.joinSync()
        assertEquals(InviteState.SyncJoined, flow.state.value)
        assertEquals(listOf("parse", "joinSync join-secret"), core.calls)
    }

    @Test
    fun anythingElseIsNotAPairingCode() {
        core.parsed = PairInput.NotPairing
        assertTrue(flow.offer("hello"))
        assertEquals(InviteState.NotPairing, flow.state.value)
        // A new scan replaces it.
        core.parsed = PairInput.Pairing("uri", invitation)
        assertTrue(flow.offer("uri"))
        assertTrue(flow.state.value is InviteState.Preview)
    }

    @Test
    fun secretsStayOutOfStatesAndStrings() {
        core.parsed = PairInput.Pairing("uri-secret", invitation)
        flow.offer("uri-secret")
        assertFalse(flow.state.value.toString().contains("uri-secret"))
        assertFalse(core.parsed.toString().contains("uri-secret"))
        assertFalse(PairInput.SyncJoin("join-secret").toString().contains("join-secret"))
    }
}
