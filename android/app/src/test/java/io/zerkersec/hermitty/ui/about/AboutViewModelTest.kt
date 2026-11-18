package io.zerkersec.hermitty.ui.about

import io.zerkersec.hermitty.core.CoreException
import io.zerkersec.hermitty.ui.app.FakeCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutViewModelTest {
    private val core = FakeCore()
    private val scope = FakeCore.inlineScope()

    @After
    fun tearDown() = scope.cancel()

    private fun model(coreVersion: String? = "0.7.0") = AboutViewModel(
        appVersion = "1.2.3",
        core = { core },
        coreVersion = { coreVersion },
        platform = "android 35",
        scope = scope,
        work = Dispatchers.Unconfined,
    )

    @Test
    fun diagnosticsCarryVersionsAndTheCoreText() {
        val vm = model()
        assertEquals("0.7.0", vm.state.value.coreVersion)
        vm.copyDiagnostics()
        assertEquals("app 1.2.3\ncore 0.7.0\nplatform android 35\nhosts 1\n", vm.state.value.diagnostics)
        vm.copied()
        assertNull(vm.state.value.diagnostics)
        assertEquals("Diagnostics copied.", vm.state.value.message)
    }

    @Test
    fun diagnosticsWithoutACore() {
        core.failing["diagnostics"] = CoreException.NotImplemented()
        val vm = model(coreVersion = null)
        vm.copyDiagnostics()
        assertEquals("app 1.2.3\ncore unavailable\nplatform android 35\ncore: unavailable\n", vm.state.value.diagnostics)
    }

    @Test
    fun versionLinesAreWhatAppAndCoreReport() {
        assertEquals(VersionLines("0.7.0", null, coreMissing = false), AboutViewModel.versionLines("0.7.0", "0.7.0"))
        assertEquals(VersionLines("1.2.3", "0.7.0", coreMissing = false), AboutViewModel.versionLines("1.2.3", "0.7.0"))
        assertEquals(VersionLines("1.2.3", null, coreMissing = true), AboutViewModel.versionLines("1.2.3", null))
        assertEquals(VersionLines(null, "0.7.0", coreMissing = false), AboutViewModel.versionLines("", "0.7.0"))
    }

    @Test
    fun noticesNameTheRequiredLicences() {
        val text = AboutViewModel.notices.joinToString { "${it.component} ${it.licence}" }
        assertTrue(text.contains("UniFFI MPL-2.0"))
        assertTrue(text.contains("JNA Apache-2.0"))
        assertTrue(text.contains("SIL Open Font License 1.1"))
    }
}
