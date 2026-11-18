package io.zerkersec.hermitty.ui.about

import io.zerkersec.hermitty.core.CoreLibrary
import io.zerkersec.hermitty.core.brand
import io.zerkersec.hermitty.ui.app.AppCore
import io.zerkersec.hermitty.ui.app.CoreSource
import io.zerkersec.hermitty.ui.app.CoreViewModel
import io.zerkersec.hermitty.ui.app.Outcome
import io.zerkersec.hermitty.ui.app.defaultWork
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** About's version lines: [app] and [core] when known; [coreMissing] when the core gave none. */
data class VersionLines(val app: String?, val core: String?, val coreMissing: Boolean)

/** A third-party component and its licence (5.8 About). */
data class Notice(val component: String, val licence: String)

data class AboutUiState(
    val appVersion: String = "",
    /** The core library's version; null when the library is not available. */
    val coreVersion: String? = null,
    /** Diagnostics text ready for the clipboard (one-shot; cleared by [AboutViewModel.copied]). */
    val diagnostics: String? = null,
    val message: String? = null,
)

/**
 * About (5.8): versions, credit, licences, "Show welcome screen", "Copy diagnostics". The
 * diagnostics are the core's redacted text (versions, GPU backend, counts; no host names,
 * addresses, keys or session names; owner spec 5.13).
 */
class AboutViewModel(
    appVersion: String,
    core: CoreSource = AppCore,
    private val coreVersion: () -> String? = ::libraryCoreVersion,
    private val platform: String = "android ${android.os.Build.VERSION.SDK_INT}",
    scope: CoroutineScope? = null,
    private val work: CoroutineDispatcher = defaultWork,
) : CoreViewModel(core, scope, work) {
    private val mutable = MutableStateFlow(AboutUiState(appVersion = appVersion))
    val state: StateFlow<AboutUiState> = mutable

    init {
        this.scope.launch {
            val v = withContext(work) { coreVersion() }
            mutable.update { it.copy(coreVersion = v) }
        }
    }

    fun copyDiagnostics() {
        scope.launch {
            when (val r = attempt { it.diagnostics() }) {
                is Outcome.Ok -> mutable.update { it.copy(diagnostics = header() + r.value) }
                // Without a core, the versions alone are still useful.
                is Outcome.Failed -> mutable.update { it.copy(diagnostics = header() + "core: unavailable\n") }
            }
        }
    }

    /** The screen put the text on the clipboard. */
    fun copied() {
        mutable.update { it.copy(diagnostics = null, message = "Diagnostics copied.") }
    }

    fun messageShown() {
        mutable.update { it.copy(message = null) }
    }

    private fun header(): String {
        val s = mutable.value
        return "app ${s.appVersion}\ncore ${s.coreVersion ?: "unavailable"}\nplatform $platform\n"
    }

    companion object {
        /**
         * Third-party notices (5.8). Our choice until a generated notices file exists: the
         * components the app links whose licences need naming.
         */
        val notices: List<Notice> = listOf(
            Notice("UniFFI", "MPL-2.0"),
            Notice("JNA", "Apache-2.0"),
            Notice("Noto Sans Mono", "SIL Open Font License 1.1"),
            Notice("Kotlin, kotlinx.coroutines", "Apache-2.0"),
            Notice("AndroidX, Jetpack Compose", "Apache-2.0"),
            Notice("wgpu", "MIT or Apache-2.0"),
            Notice("rustls", "Apache-2.0 or MIT or ISC"),
            Notice("AWS-LC", "Apache-2.0 and ISC"),
        )

        const val LICENCE = "Apache-2.0"

        /**
         * The version lines of About, as the app and the core report them (nothing invented):
         * one line when both are the same, else the app's `versionName` and the core's.
         */
        fun versionLines(app: String, core: String?): VersionLines {
            val a = app.trim().ifEmpty { null }
            val c = core?.trim()?.ifEmpty { null }
            return if (a != null && a == c) VersionLines(a, null, coreMissing = false)
            else VersionLines(a, c, coreMissing = c == null)
        }
    }
}

/** The core library's version from `brand()`; null when the library cannot be loaded. */
private fun libraryCoreVersion(): String? = try {
    CoreLibrary.ensureLoaded()
    brand().coreVersion
} catch (e: LinkageError) {
    null
} catch (e: Exception) {
    null
}
