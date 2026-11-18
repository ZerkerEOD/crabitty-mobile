import Foundation

/// `TerminalEvents` (11.2) for one attachment. Callbacks arrive on core threads (11.1): each
/// one is posted to the main queue, in order, and handled there by the view model. It never
/// blocks and never calls back into the core on the core's thread.
final class TerminalEventsBridge: TerminalEvents, @unchecked Sendable {
    /// Read and cleared on the main thread only.
    private weak var model: TerminalViewModel?

    init(model: TerminalViewModel) {
        self.model = model
    }

    /// Stops delivering (the screen went away); called on the main thread.
    func disconnect() {
        DispatchQueue.main.async { [weak self] in self?.model = nil }
    }

    private func post(_ body: @escaping @MainActor (TerminalViewModel) -> Void) {
        DispatchQueue.main.async { [weak self] in
            MainActor.assumeIsolated {
                guard let model = self?.model else { return }
                body(model)
            }
        }
    }

    func onState(state: ConnState) { post { $0.handleState(state) } }
    func onLayout(layout: LayoutSummary) { post { $0.handleLayout(layout) } }
    func onTitle(title: String) { post { $0.handleTitle(title) } }
    func onBell() { post { $0.handleBell() } }
    func onCursor(rect: Rect) { post { $0.handleCursor(rect) } }
    func onSelection(selection: SelectionInfo?) { post { $0.handleSelection(selection) } }
    func onClipboard(request: ClipboardRequest) { post { $0.handleClipboard(request) } }
    func onPrompt(prompt: PromptInfo) { post { $0.handlePrompt(prompt) } }
    func onEnded(reason: String) { post { $0.handleEnded(reason) } }
}
