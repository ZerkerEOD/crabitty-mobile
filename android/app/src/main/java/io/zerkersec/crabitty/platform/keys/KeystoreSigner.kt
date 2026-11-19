package io.zerkersec.crabitty.platform.keys

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import io.zerkersec.crabitty.core.HardwareLevel
import io.zerkersec.crabitty.core.PlatformException
import io.zerkersec.crabitty.core.PlatformSigner
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.ProviderException
import java.security.PublicKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

/**
 * `PlatformSigner` for Android (mobile.md 6.1): one P-256 key per alias in the Android
 * keystore (the core uses `device-identity`), created with `setIsStrongBoxBacked(true)` first
 * and, on `StrongBoxUnavailableException` (a `ProviderException`) or on a phone without the
 * StrongBox feature, in the TEE. `PURPOSE_SIGN`, digest SHA-256, no user-authentication
 * requirement (the key signs in the background for ticket renewal and push registration; the
 * app lock guards the screens, 15.2). Never exported: the private key stays in the keystore.
 *
 * [sign] returns the DER signature exactly as `Signature("SHA256withECDSA")` gives it; the core
 * converts it to `r ‖ s`. [ensureKey] returns the SEC1 uncompressed point ([Sec1]).
 *
 * [hardwareLevel]: `KeyInfo.getSecurityLevel()` on API 31 and later; below, `KeyInfo`
 * tells only "secure hardware or not", so the level chosen at creation is remembered in a
 * marker file under the no-backup directory (`keys/<sha256(alias) hex>.level`, not a secret).
 */
class KeystoreSigner(context: Context) : PlatformSigner {
    private val appContext = context.applicationContext
    private val markerDir = File(appContext.noBackupFilesDir, MARKER_DIR)
    private val lock = Any()

    override fun ensureKey(alias: String): ByteArray = guarded {
        synchronized(lock) {
            val ks = keyStore()
            val public = ks.getCertificate(alias)?.publicKey ?: generate(ks, alias)
            point(public)
        }
    }

    override fun sign(alias: String, message: ByteArray): ByteArray = guarded {
        val key = keyStore().getKey(alias, null) as? PrivateKey
            ?: throw PlatformException.Failed("the device key does not exist")
        val signature = Signature.getInstance(SIGNATURE_ALGORITHM)
        signature.initSign(key)
        signature.update(message)
        signature.sign()
    }

    override fun deleteKey(alias: String) = guarded {
        synchronized(lock) {
            val ks = keyStore()
            if (ks.containsAlias(alias)) ks.deleteEntry(alias)
            markerFile(alias).delete()
            Unit
        }
    }

    override fun hardwareLevel(alias: String): HardwareLevel {
        // Must not throw (the interface has no error): unknown answers are reported as software.
        return try {
            val key = keyStore().getKey(alias, null) as? PrivateKey
            if (key == null) predictedLevel() else levelOf(alias, key)
        } catch (e: GeneralSecurityException) {
            HardwareLevel.SOFTWARE
        } catch (e: ProviderException) {
            HardwareLevel.SOFTWARE
        } catch (e: IOException) {
            HardwareLevel.SOFTWARE
        }
    }

    private fun generate(ks: KeyStore, alias: String): PublicKey {
        if (hasStrongBox(appContext)) {
            try {
                val pair = generateWith(alias, strongBox = true)
                writeMarker(alias, LEVEL_STRONGBOX)
                return pair
            } catch (e: ProviderException) {
                runCatching { ks.deleteEntry(alias) }
            }
        }
        val pair = generateWith(alias, strongBox = false)
        writeMarker(alias, LEVEL_TEE)
        return pair
    }

    private fun generateWith(alias: String, strongBox: Boolean): PublicKey {
        val builder = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec(CURVE))
            .setDigests(KeyProperties.DIGEST_SHA256)
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIsStrongBoxBacked(true)
        }
        val gen = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
        gen.initialize(builder.build())
        return gen.generateKeyPair().public
    }

    private fun levelOf(alias: String, key: PrivateKey): HardwareLevel {
        val info = KeyFactory.getInstance(key.algorithm, ANDROID_KEYSTORE).getKeySpec(key, KeyInfo::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return when (info.securityLevel) {
                KeyProperties.SECURITY_LEVEL_STRONGBOX -> HardwareLevel.STRONG_BOX
                KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT,
                KeyProperties.SECURITY_LEVEL_UNKNOWN_SECURE,
                -> HardwareLevel.TEE
                else -> HardwareLevel.SOFTWARE
            }
        }
        @Suppress("DEPRECATION")
        val secure = info.isInsideSecureHardware
        return when {
            !secure -> HardwareLevel.SOFTWARE
            readMarker(alias) == LEVEL_STRONGBOX -> HardwareLevel.STRONG_BOX
            else -> HardwareLevel.TEE
        }
    }

    // No key yet: the level a new key would most likely get.
    private fun predictedLevel(): HardwareLevel =
        if (hasStrongBox(appContext)) HardwareLevel.STRONG_BOX else HardwareLevel.TEE

    private fun point(public: PublicKey): ByteArray {
        val ec = public as? ECPublicKey ?: throw PlatformException.Failed("the device key is not an EC key")
        return try {
            Sec1.uncompressed(ec)
        } catch (e: IllegalArgumentException) {
            throw PlatformException.Failed("the device key is not a P-256 key")
        }
    }

    private fun markerFile(alias: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(alias.toByteArray(Charsets.UTF_8))
        val name = digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return File(markerDir, "$name.level")
    }

    private fun writeMarker(alias: String, level: String) {
        // Best effort: without the marker an API 26 to 30 phone reports StrongBox as TEE.
        runCatching {
            markerDir.mkdirs()
            markerFile(alias).writeText(level)
        }
    }

    private fun readMarker(alias: String): String? = runCatching { markerFile(alias).readText().trim() }.getOrNull()

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private inline fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (e: PlatformException) {
        throw e
    } catch (e: UserNotAuthenticatedException) {
        throw PlatformException.Denied("the keystore asks for the screen lock")
    } catch (e: GeneralSecurityException) {
        throw PlatformException.Failed("the Android keystore failed (${e.javaClass.simpleName})")
    } catch (e: ProviderException) {
        throw PlatformException.Unavailable("the Android keystore failed (${e.javaClass.simpleName})")
    } catch (e: IOException) {
        throw PlatformException.Failed("the Android keystore could not be read (${e.javaClass.simpleName})")
    }

    companion object {
        /** Named curve of the device key (mobile.md 6.1). */
        const val CURVE = "secp256r1"
        const val SIGNATURE_ALGORITHM = "SHA256withECDSA"
        private const val MARKER_DIR = "keys"
        private const val LEVEL_STRONGBOX = "strongbox"
        private const val LEVEL_TEE = "tee"

        /** The core's device key alias (mobile.md 6.1; `DEVICE_KEY_ALIAS` in the core). */
        const val DEVICE_KEY_ALIAS = "device-identity"

        /**
         * Whether [alias] has a key in the Android keystore; null when the keystore cannot be
         * read. [hardwareLevel] answers with a prediction while there is no key, so the settings
         * screen asks this first.
         */
        fun exists(alias: String): Boolean? = try {
            KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.containsAlias(alias)
        } catch (e: GeneralSecurityException) {
            null
        } catch (e: ProviderException) {
            null
        } catch (e: IOException) {
            null
        }
    }
}
