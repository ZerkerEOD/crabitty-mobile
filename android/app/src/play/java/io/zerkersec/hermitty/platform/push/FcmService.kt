package io.zerkersec.hermitty.platform.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * The Firebase messaging service of the `play` flavour (mobile.md 8.3). The relay sends
 * data-only messages (`{"data":{"h":<base64url payload>}}`, 18.5), so the system shows
 * nothing by itself: this service opens the sealed payload through the core and builds the
 * notification locally. Declared in the play manifest (integration.diff), not exported.
 */
class FcmService : FirebaseMessagingService() {
    /** Runs on Firebase's background thread. */
    override fun onMessageReceived(message: RemoteMessage) {
        PushReceiving.onFcm(applicationContext, message.data)
    }

    /**
     * A new or rotated token: the machine registers it when Firebase is the chosen delivery.
     * Deprecated in firebase-messaging 25 beside [onRegistered] (Unverified that 25 still calls it).
     */
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onNewToken(token: String) {
        PushController.get(applicationContext).dispatch(RegEvent.FcmToken(token))
    }

    /**
     * The token callback of the `register()` API that firebase-messaging 25 adds (Unverified:
     * its exact semantics are taken from the method name; this app uses `getToken`). Treated
     * like [onNewToken]; the machine ignores a token it already registered.
     */
    override fun onRegistered(token: String) {
        PushController.get(applicationContext).dispatch(RegEvent.FcmToken(token))
    }
}
