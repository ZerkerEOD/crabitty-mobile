package io.zerkersec.hermitty.ui.terminal

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.zerkersec.hermitty.core.CoreLibrary
import io.zerkersec.hermitty.core.MobileCoreInterface

/**
 * Holds the attachment across configuration changes (rotation destroys the surface, not the
 * session: 13.2). Leaving the screen for good ([onCleared]) detaches.
 */
class TerminalViewModel(core: MobileCoreInterface, args: TerminalArgs) : ViewModel() {
    private val main = Handler(Looper.getMainLooper())

    val controller = TerminalController(
        args = args,
        core = MobileCoreAccess(core),
        scope = viewModelScope,
        post = { block -> main.post { block() } },
        clock = { SystemClock.elapsedRealtime() },
    )

    init {
        CoreLibrary.ensureLoaded()
        controller.start()
    }

    override fun onCleared() {
        controller.close()
    }

    companion object {
        fun factory(core: MobileCoreInterface, args: TerminalArgs): ViewModelProvider.Factory = viewModelFactory {
            initializer { TerminalViewModel(core, args) }
        }
    }
}
