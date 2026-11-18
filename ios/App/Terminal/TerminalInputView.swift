import UIKit

/// The terminal's input and touch layer (mobile.md 14.2, 5.5): a transparent view over the
/// `TerminalSurfaceView` that is the first responder for the soft and hardware keyboards
/// (`UITextInput` with marked text for composition), carries the key row as its
/// `inputAccessoryView`, recognises the gestures, draws the selection handles and shows the
/// edit menu. It decides nothing about bytes: every key and text goes to the core.
final class TerminalInputView: UIView {

    weak var model: TerminalViewModel?

    // MARK: State

    private var marked = TerminalMarkedText()
    private(set) var sticky = StickyModifiers()
    private var deduper = HardwareKeyDeduper()
    private var gesture = TerminalGestureState()
    private var readOnly = false
    private var heldKeys: [ObjectIdentifier: (code: KeyCode, mods: Modifiers)] = [:]
    /// Presses taken in a view-only session (their ends are taken too).
    private var swallowedPresses: Set<ObjectIdentifier> = []
    /// The empty input view of a view-only session: first responder for hardware keys,
    /// without a soft keyboard.
    private lazy var noKeyboard = UIView(frame: .zero)
    private var repeatTimer: Timer?
    private var draggingHandle: SelectionHandle?
    /// From the touch to the handle's selection point, kept while a handle is dragged.
    private var grabOffset: CGVector = .zero
    private var selectionPoints: (start: CGPoint, end: CGPoint)?
    private lazy var keyRow = makeKeyRow()
    private lazy var editMenu = UIEditMenuInteraction(delegate: self)
    private let startHandle = SelectionHandleView(label: TerminalStrings.selectionStartHandle)
    private let endHandle = SelectionHandleView(label: TerminalStrings.selectionEndHandle)

    /// `UITextInput` plumbing.
    weak var inputDelegate: UITextInputDelegate?
    private lazy var stringTokenizer = UITextInputStringTokenizer(textInput: self)

    // MARK: UITextInputTraits (14.2: no autocorrection, spell checking, smart punctuation,
    // smart insert, autocapitalisation or inline prediction; ASCII keyboard by default; no
    // content type, so nothing is offered for AutoFill)

    @objc var autocorrectionType: UITextAutocorrectionType = .no
    @objc var autocapitalizationType: UITextAutocapitalizationType = .none
    @objc var spellCheckingType: UITextSpellCheckingType = .no
    @objc var smartQuotesType: UITextSmartQuotesType = .no
    @objc var smartDashesType: UITextSmartDashesType = .no
    @objc var smartInsertDeleteType: UITextSmartInsertDeleteType = .no
    @objc var inlinePredictionType: UITextInlinePredictionType = .no
    @objc var keyboardType: UIKeyboardType = .asciiCapable
    @objc var keyboardAppearance: UIKeyboardAppearance = .dark
    @objc var returnKeyType: UIReturnKeyType = .default
    @objc var enablesReturnKeyAutomatically: Bool = false

    #if compiler(>=6.0)
    /// iOS 18: no Writing Tools over terminal input.
    @available(iOS 18.0, *)
    @objc var writingToolsBehavior: UIWritingToolsBehavior {
        get { .none }
        set { }
    }
    #endif

    init(model: TerminalViewModel) {
        self.model = model
        super.init(frame: .zero)
        backgroundColor = .clear
        isOpaque = false
        isMultipleTouchEnabled = true
        readOnly = model.readOnly
        keyboardType = model.fullKeyboard ? .default : .asciiCapable
        addInteraction(editMenu)
        for handle in [startHandle, endHandle] {
            handle.isHidden = true
            addSubview(handle)
        }
        installGestures()
        isAccessibilityElement = true
        accessibilityLabel = TerminalStrings.terminalLabel
        accessibilityTraits = [.staticText, .updatesFrequently]
        accessibilityHint = readOnly ? TerminalStrings.viewOnlyDetail : TerminalStrings.showKeyboard
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    deinit { repeatTimer?.invalidate() }

    private var scale: CGFloat {
        let s = traitCollection.displayScale
        return s > 0 ? s : 2
    }

    // MARK: - Responder

    /// Also in a view-only session: the terminal keeps the hardware keyboard's focus there, so
    /// typing is swallowed here instead of reaching the screen's buttons (`pressesBegan`).
    override var canBecomeFirstResponder: Bool { true }

    /// View only: an empty input view instead of the soft keyboard.
    override var inputView: UIView? { readOnly ? noKeyboard : nil }

    override var inputAccessoryView: UIView? { readOnly ? nil : keyRow }

    private func makeKeyRow() -> KeyRowView {
        let row = KeyRowView()
        row.setItems(model?.keyRowItems ?? [])
        row.onAction = { [weak self] action in self?.keyRowAction(action) }
        row.onKey = { [weak self] code, isRepeat in self?.keyRowKey(code, isRepeat: isRepeat) }
        return row
    }

    @discardableResult
    override func resignFirstResponder() -> Bool {
        if marked.isComposing { commitMarkedText() }
        stopKeyRepeat()
        return super.resignFirstResponder()
    }

    func applyReadOnly(_ on: Bool) {
        let wasFocused = isFirstResponder
        // Either way the keyboard goes: view only has none, and back to full access the soft
        // keyboard waits for a tap (5.5) instead of popping up on its own.
        if wasFocused { _ = resignFirstResponder() }
        readOnly = on
        accessibilityHint = on ? TerminalStrings.viewOnlyDetail : TerminalStrings.showKeyboard
        if on {
            sticky.reset()
            focusViewOnly()
        }
        reloadInputViews()
    }

    /// View only: takes the hardware keyboard's focus without showing a soft keyboard (the
    /// input view is empty), so typing keys are swallowed here.
    func focusViewOnly() {
        guard readOnly, window != nil, !isFirstResponder else { return }
        _ = becomeFirstResponder()
    }

    func applyKeyboardType(full: Bool) {
        keyboardType = full ? .default : .asciiCapable
        if isFirstResponder { reloadInputViews() }
    }

    /// Settings changed (key row, font size): re-read what the view shows.
    func settingsChanged() {
        keyRow.setItems(model?.keyRowItems ?? [])
    }

    func connectionChanged(live: Bool) {
        if !live { stopKeyRepeat() }
    }

    func showKeyboard() {
        guard !readOnly else {
            focusViewOnly()
            return
        }
        _ = becomeFirstResponder()
    }

    // MARK: - Keys and text

    private func send(_ code: KeyCode, _ mods: Modifiers, hardware: Bool, isRepeat: Bool = false) {
        guard !readOnly else { return }
        model?.sendKey(code, sticky.applied(to: mods), repeat: isRepeat, hardware: hardware)
        if !isRepeat { consumeSticky() }
    }

    private func consumeSticky() {
        guard sticky.any else { return }
        sticky.consume()
        keyRow.setSticky(sticky)
    }

    private func keyRowAction(_ action: TerminalKeyMapping.KeyRowAction) {
        let none = Modifiers(shift: false, ctrl: false, alt: false, meta: false)
        switch action {
        case .key(let code):
            send(code, none, hardware: false)
        case .text(let text):
            if let code = TerminalKeyMapping.textItemKey(text, sticky: sticky.current) {
                send(code, none, hardware: false)
            } else {
                model?.sendText(text)
                consumeSticky()
            }
        case .toggleCtrl:
            sticky.ctrl.tap(at: ProcessInfo.processInfo.systemUptime)
            keyRow.setSticky(sticky)
        case .toggleAlt:
            sticky.alt.tap(at: ProcessInfo.processInfo.systemUptime)
            keyRow.setSticky(sticky)
        case .functionPage:
            break   // handled by the key row itself
        case .paste:
            model?.paste()
        case .hideKeyboard:
            _ = resignFirstResponder()
        }
    }

    private func keyRowKey(_ code: KeyCode, isRepeat: Bool) {
        send(code, Modifiers(shift: false, ctrl: false, alt: false, meta: false), hardware: false, isRepeat: isRepeat)
    }

    /// Ends a composition keeping its text. Order of the contract (11.2, `compose`): first
    /// commit the text through `text()`, then end the composition with an empty `compose`;
    /// ending first drops the text.
    private func commitMarkedText() {
        inputDelegate?.textWillChange(self)
        let text = marked.unmark()
        inputDelegate?.textDidChange(self)
        model?.sendText(text)
        model?.compose("", cursor: 0)
    }

    // MARK: - Hardware keyboards (14.2)

    override func pressesBegan(_ presses: Set<UIPress>, with event: UIPressesEvent?) {
        var unhandled = Set<UIPress>()
        for press in presses {
            guard let key = press.key else {
                unhandled.insert(press)
                continue
            }
            let action = TerminalKeyMapping.hardwareAction(
                hidUsage: key.keyCode.rawValue,
                charactersIgnoringModifiers: key.charactersIgnoringModifiers,
                flags: key.modifierFlags,
                composing: marked.isComposing
            )
            if readOnly {
                if viewOnlyPress(action, at: press.timestamp) {
                    swallowedPresses.insert(ObjectIdentifier(press))
                } else {
                    unhandled.insert(press)
                }
                continue
            }
            switch action {
            case .key(let code, let mods):
                heldKeys[ObjectIdentifier(press)] = (code, mods)
                if deduper.shouldDeliver(code, mods, from: .presses, at: press.timestamp) {
                    send(code, mods, hardware: true)
                }
                startKeyRepeat(code, mods)
            case .system:
                unhandled.insert(press)
            }
        }
        if !unhandled.isEmpty { super.pressesBegan(unhandled, with: event) }
    }

    override func pressesEnded(_ presses: Set<UIPress>, with event: UIPressesEvent?) {
        let unhandled = finishPresses(presses)
        if !unhandled.isEmpty { super.pressesEnded(unhandled, with: event) }
    }

    override func pressesCancelled(_ presses: Set<UIPress>, with event: UIPressesEvent?) {
        let unhandled = finishPresses(presses)
        if !unhandled.isEmpty { super.pressesCancelled(unhandled, with: event) }
    }

    /// Sends the release of keys taken in `pressesBegan` (the core forwards releases only
    /// when the program asked for them, Kitty protocol); returns the presses that were not.
    private func finishPresses(_ presses: Set<UIPress>) -> Set<UIPress> {
        var unhandled = Set<UIPress>()
        for press in presses {
            if swallowedPresses.remove(ObjectIdentifier(press)) != nil {
                continue
            }
            if let held = heldKeys.removeValue(forKey: ObjectIdentifier(press)) {
                stopKeyRepeat()
                model?.sendKey(held.code, held.mods, release: true, hardware: true)
            } else {
                unhandled.insert(press)
            }
        }
        return unhandled
    }

    private func startKeyRepeat(_ code: KeyCode, _ mods: Modifiers) {
        stopKeyRepeat()
        guard KeyRepeat.repeats(code) else { return }
        let first = Timer(timeInterval: KeyRepeat.initialDelay, repeats: false) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self else { return }
                let again = Timer(timeInterval: KeyRepeat.interval, repeats: true) { [weak self] _ in
                    MainActor.assumeIsolated { self?.model?.sendKey(code, mods, repeat: true, hardware: true) }
                }
                RunLoop.main.add(again, forMode: .common)
                self.repeatTimer = again
            }
        }
        RunLoop.main.add(first, forMode: .common)
        repeatTimer = first
    }

    func stopKeyRepeat() {
        repeatTimer?.invalidate()
        repeatTimer = nil
    }

    /// A hardware key in a view-only session: true when it is taken here (scrolled or
    /// swallowed), false when it is left to UIKit (`TerminalKeyMapping.viewOnlyKey`).
    private func viewOnlyPress(_ action: TerminalKeyMapping.HardwareAction, at time: TimeInterval) -> Bool {
        let key = TerminalKeyMapping.viewOnlyKey(action)
        switch key {
        case .system:
            return false
        case .swallow:
            return true
        case .scrollLines, .scrollPages:
            if case .key(let code, let mods) = action,
               deduper.shouldDeliver(code, mods, from: .presses, at: time) {
                scrollViewOnly(key)
            }
            return true
        }
    }

    private func scrollViewOnly(_ key: TerminalKeyMapping.ViewOnlyKey) {
        switch key {
        case .scrollLines(let lines): model?.scrollLines(lines)
        case .scrollPages(let pages): model?.scrollPages(pages)
        case .system, .swallow: break
        }
    }

    /// Escape and the arrows as key commands too, for the cases where `pressesBegan` does not
    /// see them (14.2; Unverified on a device). Not while composing: the input method needs
    /// the arrows then. View only: Escape (swallowed) and the up and down arrows (scroll).
    override var keyCommands: [UIKeyCommand]? {
        if readOnly {
            return [UIKeyCommand.inputEscape, UIKeyCommand.inputUpArrow, UIKeyCommand.inputDownArrow].map { input -> UIKeyCommand in
                let command = UIKeyCommand(input: input, modifierFlags: [], action: #selector(keyCommand(_:)))
                command.wantsPriorityOverSystemBehavior = true
                return command
            }
        }
        guard !marked.isComposing else { return nil }
        let inputs = [
            UIKeyCommand.inputEscape, UIKeyCommand.inputUpArrow, UIKeyCommand.inputDownArrow,
            UIKeyCommand.inputLeftArrow, UIKeyCommand.inputRightArrow,
        ]
        var commands: [UIKeyCommand] = []
        for input in inputs {
            for flags in [UIKeyModifierFlags(), .shift, .control, .alternate] {
                let command = UIKeyCommand(input: input, modifierFlags: flags, action: #selector(keyCommand(_:)))
                command.wantsPriorityOverSystemBehavior = true
                commands.append(command)
            }
        }
        return commands
    }

    @objc private func keyCommand(_ command: UIKeyCommand) {
        let code: KeyCode
        switch command.input ?? "" {
        case UIKeyCommand.inputEscape: code = .escape
        case UIKeyCommand.inputUpArrow: code = .up
        case UIKeyCommand.inputDownArrow: code = .down
        case UIKeyCommand.inputLeftArrow: code = .left
        case UIKeyCommand.inputRightArrow: code = .right
        default: return
        }
        let mods = TerminalKeyMapping.modifiers(command.modifierFlags)
        guard deduper.shouldDeliver(code, mods, from: .keyCommand, at: ProcessInfo.processInfo.systemUptime) else { return }
        if readOnly {
            scrollViewOnly(TerminalKeyMapping.viewOnlyKey(.key(code, mods)))
        } else {
            send(code, mods, hardware: true)
        }
    }

    // MARK: - Edit actions (Command-C, Command-V, Command-A, and the edit menu)

    override func canPerformAction(_ action: Selector, withSender sender: Any?) -> Bool {
        switch action {
        case #selector(copy(_:)):
            return model?.selection != nil
        case #selector(paste(_:)):
            return !readOnly && UIPasteboard.general.hasStrings
        case #selector(selectAll(_:)):
            return true
        default:
            return false
        }
    }

    override func copy(_ sender: Any?) { model?.copySelection() }
    override func paste(_ sender: Any?) { model?.paste() }
    override func selectAll(_ sender: Any?) { model?.selectAll() }

    // MARK: - Gestures (5.5)

    private func installGestures() {
        let pan = UIPanGestureRecognizer(target: self, action: #selector(handlePan(_:)))
        pan.maximumNumberOfTouches = 1
        pan.delegate = self
        addGestureRecognizer(pan)

        let pinch = UIPinchGestureRecognizer(target: self, action: #selector(handlePinch(_:)))
        pinch.delegate = self
        addGestureRecognizer(pinch)

        let doubleTap = UITapGestureRecognizer(target: self, action: #selector(handleDoubleTap(_:)))
        doubleTap.numberOfTapsRequired = 2
        addGestureRecognizer(doubleTap)

        let tap = UITapGestureRecognizer(target: self, action: #selector(handleTap(_:)))
        tap.require(toFail: doubleTap)
        addGestureRecognizer(tap)

        let long = UILongPressGestureRecognizer(target: self, action: #selector(handleLongPress(_:)))
        long.minimumPressDuration = 0.4
        addGestureRecognizer(long)

        for direction in [UISwipeGestureRecognizer.Direction.left, .right] {
            let swipe = UISwipeGestureRecognizer(target: self, action: #selector(handleSwipe(_:)))
            swipe.direction = direction
            swipe.numberOfTouchesRequired = 2
            swipe.delegate = self
            addGestureRecognizer(swipe)
        }
    }

    @objc private func handlePan(_ g: UIPanGestureRecognizer) {
        let translation = g.translation(in: self)
        switch g.state {
        case .began:
            gesture.stopFling()
            gesture.panBegan()
            let start = CGPoint(x: g.location(in: self).x - translation.x, y: g.location(in: self).y - translation.y)
            draggingHandle = selectionPoints == nil ? nil : TerminalGestureState.handle(
                at: start,
                start: startHandle.isHidden ? nil : startHandle.knobCenter,
                end: endHandle.isHidden ? nil : endHandle.knobCenter
            )
            if let handle = draggingHandle, let points = selectionPoints {
                let anchor = TerminalGestureState.dragAnchor(
                    handle, start: points.start, end: points.end, lineHeight: model?.cursorRect?.height
                )
                grabOffset = CGVector(dx: anchor.x - start.x, dy: anchor.y - start.y)
                editMenu.dismissMenu()
            }
            fallthrough
        case .changed:
            if let handle = draggingHandle {
                let p = g.location(in: self)
                model?.moveHandle(handle, to: CGPoint(x: p.x + grabOffset.dx, y: p.y + grabOffset.dy))
            } else {
                model?.scroll(pixels: gesture.panChanged(translationY: translation.y, scale: scale))
            }
        case .ended:
            if draggingHandle != nil {
                draggingHandle = nil
                presentEditMenuForSelection()
            } else {
                gesture.startFling(velocityY: g.velocity(in: self).y)
            }
        default:
            draggingHandle = nil
        }
    }

    /// One display-link tick: continues a scroll fling.
    func tick(_ dt: CFTimeInterval) {
        guard gesture.isFlinging else { return }
        model?.scroll(pixels: gesture.flingStep(dt: CGFloat(dt), scale: scale))
    }

    @objc private func handlePinch(_ g: UIPinchGestureRecognizer) {
        guard let model else { return }
        switch g.state {
        case .began:
            gesture.stopFling()
            gesture.pinchBegan(currentSize: model.fontSize)
        case .changed:
            if let size = gesture.pinchChanged(scale: g.scale) { model.previewFontSize(size) }
        case .ended:
            if let size = gesture.pinchEnded() { model.commitFontSize(size) }
        default:
            _ = gesture.pinchEnded()
            model.previewFontSize(model.fontSize)
        }
    }

    @objc private func handleTap(_ g: UITapGestureRecognizer) {
        gesture.stopFling()
        if selectionPoints != nil {
            model?.clearSelection()
            editMenu.dismissMenu()
            return
        }
        guard let outcome = model?.tap(at: g.location(in: self)) else { return }
        switch outcome {
        case .showKeyboard:
            showKeyboard()
        case .link, .sentToProgram, .nothing:
            break   // the link sheet is the model's
        }
    }

    @objc private func handleDoubleTap(_ g: UITapGestureRecognizer) {
        model?.doubleTap(at: g.location(in: self))
        pendingMenu = true
    }

    @objc private func handleLongPress(_ g: UILongPressGestureRecognizer) {
        let p = g.location(in: self)
        switch g.state {
        case .began:
            gesture.stopFling()
            model?.longPress(at: p)
            UISelectionFeedbackGenerator().selectionChanged()
        case .changed:
            model?.moveHandle(.end, to: p)
        case .ended:
            pendingMenu = true
            presentEditMenuForSelection()
        default:
            break
        }
    }

    @objc private func handleSwipe(_ g: UISwipeGestureRecognizer) {
        model?.nextPane(forward: g.direction == .left)
    }

    // MARK: - Selection handles and the edit menu

    /// Show the menu when the next selection report arrives (after a long press or a
    /// double tap; the core reports the selection asynchronously).
    private var pendingMenu = false

    /// `start` is the left edge and top of the first selected cell, `end` the right edge and
    /// bottom of the last (11.2): the start handle hangs above its point, the end handle below.
    func showSelection(_ selection: SelectionInfo?) {
        guard let selection else {
            selectionPoints = nil
            startHandle.isHidden = true
            endHandle.isHidden = true
            editMenu.dismissMenu()
            return
        }
        let s = TerminalGestureState.toView(selection.start, scale: scale)
        let e = TerminalGestureState.toView(selection.end, scale: scale)
        selectionPoints = (s, e)
        startHandle.place(at: s, isStart: true)
        endHandle.place(at: e, isStart: false)
        startHandle.isHidden = false
        endHandle.isHidden = false
        if pendingMenu, draggingHandle == nil { presentEditMenuForSelection() }
    }

    private func presentEditMenuForSelection() {
        guard let points = selectionPoints else { return }
        pendingMenu = false
        let anchor = CGPoint(x: (points.start.x + points.end.x) / 2, y: min(points.start.y, points.end.y))
        editMenu.presentEditMenu(with: UIEditMenuConfiguration(identifier: nil, sourcePoint: anchor))
    }

    // MARK: - IME placement

    func cursorMoved() {
        guard marked.isComposing else { return }
        inputDelegate?.selectionWillChange(self)
        inputDelegate?.selectionDidChange(self)
    }

    private var cursorRect: CGRect {
        if let r = model?.cursorRect { return r }
        return CGRect(x: 0, y: max(0, bounds.height - 20), width: 2, height: 20)
    }

    // MARK: - Accessibility (14.4)

    override var accessibilityValue: String? {
        get { model?.visibleText() }
        set { }
    }

    override func accessibilityActivate() -> Bool {
        guard !readOnly else { return false }
        showKeyboard()
        return true
    }
}

// MARK: - UIKeyInput and UITextInput

extension TerminalInputView: UITextInput {

    var hasText: Bool { true }   // so the keyboard sends backspace even with nothing composed

    func insertText(_ text: String) {
        guard !readOnly else { return }
        // The input method may commit a candidate: it replaces the marked text. The committed
        // text goes out first, then the composition ends (the order of `compose`, 11.2).
        let wasComposing = marked.isComposing
        if wasComposing {
            inputDelegate?.textWillChange(self)
            _ = marked.unmark()
            inputDelegate?.textDidChange(self)
        }
        for action in TerminalKeyMapping.softActions(text: text, sticky: sticky.current) {
            switch action {
            case .key(let code, let mods):
                model?.sendKey(code, mods, hardware: false)
            case .text(let t):
                model?.sendText(t)
            }
        }
        if wasComposing { model?.compose("", cursor: 0) }
        consumeSticky()
    }

    func deleteBackward() {
        guard !readOnly else { return }
        if marked.isComposing {
            var range = marked.selection
            if range.length == 0, range.location > 0 {
                range = NSRange(location: range.location - 1, length: 1)
            }
            marked.replace(range, with: "")
            model?.compose(marked.text, cursor: marked.cursorInScalars)
            return
        }
        model?.deleteBackward()
        consumeSticky()
    }

    // Marked text (composition)

    var markedTextRange: UITextRange? {
        marked.isComposing ? TerminalTextRange(0, marked.length) : nil
    }

    var markedTextStyle: [NSAttributedString.Key: Any]? {
        get { nil }
        set { }
    }

    func setMarkedText(_ markedText: String?, selectedRange: NSRange) {
        guard !readOnly else { return }
        marked.setMarked(markedText, selectedRange: selectedRange)
        model?.compose(marked.text, cursor: marked.cursorInScalars)
    }

    /// The input method ends the composition keeping the marked text: commit it through
    /// `text()` first, then end the composition with an empty `compose` (11.2).
    func unmarkText() {
        guard marked.isComposing else { return }
        let text = marked.unmark()
        model?.sendText(text)
        model?.compose("", cursor: 0)
    }

    // The document: the marked text only (TerminalTextModel.swift).

    var selectedTextRange: UITextRange? {
        get { TerminalTextRange(marked.selection) }
        set {
            guard let r = newValue as? TerminalTextRange else { return }
            marked.select(r.nsRange)
        }
    }

    var beginningOfDocument: UITextPosition { TerminalTextPosition(0) }
    var endOfDocument: UITextPosition { TerminalTextPosition(marked.length) }

    func text(in range: UITextRange) -> String? {
        guard let r = range as? TerminalTextRange else { return nil }
        return marked.substring(r.nsRange)
    }

    func replace(_ range: UITextRange, withText text: String) {
        guard let r = range as? TerminalTextRange, marked.isComposing else {
            insertText(text)
            return
        }
        marked.replace(r.nsRange, with: text)
        model?.compose(marked.text, cursor: marked.cursorInScalars)
    }

    func textRange(from fromPosition: UITextPosition, to toPosition: UITextPosition) -> UITextRange? {
        guard let a = fromPosition as? TerminalTextPosition, let b = toPosition as? TerminalTextPosition else { return nil }
        return TerminalTextRange(marked.clamp(a.offset), marked.clamp(b.offset))
    }

    func position(from position: UITextPosition, offset: Int) -> UITextPosition? {
        guard let p = position as? TerminalTextPosition else { return nil }
        let o = p.offset + offset
        guard o >= 0, o <= marked.length else { return nil }
        return TerminalTextPosition(o)
    }

    func position(from position: UITextPosition, in direction: UITextLayoutDirection, offset: Int) -> UITextPosition? {
        switch direction {
        case .left, .up: return self.position(from: position, offset: -offset)
        case .right, .down: return self.position(from: position, offset: offset)
        @unknown default: return nil
        }
    }

    func compare(_ position: UITextPosition, to other: UITextPosition) -> ComparisonResult {
        let a = (position as? TerminalTextPosition)?.offset ?? 0
        let b = (other as? TerminalTextPosition)?.offset ?? 0
        return a < b ? .orderedAscending : (a > b ? .orderedDescending : .orderedSame)
    }

    func offset(from: UITextPosition, to toPosition: UITextPosition) -> Int {
        let a = (from as? TerminalTextPosition)?.offset ?? 0
        let b = (toPosition as? TerminalTextPosition)?.offset ?? 0
        return b - a
    }

    var tokenizer: UITextInputTokenizer { stringTokenizer }

    func position(within range: UITextRange, farthestIn direction: UITextLayoutDirection) -> UITextPosition? {
        switch direction {
        case .left, .up: return range.start
        case .right, .down: return range.end
        @unknown default: return nil
        }
    }

    func characterRange(byExtending position: UITextPosition, in direction: UITextLayoutDirection) -> UITextRange? {
        guard let p = position as? TerminalTextPosition else { return nil }
        switch direction {
        case .left, .up: return TerminalTextRange(0, p.offset)
        case .right, .down: return TerminalTextRange(p.offset, marked.length)
        @unknown default: return nil
        }
    }

    func baseWritingDirection(for position: UITextPosition, in direction: UITextStorageDirection) -> NSWritingDirection {
        .leftToRight
    }

    func setBaseWritingDirection(_ writingDirection: NSWritingDirection, for range: UITextRange) {}

    /// Candidate window placement: the cursor rectangle from `on_cursor` (14.2).
    func firstRect(for range: UITextRange) -> CGRect { cursorRect }

    func caretRect(for position: UITextPosition) -> CGRect {
        let r = cursorRect
        return CGRect(x: r.minX, y: r.minY, width: 2, height: r.height)
    }

    func selectionRects(for range: UITextRange) -> [UITextSelectionRect] { [] }

    func closestPosition(to point: CGPoint) -> UITextPosition? { TerminalTextPosition(marked.length) }

    func closestPosition(to point: CGPoint, within range: UITextRange) -> UITextPosition? { range.end }

    func characterRange(at point: CGPoint) -> UITextRange? { nil }
}

// MARK: - Gesture recognizer delegate

extension TerminalInputView: UIGestureRecognizerDelegate {
    func gestureRecognizer(
        _ gestureRecognizer: UIGestureRecognizer,
        shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer
    ) -> Bool {
        // Pinch and the two-finger swipes may run together; the one-finger pan does not.
        let pair: [UIGestureRecognizer] = [gestureRecognizer, other]
        return pair.contains { $0 is UIPinchGestureRecognizer } && pair.contains { $0 is UISwipeGestureRecognizer }
    }
}

// MARK: - Edit menu (Copy, Select All, Search; Paste when input is allowed)

extension TerminalInputView: UIEditMenuInteractionDelegate {
    func editMenuInteraction(
        _ interaction: UIEditMenuInteraction,
        menuFor configuration: UIEditMenuConfiguration,
        suggestedActions: [UIMenuElement]
    ) -> UIMenu? {
        var children: [UIMenuElement] = []
        if selectionPoints != nil {
            children.append(UIAction(title: TerminalStrings.copy, image: UIImage(systemName: "doc.on.doc")) { [weak self] _ in
                self?.model?.copySelection()
            })
        }
        children.append(UIAction(title: TerminalStrings.selectAll) { [weak self] _ in
            self?.model?.selectAll()
            self?.pendingMenu = true
        })
        if selectionPoints != nil {
            children.append(UIAction(title: TerminalStrings.search, image: UIImage(systemName: "magnifyingglass")) { [weak self] _ in
                self?.model?.searchSelection()
            })
        }
        if !readOnly {
            children.append(UIAction(title: TerminalStrings.pasteAction, image: UIImage(systemName: "doc.on.clipboard")) { [weak self] _ in
                self?.model?.paste()
            })
        }
        return UIMenu(children: children)
    }
}

// MARK: - A selection handle

/// A selection handle drawn at the point the core reports (5.5: the core draws the highlight,
/// the shell the handles). A crimson knob below the point with a stem up to it; its touch
/// target is the 44 pt circle `TerminalGestureState.handleHitRadius` describes.
final class SelectionHandleView: UIView {
    private static let knob: CGFloat = 14
    private static let stem: CGFloat = 18

    init(label: String) {
        super.init(frame: CGRect(x: 0, y: 0, width: Self.knob, height: Self.knob + Self.stem))
        isUserInteractionEnabled = false
        backgroundColor = .clear
        isOpaque = false
        isAccessibilityElement = true
        accessibilityLabel = label
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    /// The start handle hangs above its point, the end handle below it.
    private var isStart = false

    /// The knob's centre in the superview (the handle's touch target).
    var knobCenter: CGPoint {
        CGPoint(x: frame.midX, y: isStart ? frame.minY + Self.knob / 2 : frame.maxY - Self.knob / 2)
    }

    func place(at point: CGPoint, isStart: Bool) {
        self.isStart = isStart
        let h = Self.knob + Self.stem
        frame = CGRect(
            x: point.x - Self.knob / 2,
            y: isStart ? point.y - h : point.y,
            width: Self.knob,
            height: h
        )
        setNeedsDisplay()
    }

    override func draw(_ rect: CGRect) {
        let color = UIColor(rgb: Brand.Palette.crimsonBright)
        color.setFill()
        let stemRect = CGRect(
            x: bounds.midX - 1,
            y: isStart ? Self.knob : 0,
            width: 2,
            height: Self.stem
        )
        UIBezierPath(rect: stemRect).fill()
        let knobRect = CGRect(x: 0, y: isStart ? 0 : Self.stem, width: Self.knob, height: Self.knob)
        UIBezierPath(ovalIn: knobRect).fill()
    }
}
