package io.zerkersec.hermitty.platform.push

import android.content.Context
import io.zerkersec.hermitty.core.CoreLibrary
import io.zerkersec.hermitty.core.openPush
import io.zerkersec.hermitty.core.openWebpush
import io.zerkersec.hermitty.push.PushOpen

/**
 * Opening a received push and showing it (mobile.md 8.3): the payload goes to the core's
 * `openPush` (FCM) or `openWebpush` (UnifiedPush), which need no `MobileCore` (they read
 * push.json from the state directory and `K_notify` from the key store), and the result is
 * posted by [PushNotifier]. Runs on the caller's background thread (the Firebase service's
 * worker, or the UnifiedPush receiver's `goAsync` thread).
 */
object PushReceiving {
    /** An FCM data message (play flavour). */
    fun onFcm(context: Context, data: Map<String, String>) {
        val payload = PushPayload.fromFcmData(data) ?: return
        open(context) { dir, store, now -> openPush(dir, store, payload, now) }
    }

    /** A UnifiedPush MESSAGE body, after the receiver matched its connector token. */
    fun onWebPush(context: Context, body: ByteArray?) {
        val payload = PushPayload.fromUnifiedPush(body) ?: return
        open(context) { dir, store, now -> openWebpush(dir, store, payload, now) }
    }

    private fun open(
        context: Context,
        opener: (String, io.zerkersec.hermitty.core.PlatformKeyStore, ULong) -> PushOpen,
    ) {
        val host = context.applicationContext as? PushHost ?: return
        val notifier = PushNotifier(context.applicationContext)
        val result = try {
            CoreLibrary.ensureLoaded()
            opener(host.pushStateDir, host.pushKeyStore, System.currentTimeMillis().toULong())
        } catch (_: Exception) {
            PushOpen.Unreadable
        } catch (_: UnsatisfiedLinkError) {
            return
        }
        when (result) {
            is PushOpen.Notification -> {
                val details = PushController.lockscreenDetails(safeCore(host))
                notifier.show(result.content, details)
            }
            PushOpen.Unreadable -> notifier.showPlaceholder()
            PushOpen.Duplicate, PushOpen.Stale -> Unit
        }
    }

    private fun safeCore(host: PushHost) = try {
        host.pushCore()
    } catch (_: Exception) {
        null
    }
}
