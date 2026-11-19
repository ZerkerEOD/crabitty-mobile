package io.zerkersec.crabitty.platform.push

import java.security.MessageDigest

/**
 * How the phone receives pushes (mobile.md 5.8 "Notifications", 8.1): Firebase on the `play`
 * flavour, UnifiedPush through an installed distributor, or none.
 */
sealed class Delivery {
    data object None : Delivery()
    data object Fcm : Delivery()

    /** UnifiedPush through the distributor app with this package name. */
    data class UnifiedPush(val distributor: String) : Delivery()
}

/** Why a registration is not working; each has a plain sentence in [PushStatus]. */
enum class FailReason {
    /** Firebase is not configured in this build (owner item O4) or not available. */
    FCM_UNAVAILABLE,

    /** Firebase did not hand out a token. */
    FCM_NO_TOKEN,

    /** The chosen distributor is no longer installed. */
    DISTRIBUTOR_MISSING,

    /** The distributor answered REGISTRATION_FAILED. */
    DISTRIBUTOR_REFUSED,

    /** The distributor dropped this app (UNREGISTERED that we did not ask for). */
    DISTRIBUTOR_DROPPED,

    /** The distributor's endpoint is not an https URL the relay would take. */
    BAD_ENDPOINT,

    /** The core could not reach the relay. */
    RELAY_UNREACHABLE,

    /** The relay or its grant service refused (the core's fixed texts, 8.2 step 6). */
    RELAY_REFUSED,

    /** The core is not available yet (not started, or a stub answering "not implemented"). */
    CORE_UNAVAILABLE,

    /** The key store or anything else failed. */
    INTERNAL,
}

/** Registration phases (the state machine of this package). */
sealed class RegState {
    abstract val delivery: Delivery

    /** No delivery chosen. */
    data object Off : RegState() {
        override val delivery: Delivery get() = Delivery.None
    }

    /**
     * Waiting for a token: FCM `getToken`/`onNewToken`, or the distributor's NEW_ENDPOINT for
     * the REGISTER sent with [connectorToken].
     */
    data class AwaitingToken(override val delivery: Delivery, val connectorToken: String? = null) : RegState()

    /** `MobileCore.pushRegister` is running for the token with SHA-256 [tokenHash]. */
    data class Registering(
        override val delivery: Delivery,
        val tokenHash: String,
        val connectorToken: String? = null,
    ) : RegState()

    /** Registered with the core for the token with SHA-256 [tokenHash]. */
    data class Registered(
        override val delivery: Delivery,
        val tokenHash: String,
        val connectorToken: String? = null,
    ) : RegState()

    /** Not working for [reason]; [retry] repeats the token request. */
    data class Failed(
        override val delivery: Delivery,
        val reason: FailReason,
        val connectorToken: String? = null,
    ) : RegState()
}

/** Inputs of the machine. */
sealed class RegEvent {
    /** The user chose a delivery in settings. */
    data class Choose(val delivery: Delivery) : RegEvent()

    /** App start, or "Try again": ask for the token again and register whatever arrives. */
    data object Refresh : RegEvent()

    data class FcmToken(val token: String) : RegEvent()
    data object FcmUnavailable : RegEvent()
    data object FcmNoToken : RegEvent()

    data class UpEndpoint(val connectorToken: String, val endpoint: String) : RegEvent()
    data class UpFailed(val connectorToken: String) : RegEvent()
    data class UpUnregistered(val connectorToken: String) : RegEvent()

    /** The distributor app is gone (package removed) or none is installed. */
    data object DistributorMissing : RegEvent()

    /** `pushRegister` finished for [tokenHash]. */
    data class CoreRegistered(val tokenHash: String) : RegEvent()

    /** `pushRegister` failed for [tokenHash]. */
    data class CoreFailed(val tokenHash: String, val reason: FailReason) : RegEvent()
}

/** Work the driver ([PushController]) performs after a transition. */
sealed class RegEffect {
    data object RequestFcmToken : RegEffect()
    data object DropFcmToken : RegEffect()
    data class UpRegister(val distributor: String, val connectorToken: String) : RegEffect()
    data class UpUnregister(val distributor: String, val connectorToken: String) : RegEffect()

    /** `pushRegister(FCM, token)`. */
    data class CoreRegisterFcm(val token: String, val tokenHash: String) : RegEffect()

    /** `pushRegister(WEB_PUSH, {"endpoint","p256dh","auth"})` with the core's Web Push keys. */
    data class CoreRegisterWebPush(val endpoint: String, val tokenHash: String) : RegEffect()

    /** `pushUnregister()`: deletes the relay registrations and tells the hosts (8.2 step 5). */
    data object CoreUnregister : RegEffect()
}

data class Transition(val state: RegState, val effects: List<RegEffect> = emptyList())

/**
 * The registration state machine (pure; tested on the JVM). The driver feeds it events from
 * the settings screen, Firebase, the UnifiedPush receiver and the core's answers, persists the
 * new state with [RegStateCodec] and runs the effects.
 *
 * Rules:
 * - A token is registered with the core whenever it differs from the registered one (by
 *   SHA-256), and always after [RegEvent.Refresh] (the core deduplicates on its side,
 *   push.json keeps the token's hash, 6.3).
 * - UnifiedPush answers are matched by the connector token sent with REGISTER; anything else
 *   is dropped (the receiver is exported, so any app can send it broadcasts).
 * - Switching away from a delivery releases it (FCM token deleted, distributor told).
 *   Switching between providers needs no `pushUnregister`: the core replaces the
 *   registrations on a token change (8.2 step 5). Turning delivery off does.
 */
class RegistrationMachine(private val newConnectorToken: () -> String) {
    fun reduce(state: RegState, event: RegEvent): Transition = when (event) {
        is RegEvent.Choose -> choose(state, event.delivery)
        RegEvent.Refresh -> refresh(state)
        is RegEvent.FcmToken -> fcmToken(state, event.token)
        RegEvent.FcmUnavailable -> ifFcm(state) { Transition(RegState.Failed(Delivery.Fcm, FailReason.FCM_UNAVAILABLE)) }
        RegEvent.FcmNoToken -> ifFcm(state) { Transition(RegState.Failed(Delivery.Fcm, FailReason.FCM_NO_TOKEN)) }
        is RegEvent.UpEndpoint -> upEndpoint(state, event)
        is RegEvent.UpFailed -> ifConnector(state, event.connectorToken) {
            Transition(RegState.Failed(state.delivery, FailReason.DISTRIBUTOR_REFUSED, event.connectorToken))
        }
        is RegEvent.UpUnregistered -> ifConnector(state, event.connectorToken) {
            Transition(
                RegState.Failed(state.delivery, FailReason.DISTRIBUTOR_DROPPED, null),
                listOf(RegEffect.CoreUnregister),
            )
        }
        RegEvent.DistributorMissing -> if (state.delivery is Delivery.UnifiedPush) {
            val effects = if (state is RegState.Registered || state is RegState.Registering) {
                listOf(RegEffect.CoreUnregister)
            } else {
                emptyList()
            }
            Transition(RegState.Failed(state.delivery, FailReason.DISTRIBUTOR_MISSING, null), effects)
        } else {
            Transition(state)
        }
        is RegEvent.CoreRegistered -> if (state is RegState.Registering && state.tokenHash == event.tokenHash) {
            Transition(RegState.Registered(state.delivery, state.tokenHash, state.connectorToken))
        } else {
            Transition(state)
        }
        is RegEvent.CoreFailed -> if (state is RegState.Registering && state.tokenHash == event.tokenHash) {
            Transition(RegState.Failed(state.delivery, event.reason, state.connectorToken))
        } else {
            Transition(state)
        }
    }

    private fun choose(state: RegState, delivery: Delivery): Transition {
        val release = release(state, delivery)
        return when (delivery) {
            Delivery.None -> {
                val unregister = if (state is RegState.Off) emptyList() else listOf(RegEffect.CoreUnregister)
                Transition(RegState.Off, release + unregister)
            }
            Delivery.Fcm -> Transition(RegState.AwaitingToken(Delivery.Fcm), release + RegEffect.RequestFcmToken)
            is Delivery.UnifiedPush -> {
                // Same distributor again: keep the connector token, so the endpoint stays.
                val ct = connectorOf(state)?.takeIf { state.delivery == delivery } ?: newConnectorToken()
                Transition(RegState.AwaitingToken(delivery, ct), release + RegEffect.UpRegister(delivery.distributor, ct))
            }
        }
    }

    /** Effects that let go of the current delivery when switching to [next]. */
    private fun release(state: RegState, next: Delivery): List<RegEffect> {
        val current = state.delivery
        if (current == next) return emptyList()
        return when (current) {
            Delivery.None -> emptyList()
            Delivery.Fcm -> listOf(RegEffect.DropFcmToken)
            is Delivery.UnifiedPush -> connectorOf(state)?.let { listOf(RegEffect.UpUnregister(current.distributor, it)) } ?: emptyList()
        }
    }

    private fun refresh(state: RegState): Transition = when (val d = state.delivery) {
        Delivery.None -> Transition(RegState.Off)
        Delivery.Fcm -> Transition(RegState.AwaitingToken(Delivery.Fcm), listOf(RegEffect.RequestFcmToken))
        is Delivery.UnifiedPush -> {
            // A distributor answers every REGISTER with NEW_ENDPOINT (the same endpoint for the
            // same connector token), so a refresh re-sends it.
            val ct = connectorOf(state) ?: newConnectorToken()
            Transition(RegState.AwaitingToken(d, ct), listOf(RegEffect.UpRegister(d.distributor, ct)))
        }
    }

    private fun fcmToken(state: RegState, token: String): Transition {
        if (state.delivery != Delivery.Fcm || token.isEmpty()) return Transition(state)
        val hash = sha256Hex(token)
        if ((state is RegState.Registered || state is RegState.Registering) && hashOf(state) == hash) return Transition(state)
        return Transition(RegState.Registering(Delivery.Fcm, hash), listOf(RegEffect.CoreRegisterFcm(token, hash)))
    }

    private fun upEndpoint(state: RegState, event: RegEvent.UpEndpoint): Transition {
        val ct = connectorOf(state)
        if (state.delivery !is Delivery.UnifiedPush || ct == null || ct != event.connectorToken) return Transition(state)
        if (!WebPushToken.endpointAcceptable(event.endpoint)) {
            return Transition(RegState.Failed(state.delivery, FailReason.BAD_ENDPOINT, ct))
        }
        val hash = sha256Hex(event.endpoint)
        if ((state is RegState.Registered || state is RegState.Registering) && hashOf(state) == hash) return Transition(state)
        return Transition(
            RegState.Registering(state.delivery, hash, ct),
            listOf(RegEffect.CoreRegisterWebPush(event.endpoint, hash)),
        )
    }

    private inline fun ifFcm(state: RegState, f: () -> Transition): Transition =
        if (state is RegState.AwaitingToken && state.delivery == Delivery.Fcm) f() else Transition(state)

    private inline fun ifConnector(state: RegState, ct: String, f: () -> Transition): Transition =
        if (state.delivery is Delivery.UnifiedPush && connectorOf(state) == ct) f() else Transition(state)

    companion object {
        fun connectorOf(state: RegState): String? = when (state) {
            RegState.Off -> null
            is RegState.AwaitingToken -> state.connectorToken
            is RegState.Registering -> state.connectorToken
            is RegState.Registered -> state.connectorToken
            is RegState.Failed -> state.connectorToken
        }

        private fun hashOf(state: RegState): String? = when (state) {
            is RegState.Registering -> state.tokenHash
            is RegState.Registered -> state.tokenHash
            else -> null
        }

        fun sha256Hex(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }
}

/**
 * Persistence of [RegState] as string pairs (SharedPreferences on the device). The connector
 * token is not in the record: it is a capability (whoever knows it can post UnifiedPush
 * broadcasts the app accepts), so the driver keeps it in the platform key store. Unknown or
 * damaged records decode to [RegState.Off] with the delivery kept when readable.
 */
object RegStateCodec {
    const val K_DELIVERY = "delivery"
    const val K_DISTRIBUTOR = "distributor"
    const val K_PHASE = "phase"
    const val K_HASH = "hash"
    const val K_REASON = "reason"

    fun encode(state: RegState): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        when (val d = state.delivery) {
            Delivery.None -> m[K_DELIVERY] = "none"
            Delivery.Fcm -> m[K_DELIVERY] = "fcm"
            is Delivery.UnifiedPush -> {
                m[K_DELIVERY] = "unifiedpush"
                m[K_DISTRIBUTOR] = d.distributor
            }
        }
        when (state) {
            RegState.Off -> m[K_PHASE] = "off"
            is RegState.AwaitingToken -> m[K_PHASE] = "awaiting"
            // A registration interrupted by process death is redone at the next refresh.
            is RegState.Registering -> m[K_PHASE] = "awaiting"
            is RegState.Registered -> {
                m[K_PHASE] = "registered"
                m[K_HASH] = state.tokenHash
            }
            is RegState.Failed -> {
                m[K_PHASE] = "failed"
                m[K_REASON] = state.reason.name
            }
        }
        return m
    }

    fun decode(record: Map<String, String?>, connectorToken: String?): RegState {
        val delivery = when (record[K_DELIVERY]) {
            "fcm" -> Delivery.Fcm
            "unifiedpush" -> record[K_DISTRIBUTOR]?.takeIf { packageNameOk(it) }?.let { Delivery.UnifiedPush(it) }
            else -> null
        } ?: return RegState.Off
        val ct = if (delivery is Delivery.UnifiedPush) connectorToken else null
        return when (record[K_PHASE]) {
            "registered" -> record[K_HASH]?.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
                ?.let { RegState.Registered(delivery, it, ct) } ?: RegState.AwaitingToken(delivery, ct)
            "failed" -> {
                val reason = FailReason.entries.firstOrNull { it.name == record[K_REASON] } ?: FailReason.INTERNAL
                RegState.Failed(delivery, reason, ct)
            }
            else -> RegState.AwaitingToken(delivery, ct)
        }
    }

    /** An Android package name: dotted Java identifiers, at most 255 characters. */
    fun packageNameOk(name: String): Boolean {
        if (name.isEmpty() || name.length > 255) return false
        val parts = name.split('.')
        if (parts.size < 2) return false
        return parts.all { p ->
            p.isNotEmpty() && (p[0].isLetter() || p[0] == '_') && p.all { it.isLetterOrDigit() || it == '_' } &&
                p.all { it.code < 0x80 }
        }
    }
}
