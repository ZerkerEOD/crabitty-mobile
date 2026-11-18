import SwiftUI
import UIKit

// The one colour helper of the app (iOS integration): every screen builds its colours from the
// 0xRRGGBB constants of `Brand.Palette` with these two initialisers.

extension Color {
    /// A colour from a 0xRRGGBB palette constant.
    init(rgb: UInt32) {
        self.init(
            red: Double((rgb >> 16) & 0xFF) / 255,
            green: Double((rgb >> 8) & 0xFF) / 255,
            blue: Double(rgb & 0xFF) / 255
        )
    }
}

extension UIColor {
    /// A colour from a 0xRRGGBB palette constant (the terminal's UIKit views).
    convenience init(rgb: UInt32) {
        self.init(
            red: CGFloat((rgb >> 16) & 0xFF) / 255,
            green: CGFloat((rgb >> 8) & 0xFF) / 255,
            blue: CGFloat(rgb & 0xFF) / 255,
            alpha: 1
        )
    }
}

/// The app's dark palette (mobile.md 5.1), from the brand constants. The chrome uses it
/// whatever the system theme is. Text colours meet WCAG AA on `ink`: `chalk` (about 17:1),
/// `chalkDim` (about 8:1) and `crimsonBright` (about 4.6:1, the tint and accent text);
/// `crimson` and `crimsonDeep` are fills under `chalk` text, never text colours on black.
enum AppPalette {
    static let crimson = Color(rgb: Brand.Palette.crimson)
    static let crimsonBright = Color(rgb: Brand.Palette.crimsonBright)
    static let crimsonDeep = Color(rgb: Brand.Palette.crimsonDeep)
    static let ink = Color(rgb: Brand.Palette.ink)
    static let ink1 = Color(rgb: Brand.Palette.ink1)
    static let ink2 = Color(rgb: Brand.Palette.ink2)
    static let ink3 = Color(rgb: Brand.Palette.ink3)
    static let ink4 = Color(rgb: Brand.Palette.ink4)
    static let chalk = Color(rgb: Brand.Palette.chalk)
    static let chalkDim = Color(rgb: Brand.Palette.chalkDim)
}

/// The palette name the platform screens use (IOSPLAT: app lock, pairing): the same colours.
typealias PlatformPalette = AppPalette
