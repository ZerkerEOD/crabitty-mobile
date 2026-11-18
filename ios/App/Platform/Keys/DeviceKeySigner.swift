import CryptoKit
import Foundation
import Security

/// The `PlatformSigner` foreign trait (mobile.md 6.1, 11.2): one P-256 key per alias (the core
/// uses `device-identity`), created in the Secure Enclave when the phone has one, otherwise as
/// a keychain key (simulator, or a device without an enclave), and reported as such through
/// `hardwareLevel`. The private key never leaves the keychain.
///
/// - Accessibility: after the first unlock, this device only (`ThisDeviceOnly`: not in
///   backups, not migrated; a restored phone pairs again, 6.3). No user presence is required:
///   the key signs in the background for ticket renewal and push registration; the app lock
///   guards the UI (15.2).
/// - Shared access group: the app and its extension (6.1).
/// - Called on core threads; creation is serialised so two callers cannot make two keys.
final class DeviceKeySigner: PlatformSigner, @unchecked Sendable {
    private let accessGroup: String?
    private let enclaveAvailable: Bool
    private let lock = NSLock()

    /// The alias the core uses for the device key (mobile.md 6.1).
    static let identityAlias = "device-identity"

    init(accessGroup: String? = KeychainAccessGroup.resolved,
         enclaveAvailable: Bool = SecureEnclave.isAvailable) {
        self.accessGroup = accessGroup
        self.enclaveAvailable = enclaveAvailable
    }

    // MARK: PlatformSigner

    func ensureKey(alias: String) throws -> Data {
        lock.lock()
        defer { lock.unlock() }
        let key = try existingKey(alias: alias) ?? createKey(alias: alias)
        return try publicPoint(of: key)
    }

    func sign(alias: String, message: Data) throws -> Data {
        guard let key = try lockedExistingKey(alias: alias) else {
            throw PlatformError.unavailable("signing: no key \(alias)")
        }
        let algorithm = SecKeyAlgorithm.ecdsaSignatureMessageX962SHA256
        guard SecKeyIsAlgorithmSupported(key, .sign, algorithm) else {
            throw PlatformError.failed("signing: the key does not support ECDSA with SHA-256")
        }
        var error: Unmanaged<CFError>?
        guard let signature = SecKeyCreateSignature(key, algorithm, message as CFData, &error) as Data? else {
            throw PlatformErrors.from(error, operation: "signing")
        }
        // DER (X9.62) as the interface expects; refused if the platform ever returned
        // anything else, rather than handing the core bytes it would misread.
        guard KeyFormats.isDERECDSASignature(signature) else {
            throw PlatformError.failed("signing: unexpected signature format")
        }
        return signature
    }

    func deleteKey(alias: String) throws {
        lock.lock()
        defer { lock.unlock() }
        let status = SecItemDelete(Self.keyQuery(tag: Self.tag(alias), accessGroup: accessGroup) as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else {
            throw PlatformErrors.from(status, operation: "deleting the device key")
        }
    }

    /// Whether a key exists for `alias`; nothing is created (the settings screen's "Key
    /// storage" says "No key yet" before the first pairing). A failed lookup counts as none.
    func hasKey(alias: String) -> Bool {
        (try? lockedExistingKey(alias: alias)) != nil
    }

    func hardwareLevel(alias: String) -> HardwareLevel {
        var query = Self.keyQuery(tag: Self.tag(alias), accessGroup: accessGroup)
        query[kSecReturnAttributes as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess,
              let attributes = result as? [String: Any] else {
            // No key yet: where it would be created.
            return enclaveAvailable ? .secureEnclave : .software
        }
        return Self.level(tokenID: attributes[kSecAttrTokenID as String] as? String)
    }

    // MARK: Pure helpers (tested)

    /// The application tag of an alias, namespaced by the app identifier.
    static func tag(_ alias: String) -> Data {
        Data((Brand.appID + ".key." + alias).utf8)
    }

    /// The query for the private key of `tag`.
    static func keyQuery(tag: Data, accessGroup: String?) -> [String: Any] {
        var query: [String: Any] = [
            kSecClass as String: kSecClassKey,
            kSecAttrKeyClass as String: kSecAttrKeyClassPrivate,
            kSecAttrKeyType as String: kSecAttrKeyTypeECSECPrimeRandom,
            kSecAttrApplicationTag as String: tag,
        ]
        if let accessGroup { query[kSecAttrAccessGroup as String] = accessGroup }
        return query
    }

    /// The `SecKeyCreateRandomKey` attributes: P-256, permanent, in the access group, in the
    /// Secure Enclave when `enclave` is true.
    static func creationAttributes(tag: Data, label: String, accessGroup: String?,
                                   access: SecAccessControl, enclave: Bool) -> [String: Any] {
        let privateAttributes: [String: Any] = [
            kSecAttrIsPermanent as String: true,
            kSecAttrApplicationTag as String: tag,
            kSecAttrLabel as String: label,
            kSecAttrAccessControl as String: access,
        ]
        var attributes: [String: Any] = [
            kSecAttrKeyType as String: kSecAttrKeyTypeECSECPrimeRandom,
            kSecAttrKeySizeInBits as String: 256,
            kSecPrivateKeyAttrs as String: privateAttributes,
        ]
        if enclave { attributes[kSecAttrTokenID as String] = kSecAttrTokenIDSecureEnclave }
        if let accessGroup { attributes[kSecAttrAccessGroup as String] = accessGroup }
        return attributes
    }

    /// The level reported for a stored key's token id.
    static func level(tokenID: String?) -> HardwareLevel {
        tokenID == (kSecAttrTokenIDSecureEnclave as String) ? .secureEnclave : .software
    }

    // MARK: Keychain

    private func lockedExistingKey(alias: String) throws -> SecKey? {
        lock.lock()
        defer { lock.unlock() }
        return try existingKey(alias: alias)
    }

    private func existingKey(alias: String) throws -> SecKey? {
        var query = Self.keyQuery(tag: Self.tag(alias), accessGroup: accessGroup)
        query[kSecReturnRef as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        switch status {
        case errSecSuccess:
            guard let result, CFGetTypeID(result) == SecKeyGetTypeID() else {
                throw PlatformError.failed("device key lookup returned no key")
            }
            return (result as! SecKey) // the type id is checked above
        case errSecItemNotFound:
            return nil
        default:
            throw PlatformErrors.from(status, operation: "device key lookup")
        }
    }

    private func createKey(alias: String) throws -> SecKey {
        // Secure Enclave keys take `.privateKeyUsage`; a keychain key takes no flag (the
        // accessibility class is all it needs).
        let flags: SecAccessControlCreateFlags = enclaveAvailable ? .privateKeyUsage : []
        var error: Unmanaged<CFError>?
        guard let access = SecAccessControlCreateWithFlags(
            kCFAllocatorDefault, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly, flags, &error
        ) else {
            throw PlatformErrors.from(error, operation: "device key protection settings")
        }
        let attributes = Self.creationAttributes(
            tag: Self.tag(alias), label: alias, accessGroup: accessGroup,
            access: access, enclave: enclaveAvailable
        )
        guard let key = SecKeyCreateRandomKey(attributes as CFDictionary, &error) else {
            throw PlatformErrors.from(error, operation: "creating the device key")
        }
        return key
    }

    private func publicPoint(of key: SecKey) throws -> Data {
        guard let publicKey = SecKeyCopyPublicKey(key) else {
            throw PlatformError.failed("device key has no public key")
        }
        var error: Unmanaged<CFError>?
        guard let point = SecKeyCopyExternalRepresentation(publicKey, &error) as Data? else {
            throw PlatformErrors.from(error, operation: "reading the device public key")
        }
        guard KeyFormats.isUncompressedP256Point(point) else {
            throw PlatformError.failed("device public key is not an uncompressed P-256 point")
        }
        return point
    }
}
