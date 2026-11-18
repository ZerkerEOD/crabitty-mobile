import SwiftUI

/// The lock screen: true black, the lock symbol, one button. Asks once on appearing.
struct AppLockView: View {
    @ObservedObject var lock: AppLock

    var body: some View {
        ZStack {
            PlatformPalette.ink.ignoresSafeArea()
            VStack(spacing: 20) {
                Image(systemName: "lock.fill")
                    .font(.system(size: 44))
                    .foregroundStyle(PlatformPalette.crimsonBright)
                    .accessibilityHidden(true)
                Text("Locked")
                    .font(.title2.weight(.semibold))
                    .foregroundStyle(PlatformPalette.chalk)
                if let message = lock.message {
                    Text(message)
                        .font(.body)
                        .foregroundStyle(PlatformPalette.chalkDim)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 32)
                }
                Button {
                    Task { await lock.unlock() }
                } label: {
                    Text("Unlock")
                        .font(.headline)
                        .frame(minWidth: 160, minHeight: 44)
                }
                .buttonStyle(.borderedProminent)
                .tint(PlatformPalette.crimson)
                .disabled(lock.authenticating)
                .accessibilityLabel("Unlock")
                .accessibilityHint("Uses Face ID, Touch ID or the phone's passcode")
            }
        }
        .task { await lock.unlock() }
    }
}

/// Covers the content with `AppLockView` while locked and drives the lock from the scene
/// phase. The covered content stays mounted (live attachments keep their grace period) but is
/// hidden from sight and from VoiceOver.
struct AppLockGate: ViewModifier {
    @ObservedObject var lock: AppLock
    @Environment(\.scenePhase) private var scenePhase

    func body(content: Content) -> some View {
        ZStack {
            content
                .accessibilityHidden(lock.locked)
            if lock.locked {
                AppLockView(lock: lock)
                    .transition(.opacity)
            }
        }
        .onChange(of: scenePhase) { _, phase in
            switch phase {
            case .background: lock.didEnterBackground()
            case .active: lock.willEnterForeground()
            default: break
            }
        }
    }
}

extension View {
    /// Applies the app lock to this view (normally the root view).
    func appLockGate(_ lock: AppLock) -> some View {
        modifier(AppLockGate(lock: lock))
    }
}

/// The palette (mobile.md 5.1) for the platform screens of this package, from the brand
/// constants. Kept here so the package does not depend on another package's colour helpers.
enum PlatformPalette {
    static let crimson = color(Brand.Palette.crimson)
    static let crimsonBright = color(Brand.Palette.crimsonBright)
    static let crimsonDeep = color(Brand.Palette.crimsonDeep)
    static let ink = color(Brand.Palette.ink)
    static let ink2 = color(Brand.Palette.ink2)
    static let ink3 = color(Brand.Palette.ink3)
    static let ink4 = color(Brand.Palette.ink4)
    static let chalk = color(Brand.Palette.chalk)
    static let chalkDim = color(Brand.Palette.chalkDim)

    private static func color(_ rgb: UInt32) -> Color {
        Color(red: Double((rgb >> 16) & 0xFF) / 255,
              green: Double((rgb >> 8) & 0xFF) / 255,
              blue: Double(rgb & 0xFF) / 255)
    }
}
