package io.zerkersec.crabitty.platform.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.zerkersec.crabitty.R
import io.zerkersec.crabitty.brand.Brand
import io.zerkersec.crabitty.push.NotificationContent

/**
 * Notification channels and posting (mobile.md 8.3, 5.7, 15.2 P5). Notifications are built
 * locally from what the core opened; FCM messages are data-only, so nothing is shown by the
 * system on its own.
 */
class PushNotifier(private val context: Context) {
    private val texts = PushTexts(
        publicTitle = context.getString(R.string.push_public_title),
        genericHeadline = context.getString(R.string.push_generic_headline),
    )

    /** Creates the two channels (idempotent; Android 8.0 and later, which is minSdk). */
    fun ensureChannels() {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val alerts = NotificationChannel(
            PushChannel.ALERTS.id,
            context.getString(R.string.push_channel_alerts),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply { description = context.getString(R.string.push_channel_alerts_description) }
        val activity = NotificationChannel(
            PushChannel.ACTIVITY.id,
            context.getString(R.string.push_channel_activity),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = context.getString(R.string.push_channel_activity_description) }
        nm.createNotificationChannels(listOf(alerts, activity))
    }

    /** Whether the app may post (POST_NOTIFICATIONS on Android 13 and later, and not blocked by the user). */
    fun canPost(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun show(content: NotificationContent, detailsOnLockScreen: Boolean) =
        post(NotificationPlan.of(content.toPushContent(), texts, detailsOnLockScreen))

    fun showPlaceholder() = post(NotificationPlan.placeholder(texts, System.currentTimeMillis()))

    private fun post(plan: NotificationPlan) {
        if (!canPost()) return
        ensureChannels()
        val tap = PendingIntent.getActivity(
            context,
            plan.tag.hashCode(),
            PushDeepLink.intent(context, plan.target),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val publicVersion = NotificationCompat.Builder(context, plan.channel.id)
            .setSmallIcon(R.drawable.ic_stat_push)
            .setContentTitle(plan.publicTitle)
            .setColor(Brand.PALETTE_CRIMSON.toInt())
            .setWhen(plan.whenMs)
            .setShowWhen(true)
            .build()
        val builder = NotificationCompat.Builder(context, plan.channel.id)
            .setSmallIcon(R.drawable.ic_stat_push)
            .setColor(Brand.PALETTE_CRIMSON.toInt())
            .setContentTitle(plan.title)
            .setContentText(plan.text.ifEmpty { null })
            .setWhen(plan.whenMs)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setContentIntent(tap)
            .setCategory(if (plan.channel == PushChannel.ALERTS) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_EVENT)
            .setPriority(if (plan.channel == PushChannel.ALERTS) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setOnlyAlertOnce(true)
        plan.bigText?.let {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(listOf(plan.text, it).filter { s -> s.isNotEmpty() }.joinToString("\n")))
        }
        if (plan.detailsOnLockScreen) {
            builder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        } else {
            builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(publicVersion)
        }
        try {
            NotificationManagerCompat.from(context).notify(plan.tag, NOTIFICATION_ID, builder.build())
        } catch (_: SecurityException) {
            // The permission was revoked between the check and the post.
        }
    }

    companion object {
        /** One id for all; the tag tells notifications apart. */
        private const val NOTIFICATION_ID = 1

        fun NotificationContent.toPushContent() = PushContent(
            host = host,
            hostName = hostName,
            kind = kind,
            headline = headline,
            session = session,
            title = title,
            atMs = atMs.toLong(),
            eventId = eventId,
            collapse = collapse,
        )
    }
}
