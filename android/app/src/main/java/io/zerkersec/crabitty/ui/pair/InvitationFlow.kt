package io.zerkersec.crabitty.ui.pair

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The scan and paste flow's states (mobile.md 5.3 items 1 and 2). */
sealed interface InviteState {
    /** Nothing read yet. */
    data object Empty : InviteState

    /** An invitation is shown for confirmation; nothing has been sent. */
    data class Preview(val invitation: Invitation) : InviteState

    /** "Pair" was pressed: `MobileCore::pair` runs. */
    data class Pairing(val invitation: Invitation) : InviteState

    data class Paired(val host: PairedHost) : InviteState

    /** A theme sync re-join code was read (section 10). */
    data object SyncOffer : InviteState

    data object JoiningSync : InviteState

    data object SyncJoined : InviteState

    /** The text is no pairing code. */
    data object NotPairing : InviteState

    /** A step failed; [retry] tells whether "Try again" makes sense (the text is still held). */
    data class Failed(val sentence: String, val retry: Boolean) : InviteState
}

/**
 * Scan and paste (mobile.md 5.3 items 1 and 2): the text goes to `parse_pair_input` (offline);
 * an invitation shows its sheet (name, fingerprint, role, routes, expiry, theme sync) and only
 * "Pair" calls `MobileCore::pair`; a re-join URI offers theme sync; anything else is "This is
 * not a pairing code". The text is a secret: held here only while its sheet is up, never in the
 * state (which the UI may log or save) and never logged.
 *
 * The invitation's expiry is shown as a countdown but not enforced here: the host decides, and a
 * phone with a wrong clock must not refuse a valid invitation.
 */
class InvitationFlow(private val core: PairingCore) {
    private val stateFlow = MutableStateFlow<InviteState>(InviteState.Empty)
    val state: StateFlow<InviteState> = stateFlow.asStateFlow()

    private var held: String? = null
    private var heldInvitation: Invitation? = null

    /**
     * Reads [text] (a scan or a paste). Ignored while a sheet is up or a step runs; returns
     * whether it was taken.
     */
    fun offer(text: String): Boolean {
        val busy = when (stateFlow.value) {
            InviteState.Empty, InviteState.NotPairing, is InviteState.Failed -> false
            else -> true
        }
        if (busy) return false
        held = null
        heldInvitation = null
        stateFlow.value = when (val input = core.parse(text)) {
            is PairInput.Pairing -> {
                held = input.uri
                heldInvitation = input.invitation
                InviteState.Preview(input.invitation)
            }
            is PairInput.SyncJoin -> {
                held = input.uri
                InviteState.SyncOffer
            }
            PairInput.NotPairing -> InviteState.NotPairing
        }
        return true
    }

    /** "Pair" on the sheet. */
    suspend fun pair() {
        val current = stateFlow.value as? InviteState.Preview ?: return
        val uri = held ?: return
        stateFlow.value = InviteState.Pairing(current.invitation)
        stateFlow.value = try {
            val host = core.pair(uri)
            forget()
            InviteState.Paired(host)
        } catch (e: PairFailure) {
            InviteState.Failed(e.sentence, retry = true)
        }
    }

    /** "Join" on the theme sync sheet. */
    suspend fun joinSync() {
        if (stateFlow.value != InviteState.SyncOffer) return
        val uri = held ?: return
        stateFlow.value = InviteState.JoiningSync
        stateFlow.value = try {
            core.joinSync(uri)
            forget()
            InviteState.SyncJoined
        } catch (e: PairFailure) {
            InviteState.Failed(e.sentence, retry = true)
        }
    }

    /** "Try again" after a failure: back to the sheet of the same text. */
    fun retry() {
        if (stateFlow.value !is InviteState.Failed) return
        val invitation = heldInvitation
        stateFlow.value = when {
            held == null -> InviteState.Empty
            invitation != null -> InviteState.Preview(invitation)
            else -> InviteState.SyncOffer
        }
    }

    /** "Cancel" or "Scan again": drops the text. Not while a step runs. */
    fun dismiss() {
        when (stateFlow.value) {
            is InviteState.Pairing, InviteState.JoiningSync -> return
            else -> Unit
        }
        forget()
        stateFlow.value = InviteState.Empty
    }

    private fun forget() {
        held = null
        heldInvitation = null
    }
}
