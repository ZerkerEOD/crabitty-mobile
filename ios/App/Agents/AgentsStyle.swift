import SwiftUI
import UIKit

/// The dark palette of the brand constants (mobile.md 5.1), for the agents screens. The app's
/// chrome is always dark (22.1 item 11).
enum AgentsPalette {
    static let crimson = color(Brand.Palette.crimson)
    static let crimsonBright = color(Brand.Palette.crimsonBright)
    static let crimsonDeep = color(Brand.Palette.crimsonDeep)
    static let ink = color(Brand.Palette.ink)
    static let ink1 = color(Brand.Palette.ink1)
    static let ink2 = color(Brand.Palette.ink2)
    static let ink3 = color(Brand.Palette.ink3)
    static let ink4 = color(Brand.Palette.ink4)
    static let chalk = color(Brand.Palette.chalk)
    static let chalkDim = color(Brand.Palette.chalkDim)

    static func color(_ rgb: UInt32) -> Color {
        Color(
            red: Double((rgb >> 16) & 0xFF) / 255,
            green: Double((rgb >> 8) & 0xFF) / 255,
            blue: Double(rgb & 0xFF) / 255
        )
    }

    /// Colour of a session state badge. Each state also has a text label, so colour is never
    /// the only signal.
    static func state(_ state: AgentState) -> Color {
        switch state {
        case .attention: return crimsonBright
        case .waiting: return crimson
        case .working: return chalk
        case .finished, .ended, .unknown: return chalkDim
        }
    }

    /// Accent of a transcript entry by role (role-coloured entries, 5.6).
    static func role(_ role: String) -> Color {
        switch role.lowercased() {
        case "user", "human": return crimsonBright
        case "assistant", "agent", "model": return chalk
        default: return chalkDim
        }
    }
}

/// The minimum touch target (14.4: 44 pt on iOS).
let agentsMinTouch: CGFloat = 44

/// A small capsule with a state's label.
struct AgentStateBadge: View {
    let state: AgentState

    var body: some View {
        Text(AgentsText.state(state))
            .font(.caption.weight(.semibold))
            .foregroundStyle(state == .attention ? AgentsPalette.ink : AgentsPalette.chalk)
            .padding(.horizontal, 8)
            .padding(.vertical, 3)
            .background(
                Capsule().fill(state == .attention ? AgentsPalette.crimsonBright : AgentsPalette.ink4)
            )
            .overlay(Capsule().stroke(AgentsPalette.state(state), lineWidth: 1))
            .accessibilityLabel("Status: \(AgentsText.state(state))")
    }
}

/// Hides the agents screens in the app switcher snapshot and while the screen is recorded or
/// mirrored (15.2 P3), when the "hide content" setting is on (default on).
struct AgentsPrivacyCover: ViewModifier {
    let enabled: Bool
    @Environment(\.scenePhase) private var scenePhase
    @State private var captured = false

    func body(content: Content) -> some View {
        content
            .overlay {
                if enabled && (scenePhase != .active || captured) {
                    ZStack {
                        AgentsPalette.ink.ignoresSafeArea()
                        Text("Content hidden")
                            .font(.headline)
                            .foregroundStyle(AgentsPalette.chalkDim)
                    }
                    .accessibilityElement(children: .combine)
                    .accessibilityLabel("Content hidden while the screen is shared or the app is in the background")
                }
            }
            .onReceive(NotificationCenter.default.publisher(for: UIScreen.capturedDidChangeNotification)) { note in
                captured = (note.object as? UIScreen)?.isCaptured ?? AgentsPrivacyCover.isCapturedNow()
            }
            .onAppear { captured = AgentsPrivacyCover.isCapturedNow() }
    }

    @MainActor
    static func isCapturedNow() -> Bool {
        UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .contains { $0.screen.isCaptured }
    }
}
