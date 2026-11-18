package io.zerkersec.hermitty.ui.settings

import io.zerkersec.hermitty.core.SyncInfo
import io.zerkersec.hermitty.core.HardwareLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsTextsTest {
    @Test
    fun lockAfter() {
        assertEquals(
            listOf("Immediately", "1 minute", "5 minutes", "15 minutes"),
            SettingsViewModel.LOCK_AFTER_SECONDS.map(SettingsTexts::lockAfter),
        )
    }

    @Test
    fun keyStorageClaimsNothingBeforeTheKeyExists() {
        // No key yet: the platform's answer is only a prediction, so it is not shown.
        assertEquals("No key yet", SettingsTexts.hardware(HardwareLevel.TEE, exists = false))
        assertEquals("No key yet", SettingsTexts.hardware(null, exists = false))
        assertNull(SettingsTexts.hardware(HardwareLevel.TEE, exists = null))
        assertNull(SettingsTexts.hardware(null, exists = true))
        assertEquals("Stored in StrongBox", SettingsTexts.hardware(HardwareLevel.STRONG_BOX, exists = true))
        assertEquals("Stored in software, not in secure hardware", SettingsTexts.hardware(HardwareLevel.SOFTWARE, exists = true))
    }

    @Test
    fun syncStatus() {
        assertEquals("Not joined", SettingsTexts.sync(null, 0))
        val now = 1_000_000L
        val info = SyncInfo(joined = true, lastRoundMs = (now - 120_000).toULong(), themes = 1u, error = null)
        assertEquals("Joined, 1 theme. Last synced 2 minutes ago.", SettingsTexts.sync(info, now))
        val failed = SyncInfo(joined = true, lastRoundMs = null, themes = 0u, error = "The sync server could not be reached.")
        assertEquals("Joined. Last round failed: The sync server could not be reached.", SettingsTexts.sync(failed, now))
    }
}
