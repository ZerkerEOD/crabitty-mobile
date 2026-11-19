package io.zerkersec.crabitty.ui.pair

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The short-code flow's states (mobile.md 5.3 item 3). */
sealed interface ShortState {
    /** Typing; the errors are sentences under the two fields, null when fine. */
    data class Entry(val addressError: String? = null, val codeError: String? = null) : ShortState

    /** `pair_check` runs: dialling unpinned, nothing sent. */
    data object Checking : ShortState

    /** The fingerprint is shown; nothing has been sent yet. */
    data class Compare(val found: HostFingerprint) : ShortState

    /** "Same" was pressed: `pair_confirmed` dials pinned to the key and sends the proof. */
    data class Confirming(val found: HostFingerprint) : ShortState

    data class Paired(val host: PairedHost) : ShortState

    /** "Different" was pressed: stopped, nothing was sent. */
    data object Stopped : ShortState

    /** A step failed; [found] is set when the failure came after the comparison. */
    data class Failed(val sentence: String, val found: HostFingerprint?) : ShortState
}

/**
 * Pairing by short code (mobile.md 5.3 item 3; Phase 6 spec 7.6 and 7.9's two steps; 15.2 P8):
 * the address and the code are checked locally for typing mistakes ([Endpoint], [ShortCode]),
 * then `pair_check` dials the address with an unpinned key, sends nothing and returns the
 * fingerprint, which is shown large with "Does the host show the same fingerprint?". Only
 * "Same" calls `pair_confirmed` with that key id; "Different" stops with nothing sent.
 *
 * The code is a secret: held here only between the two steps, never in the state, never logged.
 */
class ShortCodeFlow(private val core: PairingCore) {
    private val stateFlow = MutableStateFlow<ShortState>(ShortState.Entry())
    val state: StateFlow<ShortState> = stateFlow.asStateFlow()

    private var endpoint: String? = null
    private var code: String? = null

    /** "Check host" with the two fields' text. */
    suspend fun check(addressInput: String, codeInput: String) {
        if (stateFlow.value !is ShortState.Entry && stateFlow.value !is ShortState.Failed) return
        val address = Endpoint.check(addressInput)
        val typed = ShortCode.check(codeInput)
        val addressError = (address as? Endpoint.Result.Bad)?.let { Endpoint.sentence(it.problem) }
        val codeError = (typed as? ShortCode.Result.Bad)?.let { ShortCode.sentence(it.problem, it.symbols) }
        if (addressError != null || codeError != null) {
            stateFlow.value = ShortState.Entry(addressError, codeError)
            return
        }
        val ep = (address as Endpoint.Result.Ok).endpoint
        val c = (typed as ShortCode.Result.Ok).code
        endpoint = ep
        code = c
        stateFlow.value = ShortState.Checking
        stateFlow.value = try {
            ShortState.Compare(core.check(ep, c))
        } catch (e: PairFailure) {
            forget()
            ShortState.Failed(e.sentence, found = null)
        }
    }

    /** "Same": the user saw the same fingerprint on the host. */
    suspend fun same() {
        val compare = stateFlow.value as? ShortState.Compare ?: return
        val ep = endpoint ?: return
        val c = code ?: return
        stateFlow.value = ShortState.Confirming(compare.found)
        stateFlow.value = try {
            val host = core.confirm(ep, c, compare.found.keyId)
            ShortState.Paired(host)
        } catch (e: PairFailure) {
            ShortState.Failed(e.sentence, found = compare.found)
        } finally {
            forget()
        }
    }

    /** "Different": stop; nothing is sent. */
    fun different() {
        if (stateFlow.value !is ShortState.Compare) return
        forget()
        stateFlow.value = ShortState.Stopped
    }

    /** Back to the fields (after a failure, a stop, or to change them). Not while a step runs. */
    fun edit() {
        when (stateFlow.value) {
            ShortState.Checking, is ShortState.Confirming -> return
            else -> Unit
        }
        forget()
        stateFlow.value = ShortState.Entry()
    }

    /** Clears an error under a field once the user types again. */
    fun typing() {
        val s = stateFlow.value
        if (s is ShortState.Entry && (s.addressError != null || s.codeError != null)) {
            stateFlow.value = ShortState.Entry()
        }
    }

    private fun forget() {
        endpoint = null
        code = null
    }
}
