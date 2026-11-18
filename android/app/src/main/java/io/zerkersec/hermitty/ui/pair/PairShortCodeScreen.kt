package io.zerkersec.hermitty.ui.pair

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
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
 * Pairing by short code (mobile.md 5.3 item 3, 15.2 P8): the host address and the 33-symbol
 * code; "Check host" dials with an unpinned key and sends nothing; the fingerprint is shown large
 * with "Does the host show the same fingerprint?"; only "Same" sends the proof. The code field
 * is not saved in the instance state and is cleared after pairing; the window is secure, and
 * neither field is offered to autofill or keyboard learning ([PrivateInput]).
 */
@Composable
fun PairShortCodeScreen(vm: PairViewModel, nav: PairNavigation) {
    SecureWhileShown(true)
    val state by vm.shortCode.state.collectAsStateWithLifecycle()
    var address by remember { mutableStateOf("") }
    // Not rememberSaveable: the code must not reach the saved instance state.
    var code by remember { mutableStateOf("") }

    PrivateInput { PairScaffold(if (state is ShortState.Compare) PairText.TITLE_COMPARE else PairText.TITLE_SHORT, nav::back) {
        when (val s = state) {
            is ShortState.Entry -> {
                BodyText(PairText.CHECK_EXPLAINED, dim = true)
                InputField(
                    value = address,
                    onChange = {
                        address = it
                        vm.shortCode.typing()
                    },
                    label = PairText.ADDRESS_LABEL,
                    hint = PairText.ADDRESS_HINT,
                    errorText = s.addressError,
                    keyboard = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                )
                InputField(
                    value = code,
                    onChange = {
                        code = it
                        vm.shortCode.typing()
                    },
                    label = PairText.CODE_LABEL,
                    hint = PairText.CODE_HINT,
                    errorText = s.codeError,
                    supporting = "${ShortCode.countSymbols(code)} / ${ShortCode.SYMBOLS}",
                    keyboard = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        // Password type: keyboards do not learn or suggest from it.
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                )
                PrimaryButton(
                    PairText.CHECK_HOST,
                    { vm.check(address, code) },
                    enabled = address.isNotBlank() && code.isNotBlank(),
                )
                SecondaryButton(PairText.CANCEL, nav::back)
            }
            ShortState.Checking -> BusyBlock(PairText.CONNECTING)
            is ShortState.Compare -> {
                FingerprintText(s.found.fingerprint)
                HostField(s.found)
                BodyText(PairText.COMPARE_QUESTION)
                PrimaryButton(PairText.SAME, vm::same)
                SecondaryButton(PairText.DIFFERENT, vm.shortCode::different)
            }
            is ShortState.Confirming -> {
                FingerprintText(s.found.fingerprint)
                BusyBlock(PairText.PAIRING)
            }
            is ShortState.Paired -> {
                BodyText(PairText.paired(s.host.name))
                LaunchedEffect(s.host.id) {
                    code = ""
                    nav.paired(s.host.id)
                }
            }
            ShortState.Stopped -> {
                ErrorBlock(PairText.STOPPED)
                PrimaryButton(PairText.EDIT, vm.shortCode::edit)
                SecondaryButton(PairText.CANCEL, nav::back)
            }
            is ShortState.Failed -> {
                ErrorBlock(s.sentence)
                PrimaryButton(PairText.TRY_AGAIN, vm.shortCode::edit)
                SecondaryButton(PairText.CANCEL, nav::back)
            }
        }
    } }
}

/** The host found by the check: its own name with the address below, or the address alone. */
@Composable
private fun HostField(found: HostFingerprint) {
    val lines = PairText.hostLines(found.name, found.endpoint)
    if (lines.size == 2) Field(PairText.NAME, lines.joinToString("\n")) else Field(PairText.ADDRESS, lines[0])
}

@Composable
private fun InputField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    hint: String,
    errorText: String?,
    keyboard: KeyboardOptions,
    supporting: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { Text(hint, color = ChalkDim) },
        singleLine = true,
        isError = errorText != null,
        supportingText = (errorText ?: supporting)?.let { t ->
            @Composable { Text(t, color = if (errorText != null) CrimsonBright else ChalkDim) }
        },
        textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
        keyboardOptions = keyboard,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Chalk,
            unfocusedTextColor = Chalk,
            focusedBorderColor = CrimsonBright,
            unfocusedBorderColor = Ink4,
            focusedLabelColor = CrimsonBright,
            unfocusedLabelColor = ChalkDim,
            cursorColor = CrimsonBright,
            errorBorderColor = CrimsonBright,
            errorLabelColor = CrimsonBright,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .semantics {
                contentDescription = label
                if (errorText != null) this.error(errorText)
            },
    )
}
