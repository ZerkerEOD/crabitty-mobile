import SwiftUI

extension View {
    /// A list or form screen on the dark palette: black background, dark navigation bar.
    func appScreen() -> some View {
        self
            .scrollContentBackground(.hidden)
            .background(AppPalette.ink.ignoresSafeArea())
            .toolbarBackground(AppPalette.ink1, for: .navigationBar)
            .toolbarBackground(.visible, for: .navigationBar)
            .toolbarColorScheme(.dark, for: .navigationBar)
    }

    /// A row of a list or form on the palette.
    func appRow() -> some View {
        listRowBackground(AppPalette.ink2)
    }

    /// Shows `message` in an alert while it is not nil; OK clears it.
    func errorAlert(_ message: Binding<String?>) -> some View {
        alert(
            "Something needs attention",
            isPresented: Binding(
                get: { message.wrappedValue != nil },
                set: { shown in if !shown { message.wrappedValue = nil } }
            ),
            actions: { Button("OK", role: .cancel) {} },
            message: { Text(message.wrappedValue ?? "") }
        )
    }
}

/// A small capsule label (route, role, warnings in the host list; markers in the session list).
struct AppBadge: View {
    enum Style {
        case neutral
        case accent
        case warning
    }

    let text: String
    var style: Style = .neutral
    var systemImage: String?

    var body: some View {
        HStack(spacing: 4) {
            if let systemImage {
                Image(systemName: systemImage)
                    .imageScale(.small)
                    .accessibilityHidden(true)
            }
            Text(text)
        }
        .font(.caption.weight(.semibold))
        .foregroundStyle(foreground)
        .padding(.horizontal, 8)
        .padding(.vertical, 3)
        .background(background, in: Capsule())
        .accessibilityElement(children: .combine)
    }

    private var foreground: Color {
        switch style {
        case .neutral: return AppPalette.chalk
        case .accent: return AppPalette.crimsonBright
        case .warning: return AppPalette.chalk
        }
    }

    private var background: Color {
        switch style {
        case .neutral: return AppPalette.ink4
        case .accent: return AppPalette.ink3
        case .warning: return AppPalette.crimsonDeep
        }
    }
}

/// A filled crimson button for the main action of a screen (at least 44 pt high).
struct AppPrimaryButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.body.weight(.semibold))
            .foregroundStyle(AppPalette.chalk)
            .frame(maxWidth: .infinity, minHeight: 44)
            .padding(.horizontal, 16)
            .background(
                configuration.isPressed ? AppPalette.crimsonDeep : AppPalette.crimson,
                in: RoundedRectangle(cornerRadius: 10)
            )
    }
}

/// A one-line notice shown above a screen's content when the core is not available.
struct CoreStatusBanner: View {
    let status: AppModel.CoreStatus

    var body: some View {
        switch status {
        case .ready:
            EmptyView()
        case .starting:
            HStack(spacing: 8) {
                ProgressView()
                Text("Starting…")
                    .foregroundStyle(AppPalette.chalkDim)
            }
            .accessibilityElement(children: .combine)
        case .failed(let message):
            Label {
                Text("The app could not start: \(message)")
                    .foregroundStyle(AppPalette.chalk)
            } icon: {
                Image(systemName: "exclamationmark.triangle.fill")
                    .foregroundStyle(AppPalette.crimsonBright)
            }
        }
    }
}
