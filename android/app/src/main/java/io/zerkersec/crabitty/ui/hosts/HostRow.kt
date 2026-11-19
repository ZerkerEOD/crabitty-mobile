package io.zerkersec.crabitty.ui.hosts

import io.zerkersec.crabitty.core.DeviceRole
import io.zerkersec.crabitty.core.HostAlert
import io.zerkersec.crabitty.core.HostSummary
import io.zerkersec.crabitty.core.PushState
import io.zerkersec.crabitty.core.RoutePref

/** The route badge of a host row (5.2). */
enum class RouteBadge { DIRECT, HOSTED, BOTH, NONE }

/** The warning badges of a host row (5.2). */
enum class HostWarning { REVOKED, KEY_CHANGED, HOSTED_EXPIRED, PUSH_NOT_SET_UP }

/** One row of the host list, derived from the core's [HostSummary]. */
data class HostRow(
    val id: String,
    /** The local label if set, otherwise the host's own name. */
    val title: String,
    /** The host's own name when a local label hides it, else null. */
    val subtitle: String?,
    val label: String?,
    val route: RouteBadge,
    val role: DeviceRole,
    val routePref: RoutePref,
    /** The user wants notifications from this host (any push state but Off). */
    val pushWanted: Boolean,
    val warnings: List<HostWarning>,
    /** The core's persisted mark (`HostSummary.revoked`); kept when the in-memory set changes. */
    val revokedOnHost: Boolean = false,
) {
    /** The host refused this device as not paired: "No longer paired", no dial. */
    val revoked: Boolean get() = HostWarning.REVOKED in warnings

    /**
     * This row with the "no longer paired" warning set from the in-memory set ([revoked]: the
     * host raised `HostAlert::Revoked` in this process) merged with the core's persisted mark.
     */
    fun withRevoked(revoked: Boolean): HostRow {
        val others = warnings - HostWarning.REVOKED
        return copy(warnings = if (revoked || revokedOnHost) listOf(HostWarning.REVOKED) + others else others)
    }

    companion object {
        /**
         * Pure mapping, for tests; [nowMs] decides whether the hosted route expired; [revoked]:
         * the host refused this device as not paired (`HostAlert::Revoked` in this process); the
         * core's persisted `HostSummary.revoked` counts as well, so the badge shows at start.
         */
        fun from(host: HostSummary, nowMs: Long, revoked: Boolean = false): HostRow {
            val direct = host.endpoints.isNotEmpty()
            val route = when {
                direct && host.hosted -> RouteBadge.BOTH
                direct -> RouteBadge.DIRECT
                host.hosted -> RouteBadge.HOSTED
                else -> RouteBadge.NONE
            }
            val warnings = buildList {
                if (revoked || host.revoked) add(HostWarning.REVOKED)
                if (host.keyChanged) add(HostWarning.KEY_CHANGED)
                val expires = host.ticketExpiresMs
                if (host.hosted && expires != null && expires.toLong() <= nowMs) add(HostWarning.HOSTED_EXPIRED)
                if (host.push is PushState.Pending || host.push is PushState.Failed) add(HostWarning.PUSH_NOT_SET_UP)
            }
            val label = host.label?.takeIf { it.isNotBlank() }
            return HostRow(
                id = host.id,
                title = label ?: host.name,
                subtitle = if (label != null && label != host.name) host.name else null,
                label = label,
                route = route,
                role = host.role,
                routePref = host.routePref,
                pushWanted = host.push !is PushState.Off,
                warnings = warnings,
                revokedOnHost = host.revoked,
            )
        }
    }
}

/** The role as the user reads it (5.2: view only, full access, admin). */
fun roleText(role: DeviceRole): String = when (role) {
    DeviceRole.READ_ONLY -> "View only"
    DeviceRole.READ_WRITE -> "Full access"
    DeviceRole.ADMIN -> "Admin"
}

fun routeText(badge: RouteBadge): String = when (badge) {
    RouteBadge.DIRECT -> "Direct"
    RouteBadge.HOSTED -> "Hosted"
    RouteBadge.BOTH -> "Direct and hosted"
    RouteBadge.NONE -> "No route"
}

fun routePrefText(pref: RoutePref): String = when (pref) {
    RoutePref.AUTO -> "Automatic"
    RoutePref.DIRECT_ONLY -> "Direct only"
    RoutePref.HOSTED_ONLY -> "Hosted only"
}

fun warningText(warning: HostWarning): String = when (warning) {
    HostWarning.REVOKED -> "No longer paired"
    HostWarning.KEY_CHANGED -> "Key changed"
    HostWarning.HOSTED_EXPIRED -> "Hosted route expired"
    HostWarning.PUSH_NOT_SET_UP -> "Notifications not set up"
}

/** A host alert (11.2 `on_host_alert`) as a sentence; [hostName] is the row's title. */
fun alertText(hostName: String, alert: HostAlert): String = when (alert) {
    is HostAlert.KeyChanged ->
        "The key of $hostName changed. Forget the host and pair it again to connect."
    is HostAlert.TicketExpiring -> "The hosted route to $hostName expires soon."
    is HostAlert.TicketExpired ->
        "The hosted route to $hostName expired. Connect to it directly once, or pair again."
    is HostAlert.Revoked -> "$hostName removed this phone. Pair again to connect."
    is HostAlert.PushFailed -> "Notifications from $hostName could not be set up: ${alert.reason}"
}
