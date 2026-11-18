import Foundation
import Security

/// The keychain access group the app shares with its Notification Service Extension
/// (mobile.md 6.1, 6.2, 15.2 P2): `<team prefix>.<BRAND_KEYCHAIN_GROUP>`, where the brand's
/// group is the app's own identifier (`ios/Brand.xcconfig`; equal to `Brand.appID`).
///
/// Resolution, first that works:
/// 1. the Info.plist value `KeychainAccessGroup`, which the build fills from
///    `$(AppIdentifierPrefix)$(BRAND_KEYCHAIN_GROUP)` (integration diff of IOSPLAT);
/// 2. a probe: the access group the keychain assigns to a new item by default (the first
///    entry of the `keychain-access-groups` entitlement, which is the shared group), whose
///    team prefix is joined with the brand's group;
/// 3. `nil`: the item goes to the default group (an unsigned simulator build has no team
///    prefix). Keys and values still work; only the extension cannot read them.
///
/// No dependency on the generated bindings, so the extension can compile this file too.
enum KeychainAccessGroup {
    /// The Info.plist key holding the fully expanded group.
    static let infoPlistKey = "KeychainAccessGroup"

    /// The brand's group without the team prefix.
    static let brandGroup = Brand.appID

    /// The group every keychain item and key of the app uses (resolved once, thread-safe).
    static let resolved: String? = resolve(
        infoValue: Bundle.main.object(forInfoDictionaryKey: infoPlistKey),
        probe: probeDefaultGroup
    )

    /// Pure resolution logic (tested): the Info.plist value when it is expanded, else the
    /// probe's group re-based on the brand group.
    static func resolve(infoValue: Any?, probe: () -> String?) -> String? {
        if let group = expandedInfoValue(infoValue) { return group }
        guard let probed = probe(), let prefix = teamPrefix(ofAccessGroup: probed) else { return nil }
        return shared(prefix: prefix)
    }

    /// The Info.plist value when it is a usable group: non-empty, fully expanded (no `$(`),
    /// and of the form `<prefix>.<group>`.
    static func expandedInfoValue(_ value: Any?) -> String? {
        guard let raw = value as? String else { return nil }
        let text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty, !text.contains("$("), !text.hasPrefix("."),
              teamPrefix(ofAccessGroup: text) != nil else { return nil }
        return text
    }

    /// The team prefix of an access group (`ABCDE12345.some.group` gives `ABCDE12345`):
    /// the part before the first dot, letters and digits only.
    static func teamPrefix(ofAccessGroup group: String) -> String? {
        guard let dot = group.firstIndex(of: ".") else { return nil }
        let prefix = group[group.startIndex..<dot]
        let rest = group[group.index(after: dot)...]
        guard !prefix.isEmpty, !rest.isEmpty,
              prefix.unicodeScalars.allSatisfy({ CharacterSet.alphanumerics.contains($0) && $0.isASCII })
        else { return nil }
        return String(prefix)
    }

    /// `<prefix>.<suffix>`.
    static func shared(prefix: String, suffix: String = brandGroup) -> String {
        prefix + "." + suffix
    }

    /// Adds (or finds) a throw-away item without an access group and reads back the group
    /// the keychain gave it, then deletes it. Holds no secret.
    static func probeDefaultGroup() -> String? {
        let base: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: Brand.appID + ".probe",
            kSecAttrAccount as String: "access-group",
        ]
        var add = base
        add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        add[kSecValueData as String] = Data()
        add[kSecReturnAttributes as String] = true
        var result: CFTypeRef?
        var status = SecItemAdd(add as CFDictionary, &result)
        if status == errSecDuplicateItem {
            var query = base
            query[kSecReturnAttributes as String] = true
            query[kSecMatchLimit as String] = kSecMatchLimitOne
            status = SecItemCopyMatching(query as CFDictionary, &result)
        }
        defer { SecItemDelete(base as CFDictionary) }
        guard status == errSecSuccess, let attributes = result as? [String: Any] else { return nil }
        return attributes[kSecAttrAccessGroup as String] as? String
    }
}
