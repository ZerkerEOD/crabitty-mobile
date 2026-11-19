package io.zerkersec.crabitty.ui.agents

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.zerkersec.crabitty.core.MobileCoreInterface
import kotlinx.coroutines.flow.StateFlow

/**
 * The Android view model of one host's Agents screen: an [AgentsController] bound to the
 * view model's scope and the main thread. All logic, and its tests, are in the controller.
 */
class AgentsViewModel(
    host: String,
    opener: AgentsOpener,
    link: AgentsDeepLink?,
) : ViewModel() {
    private val main = Handler(Looper.getMainLooper())

    val controller = AgentsController(
        host = host,
        opener = opener,
        scope = viewModelScope,
        post = UiPoster { block ->
            if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post { block() }
        },
        link = link,
    )

    val state: StateFlow<AgentsUiState> get() = controller.state

    init {
        controller.open()
    }

    override fun onCleared() {
        controller.close()
    }

    companion object {
        fun factory(host: String, core: MobileCoreInterface, link: AgentsDeepLink?): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { AgentsViewModel(host, CoreAgentsOpener(core), link) }
            }
    }
}
