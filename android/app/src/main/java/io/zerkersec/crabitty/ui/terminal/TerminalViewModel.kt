package io.zerkersec.crabitty.ui.terminal

import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.zerkersec.crabitty.core.CoreLibrary
import io.zerkersec.crabitty.core.MobileCoreInterface
import kotlinx.coroutines.Dispatchers

/**
 * Holds the attachment across configuration changes (rotation destroys the surface, not the
 * session: 13.2). Leaving the screen for good ([onCleared]) detaches.
 */
class TerminalViewModel(core: MobileCoreInterface, args: TerminalArgs, debuggable: Boolean = false) : ViewModel() {
    private val main = Handler(Looper.getMainLooper())

    val controller = TerminalController(
        args = args,
        core = MobileCoreAccess(core),
        scope = viewModelScope,
        post = { block -> main.post { block() } },
        clock = { SystemClock.elapsedRealtime() },
        diagnostic = { line -> if (debuggable) Log.i("core", line) },
        work = Dispatchers.IO,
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
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                val debuggable = app != null && (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
                TerminalViewModel(core, args, debuggable)
            }
        }
    }
}
