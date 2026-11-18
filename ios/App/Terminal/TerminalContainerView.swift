import SwiftUI
import UIKit

/// The UIKit part of the terminal screen: the Metal surface below, the input and touch layer
/// above, both filling the view (mobile.md 5.5: the surface fills the screen above the
/// keyboard; SwiftUI's keyboard safe area shrinks this view, and the new size reaches the
/// renderer through `layoutSubviews`).
final class TerminalContainerView: UIView {
    let surfaceView = TerminalSurfaceView()
    let terminalInput: TerminalInputView
    private weak var model: TerminalViewModel?

    init(model: TerminalViewModel) {
        self.model = model
        terminalInput = TerminalInputView(model: model)
        super.init(frame: .zero)
        backgroundColor = .black
        addSubview(surfaceView)
        addSubview(terminalInput)

        surfaceView.onSurfaceCreated = { [weak model] surface in model?.surfaceCreated(surface) }
        surfaceView.onSurfaceError = { [weak model] error in model?.surfaceFailed(error) }
        surfaceView.onTick = { [weak self] dt in self?.terminalInput.tick(dt) }
        model.view = self
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    var scale: CGFloat { surfaceView.scale }

    override func layoutSubviews() {
        super.layoutSubviews()
        surfaceView.frame = bounds
        terminalInput.frame = bounds
    }

    /// Before the view goes away: the session stops drawing and the surface is released
    /// (11.2: `release` before the view goes away).
    func teardown() {
        model?.surfaceReleased()
        surfaceView.teardown()
        _ = terminalInput.resignFirstResponder()
    }
}

/// SwiftUI host of `TerminalContainerView`.
struct TerminalSurfaceRepresentable: UIViewRepresentable {
    let model: TerminalViewModel

    func makeUIView(context: Context) -> TerminalContainerView {
        TerminalContainerView(model: model)
    }

    func updateUIView(_ uiView: TerminalContainerView, context: Context) {}

    static func dismantleUIView(_ uiView: TerminalContainerView, coordinator: ()) {
        uiView.teardown()
    }
}
