package io.zerkersec.crabitty.platform.push

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging

/**
 * The `play` flavour's push pieces (mobile.md 8.1): Firebase Cloud Messaging beside
 * UnifiedPush. The `foss` flavour has a class of the same name without Firebase.
 */
object FlavorPush {
    fun fcm(context: Context): FcmBridge? = FirebaseBridge(context.applicationContext)
}

/**
 * Firebase through its public API. Firebase is initialised by its content provider only when
 * the owner's google-services.json was in the build (O4); otherwise [available] is false and
 * nothing else is called. Automatic token generation is off in the manifest
 * (`firebase_messaging_auto_init_enabled`), so no token exists until the user chooses Firebase.
 */
private class FirebaseBridge(private val context: Context) : FcmBridge {
    override val available: Boolean
        get() = try {
            FirebaseApp.getApps(context).isNotEmpty()
        } catch (_: Exception) {
            false
        }

    // getToken/deleteToken are deprecated in firebase-messaging 25 (register/unregister added)
    // but still work; kept until the newer API is checked on a device (O4, O12).
    @Suppress("DEPRECATION")
    override fun requestToken(done: (String?) -> Unit) {
        try {
            val messaging = FirebaseMessaging.getInstance()
            messaging.isAutoInitEnabled = true
            messaging.token.addOnCompleteListener { task ->
                done(if (task.isSuccessful) task.result else null)
            }
        } catch (_: Exception) {
            done(null)
        }
    }

    @Suppress("DEPRECATION")
    override fun dropToken() {
        try {
            val messaging = FirebaseMessaging.getInstance()
            messaging.isAutoInitEnabled = false
            messaging.deleteToken()
        } catch (_: Exception) {
            // Firebase not initialised: there is no token to drop.
        }
    }
}
