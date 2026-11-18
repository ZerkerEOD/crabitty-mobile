import Foundation

/// Pure helpers of the settings screen (mobile.md 5.8), tested without a core.
enum SettingsText {
    /// The device name sent at pairing (5.3 item 5): no control characters, trimmed, at most
    /// 64 bytes of UTF-8, cut on a character boundary.
    static let maxDeviceNameBytes = 64

    static func sanitizedDeviceName(_ text: String) -> String {
        let cleaned = String(String.UnicodeScalarView(
            text.unicodeScalars.filter { $0.properties.generalCategory != .control }
        )).trimmingCharacters(in: .whitespacesAndNewlines)
        var result = ""
        var bytes = 0
        for character in cleaned {
            let size = String(character).utf8.count
            if bytes + size > maxDeviceNameBytes { break }
            result.append(character)
            bytes += size
        }
        return result.trimmingCharacters(in: .whitespaces)
    }

    /// App lock timeouts (5.8): immediately, 1, 5 or 15 minutes in the background.
    static let lockTimeouts: [UInt32] = [0, 60, 300, 900]

    static func lockTimeoutText(_ seconds: UInt32) -> String {
        switch seconds {
        case 0: return "Immediately"
        case 60: return "After 1 minute"
        default:
            if seconds % 60 == 0 { return "After \(seconds / 60) minutes" }
            return "After \(seconds) seconds"
        }
    }

    /// Font size bounds of the terminal (5.5: 6 to 32 pt).
    static let fontSizeRange: ClosedRange<Float> = 6...32

    static func clampedFontSize(_ size: Float) -> Float {
        min(max(size.rounded(), fontSizeRange.lowerBound), fontSizeRange.upperBound)
    }

    static func hardwareText(_ level: HardwareLevel) -> String {
        switch level {
        case .strongBox: return "Stored in StrongBox"
        case .tee: return "Stored in the phone's secure hardware"
        case .secureEnclave: return "Stored in the Secure Enclave"
        case .software: return "Stored in software, not in secure hardware"
        }
    }

    /// Where the device key lives. Before a key exists (`hasKey == false`) nothing is claimed:
    /// the core reports where it would be created. `nil`: not known, nothing is shown (as on
    /// Android).
    static func keyStorageText(_ level: HardwareLevel, hasKey: Bool?) -> String? {
        guard let hasKey else { return nil }
        if !hasKey { return "No key yet" }
        return hardwareText(level)
    }

    static func osc52Text(_ policy: Osc52Policy) -> String {
        switch policy {
        case .ask: return "Ask"
        case .allow: return "Allow"
        case .never: return "Never"
        }
    }

    static func syncStatusText(_ info: SyncInfo, now: Date = Date()) -> String {
        if let error = info.error, !error.isEmpty {
            return error
        }
        guard info.joined else { return "Not joined" }
        let themes = info.themes == 1 ? "1 theme" : "\(info.themes) themes"
        if let last = info.lastRoundMs {
            return "Joined · \(themes) · synced \(TimeText.relative(ms: last, now: now))"
        }
        return "Joined · \(themes) · not synced yet"
    }

    /// A pasted relay or sync URL: trimmed; nil when empty. The core checks it (`Invalid`).
    static func enteredURL(_ text: String) -> String? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }
}
