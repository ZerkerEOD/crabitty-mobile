package io.zerkersec.hermitty.platform.keys

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** ANDPLAT instrumented test (mobile.md 6.2): values wrapped by the keystore AES key, no-backup files. */
class WrappedKeyStoreInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = WrappedKeyStore(context)
    private val service = "andplat.test"

    @After
    fun tearDown() {
        store.purge(service)
    }

    @Test
    fun roundTripInTheNoBackupDirectory() {
        assertNull(store.get(service, "a"))
        store.set(service, "a", "TESTKEY-value")
        assertEquals("TESTKEY-value", store.get(service, "a"))
        val file = File(File(context.noBackupFilesDir, WrappedKeyStore.SECRETS_DIR), SecretFiles.fileName(service, "a"))
        assertTrue(file.isFile)
        assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains("TESTKEY-value"))
        // A second instance (a new process) reads it through the same keystore key.
        assertEquals("TESTKEY-value", WrappedKeyStore(context).get(service, "a"))
        store.delete(service, "a")
        assertNull(store.get(service, "a"))
    }

    @Test
    fun purgeCountsTheServicesEntries() {
        store.set(service, "a", "1")
        store.set(service, "b", "2")
        store.set("andplat.other", "c", "3")
        assertEquals(2u, store.purge(service))
        assertEquals("3", store.get("andplat.other", "c"))
        assertEquals(1u, store.purge("andplat.other"))
    }
}
