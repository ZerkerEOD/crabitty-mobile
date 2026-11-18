package io.zerkersec.hermitty.platform.lock

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.zerkersec.hermitty.R
import io.zerkersec.hermitty.brand.Brand

/**
 * Covers [content] while [lock] is locked (mobile.md 5.8, 15.2 P1). The content stays composed
 * (navigation and screen state survive) but is hidden behind an opaque cover, removed from
 * accessibility and unreachable by touch and the back button. The prompt opens by itself when
 * the cover appears, and again from the "Unlock" button.
 *
 * Seam: the terminal's `SurfaceView` (ANDTERM) must keep the default Z order (below the
 * window), or the cover does not hide it.
 */
@Composable
fun AppLockGate(lock: AppLock, content: @Composable () -> Unit) {
    val locked by lock.locked.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize()) {
        Box(if (locked) Modifier.fillMaxSize().clearAndSetSemantics { } else Modifier.fillMaxSize()) {
            content()
        }
        if (locked) LockCover(lock)
    }
}

@Composable
private fun LockCover(lock: AppLock) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val message by lock.message.collectAsStateWithLifecycle()
    val unlock = {
        val fragmentActivity = activity as? FragmentActivity
        if (fragmentActivity != null) lock.authenticate(fragmentActivity)
    }

    LaunchedEffect(Unit) { unlock() }
    DisposableEffect(Unit) { onDispose { lock.abandonPrompt() } }
    // Back leaves the app instead of reaching the covered screens.
    BackHandler(enabled = true) { activity?.moveTaskToBack(true) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(Brand.PALETTE_INK))
            // Swallow every touch so nothing below the cover receives it.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = Brand.PRODUCT_NAME,
                style = MaterialTheme.typography.headlineMedium,
                color = Color(Brand.PALETTE_CHALK),
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.lock_locked),
                style = MaterialTheme.typography.bodyLarge,
                color = Color(Brand.PALETTE_CHALK_DIM),
            )
            val noPrompt = stringResource(R.string.lock_no_prompt)
            val shown = message ?: if (activity !is FragmentActivity) noPrompt else null
            if (shown != null) {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = shown,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(Brand.PALETTE_CHALK),
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(24.dp))
            val unlockLabel = stringResource(R.string.lock_unlock)
            Button(
                onClick = unlock,
                enabled = activity is FragmentActivity,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(Brand.PALETTE_CRIMSON),
                    contentColor = Color(Brand.PALETTE_CHALK),
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = unlockLabel },
            ) {
                Text(unlockLabel)
            }
        }
    }
}


/** The activity behind a Compose context. */
internal fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
