package io.zerkersec.hermitty.platform.push

import android.content.Context
import android.content.Intent
import io.zerkersec.hermitty.ui.app.MainActivity

/**
 * Deep links from a notification into the app (mobile.md 5.7): an explicit intent to
 * [MainActivity] with the extras below, so no intent filter or URI scheme is needed.
 *
 * Seam for ANDAPP: in `onCreate` and `onNewIntent`, call [PushDeepLink.read] and, when it
 * returns a target, navigate to [DeepLinkTarget.route] (the host's session list, or the Agents
 * screen); when [DeepLinkTarget.sessionName] is set and that session still exists, attach it,
 * otherwise stay on the list. [PushDeepLink.isHostList] marks the placeholder's tap (open the
 * host list).
 */
object PushDeepLink {
    /** Extra names (the intent is explicit, so they need no package prefix). */
    const val EXTRA_HOST = "push.host"
    const val EXTRA_SESSION = "push.session"
    const val EXTRA_AGENTS = "push.agents"
    const val EXTRA_HOST_LIST = "push.host_list"

    /** The intent a notification opens. */
    fun intent(context: Context, target: DeepLinkTarget?): Intent =
        Intent(context, MainActivity::class.java).apply {
            // Bring the existing task forward and deliver to onNewIntent when on top.
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (target == null) {
                putExtra(EXTRA_HOST_LIST, true)
            } else {
                putExtra(EXTRA_HOST, target.host)
                target.sessionName?.let { putExtra(EXTRA_SESSION, it) }
                putExtra(EXTRA_AGENTS, target.agents)
            }
        }

    /** The validated target of an intent, or null (also for any intent not from a notification). */
    fun read(intent: Intent?): DeepLinkTarget? {
        if (intent == null || !intent.hasExtra(EXTRA_HOST)) return null
        return DeepLinkTarget.fromExtras(
            intent.getStringExtra(EXTRA_HOST),
            intent.getStringExtra(EXTRA_SESSION),
            intent.getBooleanExtra(EXTRA_AGENTS, false),
        )
    }

    /** True when the intent comes from the placeholder notification (open the host list). */
    fun isHostList(intent: Intent?): Boolean = intent?.getBooleanExtra(EXTRA_HOST_LIST, false) == true
}
