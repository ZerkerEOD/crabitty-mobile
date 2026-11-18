import SwiftUI

/// 5.3 item 1: the confirmation for a pairing URI: the daemon's name, its fingerprint, the
/// role offered, the routes, the expiry countdown, and "also joins theme sync" when the URI
/// carries `j`. Nothing is sent until "Pair" (15.2 P7).
struct PairPreviewView: View {
    let preview: PairPreview
    let now: () -> UInt64
    let onPair: () -> Void
    let onCancel: () -> Void

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { _ in
            let nowMs = now()
            let expired = PairText.isExpired(expiresMs: preview.expiresMs, nowMs: nowMs)
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text(preview.daemonName ?? "Unnamed host")
                        .font(.title2.weight(.semibold))
                        .foregroundStyle(PlatformPalette.chalk)
                        .accessibilityAddTraits(.isHeader)

                    if let fingerprint = preview.fingerprint {
                        PairRow(title: "Fingerprint") {
                            Text(fingerprint)
                                .font(.system(.body, design: .monospaced))
                                .foregroundStyle(PlatformPalette.chalk)
                                .accessibilityLabel(PairText.fingerprintGroups(fingerprint))
                        }
                    }
                    if let role = preview.role {
                        PairRow(title: "Access offered") {
                            Text(PairText.roleName(role)).foregroundStyle(PlatformPalette.chalk)
                        }
                    }
                    PairRow(title: "Routes") {
                        Text(PairText.routes(direct: preview.direct, hosted: preview.hosted))
                            .foregroundStyle(PlatformPalette.chalk)
                    }
                    if preview.joinsSync {
                        PairRow(title: "Theme sync") {
                            Text("Also joins theme sync").foregroundStyle(PlatformPalette.chalk)
                        }
                    }
                    if let expires = preview.expiresMs {
                        Text(PairText.expiry(expiresMs: expires, nowMs: nowMs))
                            .font(.footnote.monospacedDigit())
                            .foregroundStyle(expired ? PlatformPalette.crimsonBright : PlatformPalette.chalkDim)
                    }
                    Text("Check that the host shows the same name and fingerprint.")
                        .font(.footnote)
                        .foregroundStyle(PlatformPalette.chalkDim)

                    PairButton(expired ? "Expired" : "Pair", prominent: true, action: onPair)
                        .disabled(expired)
                    PairButton("Cancel", prominent: false, action: onCancel)
                }
                .padding(24)
            }
        }
    }
}

/// 5.3 item 3, second half (Phase 6 spec 7.6; 15.2 P8): the fingerprint the host presented,
/// large, with "Does the host show the same fingerprint?". Only "Same" sends the proof.
struct FingerprintCompareView: View {
    let attempt: ShortCodeAttempt
    let onSame: () -> Void
    let onDifferent: () -> Void

    var body: some View {
        ScrollView {
            VStack(spacing: 20) {
                Text("Does the host show the same fingerprint?")
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(PlatformPalette.chalk)
                    .multilineTextAlignment(.center)
                    .accessibilityAddTraits(.isHeader)
                Text(attempt.check.fingerprint)
                    .font(.system(.title2, design: .monospaced).weight(.semibold))
                    .foregroundStyle(PlatformPalette.chalk)
                    .multilineTextAlignment(.center)
                    .lineLimit(nil)
                    .minimumScaleFactor(0.6)
                    .padding(16)
                    .frame(maxWidth: .infinity)
                    .background(PlatformPalette.ink3, in: RoundedRectangle(cornerRadius: 12))
                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(PlatformPalette.crimsonDeep, lineWidth: 2))
                    .accessibilityLabel("Fingerprint: " + PairText.fingerprintGroups(attempt.check.fingerprint))
                if let name = PairText.hostName(attempt.check.daemonName, endpoint: attempt.endpoint) {
                    // The host's own name, when the check learnt one (unauthenticated text,
                    // sanitised by the core); the fingerprint above is what proves the host.
                    Text(name)
                        .font(.headline)
                        .foregroundStyle(PlatformPalette.chalk)
                        .multilineTextAlignment(.center)
                }
                Text("Address: \(attempt.endpoint)")
                    .font(.footnote)
                    .foregroundStyle(PlatformPalette.chalkDim)
                Text("Compare every character with what the host shows. Nothing else is sent until you confirm it matches.")
                    .font(.footnote)
                    .foregroundStyle(PlatformPalette.chalkDim)
                    .multilineTextAlignment(.center)
                PairButton("Same", prominent: true, action: onSame)
                    .accessibilityHint("Pairs this phone with the host")
                PairButton("Different", prominent: false, action: onDifferent)
                    .accessibilityHint("Stops without pairing")
            }
            .padding(24)
        }
    }
}

/// A titled row of the preview.
struct PairRow<Content: View>: View {
    let title: String
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title)
                .font(.subheadline)
                .foregroundStyle(PlatformPalette.chalkDim)
            content
        }
        .accessibilityElement(children: .combine)
    }
}
