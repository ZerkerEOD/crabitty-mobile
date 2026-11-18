import SwiftUI

/// Skeleton (MSKEL): shows the product name from the brand constants on the dark palette.
/// IOSAPP replaces the content with the navigation of `Route`.
@main
struct MainApp: App {
    var body: some Scene {
        WindowGroup {
            ZStack {
                Color(rgb: Brand.Palette.ink).ignoresSafeArea()
                Text(Brand.productName)
                    .foregroundStyle(Color(rgb: Brand.Palette.chalk))
            }
        }
    }
}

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
