package io.zerkersec.hermitty.ui.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.zerkersec.hermitty.core.CoreException
import io.zerkersec.hermitty.core.MobileCoreInterface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The result of one core call: a value, or a plain sentence for the user. */
sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    data class Failed(val message: String) : Outcome<Nothing>
}

/**
 * Base of the app's view models: core calls run on [work] (never the UI thread) and every
 * failure becomes a plain sentence (SHELL-RULES: "every binding call can fail").
 *
 * [injectedScope] and [work] exist for JVM tests (no Android main dispatcher there): tests pass
 * an unconfined scope and dispatcher; the app passes nothing and gets `viewModelScope` and
 * `Dispatchers.Default`.
 */
abstract class CoreViewModel(
    private val coreSource: CoreSource,
    private val injectedScope: CoroutineScope?,
    private val work: CoroutineDispatcher,
) : ViewModel() {
    protected val scope: CoroutineScope
        get() = injectedScope ?: viewModelScope

    /** Runs [block] against the core on the work dispatcher and catches every failure. */
    protected suspend fun <T> attempt(block: suspend (MobileCoreInterface) -> T): Outcome<T> =
        withContext(work) {
            try {
                Outcome.Ok(block(coreSource.get()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Outcome.Failed(userMessage(e))
            }
        }
}

/** The dispatcher core calls run on in the app. */
val defaultWork: CoroutineDispatcher get() = Dispatchers.Default

/**
 * A plain sentence for a failed core call (5.3 item 4: the core's own sentences are shown as
 * they are; the rest get a fixed sentence). Nothing here includes a secret: the core's
 * messages are redacted at the source (15.2 P17).
 */
fun userMessage(e: Throwable): String = when (e) {
    is CoreUnavailableException -> e.message ?: "The app could not start."
    is CoreException.KeyChanged ->
        "This host's key changed. Forget the host and pair it again to connect."
    is CoreException.ReadOnly -> "This pairing is view only."
    is CoreException.NotPaired -> "This host is not paired any more."
    is CoreException.NotImplemented -> "This is not available yet."
    is CoreException.Internal -> sentence(coreText(e), "Something went wrong inside the app.")
    is CoreException.Platform ->
        sentence(coreText(e), "The phone's secure storage reported a problem.")
    is CoreException.Storage -> sentence(coreText(e), "Saved app data could not be read or written.")
    is CoreException -> sentence(coreText(e), "Something went wrong.")
    else -> "Something went wrong."
}

/**
 * The core's message of a [CoreException] variant. The generated bindings expose it through
 * `Throwable.message` as `message=<text>` (UniFFI's rendering of a variant field); the field
 * name prefix is removed so only the core's sentence remains.
 */
internal fun coreText(e: Throwable): String {
    val raw = e.message ?: return ""
    return FIELD_PREFIX.find(raw)?.let { raw.substring(it.range.last + 1) } ?: raw
}

private val FIELD_PREFIX = Regex("^[a-zA-Z_][a-zA-Z0-9_]*=")

private fun sentence(text: String, fallback: String): String {
    val t = text.trim()
    return if (t.isEmpty()) fallback else t
}
