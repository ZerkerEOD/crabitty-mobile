import Foundation
import Security

/// A keychain call that did not succeed: the call's name and its `OSStatus`. Never carries a
/// value, a service's secret or a name that could hold one.
struct KeychainFailure: Error, Equatable {
    let operation: String
    let status: OSStatus
}

/// Generic-password items of the key store (mobile.md 6.2): class `kSecClassGenericPassword`,
/// `kSecAttrService` = service, `kSecAttrAccount` = name, accessible after the first unlock
/// on this device only (the extension opens pushes while the phone is locked after the first
/// unlock; `ThisDeviceOnly` keeps them out of backups and device migration), in the shared
/// access group.
///
/// Free of the generated bindings so the Notification Service Extension can compile it for
/// its read-only `PushKeyStore` (IOSPUSH); the app's adapter is `KeychainStore`.
struct KeychainItems {
    /// The access group (`KeychainAccessGroup.resolved`), or nil for the default group.
    let accessGroup: String?

    init(accessGroup: String? = KeychainAccessGroup.resolved) {
        self.accessGroup = accessGroup
    }

    /// The query naming one item, or every item of `service` when `name` is nil (tested).
    func query(service: String, name: String?) -> [String: Any] {
        var query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
        ]
        if let name { query[kSecAttrAccount as String] = name }
        if let accessGroup { query[kSecAttrAccessGroup as String] = accessGroup }
        return query
    }

    /// The attributes of a new item (tested).
    func newItem(service: String, name: String, value: Data) -> [String: Any] {
        var item = query(service: service, name: name)
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        item[kSecValueData as String] = value
        return item
    }

    /// The value, or nil when there is none.
    func read(service: String, name: String) throws -> Data? {
        var query = query(service: service, name: name)
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        switch status {
        case errSecSuccess:
            guard let data = result as? Data else {
                throw KeychainFailure(operation: "read", status: errSecDecode)
            }
            return data
        case errSecItemNotFound:
            return nil
        default:
            throw KeychainFailure(operation: "read", status: status)
        }
    }

    /// Stores `value`, replacing an existing one (and refreshing its accessibility).
    func write(service: String, name: String, value: Data) throws {
        let status = SecItemAdd(newItem(service: service, name: name, value: value) as CFDictionary, nil)
        if status == errSecSuccess { return }
        guard status == errSecDuplicateItem else {
            throw KeychainFailure(operation: "write", status: status)
        }
        let changes: [String: Any] = [
            kSecValueData as String: value,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        let updated = SecItemUpdate(query(service: service, name: name) as CFDictionary,
                                    changes as CFDictionary)
        guard updated == errSecSuccess else {
            throw KeychainFailure(operation: "update", status: updated)
        }
    }

    /// Removes one item; absent is not an error.
    func remove(service: String, name: String) throws {
        let status = SecItemDelete(query(service: service, name: name) as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else {
            throw KeychainFailure(operation: "delete", status: status)
        }
    }

    /// Removes every item of `service`; returns how many there were.
    func removeAll(service: String) throws -> UInt32 {
        var count = query(service: service, name: nil)
        count[kSecReturnAttributes as String] = true
        count[kSecMatchLimit as String] = kSecMatchLimitAll
        var result: CFTypeRef?
        let found = SecItemCopyMatching(count as CFDictionary, &result)
        let n: Int
        switch found {
        case errSecSuccess: n = (result as? [[String: Any]])?.count ?? 0
        case errSecItemNotFound: return 0
        default: throw KeychainFailure(operation: "list", status: found)
        }
        // On iOS, SecItemDelete removes every generic-password item matching the query.
        let status = SecItemDelete(query(service: service, name: nil) as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else {
            throw KeychainFailure(operation: "delete", status: status)
        }
        return UInt32(clamping: n)
    }
}
