package io.zerkersec.hermitty.ui.splash

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.widget.ImageView
import androidx.annotation.RawRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.zerkersec.hermitty.R
import io.zerkersec.hermitty.brand.Brand
import io.zerkersec.hermitty.ui.theme.Palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The first-open splash (5.1; behaviour of the reference splash, no code copied). True black;
 * the avatar in a circle when [SplashArt.avatar] is set (O9), otherwise the text block alone,
 * centred; the text fades and rises in; a progress bar fills; it ends after 3.0 s or on a tap
 * with a 450 ms fade, then calls [onFinished] once.
 */
@Composable
fun SplashScreen(onFinished: () -> Unit) {
    val finished by rememberUpdatedState(onFinished)
    val textIn = remember { Animatable(0f) }
    val progress = remember { Animatable(0f) }
    val screen = remember { Animatable(1f) }
    var ending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val finish: () -> Unit = {
        if (!ending) {
            ending = true
            scope.launch {
                screen.animateTo(0f, tween(SplashTiming.FADE_OUT_MS))
                finished()
            }
        }
    }

    LaunchedEffect(Unit) {
        launch { textIn.animateTo(1f, tween(SplashTiming.TEXT_IN_MS, easing = FastOutSlowInEasing)) }
        launch { progress.animateTo(1f, tween(SplashTiming.PROGRESS_MS, easing = LinearEasing)) }
        delay(SplashTiming.TOTAL_MS)
        finish()
    }

    val continueLabel = stringResource(R.string.splash_continue_action)
    val risePx = with(LocalDensity.current) { 16.dp.toPx() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Ink)
            .alpha(screen.value)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = continueLabel,
                role = Role.Button,
                onClick = finish,
            ),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            SplashArt.avatar?.let { res ->
                Avatar(res)
                Spacer(Modifier.height(32.dp))
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer {
                    alpha = textIn.value
                    translationY = (1f - textIn.value) * risePx
                },
            ) {
                Text(
                    text = stringResource(R.string.splash_welcome),
                    color = Palette.ChalkDim,
                    fontSize = 14.sp,
                    letterSpacing = 3.sp,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = Brand.PRODUCT_NAME,
                    color = Palette.Chalk,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 4.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier
                        .size(width = 56.dp, height = 2.dp)
                        .background(Palette.CrimsonBright),
                )
                Spacer(Modifier.height(24.dp))
                Text(text = Brand.CREDIT_INTRO, color = Palette.ChalkDim, fontSize = 14.sp)
                Text(text = Brand.CREDIT_NAME, color = Palette.Chalk, fontSize = 16.sp)
                Text(
                    text = Brand.CREDIT_HANDLE,
                    color = Palette.CrimsonBright,
                    fontSize = 14.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.splash_tap_to_continue),
                color = Palette.ChalkDim,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { progress.value },
                modifier = Modifier
                    .width(160.dp)
                    .height(2.dp),
                color = Palette.CrimsonBright,
                trackColor = Palette.Ink4,
                drawStopIndicator = {},
            )
        }
    }
}

@Composable
private fun Avatar(@RawRes res: Int) {
    Box(
        modifier = Modifier
            .size(SplashArt.CIRCLE_DP.dp)
            .shadow(
                elevation = 24.dp,
                shape = CircleShape,
                ambientColor = Palette.Crimson,
                spotColor = Palette.Crimson,
            )
            .clip(CircleShape)
            .border(SplashArt.BORDER_DP.dp, Palette.CrimsonDeep, CircleShape)
            .background(Palette.Ink),
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape),
            factory = { context ->
                ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    setImageDrawable(loadAvatar(context, res))
                }
            },
        )
    }
}

/** The platform's decoder (5.1): animated on API 28 and later, the first frame before. */
private fun loadAvatar(context: Context, @RawRes res: Int): Drawable? = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.resources, res))
        if (drawable is AnimatedImageDrawable) drawable.start()
        drawable
    } else {
        BitmapFactory.decodeResource(context.resources, res)?.let { BitmapDrawable(context.resources, it) }
    }
} catch (e: Exception) {
    null
}
