package io.zerkersec.hermitty.ui.sessions

import io.zerkersec.hermitty.core.CoreException
import io.zerkersec.hermitty.core.DeviceRole
import io.zerkersec.hermitty.ui.app.FakeCore
import io.zerkersec.hermitty.ui.app.FakeCore.Companion.HOST_A
import io.zerkersec.hermitty.ui.app.FakeCore.Companion.host
import io.zerkersec.hermitty.ui.app.FakeCore.Companion.session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import io.zerkersec.hermitty.ui.app.HostRevoked
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionsViewModelTest {
    private val core = FakeCore()
    private val changed = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    private val scope = FakeCore.inlineScope()
    private val now = 10_000_000L
    private val revoked = MutableStateFlow<Set<String>>(emptySet())

    @After
    fun tearDown() = scope.cancel()

    private fun model() = SessionsViewModel(
        HOST_A, { core }, changed, revoked, now = { now }, scope = scope, work = Dispatchers.Unconfined,
    )

    @Test
    fun listsSessionsMostRecentFirst() {
        core.hostList.add(host(label = "Desk"))
        core.sessionList = listOf(
            session(id = "01", name = "old", createdMs = 1u),
            session(id = "02", name = "recent", lastAttachedMs = (now - 120_000).toULong()),
            session(id = "03", name = "older", lastAttachedMs = (now - 7_200_000).toULong()),
        )
        val s = model().state.value
        assertEquals("Desk", s.hostTitle)
        assertEquals(listOf("recent", "older", "old"), s.sessions.map { it.name })
        assertEquals("Last attached 2 minutes ago", s.sessions[0].lastAttached)
        assertNull(s.sessions[2].lastAttached)
        assertTrue(s.canCreate)
    }

    @Test
    fun readOnlyCannotCreate() {
        core.hostList.add(host(role = DeviceRole.READ_ONLY))
        assertFalse(model().state.value.canCreate)
    }

    @Test
    fun keyChangedNeverAsksForSessions() {
        core.hostList.add(host(keyChanged = true))
        val s = model().state.value
        assertTrue(s.keyChanged)
        assertFalse(s.canCreate)
        assertFalse(core.calls.contains("sessions"))
        assertFalse(s.loading)
    }

    @Test
    fun missingHostIsGone() {
        assertTrue(model().state.value.gone)
    }

    @Test
    fun forgetFromTheKeyChangedNotice() {
        core.hostList.add(host(keyChanged = true))
        val vm = model()
        vm.forgetHost()
        assertTrue(core.calls.contains("forgetHost:$HOST_A:false"))
        assertTrue(vm.state.value.gone)
    }

    @Test
    fun failureIsAPlainSentence() {
        core.hostList.add(host())
        core.failing["sessions"] = CoreException.NotImplemented()
        val s = model().state.value
        assertEquals("This is not available yet.", s.problem)
        assertFalse(s.loading)
    }

    @Test
    fun aRevokedRefusalOffersPairingAgain() {
        core.hostList.add(host())
        core.failing["sessions"] = CoreException.Refused(HostRevoked.CORE_SENTENCE)
        val s = model().state.value
        assertTrue(s.revoked)
        assertFalse(s.canCreate)
        assertEquals(HostRevoked.SENTENCE, s.problem)
    }

    @Test
    fun theCoresPersistedMarkShowsThePanelWithoutDialling() {
        core.hostList.add(host(revoked = true))
        val vm = model()
        assertTrue(vm.state.value.revoked)
        assertFalse(vm.state.value.loading)
        assertFalse(vm.state.value.canCreate)
        assertTrue(core.calls.none { it.startsWith("sessions") })
    }

    @Test
    fun aRoleLoweredOnTheHostIsFollowed() {
        core.hostList.add(host(role = DeviceRole.READ_WRITE))
        val vm = model()
        assertTrue(vm.state.value.canCreate)
        core.hostList[0] = host(role = DeviceRole.READ_ONLY)
        changed.tryEmit(Unit)
        assertEquals(DeviceRole.READ_ONLY, vm.state.value.role)
        assertFalse(vm.state.value.canCreate)
    }

    @Test
    fun theRevokedAlertMarksTheHostAndPairingAgainClearsIt() {
        core.hostList.add(host())
        core.sessionList = listOf(session(id = "01", name = "main"))
        val vm = model()
        revoked.value = setOf(HOST_A)
        assertTrue(vm.state.value.revoked)
        revoked.value = emptySet()
        assertFalse(vm.state.value.revoked)
        assertEquals(listOf("main"), vm.state.value.sessions.map { it.name })
    }

    @Test
    fun anotherHostsAlertChangesNothing() {
        core.hostList.add(host())
        val vm = model()
        revoked.value = setOf("ffffffffffffffffffffffffffffffff")
        assertFalse(vm.state.value.revoked)
    }

    @Test
    fun hostsChangedRereadsTheHost() {
        core.hostList.add(host())
        val vm = model()
        core.hostList[0] = host(keyChanged = true)
        changed.tryEmit(Unit)
        assertTrue(vm.state.value.keyChanged)
    }

    @Test
    fun describe() {
        val row = SessionsViewModel.describe(
            session(tabs = 1u, panes = 3u, clients = 2u, dormant = true, tmux = true),
            now,
        )
        assertEquals("1 tab, 3 panes, 120 x 40", row.layout)
        assertEquals("2 attached", row.clients)
        assertTrue(row.dormant)
        assertTrue(row.tmux)
        assertNull(SessionsViewModel.describe(session(clients = 0u), now).clients)
    }

    @Test
    fun ago() {
        assertEquals("just now", SessionsViewModel.ago(5_000))
        assertEquals("just now", SessionsViewModel.ago(-5_000))
        assertEquals("1 minute ago", SessionsViewModel.ago(60_000))
        assertEquals("3 hours ago", SessionsViewModel.ago(3 * 3_600_000L))
        assertEquals("2 days ago", SessionsViewModel.ago(2 * 86_400_000L))
    }
}
