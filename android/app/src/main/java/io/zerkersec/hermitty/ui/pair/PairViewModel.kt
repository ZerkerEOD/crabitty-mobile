package io.zerkersec.hermitty.ui.pair

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.zerkersec.hermitty.platform.camera.ScanGate
import kotlinx.coroutines.launch

/**
 * One per pairing destination (scoped to its back-stack entry). Holds the two flows and the
 * scan gate, and runs their suspend steps in `viewModelScope`, so a rotation does not restart a
 * pairing. A step already handed to the core keeps running in the core when the screen goes
 * (mobile.md 11.1); the core's own deadlines bound it.
 */
class PairViewModel(core: PairingCore) : ViewModel() {
    val invitation = InvitationFlow(core)
    val shortCode = ShortCodeFlow(core)
    val gate = ScanGate()

    fun pair() {
        viewModelScope.launch { invitation.pair() }
    }

    fun joinSync() {
        viewModelScope.launch { invitation.joinSync() }
    }

    fun check(address: String, code: String) {
        viewModelScope.launch { shortCode.check(address, code) }
    }

    fun same() {
        viewModelScope.launch { shortCode.same() }
    }

    override fun onCleared() {
        gate.clear()
        invitation.dismiss()
        shortCode.edit()
    }
}
