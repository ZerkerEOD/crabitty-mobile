import Foundation
import UserNotifications

/// Notification Service Extension (mobile.md 8.3). Opens the relay's sealed payload with
/// `openPush` of MobilePush (`hermitty-mobile-push` only: the extension links neither the
/// core, wgpu nor rustls, 4.3 and 19.7) and rewrites the notification.
///
/// - Keys: `K_notify` from the shared keychain access group (`KeychainPushKeyStore`).
/// - State: `push.json` and `push-seen.json` in `<App Group>/state` (6.3); `openPush` writes
///   push-seen.json under its own lock file.
/// - Lock-screen details: the app's mirror of the setting in the App Group defaults (5.7).
/// - Failure, `Unreadable`, a missing configuration, or `serviceExtensionTimeWillExpire`: the
///   placeholder stays (the app's own localised `loc-key` string), and nothing sensitive is
///   shown. `Duplicate` and `Stale`: the placeholder, silently.
final class NotificationService: UNNotificationServiceExtension {
    private let lock = NSLock()
    private var gate: DeliveryGate<UNNotificationContent>?
    private var placeholder: UNNotificationContent?

    override func didReceive(
        _ request: UNNotificationRequest,
        withContentHandler contentHandler: @escaping (UNNotificationContent) -> Void
    ) {
        let original = request.content
        let placeholder = PushComposer.placeholder(from: original)
        let gate = DeliveryGate<UNNotificationContent>(contentHandler)
        lock.lock()
        self.gate = gate
        self.placeholder = placeholder
        lock.unlock()

        guard let config = ExtensionConfig.load(),
              let stateDir = PushSharedSettings.stateDirectory(appGroup: config.appGroup)
        else {
            gate.deliver(placeholder)
            return
        }
        let field = PushEnvelope.field(from: original.userInfo)
        let showDetails = PushSharedSettings.showDetails(defaults: UserDefaults(suiteName: config.appGroup))
        let store = KeychainPushKeyStore(accessGroup: config.keychainGroup)
        let statePath = stateDir.path(percentEncoded: false)

        // Off the calling thread, so the timeout callback can always deliver the placeholder.
        DispatchQueue.global(qos: .userInitiated).async {
            let pipeline = PushPipeline(
                decode: { decodeField(h: $0) },
                open: { payload in
                    OpenOutcome(openPush(stateDir: statePath, store: store, payload: payload, nowMs: PushClock.nowMs()))
                }
            )
            let composed = PushComposer.compose(pipeline.run(field: field), showDetails: showDetails)
            gate.deliver(PushComposer.content(composed, from: original))
        }
    }

    override func serviceExtensionTimeWillExpire() {
        lock.lock()
        let gate = self.gate
        let placeholder = self.placeholder
        lock.unlock()
        if let gate, let placeholder {
            gate.deliver(placeholder)
        }
    }
}
