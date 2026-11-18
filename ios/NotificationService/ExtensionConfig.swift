import Foundation

/// The extension's App Group and keychain access group. Both come from the same sources as
/// the app's (iOS integration), so the two targets cannot disagree:
/// - App Group: `Brand.appGroup` (the app's `AppPaths` uses the same constant; the state
///   directory is `PushSharedSettings.stateDirectory(appGroup:)` in both).
/// - Keychain group: `KeychainAccessGroup.resolved` (App/Platform/Keys, compiled into this
///   target too): the Info.plist value `KeychainAccessGroup`, else a probe of the default
///   group, else nil (the query then searches every group the extension holds, which is the
///   shared one only, NotificationService.entitlements).
struct ExtensionConfig {
    let appGroup: String
    let keychainGroup: String?

    static func load() -> ExtensionConfig {
        ExtensionConfig(appGroup: Brand.appGroup, keychainGroup: KeychainAccessGroup.resolved)
    }
}
