import SwiftUI

/// The pairing screens of mobile.md 5.3, one view per pairing route of `Route`
/// (`.pairScan`, `.pairPaste`, `.pairShortCode`). IOSAPP puts it in its navigation:
///
///     case .pairScan, .pairPaste, .pairShortCode:
///         PairFlowView(route: route, core: core) { host in ... }
///
/// `onFinished` gets the new host after a pairing, nil after a sync join or "Done" without
/// pairing; the caller pops the screen and refreshes its host list.
struct PairFlowView: View {
    @StateObject private var model: PairingModel
    @State private var entry: PairEntry
    private let onFinished: (HostSummary?) -> Void

    init(entry: PairEntry, core: PairingCore, onFinished: @escaping (HostSummary?) -> Void) {
        _model = StateObject(wrappedValue: PairingModel(core: core))
        _entry = State(initialValue: entry)
        self.onFinished = onFinished
    }

    /// For a pairing route; any other route starts with the scanner.
    init(route: Route, core: PairingCore, onFinished: @escaping (HostSummary?) -> Void) {
        self.init(entry: PairEntry(route: route) ?? .scan, core: core, onFinished: onFinished)
    }

    var body: some View {
        ZStack {
            PlatformPalette.ink.ignoresSafeArea()
            content
        }
        .navigationTitle("Pair with a host")
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(PlatformPalette.ink, for: .navigationBar)
        .toolbarColorScheme(.dark, for: .navigationBar)
        .preferredColorScheme(.dark)
        .pairPrivacyCover()
        .onDisappear { model.reset() }
    }

    @ViewBuilder private var content: some View {
        switch model.step {
        case .entry:
            VStack(spacing: 0) {
                Picker("Pairing method", selection: $entry) {
                    Text("Scan").tag(PairEntry.scan)
                    Text("Paste").tag(PairEntry.paste)
                    Text("Short code").tag(PairEntry.shortCode)
                }
                .pickerStyle(.segmented)
                .padding()
                .accessibilityLabel("Pairing method")
                switch entry {
                case .scan: PairScanView(model: model, entry: $entry)
                case .paste: PairPasteView(model: model)
                case .shortCode: PairShortCodeView(model: model)
                }
            }
        case .preview(let preview, _):
            PairPreviewView(preview: preview, now: { model.now },
                            onPair: { model.confirmPreview() }, onCancel: { model.backToEntry() })
        case .syncJoin:
            PairMessageView(
                symbol: "paintpalette",
                title: "Join theme sync",
                text: "This code joins your theme sync. The phone reads themes from it and never uploads anything.",
                primary: ("Join", { model.confirmSyncJoin() }),
                secondary: ("Cancel", { model.backToEntry() }))
        case .notPairing:
            PairMessageView(
                symbol: "qrcode",
                title: "This is not a pairing code",
                text: "Show the pairing code on your host and try again.",
                primary: ("Try again", { model.backToEntry() }), secondary: nil)
        case .working(let label):
            VStack(spacing: 16) {
                ProgressView()
                    .tint(PlatformPalette.crimsonBright)
                    .controlSize(.large)
                Text(label)
                    .font(.body)
                    .foregroundStyle(PlatformPalette.chalk)
            }
            .accessibilityElement(children: .combine)
        case .compare(let attempt):
            FingerprintCompareView(attempt: attempt,
                                   onSame: { model.fingerprintsMatch() },
                                   onDifferent: { model.fingerprintsDiffer() })
        case .mismatch:
            PairMessageView(
                symbol: "xmark.shield",
                title: "Not paired",
                text: "The fingerprints differ, so nothing was sent to the host. Check that you typed the address of the right host, then start again with a new code.",
                primary: ("Start again", { model.backToEntry() }), secondary: nil)
        case .paired(let host):
            PairMessageView(
                symbol: "checkmark.circle",
                title: "Paired",
                text: "This phone is paired with \(host.label ?? host.name) (\(PairText.roleName(host.role))).",
                primary: ("Done", { onFinished(host) }), secondary: nil)
        case .syncJoined:
            PairMessageView(
                symbol: "checkmark.circle",
                title: "Theme sync joined",
                text: "Synced themes appear in Settings under Appearance.",
                primary: ("Done", { onFinished(nil) }), secondary: nil)
        case .failed(let message):
            PairMessageView(
                symbol: "exclamationmark.triangle",
                title: "Not paired",
                text: message,
                primary: ("Try again", { model.backToEntry() }), secondary: nil)
        }
    }
}

/// A centred message with one or two buttons.
struct PairMessageView: View {
    let symbol: String
    let title: String
    let text: String
    let primary: (String, () -> Void)
    let secondary: (String, () -> Void)?

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                Image(systemName: symbol)
                    .font(.system(size: 44))
                    .foregroundStyle(PlatformPalette.crimsonBright)
                    .accessibilityHidden(true)
                Text(title)
                    .font(.title2.weight(.semibold))
                    .foregroundStyle(PlatformPalette.chalk)
                    .multilineTextAlignment(.center)
                Text(text)
                    .font(.body)
                    .foregroundStyle(PlatformPalette.chalkDim)
                    .multilineTextAlignment(.center)
                PairButton(primary.0, prominent: true, action: primary.1)
                    .padding(.top, 8)
                if let secondary {
                    PairButton(secondary.0, prominent: false, action: secondary.1)
                }
            }
            .padding(24)
            .frame(maxWidth: .infinity)
        }
    }
}

/// A full-width button at least 44 pt high, crimson when prominent.
struct PairButton: View {
    let title: String
    let prominent: Bool
    let action: () -> Void

    init(_ title: String, prominent: Bool, action: @escaping () -> Void) {
        self.title = title
        self.prominent = prominent
        self.action = action
    }

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(.headline)
                .frame(maxWidth: .infinity, minHeight: 44)
        }
        .buttonStyle(.borderedProminent)
        .tint(prominent ? PlatformPalette.crimson : PlatformPalette.ink4)
        .foregroundStyle(PlatformPalette.chalk)
        .accessibilityLabel(title)
    }
}
