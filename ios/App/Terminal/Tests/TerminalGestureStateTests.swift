import CoreGraphics
import Foundation
import XCTest
@testable import App

/// Gesture arithmetic, the text model, strings and small filters of the terminal screen.
/// Written, unrun (no Mac, O2).
final class TerminalGestureStateTests: XCTestCase {

    // MARK: Font size

    func testFontSizeIsClampedAndSnapped() {
        XCTAssertEqual(TerminalGestureState.clampFontSize(2), 6)
        XCTAssertEqual(TerminalGestureState.clampFontSize(40), 32)
        XCTAssertEqual(TerminalGestureState.clampFontSize(12.2), 12)
        XCTAssertEqual(TerminalGestureState.clampFontSize(12.3), 12.5)
        XCTAssertEqual(TerminalGestureState.clampFontSize(.nan), 12)
    }

    func testPinchReportsOnlyChanges() {
        var g = TerminalGestureState()
        g.pinchBegan(currentSize: 12)
        XCTAssertNil(g.pinchChanged(scale: 1.01), "less than a half-point step")
        XCTAssertEqual(g.pinchChanged(scale: 1.5), 18)
        XCTAssertNil(g.pinchChanged(scale: 1.5))
        XCTAssertEqual(g.pinchChanged(scale: 10), 32)
        XCTAssertEqual(g.pinchEnded(), 32)
        XCTAssertNil(g.pinchBase)
    }

    func testPinchBackToTheStartPersistsNothing() {
        var g = TerminalGestureState()
        g.pinchBegan(currentSize: 12)
        _ = g.pinchChanged(scale: 1.5)
        _ = g.pinchChanged(scale: 1.0)
        XCTAssertNil(g.pinchEnded())
    }

    func testPinchWithoutBeginIsIgnored() {
        var g = TerminalGestureState()
        XCTAssertNil(g.pinchChanged(scale: 2))
        XCTAssertNil(g.pinchEnded())
    }

    // MARK: Scrolling

    func testPanScrollsByDeltaInPixels() {
        var g = TerminalGestureState()
        g.panBegan()
        XCTAssertEqual(g.panChanged(translationY: 10, scale: 3), 30)
        XCTAssertEqual(g.panChanged(translationY: 15, scale: 3), 15)
        XCTAssertEqual(g.panChanged(translationY: 5, scale: 3), -30, "finger moving up scrolls towards newer output")
    }

    func testSlowReleaseDoesNotFling() {
        var g = TerminalGestureState()
        g.startFling(velocityY: 50)
        XCTAssertFalse(g.isFlinging)
        XCTAssertEqual(g.flingStep(dt: 1.0 / 60, scale: 2), 0)
    }

    func testFlingDecaysAndStops() {
        var g = TerminalGestureState()
        g.startFling(velocityY: 2000)
        XCTAssertTrue(g.isFlinging)
        let first = g.flingStep(dt: 1.0 / 60, scale: 2)
        XCTAssertGreaterThan(first, 0)
        var steps = 0
        while g.isFlinging && steps < 10_000 {
            _ = g.flingStep(dt: 1.0 / 60, scale: 2)
            steps += 1
        }
        XCTAssertFalse(g.isFlinging)
        XCTAssertLessThan(steps, 10_000)
    }

    // MARK: Selection handles

    func testHandleHitPicksTheNearerHandle() {
        let start = CGPoint(x: 100, y: 100)
        let end = CGPoint(x: 120, y: 100)
        XCTAssertEqual(TerminalGestureState.handle(at: CGPoint(x: 104, y: 100), start: start, end: end), .start)
        XCTAssertEqual(TerminalGestureState.handle(at: CGPoint(x: 117, y: 100), start: start, end: end), .end)
        XCTAssertNil(TerminalGestureState.handle(at: CGPoint(x: 300, y: 300), start: start, end: end))
        XCTAssertNil(TerminalGestureState.handle(at: start, start: nil, end: nil))
    }

    func testDragAnchorStartsInsideTheHandlesCell() {
        let start = CGPoint(x: 10, y: 40)   // left edge, top of the first cell
        let end = CGPoint(x: 90, y: 80)     // right edge, bottom of the last cell
        XCTAssertEqual(TerminalGestureState.dragAnchor(.start, start: start, end: end, lineHeight: 20), CGPoint(x: 10, y: 50))
        XCTAssertEqual(TerminalGestureState.dragAnchor(.end, start: start, end: end, lineHeight: 20), CGPoint(x: 90, y: 70))
        XCTAssertEqual(TerminalGestureState.dragAnchor(.end, start: start, end: end, lineHeight: nil), CGPoint(x: 90, y: 79))
    }

    func testHandleHitRadiusIsA44PointTarget() {
        let p = CGPoint(x: 50, y: 50)
        XCTAssertEqual(TerminalGestureState.handle(at: CGPoint(x: 50, y: 71), start: p, end: nil), .start)
        XCTAssertNil(TerminalGestureState.handle(at: CGPoint(x: 50, y: 73), start: p, end: nil))
    }

    func testPointConversions() {
        let p = TerminalGestureState.toSurface(CGPoint(x: 10, y: 20), scale: 3)
        XCTAssertEqual(p, Point(x: 30, y: 60))
        XCTAssertEqual(TerminalGestureState.toView(Point(x: 30, y: 60), scale: 3), CGPoint(x: 10, y: 20))
        XCTAssertEqual(
            TerminalGestureState.toView(Rect(x: 6, y: 9, w: 3, h: 30), scale: 3),
            CGRect(x: 2, y: 3, width: 1, height: 10)
        )
    }

    func testPixelSizeIsNeverZero() {
        let px = TerminalGestureState.pixelSize(CGSize(width: 0, height: 0), scale: 3)
        XCTAssertEqual(px.width, 1)
        XCTAssertEqual(px.height, 1)
        let full = TerminalGestureState.pixelSize(CGSize(width: 390, height: 600.5), scale: 3)
        XCTAssertEqual(full.width, 1170)
        XCTAssertEqual(full.height, 1802)
    }

    // MARK: Countdown and announcements

    func testReconnectCountdown() {
        let t0 = Date(timeIntervalSince1970: 1000)
        XCTAssertEqual(ReconnectCountdown.secondsLeft(nextInMs: 5000, reportedAt: t0, now: t0), 5)
        XCTAssertEqual(ReconnectCountdown.secondsLeft(nextInMs: 5000, reportedAt: t0, now: t0.addingTimeInterval(1.5)), 4)
        XCTAssertEqual(ReconnectCountdown.secondsLeft(nextInMs: 5000, reportedAt: t0, now: t0.addingTimeInterval(9)), 0)
    }

    func testNewOutputIsTheChangedTail() {
        let old = "$ ls\na b\n$ "
        let new = "$ ls\na b\n$ make\nbuilding\ndone"
        XCTAssertEqual(OutputAnnouncer.newOutput(old: old, new: new), "$ make\nbuilding\ndone")
        XCTAssertEqual(OutputAnnouncer.newOutput(old: new, new: new), "")
    }

    func testNewOutputIsBounded() {
        let new = (1...10).map { "line \($0)" }.joined(separator: "\n")
        XCTAssertEqual(OutputAnnouncer.newOutput(old: "", new: new), "line 8\nline 9\nline 10")
    }

    // MARK: Network changes

    func testNetworkKinds() {
        XCTAssertEqual(NetworkChangeFilter.kind(satisfied: false, wifi: true, cellular: false), NetworkKind.none)
        XCTAssertEqual(NetworkChangeFilter.kind(satisfied: true, wifi: true, cellular: true), NetworkKind.wifi)
        XCTAssertEqual(NetworkChangeFilter.kind(satisfied: true, wifi: false, cellular: true), NetworkKind.cellular)
        XCTAssertEqual(NetworkChangeFilter.kind(satisfied: true, wifi: false, cellular: false), NetworkKind.other)
    }

    func testOnlyRealChangesReachTheCore() {
        var f = NetworkChangeFilter()
        XCTAssertFalse(f.accept(.wifi), "the first report is the state at start")
        XCTAssertFalse(f.accept(.wifi))
        XCTAssertTrue(f.accept(.cellular))
        XCTAssertTrue(f.accept(.wifi))
    }

    // MARK: Marked text

    func testMarkedTextLifecycle() {
        var m = TerminalMarkedText()
        XCTAssertFalse(m.isComposing)
        m.setMarked("\u{306B}\u{307B}", selectedRange: NSRange(location: 2, length: 0))
        XCTAssertTrue(m.isComposing)
        XCTAssertEqual(m.cursorInScalars, 2)
        XCTAssertEqual(m.unmark(), "\u{306B}\u{307B}")
        XCTAssertFalse(m.isComposing)
    }

    func testCursorCountsScalarsNotUTF16Units() {
        var m = TerminalMarkedText()
        // An emoji outside the BMP is two UTF-16 units and one scalar.
        m.setMarked("a\u{1F600}b", selectedRange: NSRange(location: 3, length: 0))
        XCTAssertEqual(m.cursorInScalars, 2)
        XCTAssertEqual(TerminalMarkedText.scalarCount("a\u{1F600}b", utf16Prefix: 2), 1, "inside the pair counts to its start")
    }

    func testMarkedRangesAreClamped() {
        var m = TerminalMarkedText()
        m.setMarked("abc", selectedRange: NSRange(location: 10, length: 5))
        XCTAssertEqual(m.selection, NSRange(location: 3, length: 0))
        XCTAssertEqual(m.clamp(NSRange(location: NSNotFound, length: 0)), NSRange(location: 3, length: 0))
        XCTAssertEqual(m.substring(NSRange(location: 1, length: 10)), "bc")
    }

    func testReplaceInsideMarkedText() {
        var m = TerminalMarkedText()
        m.setMarked("abc", selectedRange: NSRange(location: 3, length: 0))
        m.replace(NSRange(location: 1, length: 1), with: "XY")
        XCTAssertEqual(m.text, "aXYc")
        XCTAssertEqual(m.selection, NSRange(location: 3, length: 0))
    }

    func testNilMarkedTextEndsComposition() {
        var m = TerminalMarkedText()
        m.setMarked("a", selectedRange: NSRange(location: 1, length: 0))
        m.setMarked(nil, selectedRange: NSRange(location: 0, length: 0))
        XCTAssertFalse(m.isComposing)
    }

    // MARK: Strings

    func testStateTexts() {
        XCTAssertEqual(TerminalStrings.state(.live(route: .direct), secondsLeft: nil), "Live, direct")
        XCTAssertEqual(TerminalStrings.state(.live(route: .hosted), secondsLeft: nil), "Live, hosted")
        XCTAssertEqual(
            TerminalStrings.state(.reconnecting(attempt: 2, nextInMs: 3000), secondsLeft: 3),
            "Reconnecting in 3 s (attempt 2)"
        )
        XCTAssertEqual(TerminalStrings.state(.ended(reason: ""), secondsLeft: nil), "Session ended")
        XCTAssertTrue(TerminalStrings.isLive(.live(route: .direct)))
        XCTAssertFalse(TerminalStrings.isLive(.paused))
    }

    func testErrorsBecomePlainSentences() {
        XCTAssertEqual(TerminalStrings.message(for: CoreError.unreachable("The host did not answer.")),
                       "The host did not answer.")
        XCTAssertEqual(TerminalStrings.message(for: CoreError.unreachable("")),
                       TerminalStrings.fallback(.unreachable("")))
        XCTAssertEqual(TerminalStrings.message(for: CoreError.NotImplemented), "This is not available yet.")
        XCTAssertEqual(TerminalStrings.message(for: CoreError.ReadOnly), "This session is view only.")
        XCTAssertEqual(TerminalStrings.message(for: CocoaError(.fileNoSuchFile)), "Something went wrong. Try again.")
        // Never the debug form of the enum.
        XCTAssertFalse(TerminalStrings.message(for: CoreError.KeyChanged(host: "00ff")).contains("KeyChanged"))
        // The core's lower-case fragments are shown as sentences.
        XCTAssertEqual(TerminalStrings.message(for: CoreError.unreachable("the host did not answer")),
                       "The host did not answer.")
        XCTAssertEqual(TerminalStrings.message(for: CoreError.refused("")), "The host refused the request.")
    }

    func testEndedReasonIsASentence() {
        XCTAssertEqual(TerminalStrings.state(.ended(reason: "the session ended"), secondsLeft: nil), "Session ended")
        XCTAssertEqual(TerminalStrings.endedText("the session ended"), "The session ended.")
        XCTAssertEqual(TerminalStrings.endedText(""), "The session ended.")
    }

    func testRevokedHostIsNotPairedWithoutRetry() {
        XCTAssertEqual(TerminalStrings.state(.ended(reason: HostRevoked.coreSentence), secondsLeft: nil), "Not paired")
        XCTAssertEqual(TerminalStrings.endedText(HostRevoked.coreSentence), TerminalStrings.revoked)
        XCTAssertEqual(TerminalStrings.message(for: CoreError.refused(HostRevoked.coreSentence)), TerminalStrings.revoked)
        XCTAssertEqual(TerminalStrings.message(for: CoreError.NotPaired(host: "h")), TerminalStrings.revoked)
    }

    func testPasteTitle() {
        XCTAssertEqual(TerminalStrings.pasteLinesTitle(1), "Paste 1 line?")
        XCTAssertEqual(TerminalStrings.pasteLinesTitle(3), "Paste 3 lines?")
    }

    func testSearchCount() {
        XCTAssertEqual(TerminalStrings.searchCount(SearchState(matches: 0, current: 0, complete: true)), "No matches")
        XCTAssertEqual(TerminalStrings.searchCount(SearchState(matches: 4, current: 2, complete: true)), "2 of 4")
        XCTAssertEqual(TerminalStrings.searchCount(SearchState(matches: 4, current: 1, complete: false)), "1 of 4+")
    }
}
