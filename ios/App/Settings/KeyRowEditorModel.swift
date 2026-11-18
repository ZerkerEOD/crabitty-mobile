import Foundation

/// The key row editor's list logic (mobile.md 5.5, 5.8: the key row is configurable). The
/// settings screen saves `items` into `Settings.keyRow`.
struct KeyRowEditorModel: Equatable {
    private(set) var items: [KeyRowItem]

    /// The longest custom text key (characters).
    static let maxTextLength = 8

    /// The default row of 5.5: Esc, Tab, Ctrl, Alt, arrows, `|`, `~`, `/`, `-`, Home, End,
    /// PgUp, PgDn, the F1 to F12 page, paste, hide keyboard.
    static let defaultRow: [KeyRowItem] = [
        .esc, .tab, .ctrl, .alt, .up, .down, .left, .right,
        .text(text: "|"), .text(text: "~"), .text(text: "/"), .text(text: "-"),
        .home, .end, .pageUp, .pageDown, .functionPage, .paste, .hideKeyboard,
    ]

    /// Keys with a fixed meaning, offered by "Add key".
    static let fixedKeys: [KeyRowItem] = [
        .esc, .tab, .ctrl, .alt, .up, .down, .left, .right,
        .home, .end, .pageUp, .pageDown, .functionPage, .paste, .hideKeyboard,
    ]

    init(items: [KeyRowItem]) {
        self.items = items
    }

    /// The fixed keys not in the row yet (each appears once).
    var addableKeys: [KeyRowItem] {
        Self.fixedKeys.filter { !items.contains($0) }
    }

    mutating func add(_ item: KeyRowItem) {
        if case .text = item {
            items.append(item)
        } else if !items.contains(item) {
            items.append(item)
        }
    }

    /// Adds a text key; false when the text is empty, too long or has control characters.
    @discardableResult
    mutating func addText(_ text: String) -> Bool {
        guard let valid = Self.validText(text) else { return false }
        items.append(.text(text: valid))
        return true
    }

    mutating func remove(atOffsets offsets: IndexSet) {
        for index in offsets.sorted(by: >) where items.indices.contains(index) {
            items.remove(at: index)
        }
    }

    mutating func move(fromOffsets source: IndexSet, toOffset destination: Int) {
        let moving = source.sorted().filter { items.indices.contains($0) }.map { items[$0] }
        var rest: [KeyRowItem] = []
        var insertAt = destination
        for (index, item) in items.enumerated() {
            if source.contains(index) {
                if index < destination { insertAt -= 1 }
            } else {
                rest.append(item)
            }
        }
        insertAt = min(max(insertAt, 0), rest.count)
        rest.insert(contentsOf: moving, at: insertAt)
        items = rest
    }

    mutating func restoreDefault() {
        items = Self.defaultRow
    }

    static func validText(_ text: String) -> String? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, trimmed.count <= maxTextLength else { return nil }
        guard !trimmed.unicodeScalars.contains(where: { $0.properties.generalCategory == .control }) else {
            return nil
        }
        return trimmed
    }
}

extension KeyRowItem {
    /// The key's name in the settings list, as VoiceOver speaks it (14.4).
    var editorName: String {
        switch self {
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
        case .functionPage: return "Function keys F1 to F12"
        case .paste: return "Paste"
        case .hideKeyboard: return "Hide keyboard"
        case .text(let text): return "Text “\(text)”"
        }
    }

    /// The key's face as the key row draws it.
    var editorFace: String {
        switch self {
        case .esc: return "Esc"
        case .tab: return "Tab"
        case .ctrl: return "Ctrl"
        case .alt: return "Alt"
        case .up: return "↑"
        case .down: return "↓"
        case .left: return "←"
        case .right: return "→"
        case .home: return "Home"
        case .end: return "End"
        case .pageUp: return "PgUp"
        case .pageDown: return "PgDn"
        case .functionPage: return "F1–F12"
        case .paste: return "Paste"
        case .hideKeyboard: return "⌨︎"
        case .text(let text): return text
        }
    }
}
