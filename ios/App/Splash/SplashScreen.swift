import SwiftUI

/// The first-open splash (mobile.md 5.1; ADR 0001 item 8): true black, the avatar in a 190 pt
/// circle when it ships (`SplashArt`), then "Welcome to", the product name, a crimson bar and
/// the three-line credit fading and rising in over 900 ms, a progress bar filling over 2.8 s
/// and "Tap to continue". It ends after 3.0 s or on a tap; the router fades it out.
struct SplashScreen: View {
    let onFinish: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var textShown = false
    @State private var progress: CGFloat = 0
    @State private var finished = false
    @State private var art: UIImage? = SplashArt.load()

    var body: some View {
        ZStack {
            AppPalette.ink.ignoresSafeArea()

            VStack(spacing: 0) {
                Spacer(minLength: 24)
                if let art {
                    SplashArtView(image: art, animate: !reduceMotion)
                        .frame(width: 190, height: 190)
                        .clipShape(Circle())
                        .overlay(Circle().stroke(AppPalette.crimsonDeep, lineWidth: 2))
                        .shadow(color: AppPalette.crimson.opacity(0.55), radius: 24)
                        .padding(.bottom, 36)
                        .accessibilityHidden(true)
                }
                textBlock
                    .opacity(textShown ? 1 : 0)
                    .offset(y: textShown || reduceMotion ? 0 : 16)
                Spacer(minLength: 24)
                footer
            }
            .padding(.horizontal, 24)
        }
        .contentShape(Rectangle())
        .onTapGesture(perform: finish)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
        .accessibilityHint("Double-tap to continue")
        .accessibilityAction(.default, finish)
        .task {
            withAnimation(.easeOut(duration: SplashTiming.textIn)) {
                textShown = true
            }
            withAnimation(.linear(duration: SplashTiming.progress)) {
                progress = 1
            }
            try? await Task.sleep(nanoseconds: UInt64(SplashTiming.total * 1_000_000_000))
            finish()
        }
    }

    private var textBlock: some View {
        VStack(spacing: 14) {
            Text("Welcome to")
                .font(.subheadline)
                .tracking(3)
                .foregroundStyle(AppPalette.chalkDim)
            Text(Brand.productName)
                .font(.largeTitle.weight(.bold))
                .tracking(4)
                .foregroundStyle(AppPalette.chalk)
                .multilineTextAlignment(.center)
            Rectangle()
                .fill(AppPalette.crimsonBright)
                .frame(width: 56, height: 2)
                .accessibilityHidden(true)
            VStack(spacing: 4) {
                Text(Brand.creditIntro)
                    .font(.footnote)
                    .foregroundStyle(AppPalette.chalkDim)
                Text(Brand.creditName)
                    .font(.body.weight(.semibold))
                    .foregroundStyle(AppPalette.chalk)
                Text(Brand.creditHandle)
                    .font(.system(.footnote, design: .monospaced))
                    .foregroundStyle(AppPalette.crimsonBright)
            }
            .padding(.top, 6)
        }
    }

    private var footer: some View {
        VStack(spacing: 12) {
            GeometryReader { geometry in
                ZStack(alignment: .leading) {
                    Rectangle().fill(AppPalette.ink4)
                    Rectangle()
                        .fill(AppPalette.crimsonBright)
                        .frame(width: geometry.size.width * progress)
                }
            }
            .frame(height: 2)
            .accessibilityHidden(true)
            Text("Tap to continue")
                .font(.footnote)
                .foregroundStyle(AppPalette.chalkDim)
        }
        .padding(.bottom, 24)
    }

    private func finish() {
        guard !finished else { return }
        finished = true
        onFinish()
    }
}
