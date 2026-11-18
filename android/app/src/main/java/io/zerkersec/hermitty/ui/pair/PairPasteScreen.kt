package io.zerkersec.hermitty.ui.pair

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.zerkersec.hermitty.ui.app.PrivateInput
import io.zerkersec.hermitty.ui.app.SecureWhileShown

/**
 * Pairing by pasted text (mobile.md 5.3 item 2): the invitation URI from another device or a
 * password manager, then the same sheet as the scan. The field is cleared once the text was
 * read (it is a secret), it is not saved in the instance state, and the window is secure.
 */
@Composable
fun PairPasteScreen(vm: PairViewModel, nav: PairNavigation) {
    SecureWhileShown(true)
    val context = LocalContext.current
    val state by vm.invitation.state.collectAsStateWithLifecycle()
    // Not rememberSaveable: the text must not reach the saved instance state.
    var text by remember { mutableStateOf("") }
    val idle = state == InviteState.Empty || state == InviteState.NotPairing || state is InviteState.Failed

    val submit: () -> Unit = {
        if (text.isNotBlank() && vm.invitation.offer(text)) {
            text = ""
        }
    }

    PrivateInput { PairScaffold(PairText.TITLE_PASTE, nav::back) {
        if (idle) {
            BodyText(PairText.PASTE_HINT, dim = true)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(PairText.PASTE_LABEL) },
                textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    // Password type: keyboards do not learn or suggest from it.
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Chalk,
                    unfocusedTextColor = Chalk,
                    focusedBorderColor = CrimsonBright,
                    unfocusedBorderColor = Ink4,
                    focusedLabelColor = CrimsonBright,
                    unfocusedLabelColor = ChalkDim,
                    cursorColor = CrimsonBright,
                ),
                minLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 96.dp)
                    .semantics { contentDescription = PairText.PASTE_LABEL },
            )
            SecondaryButton(PairText.PASTE_FROM_CLIPBOARD, {
                clipboardText(context)?.let { text = it }
            })
            PrimaryButton(PairText.CONTINUE, submit, enabled = text.isNotBlank())
        }

        InviteStateContent(state, vm, nav, againLabel = PairText.TRY_AGAIN) { }

        if (idle) SecondaryButton(PairText.USE_SHORT, nav::toShortCode)
    } }
}

/** The clipboard's first item as text (read only on the user's tap). */
private fun clipboardText(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
}
