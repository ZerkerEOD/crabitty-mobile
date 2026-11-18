import SwiftUI

/// A pending permission request (5.6): the tool and its input summary; "Allow" and "Deny" only
/// when this device may decide (section 9), otherwise a read-only card that says why.
struct PermissionCardView: View {
    let request: PermissionRequest
    /// The agent session's title, when the card is shown outside its transcript.
    let sessionTitle: String?
    let mayDecide: Bool
    let deciding: Bool
    let role: DeviceRole?
    let onDecide: (Bool) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: "exclamationmark.shield")
                    .foregroundStyle(AgentsPalette.crimsonBright)
                    .accessibilityHidden(true)
                Text("Permission request")
                    .font(.headline)
                    .foregroundStyle(AgentsPalette.chalk)
            }
            if let sessionTitle, !sessionTitle.isEmpty {
                Text(verbatim: sessionTitle)
                    .font(.subheadline)
                    .foregroundStyle(AgentsPalette.chalkDim)
                    .lineLimit(2)
            }
            Text(verbatim: request.tool)
                .font(.body.monospaced().weight(.semibold))
                .foregroundStyle(AgentsPalette.chalk)
                .textSelection(.enabled)
            if !request.inputSummary.isEmpty {
                Text(verbatim: request.inputSummary)
                    .font(.callout.monospaced())
                    .foregroundStyle(AgentsPalette.chalkDim)
                    .lineLimit(8)
                    .textSelection(.enabled)
            }
            if mayDecide {
                HStack(spacing: 12) {
                    Button {
                        onDecide(false)
                    } label: {
                        Text("Deny")
                            .font(.body.weight(.semibold))
                            .frame(maxWidth: .infinity, minHeight: agentsMinTouch)
                    }
                    .buttonStyle(.bordered)
                    .tint(AgentsPalette.chalk)
                    .accessibilityLabel("Deny \(request.tool)")

                    Button {
                        onDecide(true)
                    } label: {
                        Text("Allow")
                            .font(.body.weight(.semibold))
                            .frame(maxWidth: .infinity, minHeight: agentsMinTouch)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(AgentsPalette.crimson)
                    .accessibilityLabel("Allow \(request.tool)")
                }
                .disabled(deciding)
                if deciding {
                    HStack(spacing: 8) {
                        ProgressView().tint(AgentsPalette.chalkDim)
                        Text("Sending the answer")
                            .font(.footnote)
                            .foregroundStyle(AgentsPalette.chalkDim)
                    }
                    .accessibilityElement(children: .combine)
                }
            } else {
                VStack(alignment: .leading, spacing: 4) {
                    Text(AgentsText.approvalsNeedAdmin)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(AgentsPalette.chalk)
                    Text(AgentsText.adminExplanation(role: role))
                        .font(.footnote)
                        .foregroundStyle(AgentsPalette.chalkDim)
                }
                .accessibilityElement(children: .combine)
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 12).fill(AgentsPalette.ink2)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 12).stroke(AgentsPalette.crimsonDeep, lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Permission request for \(request.tool)")
    }
}
