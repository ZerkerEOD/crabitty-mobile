package io.zerkersec.hermitty.platform.push

import android.content.Context
import io.zerkersec.hermitty.R

/**
 * Plain sentences for the settings screen (5.8): one for the registration state, one per
 * failure reason, and the labels of the delivery picker. Relay and grant refusals are shown
 * only as these fixed texts, never as service text (8.2 step 6, section 16).
 */
object PushStatusText {
    /** The resource of the state sentence (JVM-testable mapping). */
    fun stateRes(state: RegState): Int = when (state) {
        RegState.Off -> R.string.push_state_off
        is RegState.AwaitingToken, is RegState.Registering -> R.string.push_state_waiting
        is RegState.Registered -> R.string.push_state_on
        is RegState.Failed -> reasonRes(state.reason)
    }

    fun reasonRes(reason: FailReason): Int = when (reason) {
        FailReason.FCM_UNAVAILABLE -> R.string.push_fail_fcm_unavailable
        FailReason.FCM_NO_TOKEN -> R.string.push_fail_fcm_no_token
        FailReason.DISTRIBUTOR_MISSING -> R.string.push_fail_distributor_missing
        FailReason.DISTRIBUTOR_REFUSED -> R.string.push_fail_distributor_refused
        FailReason.DISTRIBUTOR_DROPPED -> R.string.push_fail_distributor_dropped
        FailReason.BAD_ENDPOINT -> R.string.push_fail_bad_endpoint
        FailReason.RELAY_UNREACHABLE -> R.string.push_fail_relay_unreachable
        FailReason.RELAY_REFUSED -> R.string.push_fail_relay_refused
        FailReason.CORE_UNAVAILABLE -> R.string.push_fail_core_unavailable
        FailReason.INTERNAL -> R.string.push_fail_internal
    }

    /** The sentences to show for [status]: the state, then the relay warning when it applies. */
    fun sentences(context: Context, status: PushStatus): List<String> {
        val out = mutableListOf(context.getString(stateRes(status.state)))
        if (status.relayLacksProvider == true && status.state.delivery != Delivery.None) {
            out.add(context.getString(R.string.push_relay_lacks_provider))
        }
        return out
    }

    /** Whether "Try again" makes sense for the state. */
    fun canRetry(state: RegState): Boolean = state is RegState.Failed

    fun label(context: Context, option: DeliveryOption): String = when (option) {
        DeliveryOption.Off -> context.getString(R.string.push_delivery_off)
        is DeliveryOption.Firebase -> context.getString(
            if (option.available) R.string.push_delivery_firebase else R.string.push_delivery_firebase_unavailable,
        )
        is DeliveryOption.UnifiedPush -> context.getString(R.string.push_delivery_unifiedpush, option.distributor.label)
    }
}
