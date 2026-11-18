import UIKit
import XCTest
@testable import App

/// Key mapping of the terminal screen (mobile.md 5.5, 14.2). Written, unrun (no Mac, O2).
final class TerminalKeyMappingTests: XCTestCase {
    private let none = Modifiers(shift: false, ctrl: false, alt: false, meta: false)
    private let ctrl = Modifiers(shift: false, ctrl: true, alt: false, meta: false)
    private let alt = Modifiers(shift: false, ctrl: false, alt: true, meta: false)

    // MARK: HID usages

    func testSpecialKeysMapFromHIDUsages() {
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x28), .enter)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x58), .enter)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x29), .escape)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x2A), .backspace)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x2B), .tab)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x2C), .space)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x49), .insert)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x4A), .home)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x4B), .pageUp)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x4C), .delete)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x4D), .end)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x4E), .pageDown)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x4F), .right)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x50), .left)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x51), .down)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x52), .up)
    }

    func testHIDUsagesMatchUIKitConstants() {
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: UIKeyboardHIDUsage.keyboardEscape.rawValue), .escape)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: UIKeyboardHIDUsage.keyboardUpArrow.rawValue), .up)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: UIKeyboardHIDUsage.keyboardDeleteForward.rawValue), .delete)
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: UIKeyboardHIDUsage.keyboardF1.rawValue), .f(n: 1))
        XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: UIKeyboardHIDUsage.keyboardF13.rawValue), .f(n: 13))
    }

    func testFunctionKeysCoverOneToTwentyFour() {
        for n in 1...12 {
            XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x3A + n - 1), .f(n: UInt8(n)))
        }
        for n in 13...24 {
            XCTAssertEqual(TerminalKeyMapping.keyCode(hidUsage: 0x68 + n - 13), .f(n: UInt8(n)))
        }
    }

    func testLettersHaveNoKeyCode() {
        XCTAssertNil(TerminalKeyMapping.keyCode(hidUsage: 0x04))   // a
        XCTAssertNil(TerminalKeyMapping.keyCode(hidUsage: 0x1E))   // 1
    }

    func testModifierFlags() {
        let m = TerminalKeyMapping.modifiers([.shift, .control, .alternate, .command, .alphaShift])
        XCTAssertEqual(m, Modifiers(shift: true, ctrl: true, alt: true, meta: true))
        XCTAssertEqual(TerminalKeyMapping.modifiers([.alphaShift, .numericPad]), none)
    }

    // MARK: Hardware actions

    func testPlainLetterIsLeftToTheSystem() {
        let a = TerminalKeyMapping.hardwareAction(hidUsage: 0x04, charactersIgnoringModifiers: "a", flags: [], composing: false)
        XCTAssertEqual(a, .system)
    }

    func testControlLetterIsAKey() {
        let a = TerminalKeyMapping.hardwareAction(hidUsage: 0x06, charactersIgnoringModifiers: "c", flags: .control, composing: false)
        XCTAssertEqual(a, .key(.character(text: "c"), ctrl))
    }

    func testAltLetterIsAKey() {
        let a = TerminalKeyMapping.hardwareAction(hidUsage: 0x05, charactersIgnoringModifiers: "b", flags: .alternate, composing: false)
        XCTAssertEqual(a, .key(.character(text: "b"), alt))
    }

    func testCommandIsTheSystems() {
        let a = TerminalKeyMapping.hardwareAction(hidUsage: 0x19, charactersIgnoringModifiers: "v", flags: .command, composing: false)
        XCTAssertEqual(a, .system)
        let arrow = TerminalKeyMapping.hardwareAction(hidUsage: 0x52, charactersIgnoringModifiers: "", flags: .command, composing: false)
        XCTAssertEqual(arrow, .system)
    }

    func testArrowsAndEscapeAreKeys() {
        let up = TerminalKeyMapping.hardwareAction(hidUsage: 0x52, charactersIgnoringModifiers: "", flags: .shift, composing: false)
        XCTAssertEqual(up, .key(.up, Modifiers(shift: true, ctrl: false, alt: false, meta: false)))
        let esc = TerminalKeyMapping.hardwareAction(hidUsage: 0x29, charactersIgnoringModifiers: "", flags: [], composing: false)
        XCTAssertEqual(esc, .key(.escape, none))
    }

    func testPlainSpaceIsTextAndControlSpaceIsAKey() {
        let plain = TerminalKeyMapping.hardwareAction(hidUsage: 0x2C, charactersIgnoringModifiers: " ", flags: [], composing: false)
        XCTAssertEqual(plain, .system)
        let c = TerminalKeyMapping.hardwareAction(hidUsage: 0x2C, charactersIgnoringModifiers: " ", flags: .control, composing: false)
        XCTAssertEqual(c, .key(.space, ctrl))
    }

    func testEverythingGoesToTheInputMethodWhileComposing() {
        let enter = TerminalKeyMapping.hardwareAction(hidUsage: 0x28, charactersIgnoringModifiers: "\r", flags: [], composing: true)
        XCTAssertEqual(enter, .system)
        let left = TerminalKeyMapping.hardwareAction(hidUsage: 0x50, charactersIgnoringModifiers: "", flags: [], composing: true)
        XCTAssertEqual(left, .system)
    }

    // MARK: Soft keyboard text

    func testReturnAndTabBecomeKeys() {
        XCTAssertEqual(TerminalKeyMapping.softActions(text: "\n", sticky: none), [.key(.enter, none)])
        XCTAssertEqual(TerminalKeyMapping.softActions(text: "\t", sticky: none), [.key(.tab, none)])
    }

    func testPlainTextStaysText() {
        XCTAssertEqual(TerminalKeyMapping.softActions(text: "ls -la", sticky: none), [.text("ls -la")])
        XCTAssertEqual(TerminalKeyMapping.softActions(text: "\u{00E9}", sticky: none), [.text("\u{00E9}")])
    }

    func testTextAroundReturnIsSplit() {
        XCTAssertEqual(
            TerminalKeyMapping.softActions(text: "ab\ncd", sticky: none),
            [.text("ab"), .key(.enter, none), .text("cd")]
        )
    }

    func testStickyControlTurnsOneCharacterIntoAKey() {
        XCTAssertEqual(TerminalKeyMapping.softActions(text: "c", sticky: ctrl), [.key(.character(text: "c"), ctrl)])
        XCTAssertEqual(TerminalKeyMapping.softActions(text: " ", sticky: ctrl), [.key(.space, ctrl)])
        XCTAssertEqual(TerminalKeyMapping.softActions(text: "\n", sticky: alt), [.key(.enter, alt)])
    }

    func testStickyModifierLeavesLongerTextAsText() {
        XCTAssertEqual(TerminalKeyMapping.softActions(text: "word", sticky: ctrl), [.text("word")])
    }

    // MARK: Key row

    func testDefaultRowMatchesTheSpec() {
        let row = TerminalKeyMapping.defaultKeyRow
        XCTAssertEqual(row.first, .esc)
        for item: KeyRowItem in [.esc, .tab, .ctrl, .alt, .up, .down, .left, .right, .home, .end,
                                 .pageUp, .pageDown, .functionPage, .paste, .hideKeyboard] {
            XCTAssertTrue(row.contains(item), "missing \(item)")
        }
        for text in ["|", "~", "/", "-"] {
            XCTAssertTrue(row.contains(.text(text: text)), "missing \(text)")
        }
    }

    func testKeyRowActions() {
        XCTAssertEqual(TerminalKeyMapping.action(for: .esc), .key(.escape))
        XCTAssertEqual(TerminalKeyMapping.action(for: .ctrl), .toggleCtrl)
        XCTAssertEqual(TerminalKeyMapping.action(for: .alt), .toggleAlt)
        XCTAssertEqual(TerminalKeyMapping.action(for: .pageDown), .key(.pageDown))
        XCTAssertEqual(TerminalKeyMapping.action(for: .paste), .paste)
        XCTAssertEqual(TerminalKeyMapping.action(for: .hideKeyboard), .hideKeyboard)
        XCTAssertEqual(TerminalKeyMapping.action(for: .text(text: "|")), .text("|"))
    }

    func testTextItemWithStickyModifierIsAKey() {
        XCTAssertEqual(TerminalKeyMapping.textItemKey("/", sticky: ctrl), .character(text: "/"))
        XCTAssertNil(TerminalKeyMapping.textItemKey("/", sticky: none))
        XCTAssertNil(TerminalKeyMapping.textItemKey("ab", sticky: ctrl))
    }

    func testEveryItemHasASpokenName() {
        for item in TerminalKeyMapping.defaultKeyRow {
            XCTAssertFalse(TerminalKeyMapping.accessibilityName(for: item).isEmpty)
            XCTAssertFalse(TerminalKeyMapping.title(for: item).isEmpty)
        }
        XCTAssertEqual(TerminalKeyMapping.accessibilityName(for: .ctrl), "Control")
        XCTAssertEqual(TerminalKeyMapping.accessibilityName(for: .esc), "Escape")
        XCTAssertEqual(TerminalKeyMapping.accessibilityName(for: .text(text: "~")), "Tilde")
    }

    func testFunctionPageIsF1ToF12() {
        XCTAssertEqual(TerminalKeyMapping.functionKeys.count, 12)
        XCTAssertEqual(TerminalKeyMapping.functionKeys.first, .f(n: 1))
        XCTAssertEqual(TerminalKeyMapping.functionKeys.last, .f(n: 12))
    }

    func testRepeatingKeys() {
        XCTAssertTrue(KeyRepeat.repeats(.up))
        XCTAssertTrue(KeyRepeat.repeats(.backspace))
        XCTAssertFalse(KeyRepeat.repeats(.escape))
        XCTAssertFalse(KeyRepeat.repeats(.enter))
    }

    // MARK: Sticky modifiers

    func testStickyTapArmsForOneKey() {
        var s = StickyModifier()
        s.tap(at: 10)
        XCTAssertEqual(s.state, .once)
        s.consume()
        XCTAssertEqual(s.state, .off)
    }

    func testStickyDoubleTapLocks() {
        var s = StickyModifier()
        s.tap(at: 10)
        s.tap(at: 10.2)
        XCTAssertEqual(s.state, .locked)
        s.consume()
        XCTAssertEqual(s.state, .locked, "a locked modifier stays for every key")
        s.tap(at: 20)
        XCTAssertEqual(s.state, .off)
    }

    func testStickySlowSecondTapReleases() {
        var s = StickyModifier()
        s.tap(at: 10)
        s.tap(at: 11)
        XCTAssertEqual(s.state, .off)
    }

    func testStickyModifiersApply() {
        var s = StickyModifiers()
        s.ctrl.tap(at: 1)
        XCTAssertEqual(s.current, ctrl)
        XCTAssertEqual(s.applied(to: Modifiers(shift: true, ctrl: false, alt: false, meta: false)),
                       Modifiers(shift: true, ctrl: true, alt: false, meta: false))
        s.consume()
        XCTAssertFalse(s.any)
    }

    // MARK: Hardware key de-duplication

    func testSecondDeliveryFromTheOtherPathIsDropped() {
        var d = HardwareKeyDeduper()
        XCTAssertTrue(d.shouldDeliver(.up, none, from: .presses, at: 1.0))
        XCTAssertFalse(d.shouldDeliver(.up, none, from: .keyCommand, at: 1.01))
        XCTAssertTrue(d.shouldDeliver(.up, none, from: .keyCommand, at: 1.02), "only one duplicate is dropped")
    }

    func testRepeatsFromTheSamePathPass() {
        var d = HardwareKeyDeduper()
        XCTAssertTrue(d.shouldDeliver(.up, none, from: .presses, at: 1.0))
        XCTAssertTrue(d.shouldDeliver(.up, none, from: .presses, at: 1.01))
    }

    func testLateDeliveryFromTheOtherPathPasses() {
        var d = HardwareKeyDeduper()
        XCTAssertTrue(d.shouldDeliver(.escape, none, from: .keyCommand, at: 1.0))
        XCTAssertTrue(d.shouldDeliver(.escape, none, from: .presses, at: 1.2))
    }

    // MARK: View-only sessions with a hardware keyboard

    private func viewOnly(_ usage: Int, _ chars: String = "", _ flags: UIKeyModifierFlags = []) -> TerminalKeyMapping.ViewOnlyKey {
        TerminalKeyMapping.viewOnlyKey(
            TerminalKeyMapping.hardwareAction(hidUsage: usage, charactersIgnoringModifiers: chars, flags: flags, composing: false))
    }

    func testViewOnlySwallowsTyping() {
        XCTAssertEqual(viewOnly(0x28), .swallow, "Return must not press a button of the top bar")
        XCTAssertEqual(viewOnly(0x29), .swallow, "Escape must not close the screen")
        XCTAssertEqual(viewOnly(0x2A), .swallow)
        XCTAssertEqual(viewOnly(0x3A), .swallow)
        XCTAssertEqual(viewOnly(0x06, "c", .control), .swallow)
    }

    func testViewOnlyArrowsScrollLocally() {
        XCTAssertEqual(viewOnly(0x52), .scrollLines(1))
        XCTAssertEqual(viewOnly(0x51), .scrollLines(-1))
        XCTAssertEqual(viewOnly(0x4B), .scrollPages(1))
        XCTAssertEqual(viewOnly(0x4E), .scrollPages(-1))
    }

    func testViewOnlyLeavesSystemKeysToTheSystem() {
        XCTAssertEqual(viewOnly(0x19, "v", .command), .system, "Command shortcuts still work")
        XCTAssertEqual(viewOnly(0x04, "a"), .system, "printable text reaches insertText, which drops it")
        XCTAssertEqual(viewOnly(0x2B), .system, "Tab moves the focus")
        XCTAssertEqual(viewOnly(0x50), .system)
    }
}
