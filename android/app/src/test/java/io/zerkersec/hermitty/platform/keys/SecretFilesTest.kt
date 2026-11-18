package io.zerkersec.hermitty.platform.keys

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** JVM test of the key store's files (mobile.md 6.2) with a software AES key. */
class SecretFilesTest {
    private lateinit var dir: File
    private lateinit var key: SecretKey
    private lateinit var store: SecretFiles

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("secrets-test").toFile()
        key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        store = SecretFiles(File(dir, "secrets"), WrapKey { key })
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun roundTripReplaceDelete() {
        assertNull(store.get("app.relay", "ticket-ab"))
        store.set("app.relay", "ticket-ab", "first")
        assertEquals("first", store.get("app.relay", "ticket-ab"))
        store.set("app.relay", "ticket-ab", "second ünïcode")
        assertEquals("second ünïcode", store.get("app.relay", "ticket-ab"))
        store.delete("app.relay", "ticket-ab")
        assertNull(store.get("app.relay", "ticket-ab"))
        // Deleting what is absent is no error.
        store.delete("app.relay", "ticket-ab")
    }

    @Test
    fun fileNameIsTheSha256OfServiceNulName() {
        store.set("svc", "name", "v")
        val digest = MessageDigest.getInstance("SHA-256").digest("svc\u0000name".toByteArray())
        val hex = digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        assertEquals(hex, SecretFiles.fileName("svc", "name"))
        assertTrue(File(File(dir, "secrets"), hex).isFile)
        // Only the entry is left: the temporary file was renamed over it.
        assertEquals(listOf(hex), File(dir, "secrets").list()!!.toList())
    }

    @Test
    fun valuesAreNotStoredInTheClearAndIvsAreFresh() {
        val secret = "TESTKEY-plain-text-marker"
        store.set("svc", "a", secret)
        val first = store.fileFor("svc", "a").readBytes()
        assertFalse(String(first, Charsets.ISO_8859_1).contains(secret))
        store.set("svc", "a", secret)
        val second = store.fileFor("svc", "a").readBytes()
        // Same value, new IV: different files.
        assertFalse(first.contentEquals(second))
        assertEquals(1 + 32 + 12 + secret.length + 16, second.size)
    }

    @Test
    fun aMovedFileDoesNotDecryptUnderAnotherName() {
        store.set("svc", "a", "value-a")
        store.set("svc", "b", "value-b")
        store.fileFor("svc", "a").copyTo(store.fileFor("svc", "b"), overwrite = true)
        expectDamaged { store.get("svc", "b") }
        assertEquals("value-a", store.get("svc", "a"))
    }

    @Test
    fun damagedFilesAreRefusedNotRepaired() {
        store.set("svc", "a", "value")
        val f = store.fileFor("svc", "a")
        val bytes = f.readBytes()
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
        f.writeBytes(bytes)
        expectDamaged { store.get("svc", "a") }
        // Still there, unchanged.
        assertTrue(f.readBytes().contentEquals(bytes))
        f.writeBytes(byteArrayOf(9, 9, 9))
        expectDamaged { store.get("svc", "a") }
    }

    @Test
    fun anotherWrappingKeyCannotRead() {
        store.set("svc", "a", "value")
        val other = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val stranger = SecretFiles(File(dir, "secrets"), WrapKey { other })
        expectDamaged { stranger.get("svc", "a") }
    }

    @Test
    fun purgeRemovesOnlyThatService() {
        store.set("app.relay", "pair-1", "k1")
        store.set("app.relay", "ticket-1", "t1")
        store.set("app.grants", "relay-1", "g1")
        File(File(dir, "secrets"), "0".repeat(64)).writeBytes(byteArrayOf(1)) // too short: left alone
        assertEquals(2, store.purge("app.relay"))
        assertNull(store.get("app.relay", "pair-1"))
        assertNull(store.get("app.relay", "ticket-1"))
        assertEquals("g1", store.get("app.grants", "relay-1"))
        assertEquals(0, store.purge("app.relay"))
        assertEquals(0, SecretFiles(File(dir, "absent"), WrapKey { key }).purge("app.relay"))
    }

    @Test
    fun malformedNamesAreRefused() {
        for ((s, n) in listOf("" to "a", "a" to "", "a\u0000b" to "c", "a" to "b\u0000")) {
            try {
                store.set(s, n, "v")
                fail("accepted ($s, $n)")
            } catch (e: SecretStoreException) {
                assertEquals(SecretStoreException.Kind.FAILED, e.kind)
            }
        }
    }

    private fun expectDamaged(block: () -> Unit) {
        try {
            block()
            fail("no error")
        } catch (e: SecretStoreException) {
            assertEquals(SecretStoreException.Kind.DAMAGED, e.kind)
        }
    }
}
