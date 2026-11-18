import Foundation

/// The extension's App Group and keychain access group, from its own Info.plist (whose values
/// come from Brand.xcconfig at build time, so no identifier is spelled in code).
struct ExtensionConfig {
    static let appGroupInfoKey = "PushAppGroup"
    static let keychainGroupInfoKey = "PushKeychainGroup"

    let appGroup: String
    /// Nil when the build did not expand it; the keychain query then searches every access
    /// group the extension holds, which is the shared one only (NotificationService.entitlements).
    let keychainGroup: String?

    static func load(from bundle: Bundle = .main) -> ExtensionConfig? {
        guard let group = PushSharedSettings.resolvedInfoValue(bundle.object(forInfoDictionaryKey: appGroupInfoKey)) else {
            return nil
        }
        return ExtensionConfig(
            appGroup: group,
            keychainGroup: PushSharedSettings.resolvedInfoValue(bundle.object(forInfoDictionaryKey: keychainGroupInfoKey))
        )
    }
}
