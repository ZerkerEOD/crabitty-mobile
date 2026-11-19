package io.zerkersec.crabitty.platform.keys

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.zerkersec.crabitty.core.PlatformException
import io.zerkersec.crabitty.core.PlatformKeyStore
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * `PlatformKeyStore` for Android (mobile.md 6.2): values wrapped with the AES-256-GCM key
 * [WRAP_ALIAS] of the Android keystore (StrongBox when the phone has one, else the TEE; no
 * user authentication, since push opening and ticket renewal run in the background), stored
 * in `Context.getNoBackupFilesDir()/secrets/`. `androidx.security:security-crypto` is not used
 * (deprecated upstream; the spec's choice).
 *
 * The same instance serves `MobileCore`'s constructor and `openPush`/`openWebpush` (ANDPUSH);
 * calls may come from any core thread, and [SecretFiles] serialises them.
 */
class WrappedKeyStore internal constructor(private val files: SecretFiles) : PlatformKeyStore {
    constructor(context: Context) : this(
        SecretFiles(
            File(context.applicationContext.noBackupFilesDir, SECRETS_DIR),
            KeystoreWrapKey(context.applicationContext),
        ),
    )

    override fun get(service: String, name: String): String? = mapped { files.get(service, name) }

    override fun set(service: String, name: String, value: String) = mapped { files.set(service, name, value) }

    override fun delete(service: String, name: String) = mapped { files.delete(service, name) }

    override fun purge(service: String): UInt = mapped { files.purge(service).toUInt() }

    private inline fun <T> mapped(block: () -> T): T = try {
        block()
    } catch (e: SecretStoreException) {
        throw when (e.kind) {
            SecretStoreException.Kind.UNAVAILABLE -> PlatformException.Unavailable(e.message ?: "the key store is unavailable")
            SecretStoreException.Kind.DAMAGED -> PlatformException.Failed(e.message ?: "a stored value is damaged")
            SecretStoreException.Kind.FAILED -> PlatformException.Failed(e.message ?: "the key store failed")
        }
    } catch (e: GeneralSecurityException) {
        throw PlatformException.Unavailable("the Android keystore failed (${e.javaClass.simpleName})")
    } catch (e: ProviderException) {
        throw PlatformException.Unavailable("the Android keystore failed (${e.javaClass.simpleName})")
    } catch (e: IOException) {
        throw PlatformException.Failed("the key store could not use its files (${e.javaClass.simpleName})")
    }

    companion object {
        /** The wrapping key's alias in the Android keystore (mobile.md 6.2). */
        const val WRAP_ALIAS = "secrets-wrap"

        /** Directory under the no-backup directory. */
        const val SECRETS_DIR = "secrets"
    }
}

/**
 * The [WrappedKeyStore.WRAP_ALIAS] key: created on first use, StrongBox first and the TEE when
 * StrongBox is absent or refuses (`StrongBoxUnavailableException` is a `ProviderException`).
 */
internal class KeystoreWrapKey(private val context: Context) : WrapKey {
    @Volatile
    private var cached: SecretKey? = null

    override fun key(): SecretKey {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val key = (ks.getKey(WrappedKeyStore.WRAP_ALIAS, null) as? SecretKey) ?: generate(ks)
            cached = key
            return key
        }
    }

    private fun generate(ks: KeyStore): SecretKey {
        if (hasStrongBox(context)) {
            try {
                return generateWith(strongBox = true)
            } catch (e: ProviderException) {
                // StrongBox absent after all, or it refused AES-256: fall back to the TEE.
                runCatching { ks.deleteEntry(WrappedKeyStore.WRAP_ALIAS) }
            }
        }
        return generateWith(strongBox = false)
    }

    private fun generateWith(strongBox: Boolean): SecretKey {
        val builder = KeyGenParameterSpec.Builder(
            WrappedKeyStore.WRAP_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIsStrongBoxBacked(true)
        }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(builder.build())
        return gen.generateKey()
    }
}

/** The Android keystore provider name. */
internal const val ANDROID_KEYSTORE = "AndroidKeyStore"

/** Whether the phone declares a StrongBox keystore (API 28 and later). */
internal fun hasStrongBox(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
