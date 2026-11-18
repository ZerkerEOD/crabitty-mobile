package io.zerkersec.hermitty.ui.hosts

import io.zerkersec.hermitty.core.CoreException
import io.zerkersec.hermitty.core.DeviceRole
import io.zerkersec.hermitty.core.HostAlert
import io.zerkersec.hermitty.core.RoutePref
import io.zerkersec.hermitty.ui.app.FakeCore
import io.zerkersec.hermitty.ui.app.FakeCore.Companion.HOST_A
import io.zerkersec.hermitty.ui.app.FakeCore.Companion.HOST_B
import io.zerkersec.hermitty.ui.app.FakeCore.Companion.host
import io.zerkersec.hermitty.ui.app.HostAlertEvent
import io.zerkersec.hermitty.ui.app.CoreSource
import io.zerkersec.hermitty.ui.app.CoreUnavailableException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostsViewModelTest {
    private val core = FakeCore()
    private val changed = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    private val alerts = MutableSharedFlow<HostAlertEvent>(extraBufferCapacity = 4)
    private val revoked = MutableStateFlow<Set<String>>(emptySet())
    private val scope = FakeCore.inlineScope()

    @After
    fun tearDown() = scope.cancel()

    private fun model(source: CoreSource = CoreSource { core }) =
        HostsViewModel(source, changed, alerts, revoked, now = { 1_000L }, scope = scope, work = Dispatchers.Unconfined)

    @Test
    fun loadsRowsSortedByTitle() {
        core.hostList = mutableListOf(host(id = HOST_A, name = "zeta"), host(id = HOST_B, name = "Alpha"))
        val vm = model()
        val s = vm.state.value
        assertFalse(s.loading)
        assertEquals(listOf("Alpha", "zeta"), s.rows.map { it.title })
        assertNull(s.problem)
    }

    @Test
    fun emptyListIsNotAProblem() {
        val s = model().state.value
        assertFalse(s.loading)
        assertTrue(s.rows.isEmpty())
        assertNull(s.problem)
    }

    @Test
    fun coreThatCannotStartShowsASentence() {
        val vm = model(CoreSource { throw CoreUnavailableException("The core library is missing.") })
        assertEquals("The core library is missing.", vm.state.value.problem)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun hostsChangedReloads() {
        val vm = model()
        assertTrue(vm.state.value.rows.isEmpty())
        core.hostList.add(host())
        changed.tryEmit(Unit)
        assertEquals(1, vm.state.value.rows.size)
    }

    @Test
    fun blankRenameRemovesTheLabel() {
        core.hostList.add(host(label = "Desk"))
        val vm = model()
        vm.rename(HOST_A, "   ")
        assertTrue(core.calls.contains("setHostLabel:$HOST_A:null"))
        vm.rename(HOST_A, " Lab ")
        assertTrue(core.calls.contains("setHostLabel:$HOST_A:Lab"))
        assertEquals("Lab", vm.state.value.rows.single().title)
    }

    @Test
    fun routeAndNotifications() {
        core.hostList.add(host())
        val vm = model()
        vm.setRoutePref(HOST_A, RoutePref.HOSTED_ONLY)
        assertEquals(RoutePref.HOSTED_ONLY, vm.state.value.rows.single().routePref)
        vm.setNotifications(HOST_A, true)
        assertTrue(vm.state.value.rows.single().pushWanted)
    }

    @Test
    fun forgetTellsTheCoreAndReloads() {
        core.hostList.add(host())
        val vm = model()
        vm.forget(HOST_A, tellHost = true)
        assertTrue(core.calls.contains("forgetHost:$HOST_A:true"))
        assertTrue(vm.state.value.rows.isEmpty())
        assertNull(vm.state.value.forgetting)
    }

    @Test
    fun failedActionBecomesAMessage() {
        core.hostList.add(host())
        val vm = model()
        core.failing["forgetHost:$HOST_A:false"] = CoreException.Unreachable("The host could not be reached.")
        vm.forget(HOST_A, tellHost = false)
        assertEquals("The host could not be reached.", vm.state.value.message)
        assertEquals(1, vm.state.value.rows.size)
        vm.messageShown()
        assertNull(vm.state.value.message)
    }

    @Test
    fun theCoresPersistedMarkShowsAtStartAndSurvivesTheAlertSet() {
        core.hostList.add(host(label = "Desk", revoked = true))
        val vm = model()
        assertEquals(listOf(HostWarning.REVOKED), vm.state.value.rows.single().warnings)
        revoked.value = setOf(HOST_A)
        revoked.value = emptySet()
        // The in-memory set emptied (another screen paired), but the core still marks it.
        assertEquals(listOf(HostWarning.REVOKED), vm.state.value.rows.single().warnings)
        core.hostList[0] = host(label = "Desk")
        changed.tryEmit(Unit)
        assertTrue(vm.state.value.rows.single().warnings.isEmpty())
    }

    @Test
    fun theRoleIsReReadWhenTheHostsChange() {
        core.hostList.add(host(role = DeviceRole.READ_WRITE))
        val vm = model()
        assertEquals(DeviceRole.READ_WRITE, vm.state.value.rows.single().role)
        core.hostList[0] = host(role = DeviceRole.READ_ONLY)
        changed.tryEmit(Unit)
        assertEquals(DeviceRole.READ_ONLY, vm.state.value.rows.single().role)
    }

    @Test
    fun revokedHostsCarryTheWarning() {
        core.hostList.add(host(label = "Desk"))
        val vm = model()
        revoked.value = setOf(HOST_A)
        assertEquals(listOf(HostWarning.REVOKED), vm.state.value.rows.single().warnings)
        vm.refresh()
        assertEquals(listOf(HostWarning.REVOKED), vm.state.value.rows.single().warnings)
        revoked.value = emptySet()
        assertTrue(vm.state.value.rows.single().warnings.isEmpty())
    }

    @Test
    fun anAlertAboutAHostForgottenMeanwhileIsDropped() {
        core.hostList.add(host(label = "Desk"))
        val vm = model()
        alerts.tryEmit(HostAlertEvent(HOST_A, HostAlert.Revoked))
        core.hostList.clear()
        changed.tryEmit(Unit)
        assertNull(vm.state.value.message)
        alerts.tryEmit(HostAlertEvent(HOST_A, HostAlert.Revoked))
        assertNull(vm.state.value.message)
    }

    @Test
    fun alertsBecomeMessagesWithTheHostTitle() {
        core.hostList.add(host(label = "Desk"))
        val vm = model()
        alerts.tryEmit(HostAlertEvent(HOST_A, HostAlert.Revoked))
        assertEquals("Desk removed this phone. Pair again to connect.", vm.state.value.message)
    }
}
