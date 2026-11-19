package io.zerkersec.crabitty.ui.app

import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import java.util.WeakHashMap

/**
 * Text fields that take a secret (the short code, the pairing link, a relay or sync URL that may
 * carry an access code, the sync join link): the keyboard is told not to learn from them or
 * suggest words, and Android autofill is not offered them. Screenshot protection is separate
 * ([SecureWhileShown]).
 *
 * Every field inside [content] is affected. Autofill is turned off for the whole window while
 * the composable is shown: the content view's parent is marked "not important for autofill, nor
 * its descendants", which hides the fields from the autofill structure. Compose's semantic
 * autofill would still report the focused field past that mark, so the app turns it off at
 * start ([PhoneApplication.onCreate]).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PrivateInput(content: @Composable () -> Unit) {
    NoAutofillWhileShown()
    InterceptPlatformTextInput(
        interceptor = { request, nextHandler ->
            val private = PlatformTextInputMethodRequest { outAttributes ->
                request.createInputConnection(outAttributes).also {
                    outAttributes.inputType = PrivateEditor.inputType(outAttributes.inputType)
                    outAttributes.imeOptions = PrivateEditor.imeOptions(outAttributes.imeOptions)
                }
            }
            nextHandler.startInputMethod(private)
        },
        content = content,
    )
}

/** The editor flags of a secret field. Pure (the flags are compile-time constants). */
object PrivateEditor {
    /** No learning from what is typed (Gboard and others honour it). */
    fun imeOptions(imeOptions: Int): Int = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING

    /** Text fields: no suggestions, no auto-correct, no auto-complete. Other classes unchanged. */
    fun inputType(inputType: Int): Int {
        if (inputType and EditorInfo.TYPE_MASK_CLASS != EditorInfo.TYPE_CLASS_TEXT) return inputType
        return (inputType or EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS) and
            (EditorInfo.TYPE_TEXT_FLAG_AUTO_CORRECT or EditorInfo.TYPE_TEXT_FLAG_AUTO_COMPLETE).inv()
    }
}

/**
 * Marks the window's content frame as not important for autofill while shown. Reference-counted
 * per view, like [SecureWindow]: overlapping holders during a navigation do not undo each other,
 * and the previous value comes back when the last one leaves.
 */
@Composable
fun NoAutofillWhileShown() {
    val view = LocalView.current
    DisposableEffect(view) {
        val target = (view.parent as? View) ?: view
        AutofillHold.acquire(target)
        onDispose { AutofillHold.release(target) }
    }
}

private object AutofillHold {
    private class Hold(var count: Int, val previous: Int)

    private val holds = WeakHashMap<View, Hold>()

    fun acquire(view: View) {
        val hold = holds[view]
        if (hold != null) {
            hold.count++
            return
        }
        holds[view] = Hold(1, view.importantForAutofill)
        view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
    }

    fun release(view: View) {
        val hold = holds[view] ?: return
        hold.count--
        if (hold.count > 0) return
        holds.remove(view)
        view.importantForAutofill = hold.previous
    }
}
