package io.zerkersec.hermitty.ui.splash

import androidx.annotation.RawRes

/**
 * The splash picture: the ONE place to change when the art lands (owner item O9, 5.1).
 *
 * Until O9 there is no picture: [avatar] is null, the circle is omitted and the text block is
 * centred (5.1). When the owner approves the avatar's licence:
 *   1. copy `assets/splash/avatar.gif` (512 x 512) to `android/app/src/main/res/raw/splash_avatar.gif`;
 *   2. set `avatar = R.raw.splash_avatar` below (import `io.zerkersec.hermitty.R`).
 * The GIF is decoded by the platform (`ImageDecoder` / `AnimatedImageDrawable` on API 28 and
 * later, the first frame on API 26 and 27); no new library.
 */
object SplashArt {
    @RawRes
    val avatar: Int? = null

    /** Circle diameter, border and glow of the picture (5.1). */
    const val CIRCLE_DP = 190
    const val BORDER_DP = 2
}

/** The splash's timing (5.1), in milliseconds. */
object SplashTiming {
    /** The text block fades and rises in over this time. */
    const val TEXT_IN_MS = 900

    /** The progress bar fills over this time. */
    const val PROGRESS_MS = 2_800

    /** The splash ends on its own after this time (or earlier on a tap). */
    const val TOTAL_MS = 3_000L

    /** The fade to the host list. */
    const val FADE_OUT_MS = 450
}
