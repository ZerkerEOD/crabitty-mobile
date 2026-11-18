import Foundation
import UserNotifications

/// What the notification shows, decided from the opened push and the lock-screen setting
/// (mobile.md 5.7, 8.3, 15.2 P5 and P14).
struct ComposedNotification: Equatable {
    enum Text: Equatable {
        /// The relay's `loc-key` placeholder, which is the app's own localised string; never
        /// relay text (P14).
        case placeholder
        case details(title: String, subtitle: String, body: String)
    }

    var text: Text
    /// Delivered without sound or banner (`.passive`): duplicates and stale events.
    var silent: Bool
    var threadIdentifier: String?
    var link: PushDeepLink?
}

enum PushComposer {
    /// The category whose `hiddenPreviewsBodyPlaceholder` is the placeholder string, so the
    /// system's "Show Previews" setting hides details on the lock screen too (the app
    /// registers it: `PushCoordinator.registerCategories`).
    static let categoryIdentifier = "push.event"
    static let maxTextLength = 256

    /// - `notification` with details allowed: host name, session name, the kind as a sentence
    ///   and the rule's title (never command or output text, which the payload does not carry).
    ///   For `plugin:agents/*` kinds `session` is the agent session id (`<agent>:<id>`, 11.3),
    ///   not a name: it is not shown (it still reaches the deep link).
    /// - `notification` without details (the default): the placeholder stays; the thread and
    ///   the deep link are still set so a tap opens the right place.
    /// - `duplicate`, `stale`: the placeholder, delivered silently.
    /// - `unreadable`: the placeholder unchanged.
    static func compose(_ outcome: OpenOutcome, showDetails: Bool) -> ComposedNotification {
        switch outcome {
        case let .notification(fields):
            let text: ComposedNotification.Text
            if showDetails {
                let headline = clean(fields.headline)
                let title = clean(fields.title)
                let body: String
                if title.isEmpty {
                    body = headline
                } else if headline.isEmpty {
                    body = title
                } else {
                    body = headline + ": " + title
                }
                text = .details(
                    title: clean(fields.hostName),
                    subtitle: fields.kind.hasPrefix(PushDeepLink.agentsKindPrefix) ? "" : clean(fields.session ?? ""),
                    body: body
                )
            } else {
                text = .placeholder
            }
            return ComposedNotification(
                text: text,
                silent: false,
                threadIdentifier: threadIdentifier(for: fields),
                link: PushDeepLink(fields: fields)
            )
        case .duplicate, .stale:
            return ComposedNotification(text: .placeholder, silent: true, threadIdentifier: nil, link: nil)
        case .unreadable:
            return ComposedNotification(text: .placeholder, silent: false, threadIdentifier: nil, link: nil)
        }
    }

    /// The collapse id when it is plain hex (8.3), otherwise the host id; both are opaque.
    static func threadIdentifier(for fields: PushFields) -> String? {
        if let collapse = fields.collapse, isHex(collapse), collapse.utf8.count <= 128 {
            return collapse
        }
        return PushDeepLink.isHostID(fields.host) ? fields.host : nil
    }

    /// The content delivered when time runs out or nothing could be opened: the original
    /// placeholder without the sealed `h` (and without anything else from the relay).
    static func placeholder(from original: UNNotificationContent) -> UNNotificationContent {
        content(ComposedNotification(text: .placeholder, silent: false, threadIdentifier: nil, link: nil),
                from: original)
    }

    static func content(_ composed: ComposedNotification, from original: UNNotificationContent) -> UNNotificationContent {
        let content = (original.mutableCopy() as? UNMutableNotificationContent) ?? UNMutableNotificationContent()
        apply(composed, to: content)
        return content
    }

    static func apply(_ composed: ComposedNotification, to content: UNMutableNotificationContent) {
        if case let .details(title, subtitle, body) = composed.text {
            // An empty field keeps the placeholder's text rather than showing nothing.
            if !title.isEmpty { content.title = title }
            content.subtitle = subtitle
            if !body.isEmpty { content.body = body }
        }
        if composed.silent {
            content.sound = nil
            content.interruptionLevel = .passive
        }
        if let thread = composed.threadIdentifier {
            content.threadIdentifier = thread
        }
        content.categoryIdentifier = categoryIdentifier
        // Replaces the relay's dictionary: the ciphertext is not stored with the notification.
        content.userInfo = composed.link?.userInfo ?? [:]
    }

    /// Text from the core is sanitised already (11.1); this is a second, cheap bound: control
    /// and bidirectional-override characters are dropped, runs of white space become one
    /// space, and the result is cut at `maxTextLength` characters.
    static func clean(_ text: String) -> String {
        var out = ""
        var pendingSpace = false
        var count = 0
        for scalar in text.unicodeScalars {
            if scalar.properties.generalCategory == .control || isBidiControl(scalar) {
                if scalar == "\n" || scalar == "\t" || scalar == "\r" { pendingSpace = !out.isEmpty }
                continue
            }
            if scalar.properties.isWhitespace {
                pendingSpace = !out.isEmpty
                continue
            }
            if pendingSpace {
                out.unicodeScalars.append(" ")
                pendingSpace = false
            }
            out.unicodeScalars.append(scalar)
            count += 1
            if count >= maxTextLength * 4 { break }
        }
        if out.count > maxTextLength {
            out = String(out.prefix(maxTextLength - 1)) + "\u{2026}"
        }
        return out
    }

    private static func isBidiControl(_ scalar: Unicode.Scalar) -> Bool {
        switch scalar.value {
        case 0x200E, 0x200F, 0x061C, 0x202A...0x202E, 0x2066...0x2069:
            return true
        default:
            return false
        }
    }

    private static func isHex(_ value: String) -> Bool {
        !value.isEmpty && value.utf8.allSatisfy { byte in
            (UInt8(ascii: "0")...UInt8(ascii: "9")).contains(byte)
                || (UInt8(ascii: "a")...UInt8(ascii: "f")).contains(byte)
                || (UInt8(ascii: "A")...UInt8(ascii: "F")).contains(byte)
        }
    }
}
