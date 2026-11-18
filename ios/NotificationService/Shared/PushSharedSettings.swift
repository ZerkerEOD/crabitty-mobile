import Foundation

/// What the app and the extension share outside the key store (mobile.md 6.3, 8.3).
enum PushSharedSettings {
    /// A mirror of `Settings.lockscreen_details` (5.8), written by
    /// the app (`PushCoordinator`) into the App Group's defaults, read by the extension. Not a
    /// secret. Missing means off, the default.
    static let lockscreenDetailsKey = "push.lockscreen-details"

    /// Folder name of the core's state directory inside the App Group container.
    static let stateFolder = "state"

    /// `<state>` of 6.3: `<App Group container>/state`. The app passes this path as
    /// `CoreConfig.stateDir`; the extension passes it to `openPush`. Nil without the App Group
    /// entitlement.
    static func stateDirectory(appGroup: String, fileManager: FileManager = .default) -> URL? {
        fileManager.containerURL(forSecurityApplicationGroupIdentifier: appGroup)?
            .appendingPathComponent(stateFolder, isDirectory: true)
    }

    /// Creates the state directory if needed and marks it excluded from backups (6.3). For the
    /// app only; the extension never creates it.
    static func prepareStateDirectory(appGroup: String, fileManager: FileManager = .default) throws -> URL? {
        guard var url = stateDirectory(appGroup: appGroup, fileManager: fileManager) else { return nil }
        try fileManager.createDirectory(at: url, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try url.setResourceValues(values)
        return url
    }

    static func showDetails(defaults: UserDefaults?) -> Bool {
        defaults?.bool(forKey: lockscreenDetailsKey) ?? false
    }

    static func setShowDetails(_ on: Bool, defaults: UserDefaults?) {
        defaults?.set(on, forKey: lockscreenDetailsKey)
    }

    /// An Info.plist value after build-setting expansion: nil when it is missing, empty, or
    /// still holds an unexpanded `$(...)`.
    static func resolvedInfoValue(_ value: Any?) -> String? {
        guard let text = value as? String else { return nil }
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, !trimmed.contains("$(") else { return nil }
        return trimmed
    }
}

/// Hands a value to a handler exactly once, from whichever thread gets there first: the
/// extension's result or `serviceExtensionTimeWillExpire` with the placeholder.
final class DeliveryGate<Value>: @unchecked Sendable {
    private let lock = NSLock()
    private var handler: ((Value) -> Void)?

    init(_ handler: @escaping (Value) -> Void) {
        self.handler = handler
    }

    /// True when this call delivered; false when something was delivered before.
    @discardableResult
    func deliver(_ value: Value) -> Bool {
        lock.lock()
        let handler = self.handler
        self.handler = nil
        lock.unlock()
        guard let handler else { return false }
        handler(value)
        return true
    }

    var isDelivered: Bool {
        lock.lock()
        defer { lock.unlock() }
        return handler == nil
    }
}
