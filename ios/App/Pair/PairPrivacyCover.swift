import SwiftUI
import UIKit

/// Hides the pairing screens (they show an invitation, a short code or a fingerprint) in the
/// app switcher snapshot and while the screen is recorded or mirrored (mobile.md 15.2 P3; iOS
/// has no per-window secure flag: a cover on `sceneWillResignActive` and on
/// `UIScreen.capturedDidChangeNotification`). Screenshots themselves cannot be blocked on iOS.
struct PairPrivacyCover: ViewModifier {
    @Environment(\.scenePhase) private var scenePhase
    @State private var captured = PairPrivacyCover.isCaptured()

    func body(content: Content) -> some View {
        let hidden = captured || scenePhase != .active
        ZStack {
            content
                .opacity(hidden ? 0 : 1)
                .accessibilityHidden(hidden)
            if hidden {
                PlatformPalette.ink
                    .ignoresSafeArea()
                    .overlay {
                        if captured {
                            Text("Hidden while the screen is recorded or shared.")
                                .font(.body)
                                .foregroundStyle(PlatformPalette.chalkDim)
                                .multilineTextAlignment(.center)
                                .padding(32)
                        }
                    }
            }
        }
        .onReceive(NotificationCenter.default.publisher(for: UIScreen.capturedDidChangeNotification)) { _ in
            captured = PairPrivacyCover.isCaptured()
        }
    }

    /// Whether any connected screen is being captured (recording, AirPlay mirroring).
    static func isCaptured() -> Bool {
        UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .contains { $0.screen.isCaptured }
    }
}

extension View {
    func pairPrivacyCover() -> some View { modifier(PairPrivacyCover()) }
}
