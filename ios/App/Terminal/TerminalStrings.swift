import Foundation

/// Every sentence the terminal screen shows (mobile.md 5.5). Plain text only: strings from the
/// core are already sanitised (11.1) and are shown as text, never as markup. No product name
/// here (the brand constants carry it) and none of the words section 16 bans.
enum TerminalStrings {

    // MARK: Connection state (the thin top bar)

    static func state(_ state: ConnState, secondsLeft: Int?) -> String {
        switch state {
        case .connecting:
            return "Connecting\u{2026}"
        case .live(let route):
            switch route {
            case .direct: return "Live, direct"
            case .hosted: return "Live, hosted"
            }
        case .reconnecting(let attempt, _):
            let left = secondsLeft ?? 0
            if left > 0 {
                return "Reconnecting in \(left) s (attempt \(attempt))"
            }
            return "Reconnecting\u{2026} (attempt \(attempt))"
        case .paused:
            return "Paused"
        case .detached:
            return "Detached"
        case .ended(let reason):
            // The bar is short; the overlay gives the reason (`endedText`).
            return HostRevoked.matches(reason) ? notPaired : ended
        }
    }

    static let ended = "Session ended"
    static let notPaired = "Not paired"
    static let keyChanged = "Key changed"

    /// The overlay's sentence for an ended session: the core's reason as a sentence ("the
    /// session ended" -> "The session ended."), or that sentence when there is none.
    static func endedText(_ reason: String) -> String {
        if HostRevoked.matches(reason) { return revoked }
        let shown = UserMessage.asSentence(reason)
        return shown.isEmpty ? "The session ended." : shown
    }

    /// The host no longer knows this device: no "Reconnect" (it would be refused again).
    static let revoked = "This phone is no longer paired with this host. Go back to pair again or to remove the host."

    /// Whether the state is one where input reaches the program.
    static func isLive(_ state: ConnState) -> Bool {
        if case .live = state { return true }
        return false
    }

    static let viewOnly = "View only"
    static let viewOnlyDetail = "This device can watch this session but not type into it."

    // MARK: Errors (CoreError to a plain sentence)

    /// The sentence for an error from the core. Messages the core carries are its own plain
    /// fragments (5.3 item 4; refusals use fixed texts, 8.2), shown as sentences; the rest get
    /// ours. A host that no longer knows this device gets `revoked`.
    static func message(for error: Error) -> String {
        guard let core = error as? CoreError else {
            // Not the core's error (a platform failure): the app's shared sentences.
            return UserMessage.text(for: error)
        }
        if HostRevoked.isRevokedError(core) { return revoked }
        switch core {
        case .Invalid(let message),
             .Unreachable(let message),
             .Refused(let message),
             .Expired(let message),
             .Exists(let message),
             .Limited(let message):
            let shown = UserMessage.asSentence(message)
            return shown.isEmpty ? fallback(core) : shown
        case .Platform(let message), .Storage(let message), .Internal(let message):
            let shown = UserMessage.asSentence(message)
            return shown.isEmpty ? fallback(core) : shown
        case .KeyChanged:
            return fallback(core)
        case .ReadOnly:
            return fallback(core)
        case .NotPaired:
            return fallback(core)
        case .NotImplemented:
            return fallback(core)
        }
    }

    static func fallback(_ error: CoreError) -> String {
        switch error {
        case .Invalid: return "That input is not valid."
        case .Unreachable: return "The host cannot be reached."
        case .Refused: return "The host refused the request."
        case .KeyChanged: return "The host's identity changed. Forget it and pair again."
        case .Expired: return "Access to this host expired."
        case .Exists: return "This host is already paired with another identity. Forget it first."
        case .Limited: return "Too many attempts. Wait a moment and try again."
        case .ReadOnly: return "This session is view only."
        case .NotPaired: return revoked
        case .Platform: return "The phone could not complete the request."
        case .Storage: return "The app's saved data could not be read or written."
        case .NotImplemented: return "This is not available yet."
        case .Internal: return "Something went wrong. Try again."
        }
    }

    // MARK: Paste, links, clipboard, prompts

    static func pasteLinesTitle(_ lines: UInt32) -> String {
        lines == 1 ? "Paste 1 line?" : "Paste \(lines) lines?"
    }
    static let pasteLinesDetail = "The text contains line breaks, so each line may run as a command."
    static let pasteAction = "Paste"
    static let cancel = "Cancel"
    static let close = "Close"
    static let nothingToPaste = "The clipboard has no text."

    static let linkTitle = "Link"
    static let linkOpen = "Open"
    static let linkCopy = "Copy"
    static let linkNotOpenable = "Links of this kind can be copied but not opened."

    static let clipboardTitle = "Copy to clipboard?"
    static let clipboardDetail = "The program in this session wants to put text on the clipboard."
    static let allow = "Allow"
    static let deny = "Deny"

    static let promptDecline = "Decline"

    // MARK: Edit menu, search, picker

    static let copy = "Copy"
    static let selectAll = "Select All"
    static let search = "Search"
    static let searchPlaceholder = "Search history"
    static let searchPrevious = "Previous match"
    static let searchNext = "Next match"
    static let searchClose = "Close search"

    static func searchCount(_ s: SearchState) -> String {
        if s.matches == 0 { return s.complete ? "No matches" : "Searching\u{2026}" }
        let more = s.complete ? "" : "+"
        return "\(s.current) of \(s.matches)\(more)"
    }

    static let panes = "Tabs and panes"
    static func tabTitle(_ tab: TabSummary) -> String {
        tab.title.isEmpty ? "Tab \(tab.index + 1)" : tab.title
    }
    static func paneTitle(_ pane: PaneSummary) -> String {
        let name = pane.title.isEmpty ? "Pane" : pane.title
        let size = "\(pane.cols)\u{00D7}\(pane.rows)"
        return pane.exited ? "\(name), \(size), exited" : "\(name), \(size)"
    }

    // MARK: Toolbar and accessibility

    static let terminalLabel = "Terminal"
    static let showKeyboard = "Show keyboard"
    static let fullKeyboardOn = "Use full keyboard"
    static let fullKeyboardOff = "Use ASCII keyboard"
    static let readOutputOn = "Read new output"
    static let readOutputOff = "Stop reading new output"
    static let more = "More"
    static let selectionStartHandle = "Selection start"
    static let selectionEndHandle = "Selection end"
    static let reattach = "Reconnect"
    static let back = "Back"
    static let copiedAnnouncement = "Copied"
}
