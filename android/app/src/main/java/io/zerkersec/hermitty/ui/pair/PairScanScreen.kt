package io.zerkersec.hermitty.ui.pair

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.zerkersec.hermitty.platform.camera.QrCameraView
import io.zerkersec.hermitty.ui.app.SecureWhileShown

/**
 * Pairing by camera (mobile.md 5.3 item 1, item 6): the camera permission is asked when the
 * screen opens; refused, the screen offers paste and short code. A QR text goes through the
 * scan gate to `parse_pair_input`; the invitation's sheet shows below the preview, and nothing
 * is sent before "Pair". The window is secure while the screen shows (the QR is a secret).
 */
@Composable
fun PairScanScreen(vm: PairViewModel, nav: PairNavigation) {
    SecureWhileShown(true)
    val context = LocalContext.current
    val state by vm.invitation.state.collectAsStateWithLifecycle()
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var asked by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        asked = true
    }
    LaunchedEffect(Unit) {
        if (!granted) launcher.launch(Manifest.permission.CAMERA)
    }

    PairScaffold(PairText.TITLE_SCAN, nav::back) {
        when {
            granted && cameraError == null -> {
                if (state == InviteState.Empty) BodyText(PairText.SCAN_HINT, dim = true)
                QrCameraView(
                    onText = { text ->
                        if (vm.gate.offer(text, SystemClock.elapsedRealtime())) {
                            if (!vm.invitation.offer(text)) vm.gate.resume(SystemClock.elapsedRealtime())
                        }
                    },
                    onError = { cameraError = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            granted -> ErrorBlock(cameraError ?: "")
            asked -> ErrorBlock(PairText.CAMERA_REFUSED)
            else -> {
                BodyText(PairText.CAMERA_ASK, dim = true)
                PrimaryButton(PairText.ALLOW_CAMERA, { launcher.launch(Manifest.permission.CAMERA) })
            }
        }

        InviteStateContent(state, vm, nav, againLabel = PairText.SCAN_AGAIN) {
            vm.gate.resume(SystemClock.elapsedRealtime())
        }

        if (state == InviteState.Empty || state == InviteState.NotPairing || !granted || cameraError != null) {
            SecondaryButton(PairText.USE_PASTE, nav::toPaste)
            SecondaryButton(PairText.USE_SHORT, nav::toShortCode)
        }
    }
}
