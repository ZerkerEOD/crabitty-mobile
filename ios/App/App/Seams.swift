import SwiftUI

/// The only file of IOSAPP that names types of the other iOS packages (mobile.md 23.2). If a
/// neighbour chose another name, the fix is here and nowhere else.
///
/// Contract (each neighbour provides exactly these, in its own directory):
/// - IOSPLAT (`Platform/Keys`, `Platform/Trust`): `EnclaveSigner()`: `PlatformSigner`,
///   `KeychainKeyStore()`: `PlatformKeyStore`, `SystemTrust()`: `PlatformTrust`, each with a
///   non-throwing `init()` that is safe off the main thread.
/// - IOSPLAT (`Platform/Lock`): `AppLockGate<Content: View>` with
///   `init(@ViewBuilder content: () -> Content)` (the closure is called inside `init`), a view
///   that wraps the whole app and covers it while the app lock (5.8) is engaged. It reads
///   `AppModel` from the environment (`core?.settings().appLock`, `appLockAfterS`).
/// - IOSPLAT (`Pair`): `PairScanScreen()`, `PairPasteScreen()`, `PairShortCodeScreen()`. On
///   success they call `router.pairingFinished(host:)` (`AppRouter` from the environment).
/// - IOSTERM (`Terminal`): `TerminalScreen(host: String, target: AttachTarget)`; `target` is
///   `.existing(id:)` for `Route.terminal` and `.new(name:)` for `Route.newSession`.
/// - IOSAGENTS (`Agents`): `AgentsScreen(host: String)`.
/// - IOSPUSH (`Platform/Push`): `PushModule()`, a class conforming to `AppModule`.
///
/// Every screen gets `AppModel` (with `core: MobileCore?`, `nil` until the core started or
/// when it failed to start) and `AppRouter` as environment objects.
@MainActor
enum Seams {
    /// The platform objects `MobileCore` is built with.
    nonisolated static func makePlatform() -> (signer: PlatformSigner, store: PlatformKeyStore, trust: PlatformTrust) {
        (EnclaveSigner(), KeychainKeyStore(), SystemTrust())
    }

    /// The app-level participants of the other packages, called at launch, at core start, on
    /// phase changes and with the APNs callbacks (`AppModule`).
    static func modules() -> [AppModule] {
        [PushModule()]
    }

    /// Wraps the whole app in the app lock.
    static func lockGate<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        AppLockGate(content: content)
    }

    static func pairScan() -> some View { PairScanScreen() }
    static func pairPaste() -> some View { PairPasteScreen() }
    static func pairShortCode() -> some View { PairShortCodeScreen() }

    static func terminal(host: String, target: AttachTarget) -> some View {
        TerminalScreen(host: host, target: target)
    }

    static func agents(host: String) -> some View { AgentsScreen(host: host) }
}
