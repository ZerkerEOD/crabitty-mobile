import CoreGraphics
import Foundation

/// Pure gesture arithmetic of the terminal screen (mobile.md 5.5). The UIKit recognizers in
/// `TerminalInputView` feed it; it holds no UIKit object, so it is unit-tested.
///
/// Coordinates: the view works in points; the core takes surface pixels (`Point`, 11.2), so
/// every point crosses with `toSurface(_:scale:)`.
struct TerminalGestureState {

    // MARK: Font size (pinch)

    static let minFontSize: Float = 6
    static let maxFontSize: Float = 32
    static let defaultFontSize: Float = 12
    /// Sizes snap to half points so a pinch does not rebuild the glyph atlas every frame.
    static let fontStep: Float = 0.5

    /// The size at the start of the current pinch.
    private(set) var pinchBase: Float?
    /// The last size sent to the core during this pinch.
    private(set) var pinchLast: Float?

    static func clampFontSize(_ size: Float) -> Float {
        guard size.isFinite else { return defaultFontSize }
        let snapped = (size / fontStep).rounded() * fontStep
        return min(max(snapped, minFontSize), maxFontSize)
    }

    mutating func pinchBegan(currentSize: Float) {
        pinchBase = Self.clampFontSize(currentSize)
        pinchLast = pinchBase
    }

    /// The new size for a pinch scale, or nil when it did not change by a step.
    mutating func pinchChanged(scale: CGFloat) -> Float? {
        guard let base = pinchBase else { return nil }
        let size = Self.clampFontSize(base * Float(scale))
        if size == pinchLast { return nil }
        pinchLast = size
        return size
    }

    /// Ends the pinch; returns the size to persist when it differs from the start.
    mutating func pinchEnded() -> Float? {
        defer { pinchBase = nil; pinchLast = nil }
        guard let base = pinchBase, let last = pinchLast, last != base else { return nil }
        return last
    }

    // MARK: Scrolling (one-finger vertical pan)

    private(set) var lastPanY: CGFloat = 0

    mutating func panBegan() { lastPanY = 0 }

    /// Pixels to scroll for the pan's cumulative translation; positive is towards older
    /// output (`TerminalSession.scroll`), which is a finger moving down.
    mutating func panChanged(translationY: CGFloat, scale: CGFloat) -> Float {
        let delta = translationY - lastPanY
        lastPanY = translationY
        return Float(delta * scale)
    }

    // MARK: Momentum after a scroll fling

    /// Velocity (points per second) below which a fling does not continue.
    static let minFlingVelocity: CGFloat = 200
    /// Fraction of velocity kept per second.
    static let flingDecayPerSecond: CGFloat = 0.02

    private(set) var flingVelocity: CGFloat = 0

    mutating func startFling(velocityY: CGFloat) {
        flingVelocity = abs(velocityY) >= Self.minFlingVelocity ? velocityY : 0
    }

    mutating func stopFling() { flingVelocity = 0 }

    var isFlinging: Bool { flingVelocity != 0 }

    /// Advances the fling by `dt` seconds; returns pixels to scroll (0 when it stopped).
    mutating func flingStep(dt: CGFloat, scale: CGFloat) -> Float {
        guard flingVelocity != 0, dt > 0 else { return 0 }
        let distance = flingVelocity * dt
        flingVelocity *= CGFloat(Foundation.pow(Double(Self.flingDecayPerSecond), Double(dt)))
        if abs(flingVelocity) < Self.minFlingVelocity / 4 { flingVelocity = 0 }
        return Float(distance * scale)
    }

    // MARK: Selection handles

    /// Touch radius of a handle: a 44 pt target (mobile.md 14.4).
    static let handleHitRadius: CGFloat = 22

    /// The handle under a touch, the nearer one when both are in reach.
    static func handle(at point: CGPoint, start: CGPoint?, end: CGPoint?) -> SelectionHandle? {
        func dist(_ p: CGPoint?) -> CGFloat? {
            guard let p else { return nil }
            let d = CGFloat(Foundation.hypot(Double(p.x - point.x), Double(p.y - point.y)))
            return d <= handleHitRadius ? d : nil
        }
        switch (dist(start), dist(end)) {
        case let (s?, e?): return s <= e ? .start : .end
        case (_?, nil): return .start
        case (nil, _?): return .end
        default: return nil
        }
    }

    /// The point a handle drag starts from. The core reports `start` at the left edge and top
    /// of the first selected cell and `end` at the right edge and bottom of the last one
    /// (`on_selection`, 11.2); it maps a moved handle to the row under the point and the
    /// nearest column boundary. A point on the bottom edge lies in the next row, so the drag
    /// starts half a line inside the handle's own cell (at least 1 pt): a drag that has not
    /// moved yet keeps the selection as it is.
    static func dragAnchor(_ handle: SelectionHandle, start: CGPoint, end: CGPoint, lineHeight: CGFloat?) -> CGPoint {
        let inset = max((lineHeight ?? 0) / 2, 1)
        switch handle {
        case .start: return CGPoint(x: start.x, y: start.y + inset)
        case .end: return CGPoint(x: end.x, y: end.y - inset)
        }
    }

    /// Handle drawing positions: the core reports selection points in surface pixels.
    static func toView(_ p: Point, scale: CGFloat) -> CGPoint {
        guard scale > 0 else { return CGPoint(x: CGFloat(p.x), y: CGFloat(p.y)) }
        return CGPoint(x: CGFloat(p.x) / scale, y: CGFloat(p.y) / scale)
    }

    static func toSurface(_ p: CGPoint, scale: CGFloat) -> Point {
        Point(x: Float(p.x * scale), y: Float(p.y * scale))
    }

    static func toView(_ r: Rect, scale: CGFloat) -> CGRect {
        let s = scale > 0 ? scale : 1
        return CGRect(x: CGFloat(r.x) / s, y: CGFloat(r.y) / s, width: CGFloat(r.w) / s, height: CGFloat(r.h) / s)
    }

    // MARK: Surface size

    /// The drawable size in pixels for a view size in points; never zero (a zero-sized
    /// surface cannot be configured).
    static func pixelSize(_ size: CGSize, scale: CGFloat) -> (width: UInt32, height: UInt32) {
        let w = max(1, (size.width * scale).rounded())
        let h = max(1, (size.height * scale).rounded())
        return (UInt32(min(w, 16384)), UInt32(min(h, 16384)))
    }
}

/// The reconnect countdown of the top bar (mobile.md 5.5): seconds left until the next
/// attempt, from the `nextInMs` the core reported at `reportedAt`.
enum ReconnectCountdown {
    static func secondsLeft(nextInMs: UInt64, reportedAt: Date, now: Date) -> Int {
        let due = reportedAt.addingTimeInterval(Double(nextInMs) / 1000)
        let left = due.timeIntervalSince(now)
        return left <= 0 ? 0 : Int(left.rounded(.up))
    }
}

/// "Read new output" (mobile.md 14.4): what to announce when the visible text changed. The
/// lines after the longest common prefix of the old and new screens, trimmed, at most
/// `maxLines`; empty when nothing new.
enum OutputAnnouncer {
    static let maxLines = 3
    static let minInterval: TimeInterval = 1

    static func newOutput(old: String, new: String) -> String {
        let a = old.split(separator: "\n", omittingEmptySubsequences: false)
        let b = new.split(separator: "\n", omittingEmptySubsequences: false)
        var i = 0
        while i < a.count, i < b.count, a[i] == b[i] { i += 1 }
        let fresh = b[i...]
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .filter { !$0.isEmpty }
        return fresh.suffix(maxLines).joined(separator: "\n")
    }
}
