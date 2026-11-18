// Generated from the brand crate of the Rust repository by brand-gen (mobile.md 19.3).
// Do not edit: run `just mobile-brand` there. Initial copy written by MSKEL.
// The only Kotlin file that spells the product name; everything else reads it from here
// (or, for the manifest label, from res/values/brand.xml).
package io.zerkersec.hermitty.brand

object Brand {
    const val PRODUCT_NAME = "Hermitty"
    const val APP_ID = "io.zerkersec.Hermitty"
    const val ANDROID_PACKAGE = "io.zerkersec.hermitty"
    const val PAIR_URI_SCHEME = "hermitty-pair"
    const val CREDIT_LINE = "Brought to you by Aaron Sullivan (ZerkerEOD)"
    const val CREDIT_INTRO = "Brought to you by"
    const val CREDIT_NAME = "Aaron Sullivan"
    const val CREDIT_HANDLE = "ZerkerEOD"
    const val PUSH_PLACEHOLDER_KEY = "PUSH_PLACEHOLDER"

    /** Name passed to System.loadLibrary: lib<CORE_LIBRARY>.so in jniLibs/<abi>/. */
    const val CORE_LIBRARY = "hermitty_mobile_core"

    // Palette (mobile.md 5.1), ARGB.
    const val PALETTE_CRIMSON = 0xFFB3001B
    const val PALETTE_CRIMSON_BRIGHT = 0xFFE5243B
    const val PALETTE_CRIMSON_DEEP = 0xFF7A0012
    const val PALETTE_INK = 0xFF000000
    const val PALETTE_INK1 = 0xFF0A0A0A
    const val PALETTE_INK2 = 0xFF111111
    const val PALETTE_INK3 = 0xFF181818
    const val PALETTE_INK4 = 0xFF222222
    const val PALETTE_CHALK = 0xFFEDEDED
    const val PALETTE_CHALK_DIM = 0xFFA3A3A3
}
