import Foundation
import UIKit
import UniformTypeIdentifiers

/// What the About screen shows (mobile.md 5.8), built without views so it is tested.
struct AboutInfo: Equatable {
    let productName: String
    let appVersion: String
    let build: String
    let coreVersion: String?
    let creditLine: String
    let licence: String

    static let licenceName = "Apache License 2.0"
    static let noticesResource = "ThirdPartyNotices"

    static func current(coreVersion: String?, bundle: Bundle = .main) -> AboutInfo {
        AboutInfo(
            productName: Brand.productName,
            appVersion: AppPaths.appVersion(bundle: bundle),
            build: AppPaths.buildNumber(bundle: bundle),
            coreVersion: coreVersion,
            creditLine: Brand.creditLine,
            licence: licenceName
        )
    }

    /// The app's version from the bundle (`CFBundleShortVersionString`, the build number).
    var versionText: String {
        "Version \(appVersion) (\(build))"
    }

    /// The core library's version on a line of its own, only when it differs from the app's
    /// (one line when they are equal, the normal case of a release).
    var coreLine: String? {
        guard let coreVersion, coreVersion != appVersion else { return nil }
        return "Core \(coreVersion)"
    }

    /// "Copy diagnostics": the core's redacted text (versions, GPU backend, counts; no host
    /// names, addresses, keys or session names; owner spec 5.13) after the app's versions. Without
    /// the core, the app's versions only.
    static func diagnostics(info: AboutInfo, core: DiagnosticsCore?, osVersion: String) -> String {
        var lines = [
            "app \(info.appVersion) (\(info.build))",
            "ios \(osVersion)",
        ]
        if let coreVersion = info.coreVersion {
            lines.append("core \(coreVersion)")
        }
        if let core {
            lines.append(core.diagnostics())
        } else {
            lines.append("core not started")
        }
        return lines.joined(separator: "\n")
    }

    /// The third-party notices bundled with the app (`Resources/ThirdPartyNotices.txt`).
    static func notices(bundle: Bundle = .main) -> String {
        guard let url = bundle.url(forResource: noticesResource, withExtension: "txt"),
              let text = try? String(contentsOf: url, encoding: .utf8) else {
            return "The third-party notices are missing from this build."
        }
        return text
    }
}

enum AppClipboard {
    /// Copies text to this phone only (no Handoff or cloud clipboard), expiring after
    /// `expiry` when set (15.2 P4).
    @MainActor
    static func copy(_ text: String, expiry: TimeInterval?) {
        var options: [UIPasteboard.OptionsKey: Any] = [.localOnly: true]
        if let expiry {
            options[.expirationDate] = Date().addingTimeInterval(expiry)
        }
        UIPasteboard.general.setItems([[UTType.plainText.identifier: text]], options: options)
    }
}
