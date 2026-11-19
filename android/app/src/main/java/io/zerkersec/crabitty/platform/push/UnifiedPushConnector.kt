package io.zerkersec.crabitty.platform.push

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import io.zerkersec.crabitty.platform.push.UnifiedPushProtocol as Up

/** An installed UnifiedPush distributor the user can pick in settings. */
data class Distributor(val packageName: String, val label: String)

/**
 * The app side of the UnifiedPush connector protocol (mobile.md 8.4; constants and their
 * certainty in [UnifiedPushProtocol]). Sends explicit broadcasts to the chosen distributor's
 * package; the answers arrive in [UnifiedPushReceiver].
 *
 * Package visibility (Android 11 and later): discovering distributors needs a `<queries>`
 * entry for [UnifiedPushProtocol.ACTION_REGISTER] in the manifest (integration.diff).
 */
class UnifiedPushConnector(private val context: Context) {
    /** Installed distributors (apps with a receiver for REGISTER), this app excluded. */
    fun distributors(): List<Distributor> {
        val pm = context.packageManager
        val intent = Intent(Up.ACTION_REGISTER)
        val found: List<ResolveInfo> = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryBroadcastReceivers(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryBroadcastReceivers(intent, 0)
        }
        return found.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            if (pkg == context.packageName) return@mapNotNull null
            val label = info.activityInfo.applicationInfo?.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
            Distributor(pkg, label)
        }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
    }

    fun isInstalled(packageName: String): Boolean = distributors().any { it.packageName == packageName }

    /**
     * REGISTER with [connectorToken]. [vapid] (the relay's VAPID public key, base64url) is
     * passed when known; distributors that do not support it ignore the extra (Unverified).
     */
    fun register(distributor: String, connectorToken: String, vapid: String?) {
        val intent = Intent(Up.ACTION_REGISTER).apply {
            setPackage(distributor)
            putExtra(Up.EXTRA_TOKEN, connectorToken)
            putExtra(Up.EXTRA_APPLICATION, context.packageName)
            putExtra(Up.EXTRA_PI, identity())
            putStringArrayListExtra(Up.EXTRA_FEATURES, arrayListOf(Up.FEATURE_BYTES_MESSAGE))
            if (vapid != null) putExtra(Up.EXTRA_VAPID, vapid)
        }
        context.sendBroadcast(intent)
    }

    fun unregister(distributor: String, connectorToken: String) {
        val intent = Intent(Up.ACTION_UNREGISTER).apply {
            setPackage(distributor)
            putExtra(Up.EXTRA_TOKEN, connectorToken)
            putExtra(Up.EXTRA_APPLICATION, context.packageName)
            putExtra(Up.EXTRA_PI, identity())
        }
        context.sendBroadcast(intent)
    }

    /** MESSAGE_ACK for a delivered message (distributors that do not know it ignore it). */
    fun acknowledge(distributor: String, connectorToken: String, messageId: String) {
        val intent = Intent(Up.ACTION_MESSAGE_ACK).apply {
            setPackage(distributor)
            putExtra(Up.EXTRA_TOKEN, connectorToken)
            putExtra(Up.EXTRA_MESSAGE_ID, messageId)
            putExtra(Up.EXTRA_PI, identity())
        }
        context.sendBroadcast(intent)
    }

    /**
     * A PendingIntent the distributor can ask the creator package of; it is never sent.
     * Immutable, explicit to this package.
     */
    private fun identity(): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(Up.PI_ACTION).setPackage(context.packageName),
        PendingIntent.FLAG_IMMUTABLE,
    )
}
