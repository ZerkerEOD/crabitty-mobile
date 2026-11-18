import Foundation
import Security

/// `PushKeyStore` of MobilePush (11.3) over the shared keychain access group: the
/// generic-password items the app's `PlatformKeyStore` writes (6.2: service = `service`,
/// account = `name`, the value as UTF-8, `AfterFirstUnlockThisDeviceOnly`, so they are
/// readable while the phone is locked after the first unlock). Read-only; values are never
/// logged.
final class KeychainPushKeyStore: PushKeyStore {
    private let accessGroup: String?

    init(accessGroup: String?) {
        self.accessGroup = accessGroup
    }

    func get(service: String, name: String) -> String? {
        var query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: name,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        if let accessGroup {
            query[kSecAttrAccessGroup as String] = accessGroup
        }
        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        guard status == errSecSuccess, let data = result as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }
}
