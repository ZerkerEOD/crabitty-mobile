package io.zerkersec.hermitty.ui.pair

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.zerkersec.hermitty.brand.Brand
import kotlinx.coroutines.delay

// The palette of mobile.md 5.1 (the app chrome is always dark, 22.1 item 11).
internal val Ink = Color(Brand.PALETTE_INK)
internal val Ink2 = Color(Brand.PALETTE_INK2)
internal val Ink4 = Color(Brand.PALETTE_INK4)
internal val Chalk = Color(Brand.PALETTE_CHALK)
internal val ChalkDim = Color(Brand.PALETTE_CHALK_DIM)
internal val Crimson = Color(Brand.PALETTE_CRIMSON)
internal val CrimsonBright = Color(Brand.PALETTE_CRIMSON_BRIGHT)

/**
 * Sets `FLAG_SECURE` while a pairing screen is shown: the camera sees the invitation QR, the
 * paste field holds the invitation URI and the short-code field the code, all secrets
 * (SHELL-RULES; mobile.md 15.2 P3). The flag is cleared on leaving only if this screen set it,
 * so an app-wide setting (5.8 "hide content", ANDAPP) is left alone.
 */
@Composable
internal fun SecureWindow() {
    val activity = LocalContext.current.findActivity() ?: return
    DisposableEffect(activity) {
        val window = activity.window
        val wasSecure = (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        if (!wasSecure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            if (!wasSecure) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}

internal fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** A pairing screen: title row with a back action, scrolling content, dark palette. */
@Composable
internal fun PairScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Ink)
            .safeDrawingPadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = onBack,
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Back" },
            ) {
                Text("Back", color = CrimsonBright)
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = Chalk,
                modifier = Modifier.padding(start = 8.dp).semantics { heading() },
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
internal fun PrimaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = Crimson, contentColor = Chalk),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(text) }
}

@Composable
internal fun SecondaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Chalk),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(text) }
}

@Composable
internal fun BodyText(text: String, dim: Boolean = false) {
    Text(text = text, style = MaterialTheme.typography.bodyLarge, color = if (dim) ChalkDim else Chalk)
}

/** A sentence about a failure, announced by TalkBack. */
@Composable
internal fun ErrorBlock(sentence: String) {
    Surface(color = Ink2, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
        Text(
            text = sentence,
            style = MaterialTheme.typography.bodyLarge,
            color = CrimsonBright,
            modifier = Modifier.padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** A spinner with what is happening. */
@Composable
internal fun BusyBlock(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) {
            liveRegion = LiveRegionMode.Polite
        },
    ) {
        CircularProgressIndicator(color = CrimsonBright, modifier = Modifier.size(24.dp))
        Spacer(Modifier.size(12.dp))
        BodyText(text)
    }
}

/** A labelled value of the confirmation sheet. */
@Composable
internal fun Field(label: String, value: String, monospace: Boolean = false) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }) {
        Text(text = label, style = MaterialTheme.typography.labelLarge, color = ChalkDim)
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            color = Chalk,
            fontFamily = if (monospace) FontFamily.Monospace else null,
        )
    }
}

/** The fingerprint, large and grouped for comparing (5.3 item 3). */
@Composable
internal fun FingerprintText(fingerprint: String) {
    Surface(color = Ink4, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
        Text(
            text = PairText.fingerprintGroups(fingerprint),
            style = MaterialTheme.typography.headlineSmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = Chalk,
            modifier = Modifier.padding(16.dp).semantics { contentDescription = "Fingerprint $fingerprint" },
        )
    }
}

/**
 * The confirmation sheet of an invitation (5.3 item 1): name, fingerprint, role, routes,
 * the expiry countdown, theme sync; "Pair" and "Cancel". Nothing is sent before "Pair".
 */
@Composable
internal fun InvitationSheet(
    invitation: Invitation,
    busy: Boolean,
    onPair: () -> Unit,
    onCancel: () -> Unit,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(invitation.expiresAtMs) {
        while (invitation.expiresAtMs != null) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    Surface(color = Ink2, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = PairText.TITLE_CONFIRM,
                style = MaterialTheme.typography.titleMedium,
                color = Chalk,
                modifier = Modifier.semantics { heading() },
            )
            Field(PairText.NAME, invitation.daemonName ?: PairText.UNKNOWN_HOST)
            invitation.fingerprint?.let {
                Text(PairText.FINGERPRINT, style = MaterialTheme.typography.labelLarge, color = ChalkDim)
                FingerprintText(it)
            }
            Field(PairText.ROLE, PairText.role(invitation.role))
            Field(PairText.ROUTES, PairText.routes(invitation).joinToString("\n"))
            if (invitation.expiresAtMs != null) {
                val left = PairText.countdown(invitation.expiresAtMs, now)
                if (left != null) Field(PairText.EXPIRES, left) else BodyText(PairText.MAY_HAVE_EXPIRED, dim = true)
            }
            if (invitation.joinsSync) BodyText(PairText.ALSO_SYNC, dim = true)
            Spacer(Modifier.height(4.dp))
            if (busy) BusyBlock(PairText.PAIRING)
            PrimaryButton(PairText.PAIR, onPair, enabled = !busy)
            SecondaryButton(PairText.CANCEL, onCancel, enabled = !busy)
        }
    }
}

/**
 * Everything the scan and paste screens show below their input once a text was read
 * (5.3 items 1, 2 and section 10). [onDismissed] runs after the sheet closed (the scan screen
 * reopens its gate).
 */
@Composable
internal fun InviteStateContent(
    state: InviteState,
    vm: PairViewModel,
    nav: PairNavigation,
    againLabel: String,
    onDismissed: () -> Unit,
) {
    when (state) {
        InviteState.Empty -> Unit
        is InviteState.Preview -> InvitationSheet(state.invitation, busy = false, onPair = vm::pair, onCancel = {
            vm.invitation.dismiss()
            onDismissed()
        })
        is InviteState.Pairing -> InvitationSheet(state.invitation, busy = true, onPair = {}, onCancel = {})
        is InviteState.Paired -> {
            BodyText(PairText.paired(state.host.name))
            LaunchedEffect(state.host.id) { nav.paired(state.host.id) }
        }
        InviteState.SyncOffer -> Surface(color = Ink2, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(PairText.TITLE_SYNC, style = MaterialTheme.typography.titleMedium, color = Chalk, modifier = Modifier.semantics { heading() })
                BodyText(PairText.SYNC_EXPLAINED)
                PrimaryButton(PairText.JOIN, vm::joinSync)
                SecondaryButton(PairText.CANCEL, {
                    vm.invitation.dismiss()
                    onDismissed()
                })
            }
        }
        InviteState.JoiningSync -> BusyBlock(PairText.JOINING)
        InviteState.SyncJoined -> {
            BodyText(PairText.JOINED)
            PrimaryButton(PairText.DONE, nav::syncJoined)
        }
        InviteState.NotPairing -> {
            ErrorBlock(ErrorText.NOT_A_PAIRING_CODE)
            SecondaryButton(againLabel, {
                vm.invitation.dismiss()
                onDismissed()
            })
        }
        is InviteState.Failed -> {
            ErrorBlock(state.sentence)
            if (state.retry) PrimaryButton(PairText.TRY_AGAIN, vm.invitation::retry)
            SecondaryButton(PairText.CANCEL, {
                vm.invitation.dismiss()
                onDismissed()
            })
        }
    }
}
