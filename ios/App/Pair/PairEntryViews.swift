import SwiftUI
import UIKit

/// 5.3 item 1: the camera reads one QR code; its text goes to `parse_pair_input` (offline).
/// The camera permission is asked when this screen opens; refused, it offers paste and the
/// short code (5.3 item 6).
struct PairScanView: View {
    @ObservedObject var model: PairingModel
    @Binding var entry: PairEntry
    @State private var permission: CameraPermission?
    @State private var cameraFailure: String?

    var body: some View {
        Group {
            if let refusal = cameraFailure ?? permission?.refusal {
                ScrollView {
                    VStack(spacing: 16) {
                        Image(systemName: "camera.fill")
                            .font(.system(size: 40))
                            .foregroundStyle(PlatformPalette.chalkDim)
                            .accessibilityHidden(true)
                        Text(refusal)
                            .font(.body)
                            .foregroundStyle(PlatformPalette.chalk)
                            .multilineTextAlignment(.center)
                        PairButton("Paste a pairing link", prominent: true) { entry = .paste }
                        PairButton("Type the short code", prominent: false) { entry = .shortCode }
                        if permission == .denied, let url = URL(string: UIApplication.openSettingsURLString) {
                            PairButton("Open Settings", prominent: false) { UIApplication.shared.open(url) }
                        }
                    }
                    .padding(24)
                }
            } else if permission == .authorized {
                ZStack(alignment: .bottom) {
                    QRScannerView(
                        onCode: { text in model.submit(text: text) },
                        onFailure: { message in cameraFailure = message })
                    .ignoresSafeArea(edges: .bottom)
                    RoundedRectangle(cornerRadius: 16)
                        .stroke(PlatformPalette.crimsonBright, lineWidth: 2)
                        .frame(width: 240, height: 240)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .accessibilityHidden(true)
                    Text("Point the camera at the pairing code on your host.")
                        .font(.callout)
                        .foregroundStyle(PlatformPalette.chalk)
                        .multilineTextAlignment(.center)
                        .padding(12)
                        .background(PlatformPalette.ink.opacity(0.75), in: RoundedRectangle(cornerRadius: 10))
                        .padding(24)
                }
            } else {
                ProgressView()
                    .tint(PlatformPalette.crimsonBright)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .accessibilityLabel("Opening the camera")
            }
        }
        .task {
            if permission == nil { permission = await CameraPermission.request() }
        }
    }
}

/// 5.3 item 2: the same preview from pasted text (a link from another device or a password
/// manager). `PasteButton` reads the clipboard without the system's paste prompt.
struct PairPasteView: View {
    @ObservedObject var model: PairingModel

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Text("Paste the pairing link your host shows.")
                    .font(.body)
                    .foregroundStyle(PlatformPalette.chalkDim)
                TextEditor(text: $model.pasted)
                    .font(.system(.body, design: .monospaced))
                    .foregroundStyle(PlatformPalette.chalk)
                    .scrollContentBackground(.hidden)
                    .background(PlatformPalette.ink3, in: RoundedRectangle(cornerRadius: 10))
                    .frame(minHeight: 120)
                    .autocorrectionDisabled()
                    .textInputAutocapitalization(.never)
                    .accessibilityLabel("Pairing link")
                HStack {
                    PasteButton(payloadType: String.self) { strings in
                        Task { @MainActor in model.pasted = strings.first ?? "" }
                    }
                    .tint(PlatformPalette.ink4)
                    .labelStyle(.titleAndIcon)
                    .accessibilityLabel("Paste from the clipboard")
                    Spacer()
                }
                PairButton("Continue", prominent: true) { model.submitPasted() }
                    .disabled(model.pasted.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
            .padding(24)
        }
    }
}

/// 5.3 item 3, first half: the host's address and the 33-symbol code. "Check" dials the
/// address and returns the fingerprint; the proof is sent only after the comparison.
struct PairShortCodeView: View {
    @ObservedObject var model: PairingModel
    @FocusState private var focus: Field?

    private enum Field { case address, code }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text("Type the address and the short code your host shows. Your phone connects to the host, then shows a fingerprint. Nothing else is sent until you confirm it matches.")
                    .font(.body)
                    .foregroundStyle(PlatformPalette.chalkDim)

                VStack(alignment: .leading, spacing: 6) {
                    Text("Host address")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(PlatformPalette.chalk)
                    TextField("", text: $model.address,
                              prompt: Text("192.168.1.20:7443 or host.example").foregroundColor(PlatformPalette.chalkDim))
                        .keyboardType(.URL)
                        .textContentType(.URL)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .submitLabel(.next)
                        .focused($focus, equals: .address)
                        .onSubmit { focus = .code }
                        .pairField()
                        .accessibilityLabel("Host address")
                }

                VStack(alignment: .leading, spacing: 6) {
                    Text("Short code")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(PlatformPalette.chalk)
                    TextField("", text: $model.code,
                              prompt: Text("XXXXX-XXXXX-…").foregroundColor(PlatformPalette.chalkDim))
                        .font(.system(.body, design: .monospaced))
                        .keyboardType(.asciiCapable)
                        // A one-time secret: no AutoFill category (no content type), no
                        // autocorrection or capitalisation (typed in any case; upper-cased
                        // by `PairText.normalizedCode`).
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .submitLabel(.go)
                        .focused($focus, equals: .code)
                        .onSubmit { if model.canCheck { model.checkShortCode() } }
                        .pairField()
                        .accessibilityLabel("Short code")
                    let count = PairText.symbolCount(model.code)
                    Text("\(count) of \(PairText.shortCodeSymbols) symbols")
                        .font(.footnote)
                        .foregroundStyle(count == PairText.shortCodeSymbols ? PlatformPalette.chalk : PlatformPalette.chalkDim)
                }

                PairButton("Check", prominent: true) { model.checkShortCode() }
                    .disabled(!model.canCheck)
                    .accessibilityHint("Contacts the host and shows its fingerprint")
            }
            .padding(24)
        }
    }
}

private extension View {
    func pairField() -> some View {
        self
            .foregroundStyle(PlatformPalette.chalk)
            .padding(12)
            .frame(minHeight: 44)
            .background(PlatformPalette.ink3, in: RoundedRectangle(cornerRadius: 10))
            .overlay(RoundedRectangle(cornerRadius: 10).stroke(PlatformPalette.ink4, lineWidth: 1))
    }
}
