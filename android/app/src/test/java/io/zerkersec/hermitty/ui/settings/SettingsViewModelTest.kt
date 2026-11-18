package io.zerkersec.hermitty.ui.settings

import io.zerkersec.hermitty.core.CoreException
import io.zerkersec.hermitty.core.HardwareLevel
import io.zerkersec.hermitty.core.KeyRowItem
import io.zerkersec.hermitty.core.Osc52Policy
import io.zerkersec.hermitty.core.Settings
import io.zerkersec.hermitty.core.SyncInfo
import io.zerkersec.hermitty.ui.app.FakeCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsViewModelTest {
    private val core = FakeCore()
    private val sync = MutableStateFlow<SyncInfo?>(null)
    private val applied = mutableListOf<Settings>()
    private val scope = FakeCore.inlineScope()
    private var pushOff = 0
    private var keyExists: Boolean? = true

    @After
    fun tearDown() = scope.cancel()

    private fun model() = SettingsViewModel(
        { core }, sync, onApplied = { applied += it }, onPushOff = { pushOff++ }, deviceKeyExists = { keyExists }, scope = scope,
        work = Dispatchers.Unconfined,
    )

    @Test
    fun notificationsOffClearsTheDeliveryOnceSaved() {
        core.settingsValue = FakeCore.settings().copy(pushEnabled = true)
        val vm = model()
        vm.setPushEnabled(false)
        assertFalse(core.settingsValue.pushEnabled)
        assertEquals(1, pushOff)
        // Turning it on asks for a delivery in the screen; nothing is unregistered.
        vm.setPushEnabled(true)
        assertEquals(1, pushOff)
    }

    @Test
    fun notificationsOffRefusedKeepsTheDelivery() {
        core.settingsValue = FakeCore.settings().copy(pushEnabled = true)
        val vm = model()
        core.failing["updateSettings"] = CoreException.Storage("Settings could not be saved.")
        vm.setPushEnabled(false)
        assertTrue(vm.state.value.settings!!.pushEnabled)
        assertEquals(0, pushOff)
    }

    @Test
    fun keyStorageIsReadOnlyOnceTheKeyExists() {
        keyExists = false
        val vm = model()
        assertEquals(false, vm.state.value.keyExists)
        assertNull(vm.state.value.hardware)
        // "Show fingerprint" creates the key; the screen then says where it is.
        keyExists = true
        vm.showFingerprint()
        assertEquals("SHA256:abcdefghijklmnopqrstuv", vm.state.value.fingerprint)
        assertEquals(true, vm.state.value.keyExists)
        assertEquals(HardwareLevel.TEE, vm.state.value.hardware)
    }

    @Test
    fun readNewOutputIsACoreSetting() {
        val vm = model()
        vm.setReadNewOutput(true)
        assertTrue(core.settingsValue.readNewOutput)
        assertTrue(applied.single().readNewOutput)
    }

    @Test
    fun loadsEverythingButTheFingerprint() {
        val s = model().state.value
        assertFalse(s.loading)
        assertEquals(FakeCore.settings(), s.settings)
        assertEquals(HardwareLevel.TEE, s.hardware)
        assertEquals(1, s.themes.size)
        assertNull(s.fingerprint)
        // Reading the fingerprint creates the device key (11.2): only on request.
        assertFalse(core.calls.contains("deviceFingerprint"))
    }

    @Test
    fun fingerprintOnRequest() {
        val vm = model()
        vm.showFingerprint()
        assertEquals("SHA256:abcdefghijklmnopqrstuv", vm.state.value.fingerprint)
    }

    @Test
    fun changeIsSavedAndReported() {
        val vm = model()
        vm.setSecureScreen(false)
        assertFalse(core.settingsValue.secureScreen)
        assertFalse(vm.state.value.settings!!.secureScreen)
        assertEquals(1, applied.size)
        assertFalse(applied.single().secureScreen)
    }

    @Test
    fun unchangedValueIsNotSaved() {
        val vm = model()
        vm.setOsc52(Osc52Policy.ASK)
        assertFalse(core.calls.contains("updateSettings"))
    }

    @Test
    fun refusedChangeIsReverted() {
        val vm = model()
        core.failing["updateSettings"] = CoreException.Storage("Settings could not be saved.")
        vm.setAppLock(true)
        assertFalse(vm.state.value.settings!!.appLock)
        assertEquals("Settings could not be saved.", vm.state.value.message)
        assertTrue(applied.isEmpty())
    }

    @Test
    fun fontSizeIsClamped() {
        val vm = model()
        vm.setFontSize(80f)
        assertEquals(32f, core.settingsValue.fontSize, 0f)
        vm.setFontSize(1f)
        assertEquals(6f, core.settingsValue.fontSize, 0f)
    }

    @Test
    fun keyRowEdits() {
        val vm = model()
        vm.keyRowAdd(KeyRowItem.Ctrl)
        assertEquals(listOf(KeyRowItem.Esc, KeyRowItem.Tab, KeyRowItem.Ctrl), core.settingsValue.keyRow)
        vm.keyRowMove(2, -2)
        assertEquals(KeyRowItem.Ctrl, core.settingsValue.keyRow.first())
        vm.keyRowRemove(0)
        assertEquals(listOf(KeyRowItem.Esc, KeyRowItem.Tab), core.settingsValue.keyRow)
        vm.keyRowReset()
        assertEquals(KeyRows.default, core.settingsValue.keyRow)
    }

    @Test
    fun relayUrlIsTrimmedAndShownRedacted() {
        val vm = model()
        vm.saveRelayUrl("  https://cred@relay.example/x  ")
        assertEquals("https://cred@relay.example/x", core.relayUrl)
        assertEquals("Relay URL saved.", vm.state.value.message)
        assertEquals("https://••••@relay", vm.state.value.settings!!.relayUrlRedacted)
        assertFalse(vm.state.value.busy)
        vm.removeRelayUrl()
        assertNull(core.relayUrl)
        assertNull(vm.state.value.settings!!.relayUrlRedacted)
    }

    @Test
    fun blankRelayUrlIsNotSent() {
        val vm = model()
        vm.saveRelayUrl("   ")
        assertTrue(core.calls.none { it.startsWith("setRelayUrl") })
        assertEquals("Type the relay URL first.", vm.state.value.message)
    }

    @Test
    fun invalidRelayUrlShowsTheCoreSentence() {
        val vm = model()
        core.failing["setRelayUrl:ftp://x"] = CoreException.Invalid("The relay URL must start with https://.")
        vm.saveRelayUrl("ftp://x")
        assertEquals("The relay URL must start with https://.", vm.state.value.message)
        assertFalse(vm.state.value.busy)
    }

    @Test
    fun syncJoinAndLeave() {
        val vm = model()
        vm.joinSync(" join-code ")
        assertTrue(vm.state.value.sync!!.joined)
        assertEquals("Joined theme sync.", vm.state.value.message)
        vm.leaveSync()
        assertFalse(vm.state.value.sync!!.joined)
    }

    @Test
    fun syncEventsUpdateTheStatus() {
        val vm = model()
        sync.value = SyncInfo(joined = true, lastRoundMs = 5u, themes = 3u, error = null)
        assertEquals(3u, vm.state.value.sync!!.themes)
    }

    @Test
    fun forgetEverything() {
        val vm = model()
        vm.forgetEverything()
        assertTrue(core.calls.contains("forgetEverything"))
        assertTrue(vm.state.value.forgotten)
        vm.forgottenHandled()
        assertFalse(vm.state.value.forgotten)
    }

    @Test
    fun deviceNameIsCutTo64Bytes() {
        val vm = model()
        vm.setDeviceName("é".repeat(40))
        assertEquals(32, core.settingsValue.deviceName.length)
        assertEquals("ab", SettingsViewModel.trimToBytes("ab", 64))
        assertEquals("", SettingsViewModel.trimToBytes("😀", 3))
    }

    @Test
    fun unreadableSettingsShowAProblem() {
        core.failing["settings"] = CoreException.NotImplemented()
        val s = model().state.value
        assertNull(s.settings)
        assertEquals("This is not available yet.", s.problem)
    }
}
