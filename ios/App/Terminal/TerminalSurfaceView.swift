import QuartzCore
import UIKit

/// The view whose `CAMetalLayer` the Rust renderer draws into (mobile.md 13.2, 11.2
/// `RenderSurface::ios`). It owns the layer and the `CADisplayLink` that paces frames: each
/// tick goes to `RenderSurface.vsync`, and the render thread draws only when the session's
/// frame source is dirty (12.1). Touches pass through to `TerminalInputView` above it.
///
/// Contract with the core: the layer pointer handed over is unretained, so this view keeps
/// the layer alive (it is its backing layer) until `teardown()` has called `release()`.
final class TerminalSurfaceView: UIView {

    override class var layerClass: AnyClass { CAMetalLayer.self }

    private var metalLayer: CAMetalLayer {
        // The backing layer is a CAMetalLayer by `layerClass`.
        layer as! CAMetalLayer
    }

    /// The live render surface, once made.
    private(set) var surface: RenderSurface?
    /// Called on the main thread when a surface was made (attach it to the session).
    var onSurfaceCreated: ((RenderSurface) -> Void)?
    /// Called on the main thread when making the surface failed (shown as a sentence).
    var onSurfaceError: ((Error) -> Void)?
    /// Called on every display link tick with the seconds since the previous tick (drives
    /// the scroll fling).
    var onTick: ((CFTimeInterval) -> Void)?

    private var displayLink: CADisplayLink?
    private var lastTargetTimestamp: CFTimeInterval?
    private var appliedSize: (width: UInt32, height: UInt32)?
    private var appliedScale: CGFloat = 0
    private var wantsVisible = true
    private var creationFailed = false
    private var tornDown = false

    override init(frame: CGRect) {
        super.init(frame: frame)
        isOpaque = true
        backgroundColor = .black
        isUserInteractionEnabled = false
        metalLayer.isOpaque = true          // 13.2: opaque surfaces
        metalLayer.backgroundColor = UIColor.black.cgColor
        isAccessibilityElement = false
        registerForTraitChanges([UITraitDisplayScale.self]) { (view: TerminalSurfaceView, _: UITraitCollection) in
            view.setNeedsLayout()
        }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    deinit {
        displayLink?.invalidate()
        surface?.release()
    }

    /// Display scale: `traitCollection.displayScale` (13.2), falling back to the screen's.
    var scale: CGFloat {
        let s = traitCollection.displayScale
        if s > 0 { return s }
        return window?.windowScene?.screen.scale ?? 2
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window != nil {
            setNeedsLayout()
            startDisplayLink()
        } else {
            stopDisplayLink()
            surface?.setVisible(visible: false)
        }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard !tornDown, window != nil, bounds.width > 0, bounds.height > 0 else { return }
        let s = scale
        if metalLayer.contentsScale != s { metalLayer.contentsScale = s }
        let px = TerminalGestureState.pixelSize(bounds.size, scale: s)
        if let surface {
            if appliedSize.map({ $0 != px }) ?? true || appliedScale != s {
                surface.resize(widthPx: px.width, heightPx: px.height, scale: Float(s))
                appliedSize = px
                appliedScale = s
            }
        } else if !creationFailed {
            createSurface(px: px, scale: s)
        }
    }

    private func createSurface(px: (width: UInt32, height: UInt32), scale s: CGFloat) {
        let pointer = UInt64(UInt(bitPattern: Unmanaged.passUnretained(metalLayer).toOpaque()))
        do {
            let made = try RenderSurface.ios(layer: pointer, widthPx: px.width, heightPx: px.height, scale: Float(s))
            surface = made
            appliedSize = px
            appliedScale = s
            made.setVisible(visible: wantsVisible)
            TerminalDiagnostics.log("renderer: backend \(made.backend()), \(px.width)x\(px.height)")
            onSurfaceCreated?(made)
        } catch {
            // Not retried on every layout; `retry()` clears the mark (for example when the
            // screen comes back to the foreground).
            creationFailed = true
            onSurfaceError?(error)
        }
    }

    /// Lets the next layout try to make the surface again after a failure.
    func retry() {
        guard !tornDown else { return }
        creationFailed = false
        setNeedsLayout()
    }

    /// Stops or resumes drawing (background, privacy cover). The display link pauses with it.
    func setVisible(_ visible: Bool) {
        wantsVisible = visible
        surface?.setVisible(visible: visible)
        displayLink?.isPaused = !visible
        if visible { lastTargetTimestamp = nil }
    }

    /// Releases the surface before the view goes away (11.2: `release` before the view goes
    /// away; idempotent).
    func teardown() {
        tornDown = true
        stopDisplayLink()
        surface?.release()
        surface = nil
        onSurfaceCreated = nil
        onSurfaceError = nil
        onTick = nil
    }

    // MARK: Frame pacing

    private func startDisplayLink() {
        guard displayLink == nil, !tornDown else { return }
        let link = CADisplayLink(target: DisplayLinkProxy(self), selector: #selector(DisplayLinkProxy.tick(_:)))
        link.isPaused = !wantsVisible
        link.add(to: .main, forMode: .common)
        displayLink = link
    }

    private func stopDisplayLink() {
        displayLink?.invalidate()
        displayLink = nil
        lastTargetTimestamp = nil
    }

    fileprivate func tick(_ link: CADisplayLink) {
        let target = link.targetTimestamp
        surface?.vsync(frameTimeNanos: UInt64(max(0, target) * 1_000_000_000))
        let dt = lastTargetTimestamp.map { target - $0 } ?? link.duration
        lastTargetTimestamp = target
        onTick?(dt)
    }
}

/// `CADisplayLink` retains its target; the proxy holds the view weakly so the view can go.
/// The link runs on the main run loop, hence main-actor isolation.
@MainActor
private final class DisplayLinkProxy: NSObject {
    weak var view: TerminalSurfaceView?
    init(_ view: TerminalSurfaceView) { self.view = view }

    @objc func tick(_ link: CADisplayLink) {
        guard let view else {
            link.invalidate()
            return
        }
        view.tick(link)
    }
}
