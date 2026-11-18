import Foundation

/// `PushKeyStore` of MobilePush (11.3) over the shared keychain access group. It reads with
/// `KeychainItems` (App/Platform/Keys, compiled into this target), the very type the app's
/// `KeychainStore` writes with, so the item layout is identical by construction (6.2): class
/// generic password, `kSecAttrService` = service, `kSecAttrAccount` = name, the value as
/// UTF-8, `AfterFirstUnlockThisDeviceOnly` (readable while the phone is locked after the first
/// unlock), the shared access group. Read-only; values are never logged.
final class KeychainPushKeyStore: PushKeyStore, @unchecked Sendable {
    private let items: KeychainItems

    init(accessGroup: String?) {
        self.items = KeychainItems(accessGroup: accessGroup)
    }

    func get(service: String, name: String) -> String? {
        guard let data = try? items.read(service: service, name: name) else { return nil }
        return String(data: data, encoding: .utf8)
    }
}
