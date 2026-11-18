import SwiftUI

/// The only file of IOSAPP that names the screens and platform objects of the other iOS
/// packages (mobile.md 23.2). Integrated with the names the neighbours built:
/// - IOSPLAT (`Platform/Keys`, `Platform/Trust`): `DeviceKeySigner()`, `KeychainStore()`,
///   `SecTrustVerifier()`; (`Platform/Lock`) `AppLock` with `.appLockGate(_:)`, owned by
///   `AppModel`; (`Pair`) `PairFlowView(route:core:onFinished:)`.
/// - IOSTERM (`Terminal`): `TerminalScreen(core:host:target:)` with the interface's
///   `AttachTarget`; `CoreLifecycleBridge` (installed by `AppModel`).
/// - IOSAGENTS (`Agents`): `AgentsScreen(host:source:)` over `CoreAgentsSource(core:)`;
///   deep links through `AgentsDeepLinkInbox` (posted by `PushCoordinator`).
/// - IOSPUSH (`Platform/Push`): `PushAppDelegate` (subclassed by `AppDelegate`),
///   `PushCoordinator` (core, settings switch, taps).
///
/// Screens that need the core show the core's status while it starts or when it failed.
@MainActor
enum Seams {
    /// The platform objects `MobileCore` is built with. Each `init` is non-throwing and safe
    /// off the main thread (the core is built on a background task).
    nonisolated static func makePlatform() -> (signer: PlatformSigner, store: PlatformKeyStore, trust: PlatformTrust) {
        (DeviceKeySigner(), KeychainStore(), SecTrustVerifier())
    }

    @ViewBuilder
    static func pair(route: Route, core: MobileCore?, status: AppModel.CoreStatus, router: AppRouter) -> some View {
        if let core {
            PairFlowView(route: route, core: core) { host in
                if let host {
                    // Paired (again): a "no longer paired" mark for this host is gone.
                    AppModel.shared.pairedAgain(host: host.id)
                    router.pairingFinished(host: host.id)
                } else {
                    // A sync join, or "Done" without a pairing.
                    router.back()
                }
            }
        } else {
            CoreUnavailableView(status: status)
        }
    }

    @ViewBuilder
    static func terminal(host: String, target: AttachTarget, core: MobileCore?, status: AppModel.CoreStatus) -> some View {
        if let core {
            TerminalScreen(core: core, host: host, target: target)
        } else {
            CoreUnavailableView(status: status)
        }
    }

    @ViewBuilder
    static func agents(host: String, core: MobileCore?, status: AppModel.CoreStatus) -> some View {
        if let core {
            AgentsScreen(host: host, source: CoreAgentsSource(core: core))
        } else {
            CoreUnavailableView(status: status)
        }
    }
}

/// A pushed screen whose core is not there (still starting, or failed to start).
struct CoreUnavailableView: View {
    let status: AppModel.CoreStatus

    var body: some View {
        Form {
            Section {
                CoreStatusBanner(status: status).appRow()
            }
        }
        .appScreen()
    }
}
