import Foundation
import UIKit

/// Where the core keeps its files (mobile.md 6.3) and the `CoreConfig` it starts with.
///
/// The state directory is `<App Group container>/state`, built by
/// `PushSharedSettings.prepareStateDirectory(appGroup: Brand.appGroup)`: the Notification
/// Service Extension opens pushes with `openPush(stateDir:)` on
/// `PushSharedSettings.stateDirectory(appGroup: Brand.appGroup)`, the same function and the
/// same constant, so the two paths cannot differ. It is excluded from backups (6.3: a restored
/// phone is a new device). Without the App Group (an unsigned build, owner item O1) the app
/// falls back to its own Application Support directory, and pushes cannot be opened by the
/// extension.
enum AppPaths {
    static func stateDirectory(fileManager: FileManager = .default) throws -> URL {
        if let shared = try PushSharedSettings.prepareStateDirectory(appGroup: Brand.appGroup, fileManager: fileManager) {
            return shared
        }
        let base = try fileManager.url(for: .applicationSupportDirectory, in: .userDomainMask,
                                       appropriateFor: nil, create: true)
        var dir = base.appendingPathComponent(PushSharedSettings.stateFolder, isDirectory: true)
        try fileManager.createDirectory(at: dir, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try dir.setResourceValues(values)
        return dir
    }

    static func cacheDirectory(fileManager: FileManager = .default) throws -> URL {
        let caches = try fileManager.url(for: .cachesDirectory, in: .userDomainMask,
                                         appropriateFor: nil, create: true)
        let dir = caches.appendingPathComponent("core", isDirectory: true)
        try fileManager.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    /// The bundled fonts (`assets/fonts`, copied as the folder `fonts` by project.yml).
    static func fontsDirectory(bundle: Bundle = .main) -> URL {
        (bundle.resourceURL ?? bundle.bundleURL).appendingPathComponent("fonts", isDirectory: true)
    }

    static func appVersion(bundle: Bundle = .main) -> String {
        bundle.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"
    }

    static func buildNumber(bundle: Bundle = .main) -> String {
        bundle.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "0"
    }

    /// The phone's model name ("iPhone"); the user's label from settings replaces it (5.3
    /// item 5). `UIDevice.name` is not used: since iOS 16 it needs an entitlement.
    @MainActor
    static func defaultDeviceName() -> String {
        UIDevice.current.model
    }

    static func coreConfig(deviceName: String) throws -> CoreConfig {
        CoreConfig(
            stateDir: try stateDirectory().path,
            cacheDir: try cacheDirectory().path,
            fontsDir: fontsDirectory().path,
            platform: .ios,
            deviceName: deviceName,
            appVersion: appVersion()
        )
    }
}
