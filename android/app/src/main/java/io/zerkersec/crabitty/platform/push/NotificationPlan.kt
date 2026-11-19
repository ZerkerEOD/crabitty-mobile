package io.zerkersec.crabitty.platform.push


/**
 * What a notification shows, decided without Android classes (tested on the JVM); the
 * [PushNotifier] turns it into a `Notification`.
 *
 * Content rules (mobile.md 5.7, 8.3, 15.2 P5): the event kind as a sentence (the core's
 * `headline`), the host's local name, the session name and the rule's title; never command or
 * output text (the payload carries none). On the lock screen only the public version "Activity
 * on a host" unless the user allowed details (setting `lockscreenDetails`, default off).
 * Every string is already sanitised by the core and is shown as plain text.
 */
data class PushContent(
    val host: String,
    val hostName: String,
    val kind: String,
    val headline: String,
    val session: String?,
    val title: String,
    val atMs: Long,
    val eventId: String,
    val collapse: String?,
)

/** The localised fixed texts the plan uses (from resources on the device). */
data class PushTexts(
    /** "Activity on a host": the public version and the placeholder. */
    val publicTitle: String,
    /** The fallback headline when the core's is empty. */
    val genericHeadline: String,
)

/** Notification channels (8.3). */
enum class PushChannel(val id: String) {
    /** High importance: `host.unreachable`, `transport.lost`, agent permission requests. */
    ALERTS("alerts"),

    /** Default importance: everything else. */
    ACTIVITY("activity"),
}

/** Where tapping the notification leads (5.7). */
data class DeepLinkTarget(
    /** The daemon key id (32 lowercase hex). */
    val host: String,
    /** The session's name when the event names one (the session list attaches it if it still exists). */
    val sessionName: String?,
    /** Open the Agents screen instead of the session list (kinds starting with `plugin:agents/`). */
    val agents: Boolean,
    /** An agents permission request (`plugin:agents/permission`): the Agents screen shows requests first. */
    val permission: Boolean = false,
) {
    companion object {
        private const val MAX_SESSION_NAME = 256

        /** Kinds that open the Agents screen. */
        fun isAgentsKind(kind: String) = kind.startsWith("plugin:agents/")

        /** The kind of an agents permission request. */
        fun isPermissionKind(kind: String) = kind == "plugin:agents/permission"

        /**
         * Validates values read back from an intent. The main activity is exported (it is the
         * launcher), so its extras may come from any app: the host must be 32 lowercase hex
         * digits and the session name short and free of control characters.
         */
        fun fromExtras(host: String?, sessionName: String?, agents: Boolean, permission: Boolean = false): DeepLinkTarget? {
            if (host == null || !hostIdOk(host)) return null
            val name = sessionName?.takeIf {
                it.isNotEmpty() && it.length <= MAX_SESSION_NAME && it.none { c -> c < ' ' || c == '\u007F' }
            }
            return DeepLinkTarget(host, name, agents, permission = agents && permission)
        }

        fun hostIdOk(host: String) = host.length == 32 && host.all { it in '0'..'9' || it in 'a'..'f' }
    }
}

data class NotificationPlan(
    val channel: PushChannel,
    /** Tag for `NotificationManager.notify(tag, id, ...)`: a later event with the same collapse id replaces the earlier one. */
    val tag: String,
    val title: String,
    val text: String,
    /** Longer text for the expanded view (the rule's title), or null. */
    val bigText: String?,
    val publicTitle: String,
    /** True: `VISIBILITY_PUBLIC` (details allowed on the lock screen); false: `VISIBILITY_PRIVATE` with the public version. */
    val detailsOnLockScreen: Boolean,
    val whenMs: Long,
    /** Null for the placeholder of an unreadable push: it opens the host list. */
    val target: DeepLinkTarget?,
) {
    companion object {
        /** Kinds on the "Alerts" channel (8.3). */
        val ALERT_KINDS = setOf("host.unreachable", "transport.lost", "plugin:agents/permission")

        private const val MAX_FIELD = 200

        fun channelFor(kind: String): PushChannel = if (kind in ALERT_KINDS) PushChannel.ALERTS else PushChannel.ACTIVITY

        fun of(content: PushContent, texts: PushTexts, detailsOnLockScreen: Boolean): NotificationPlan {
            val headline = clip(content.headline).ifEmpty { texts.genericHeadline }
            val hostName = clip(content.hostName)
            val session = content.session?.let { clip(it) }?.ifEmpty { null }
            val title = clip(content.title)
            val text = listOfNotNull(hostName.ifEmpty { null }, session).joinToString(" · ")
            val tag = content.collapse?.takeIf { it.isNotEmpty() && it.length <= 128 }?.let { "c:$it" }
                ?: "e:${content.eventId.take(128)}"
            return NotificationPlan(
                channel = channelFor(content.kind),
                tag = tag,
                title = headline,
                text = text,
                bigText = title.ifEmpty { null },
                publicTitle = texts.publicTitle,
                detailsOnLockScreen = detailsOnLockScreen,
                whenMs = content.atMs,
                target = DeepLinkTarget.fromExtras(
                    content.host,
                    session,
                    DeepLinkTarget.isAgentsKind(content.kind),
                    DeepLinkTarget.isPermissionKind(content.kind),
                ),
            )
        }

        /**
         * The placeholder for a push the core could not open (`Unreadable`): the same fixed
         * text the iOS extension leaves (8.3), never relay text (15.2 P14). Our choice for
         * parity with iOS; Duplicate and Stale post nothing.
         */
        fun placeholder(texts: PushTexts, nowMs: Long): NotificationPlan = NotificationPlan(
            channel = PushChannel.ACTIVITY,
            tag = "placeholder",
            title = texts.publicTitle,
            text = "",
            bigText = null,
            publicTitle = texts.publicTitle,
            detailsOnLockScreen = false,
            whenMs = nowMs,
            target = null,
        )

        /** Plain text, one line, bounded: control characters become spaces. */
        private fun clip(s: String): String {
            val one = buildString(minOf(s.length, MAX_FIELD)) {
                for (c in s) {
                    if (length >= MAX_FIELD) break
                    append(if (c < ' ' || c == '\u007F') ' ' else c)
                }
            }
            return one.trim()
        }
    }
}
