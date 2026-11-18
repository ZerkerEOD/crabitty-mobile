package io.zerkersec.hermitty.ui.settings

import io.zerkersec.hermitty.core.SyncInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsTextsTest {
    @Test
    fun lockAfter() {
        assertEquals(
            listOf("Immediately", "After 1 minute", "After 5 minutes", "After 15 minutes"),
            SettingsViewModel.LOCK_AFTER_SECONDS.map(SettingsTexts::lockAfter),
        )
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
