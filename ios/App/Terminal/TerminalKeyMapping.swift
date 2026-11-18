import UIKit

/// Pure key mapping for the terminal screen (mobile.md 5.5, 14.2, 14.3).
///
/// Nothing here encodes bytes: every key goes to the core as a `KeyEvent` (the core's encoder
/// picks legacy, modifyOtherKeys or the Kitty protocol), and committed text goes to
/// `TerminalSession.text`. This file only decides which of the two a key becomes.
enum TerminalKeyMapping {

    // MARK: - Hardware keyboards (pressesBegan / pressesEnded)

    /// USB HID usage ids (`UIKeyboardHIDUsage` raw values are the HID usage ids of the
    /// keyboard page 0x07) for the keys that have a `KeyCode` of their own.
    static func keyCode(hidUsage usage: Int) -> KeyCode? {
        switch usage {
        case 0x28, 0x58: return .enter          // keyboardReturnOrEnter, keypadEnter
        case 0x29: return .escape               // keyboardEscape
        case 0x2A: return .backspace            // keyboardDeleteOrBackspace
        case 0x2B: return .tab                  // keyboardTab
        case 0x2C: return .space                // keyboardSpacebar
        case 0x3A...0x45: return .f(n: UInt8(usage - 0x3A + 1))    // F1 ... F12
        case 0x68...0x73: return .f(n: UInt8(usage - 0x68 + 13))   // F13 ... F24
        case 0x49: return .insert               // keyboardInsert
        case 0x4A: return .home                 // keyboardHome
        case 0x4B: return .pageUp               // keyboardPageUp
        case 0x4C: return .delete               // keyboardDeleteForward
        case 0x4D: return .end                  // keyboardEnd
        case 0x4E: return .pageDown             // keyboardPageDown
        case 0x4F: return .right                // keyboardRightArrow
        case 0x50: return .left                 // keyboardLeftArrow
        case 0x51: return .down                 // keyboardDownArrow
        case 0x52: return .up                   // keyboardUpArrow
        default: return nil
        }
    }

    /// Modifier flags of a hardware key to the interface's `Modifiers`. Caps Lock and the
    /// numeric pad flag are not modifiers for the encoder.
    static func modifiers(_ flags: UIKeyModifierFlags) -> Modifiers {
        Modifiers(
            shift: flags.contains(.shift),
            ctrl: flags.contains(.control),
            alt: flags.contains(.alternate),
            meta: flags.contains(.command)
        )
    }

    /// What one hardware key press becomes.
    enum HardwareAction: Equatable {
        /// Sent to the core with `TerminalSession.key`.
        case key(KeyCode, Modifiers)
        /// Left to UIKit: printable text reaches `insertText` (so a hardware keyboard with an
        /// input method still composes), and Command shortcuts reach the key commands.
        case system
    }

    /// Decides what a hardware key press is.
    /// - Command combinations are the system's (copy, paste, select all, app shortcuts).
    /// - Keys with a `KeyCode` of their own are keys (Space only with Control or Alt, so
    ///   plain spaces stay in the text path and do not break a composition).
    /// - Control or Alt with a character is a key with that character (Ctrl+C, Alt+B).
    /// - Everything else is text for `insertText`.
    /// While text is being composed (marked text), every key is left to the input method,
    /// which needs Return, the arrows and Backspace to pick and edit candidates.
    static func hardwareAction(
        hidUsage: Int,
        charactersIgnoringModifiers: String,
        flags: UIKeyModifierFlags,
        composing: Bool
    ) -> HardwareAction {
        let mods = modifiers(flags)
        if mods.meta || composing { return .system }
        if let code = keyCode(hidUsage: hidUsage) {
            if code == .space && !(mods.ctrl || mods.alt) { return .system }
            return .key(code, mods)
        }
        if (mods.ctrl || mods.alt), let ch = charactersIgnoringModifiers.first {
            return .key(.character(text: String(ch)), mods)
        }
        return .system
    }

    // MARK: - View-only sessions with a hardware keyboard

    /// What a hardware key does in a view-only session. The terminal stays the first
    /// responder there (without a soft keyboard), so typing is swallowed here instead of
    /// reaching the screen around it (Return or Space pressing a focused button, Escape
    /// closing something).
    enum ViewOnlyKey: Equatable {
        /// Scroll the local history by lines (positive: towards older output).
        case scrollLines(Int)
        /// Scroll the local history by screens (positive: towards older output).
        case scrollPages(Int)
        /// Left to UIKit: Command shortcuts (copy, select all, app shortcuts), focus moves
        /// (Tab, left and right arrows). Printable text that reaches `insertText` is dropped
        /// there (view only).
        case system
        /// Typing (Return, Escape, Backspace, Delete, Home, End, function keys, Control or
        /// Alt combinations): taken and not sent.
        case swallow
    }

    static func viewOnlyKey(_ action: HardwareAction) -> ViewOnlyKey {
        switch action {
        case .system:
            return .system
        case .key(let code, _):
            switch code {
            case .up: return .scrollLines(1)
            case .down: return .scrollLines(-1)
            case .pageUp: return .scrollPages(1)
            case .pageDown: return .scrollPages(-1)
            case .left, .right, .tab: return .system
            default: return .swallow
            }
        }
    }

    // MARK: - The soft keyboard (UIKeyInput.insertText)

    /// What text from the soft keyboard (or a hardware key left to the system) becomes.
    enum SoftAction: Equatable {
        case key(KeyCode, Modifiers)
        case text(String)
    }

    /// Return and Tab are keys; with a sticky Control or Alt from the key row, a single
    /// character is a key with that modifier; any other text is committed text.
    static func softActions(text: String, sticky: Modifiers) -> [SoftAction] {
        let none = Modifiers(shift: false, ctrl: false, alt: false, meta: false)
        let hasSticky = sticky.ctrl || sticky.alt
        var out: [SoftAction] = []
        var pending = ""
        func flush() {
            if !pending.isEmpty { out.append(.text(pending)); pending = "" }
        }
        for ch in text {
            switch ch {
            case "\n", "\r", "\r\n":
                flush()
                out.append(.key(.enter, hasSticky ? sticky : none))
            case "\t":
                flush()
                out.append(.key(.tab, hasSticky ? sticky : none))
            case " " where hasSticky:
                flush()
                out.append(.key(.space, sticky))
            default:
                if hasSticky && text.count == 1 {
                    out.append(.key(.character(text: String(ch)), sticky))
                } else {
                    pending.append(ch)
                }
            }
        }
        flush()
        return out
    }

    // MARK: - The key row (inputAccessoryView)

    /// The key row of mobile.md 5.5, used when the settings carry none.
    static let defaultKeyRow: [KeyRowItem] = [
        .esc, .tab, .ctrl, .alt, .up, .down, .left, .right,
        .text(text: "|"), .text(text: "~"), .text(text: "/"), .text(text: "-"),
        .home, .end, .pageUp, .pageDown, .functionPage, .paste, .hideKeyboard,
    ]

    /// What tapping a key row item does.
    enum KeyRowAction: Equatable {
        case key(KeyCode)
        case text(String)
        case toggleCtrl
        case toggleAlt
        case functionPage
        case paste
        case hideKeyboard
    }

    static func action(for item: KeyRowItem) -> KeyRowAction {
        switch item {
        case .esc: return .key(.escape)
        case .tab: return .key(.tab)
        case .ctrl: return .toggleCtrl
        case .alt: return .toggleAlt
        case .up: return .key(.up)
        case .down: return .key(.down)
        case .left: return .key(.left)
        case .right: return .key(.right)
        case .home: return .key(.home)
        case .end: return .key(.end)
        case .pageUp: return .key(.pageUp)
        case .pageDown: return .key(.pageDown)
        case .functionPage: return .functionPage
        case .paste: return .paste
        case .hideKeyboard: return .hideKeyboard
        case .text(let text): return .text(text)
        }
    }

    /// The key a text item of the key row sends with a sticky modifier, or nil when the
    /// text is sent as text (no modifier, or more than one character).
    static func textItemKey(_ text: String, sticky: Modifiers) -> KeyCode? {
        guard sticky.ctrl || sticky.alt, text.count == 1 else { return nil }
        return .character(text: text)
    }

    /// The label drawn on a key row button.
    static func title(for item: KeyRowItem) -> String {
        switch item {
        case .esc: return "Esc"
        case .tab: return "Tab"
        case .ctrl: return "Ctrl"
        case .alt: return "Alt"
        case .up: return "\u{2191}"
        case .down: return "\u{2193}"
        case .left: return "\u{2190}"
        case .right: return "\u{2192}"
        case .home: return "Home"
        case .end: return "End"
        case .pageUp: return "PgUp"
        case .pageDown: return "PgDn"
        case .functionPage: return "Fn"
        case .paste: return "Paste"
        case .hideKeyboard: return "\u{2328}\u{FE0E}\u{2193}"
        case .text(let text): return text
        }
    }

    /// The spoken name of a key row button (mobile.md 14.4).
    static func accessibilityName(for item: KeyRowItem) -> String {
        switch item {
        case .esc: return "Escape"
        case .tab: return "Tab"
        case .ctrl: return "Control"
        case .alt: return "Alt"
        case .up: return "Up arrow"
        case .down: return "Down arrow"
        case .left: return "Left arrow"
        case .right: return "Right arrow"
        case .home: return "Home"
        case .end: return "End"
        case .pageUp: return "Page up"
        case .pageDown: return "Page down"
        case .functionPage: return "Function keys"
        case .paste: return "Paste"
        case .hideKeyboard: return "Hide keyboard"
        case .text(let text): return spokenName(ofText: text)
        }
    }

    /// Spoken names for the punctuation the default row carries.
    static func spokenName(ofText text: String) -> String {
        switch text {
        case "|": return "Vertical bar"
        case "~": return "Tilde"
        case "/": return "Slash"
        case "-": return "Hyphen"
        case "\\": return "Backslash"
        case "_": return "Underscore"
        case "`": return "Backtick"
        default: return text
        }
    }

    /// The function key page: F1 to F12.
    static let functionKeys: [KeyCode] = (1...12).map { .f(n: UInt8($0)) }
}

// MARK: - Sticky modifiers of the key row

/// Ctrl and Alt on the key row (mobile.md 5.5): a tap arms the modifier for the next key
/// only; a second tap within `doubleTapWindow` locks it; a tap on a locked or armed modifier
/// (after the window) releases it. Pure state; time is passed in.
struct StickyModifier: Equatable {
    enum State: Equatable { case off, once, locked }

    static let doubleTapWindow: TimeInterval = 0.35

    private(set) var state: State = .off
    private var lastTap: TimeInterval = -.infinity

    var isActive: Bool { state != .off }

    mutating func tap(at time: TimeInterval) {
        switch state {
        case .off:
            state = .once
        case .once:
            state = (time - lastTap) <= Self.doubleTapWindow ? .locked : .off
        case .locked:
            state = .off
        }
        lastTap = time
    }

    /// A key was sent with this modifier: a one-shot modifier is used up.
    mutating func consume() {
        if state == .once { state = .off }
    }

    mutating func reset() {
        state = .off
        lastTap = -.infinity
    }
}

/// The two sticky modifiers together.
struct StickyModifiers: Equatable {
    var ctrl = StickyModifier()
    var alt = StickyModifier()

    var current: Modifiers {
        Modifiers(shift: false, ctrl: ctrl.isActive, alt: alt.isActive, meta: false)
    }

    var any: Bool { ctrl.isActive || alt.isActive }

    /// Merges the sticky state into the modifiers of a key.
    func applied(to mods: Modifiers) -> Modifiers {
        Modifiers(
            shift: mods.shift,
            ctrl: mods.ctrl || ctrl.isActive,
            alt: mods.alt || alt.isActive,
            meta: mods.meta
        )
    }

    mutating func consume() {
        ctrl.consume()
        alt.consume()
    }

    mutating func reset() {
        ctrl.reset()
        alt.reset()
    }
}

// MARK: - Hardware key de-duplication

/// Esc and the arrows are registered as `UIKeyCommand`s as well (14.2: "where pressesBegan
/// does not see them"). When both paths see the same press, the second delivery within
/// `window` is dropped. Pure; time is passed in.
struct HardwareKeyDeduper {
    enum Source: Equatable { case presses, keyCommand }

    static let window: TimeInterval = 0.05

    private var last: (code: KeyCode, mods: Modifiers, source: Source, time: TimeInterval)?

    mutating func shouldDeliver(_ code: KeyCode, _ mods: Modifiers, from source: Source, at time: TimeInterval) -> Bool {
        if let l = last, l.code == code, l.mods == mods, l.source != source, time - l.time <= Self.window {
            last = nil
            return false
        }
        last = (code, mods, source, time)
        return true
    }
}

// MARK: - Key repeat for hardware keys

/// UIKit sends one `pressesBegan` per press and no repeats; held keys repeat with this
/// schedule until `pressesEnded` (keys taken by the terminal only; text repeats through the
/// system).
enum KeyRepeat {
    static let initialDelay: TimeInterval = 0.40
    static let interval: TimeInterval = 0.05

    /// Keys that repeat while held: not Escape, not Enter, not modifiers-only chords.
    static func repeats(_ code: KeyCode) -> Bool {
        switch code {
        case .escape, .enter, .tab, .insert: return false
        default: return true
        }
    }
}
