import Foundation

/// The `PlatformKeyStore` foreign trait (mobile.md 6.2, 11.2) over keychain generic-password
/// items in the shared access group. Values are UTF-8 strings; the core never logs them and
/// neither does this class. Called on core threads; the keychain functions are thread-safe.
final class KeychainStore: PlatformKeyStore, @unchecked Sendable {
    private let items: KeychainItems

    init(items: KeychainItems = KeychainItems()) {
        self.items = items
    }

    func get(service: String, name: String) throws -> String? {
        let data: Data?
        do { data = try items.read(service: service, name: name) } catch let failure as KeychainFailure {
            throw PlatformErrors.from(failure)
        }
        guard let data else { return nil }
        guard let text = String(data: data, encoding: .utf8) else {
            throw PlatformError.Failed(message: "keychain read: the stored value is not text")
        }
        return text
    }

    func set(service: String, name: String, value: String) throws {
        do { try items.write(service: service, name: name, value: Data(value.utf8)) } catch let failure as KeychainFailure {
            throw PlatformErrors.from(failure)
        }
    }

    func delete(service: String, name: String) throws {
        do { try items.remove(service: service, name: name) } catch let failure as KeychainFailure {
            throw PlatformErrors.from(failure)
        }
    }

    func purge(service: String) throws -> UInt32 {
        do { return try items.removeAll(service: service) } catch let failure as KeychainFailure {
            throw PlatformErrors.from(failure)
        }
    }
}
