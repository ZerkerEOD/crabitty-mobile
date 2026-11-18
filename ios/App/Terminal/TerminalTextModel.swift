import UIKit

/// The minimal document behind `TerminalInputView`'s `UITextInput` (mobile.md 14.2).
///
/// A terminal has no editable document: committed text goes to the program at once. What
/// the input system needs a document for is composition (marked text) and the keyboard's
/// context. The document is therefore just the current marked text, a single line kept by
/// the view; offsets are UTF-16 units, as `NSRange` and UIKit count them.
struct TerminalMarkedText: Equatable {
    /// The text being composed; empty when nothing is.
    private(set) var text: String = ""
    /// The selection inside the marked text (the input method's cursor), UTF-16 units.
    private(set) var selection = NSRange(location: 0, length: 0)

    var isComposing: Bool { !text.isEmpty }
    var length: Int { text.utf16.count }

    /// `setMarkedText(_:selectedRange:)`.
    mutating func setMarked(_ marked: String?, selectedRange: NSRange) {
        text = marked ?? ""
        selection = clamp(selectedRange)
    }

    /// Ends composition; returns the text to commit.
    mutating func unmark() -> String {
        let out = text
        text = ""
        selection = NSRange(location: 0, length: 0)
        return out
    }

    mutating func select(_ range: NSRange) {
        selection = clamp(range)
    }

    /// Replaces a UTF-16 range of the marked text (`replace(_:withText:)` during
    /// composition, for example by dictation).
    mutating func replace(_ range: NSRange, with string: String) {
        let r = clamp(range)
        let ns = text as NSString
        text = ns.replacingCharacters(in: r, with: string)
        let caret = r.location + string.utf16.count
        selection = NSRange(location: caret, length: 0)
    }

    func substring(_ range: NSRange) -> String {
        let r = clamp(range)
        return (text as NSString).substring(with: r)
    }

    func clamp(_ offset: Int) -> Int { min(max(offset, 0), length) }

    func clamp(_ range: NSRange) -> NSRange {
        guard range.location != NSNotFound else { return NSRange(location: length, length: 0) }
        let lo = clamp(range.location)
        let hi = clamp(range.location + max(range.length, 0))
        return NSRange(location: lo, length: hi - lo)
    }

    /// The cursor for `TerminalSession.compose`: the selection's start counted in Unicode
    /// scalars (Rust `char`s), not UTF-16 units.
    var cursorInScalars: UInt32 {
        UInt32(Self.scalarCount(text, utf16Prefix: selection.location))
    }

    /// The number of Unicode scalars in the first `utf16Prefix` UTF-16 units of `s` (a
    /// prefix that ends inside a surrogate pair counts up to the pair's start).
    static func scalarCount(_ s: String, utf16Prefix: Int) -> Int {
        var units = 0
        var scalars = 0
        for scalar in s.unicodeScalars {
            let w = UTF16.width(scalar)
            if units + w > utf16Prefix { break }
            units += w
            scalars += 1
        }
        return scalars
    }
}

/// A position in the marked text (UTF-16 offset).
final class TerminalTextPosition: UITextPosition {
    let offset: Int
    init(_ offset: Int) { self.offset = offset }
}

/// A range in the marked text.
final class TerminalTextRange: UITextRange {
    let lower: TerminalTextPosition
    let upper: TerminalTextPosition

    init(_ lower: Int, _ upper: Int) {
        self.lower = TerminalTextPosition(min(lower, upper))
        self.upper = TerminalTextPosition(max(lower, upper))
    }

    convenience init(_ range: NSRange) {
        self.init(range.location, range.location + range.length)
    }

    override var start: UITextPosition { lower }
    override var end: UITextPosition { upper }
    override var isEmpty: Bool { lower.offset == upper.offset }

    var nsRange: NSRange { NSRange(location: lower.offset, length: upper.offset - lower.offset) }
}
