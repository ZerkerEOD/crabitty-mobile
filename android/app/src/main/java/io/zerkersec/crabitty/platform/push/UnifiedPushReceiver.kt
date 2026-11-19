package io.zerkersec.crabitty.platform.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.zerkersec.crabitty.platform.push.UnifiedPushProtocol as Up
import java.util.concurrent.Executors

/**
 * The UnifiedPush connector receiver, both flavours (mobile.md 8.4). Exported, because the
 * distributor is another app: every broadcast is matched against the current connector token
 * (a random UUID only the chosen distributor knows) and dropped otherwise. Message bodies are
 * also sealed end to end, so a forged one opens as Unreadable at worst.
 *
 * Declared in the main manifest (integration.diff) with the four connector actions.
 */
class UnifiedPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val token = intent.getStringExtra(Up.EXTRA_TOKEN)
            ?.takeIf { it.isNotEmpty() && it.length <= Up.MAX_TOKEN_CHARS } ?: return
        val app = context.applicationContext
        val controller = PushController.get(app)
        when (action) {
            // The machine checks the connector token itself.
            Up.ACTION_NEW_ENDPOINT -> {
                val endpoint = intent.getStringExtra(Up.EXTRA_ENDPOINT) ?: return
                controller.dispatch(RegEvent.UpEndpoint(token, endpoint))
            }
            Up.ACTION_REGISTRATION_FAILED -> controller.dispatch(RegEvent.UpFailed(token))
            Up.ACTION_UNREGISTERED -> controller.dispatch(RegEvent.UpUnregistered(token))
            Up.ACTION_MESSAGE -> {
                val body = intent.getByteArrayExtra(Up.EXTRA_BYTES_MESSAGE)
                val messageId = intent.getStringExtra(Up.EXTRA_MESSAGE_ID)
                    ?.takeIf { it.isNotEmpty() && it.length <= Up.MAX_MESSAGE_ID_CHARS }
                val pending = goAsync()
                worker.execute {
                    try {
                        val (distributor, current) = controller.currentConnector() ?: return@execute
                        if (!PushController.sameToken(token, current)) return@execute
                        PushReceiving.onWebPush(app, body)
                        if (messageId != null) UnifiedPushConnector(app).acknowledge(distributor, current, messageId)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    private companion object {
        /** One background thread for opening pushes (the receiver's main-thread budget is short). */
        val worker = Executors.newSingleThreadExecutor()
    }
}
