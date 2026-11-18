package io.zerkersec.hermitty.platform.keys

import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.GeneralSecurityException
import java.security.MessageDigest
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The AES-256 key that wraps every stored value (mobile.md 6.2: `secrets-wrap`). */
fun interface WrapKey {
    /** The key; may create it. Throws [GeneralSecurityException] when the keystore fails. */
    fun key(): SecretKey
}

/** A failure of [SecretFiles], mapped to `PlatformError` by [WrappedKeyStore]. */
class SecretStoreException(val kind: Kind, message: String, cause: Throwable? = null) :
    Exception(message, cause) {
    enum class Kind {
        /** The keystore cannot be used at all. */
        UNAVAILABLE,

        /** A stored value is damaged or was not written for this `(service, name)`. */
        DAMAGED,

        /** Anything else (I/O, an argument the store refuses). */
        FAILED,
    }
}

/**
 * The key store's files (mobile.md 6.2): each value encrypted with AES-256-GCM under [wrap], a
 * fresh 12-byte IV per write, AAD = `service ‖ 0x00 ‖ name` (UTF-8), stored in
 * `dir/<sha256(service ‖ 0x00 ‖ name) hex>`, written atomically (a temporary file, `fsync`,
 * then a rename over the old file).
 *
 * File layout (our choice; the spec fixes the cipher, the AAD and the name):
 * `0x01 ‖ sha256(service) (32) ‖ IV (12) ‖ ciphertext ‖ tag (16)`. The service digest lets
 * [purge] find a service's entries without decrypting them; it is not secret (service names
 * are fixed strings) and it is covered by the AAD indirectly (a moved file fails to decrypt).
 *
 * A damaged file is refused and never repaired (Phase 6 file discipline). Values are never
 * logged; error messages name no service, name or value.
 *
 * Pure JVM code: the Android keystore enters only through [wrap], so the JVM tests use a
 * software AES key.
 */
class SecretFiles(private val dir: File, private val wrap: WrapKey) {
    private val lock = Any()

    /** The stored value, or null when there is none. */
    fun get(service: String, name: String): String? = synchronized(lock) {
        checkNames(service, name)
        val file = fileFor(service, name)
        if (!file.isFile) return null
        val bytes = readCapped(file)
        if (bytes.size < PREFIX + TAG_BYTES || bytes[0] != VERSION ||
            !bytes.copyOfRange(1, 1 + DIGEST_BYTES).contentEquals(sha256(service.toByteArray(Charsets.UTF_8)))
        ) {
            throw damaged()
        }
        val iv = bytes.copyOfRange(HEADER, PREFIX)
        val plain = try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, wrap.key(), GCMParameterSpec(TAG_BYTES * 8, iv))
            cipher.updateAAD(aad(service, name))
            cipher.doFinal(bytes, PREFIX, bytes.size - PREFIX)
        } catch (e: AEADBadTagException) {
            throw damaged()
        } catch (e: GeneralSecurityException) {
            throw SecretStoreException(SecretStoreException.Kind.FAILED, "the key store could not decrypt a value", e)
        }
        try {
            decodeUtf8(plain)
        } finally {
            plain.fill(0)
        }
    }

    /** Stores [value] under `(service, name)`, replacing an older value. */
    fun set(service: String, name: String, value: String) = synchronized(lock) {
        checkNames(service, name)
        val plain = value.toByteArray(Charsets.UTF_8)
        val sealed = try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            // No IV is passed: the keystore (and the JVM provider) draws a fresh random one.
            // Android keystore keys refuse a caller-chosen IV (randomized encryption required).
            cipher.init(Cipher.ENCRYPT_MODE, wrap.key())
            val iv = cipher.iv
            if (iv == null || iv.size != IV_BYTES) {
                throw SecretStoreException(SecretStoreException.Kind.FAILED, "the key store chose an unexpected IV length")
            }
            cipher.updateAAD(aad(service, name))
            val body = cipher.doFinal(plain)
            ByteBuffer.allocate(PREFIX + body.size)
                .put(VERSION)
                .put(sha256(service.toByteArray(Charsets.UTF_8)))
                .put(iv)
                .put(body)
                .array()
        } catch (e: GeneralSecurityException) {
            throw SecretStoreException(SecretStoreException.Kind.FAILED, "the key store could not encrypt a value", e)
        } finally {
            plain.fill(0)
        }
        writeAtomically(fileFor(service, name), sealed)
    }

    /** Removes the value of `(service, name)`; no error when there is none. */
    fun delete(service: String, name: String) = synchronized(lock) {
        checkNames(service, name)
        val file = fileFor(service, name)
        if (file.exists() && !file.delete()) {
            throw SecretStoreException(SecretStoreException.Kind.FAILED, "the key store could not delete a value")
        }
    }

    /** Removes every value of [service]; returns how many were removed. */
    fun purge(service: String): Int = synchronized(lock) {
        checkName(service)
        val want = sha256(service.toByteArray(Charsets.UTF_8))
        val files = dir.listFiles { f -> f.isFile && isEntryName(f.name) } ?: return 0
        var removed = 0
        val header = ByteArray(HEADER)
        for (f in files) {
            val matches = try {
                DataInputStream(FileInputStream(f)).use { it.readFully(header) }
                header[0] == VERSION && header.copyOfRange(1, HEADER).contentEquals(want)
            } catch (e: EOFException) {
                false // too short to be anyone's entry: left alone (never repaired)
            } catch (e: IOException) {
                throw SecretStoreException(SecretStoreException.Kind.FAILED, "the key store could not read its files", e)
            }
            if (matches) {
                if (!f.delete()) {
                    throw SecretStoreException(SecretStoreException.Kind.FAILED, "the key store could not delete a value")
                }
                removed++
            }
        }
        removed
    }

    /** The file of `(service, name)`. */
    internal fun fileFor(service: String, name: String): File = File(dir, fileName(service, name))

    private fun writeAtomically(target: File, bytes: ByteArray) {
        try {
            if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) {
                throw IOException("cannot create the key store directory")
            }
            val tmp = File(dir, target.name + TMP_SUFFIX)
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: IOException) {
            throw SecretStoreException(SecretStoreException.Kind.FAILED, "the key store could not write a value", e)
        }
    }

    private fun readCapped(file: File): ByteArray {
        try {
            if (file.length() > MAX_FILE_BYTES) throw damaged()
            return file.readBytes()
        } catch (e: IOException) {
            throw SecretStoreException(SecretStoreException.Kind.FAILED, "the key store could not read a value", e)
        }
    }

    private fun damaged() = SecretStoreException(SecretStoreException.Kind.DAMAGED, "a stored value is damaged")

    companion object {
        /** File format version. */
        const val VERSION: Byte = 1
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BYTES = 16
        private const val DIGEST_BYTES = 32
        private const val HEADER = 1 + DIGEST_BYTES
        private const val PREFIX = HEADER + IV_BYTES
        private const val TMP_SUFFIX = ".tmp"

        /** Values are small (tickets, keys, URLs); anything larger is not ours. */
        const val MAX_FILE_BYTES = 256L * 1024

        /** `sha256(service ‖ 0x00 ‖ name)` in lowercase hex (mobile.md 6.2). */
        fun fileName(service: String, name: String): String = hex(sha256(aad(service, name)))

        /** The AAD `service ‖ 0x00 ‖ name`. */
        fun aad(service: String, name: String): ByteArray {
            val s = service.toByteArray(Charsets.UTF_8)
            val n = name.toByteArray(Charsets.UTF_8)
            return ByteArray(s.size + 1 + n.size).also {
                System.arraycopy(s, 0, it, 0, s.size)
                System.arraycopy(n, 0, it, s.size + 1, n.size)
            }
        }

        private fun isEntryName(n: String) = n.length == 64 && n.all { it in '0'..'9' || it in 'a'..'f' }

        private fun checkNames(service: String, name: String) {
            checkName(service)
            checkName(name)
        }

        // A NUL inside a name would make `service ‖ 0 ‖ name` ambiguous.
        private fun checkName(s: String) {
            if (s.isEmpty() || s.indexOf('\u0000') >= 0) {
                throw SecretStoreException(SecretStoreException.Kind.FAILED, "the key store refused an empty or malformed name")
            }
        }

        private fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)

        private fun hex(b: ByteArray): String {
            val digits = "0123456789abcdef"
            val sb = StringBuilder(b.size * 2)
            for (x in b) {
                sb.append(digits[(x.toInt() shr 4) and 0xf]).append(digits[x.toInt() and 0xf])
            }
            return sb.toString()
        }

        private fun decodeUtf8(b: ByteArray): String = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(b))
                .toString()
        } catch (e: CharacterCodingException) {
            throw SecretStoreException(SecretStoreException.Kind.DAMAGED, "a stored value is damaged")
        }
    }
}
