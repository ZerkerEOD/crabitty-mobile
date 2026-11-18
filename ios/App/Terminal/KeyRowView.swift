import UIKit

/// The on-screen key row above the soft keyboard (mobile.md 5.5), the terminal input view's
/// `inputAccessoryView`. Items come from the settings (`Settings.keyRow`, edited in Settings);
/// the default row is `TerminalKeyMapping.defaultKeyRow`. The row scrolls sideways when it
/// does not fit. Keys that move the cursor repeat while held.
final class KeyRowView: UIInputView {

    /// A key row tap, already mapped.
    var onAction: ((TerminalKeyMapping.KeyRowAction) -> Void)?
    /// A key from the function page (F1 to F12) or a repeat of a held key.
    var onKey: ((KeyCode, _ isRepeat: Bool) -> Void)?

    private let scroll = UIScrollView()
    private let stack = UIStackView()
    private var items: [KeyRowItem] = TerminalKeyMapping.defaultKeyRow
    private var showingFunctions = false
    private var sticky = StickyModifiers()
    private var repeatTimer: Timer?

    init() {
        super.init(frame: CGRect(x: 0, y: 0, width: 0, height: 48), inputViewStyle: .keyboard)
        allowsSelfSizing = true
        backgroundColor = UIColor(terminalRGB: Brand.Palette.ink2)
        autoresizingMask = [.flexibleWidth]

        scroll.showsHorizontalScrollIndicator = false
        scroll.alwaysBounceHorizontal = true
        scroll.translatesAutoresizingMaskIntoConstraints = false
        addSubview(scroll)

        stack.axis = .horizontal
        stack.spacing = 6
        stack.alignment = .center
        stack.translatesAutoresizingMaskIntoConstraints = false
        scroll.addSubview(stack)

        NSLayoutConstraint.activate([
            scroll.leadingAnchor.constraint(equalTo: safeAreaLayoutGuide.leadingAnchor),
            scroll.trailingAnchor.constraint(equalTo: safeAreaLayoutGuide.trailingAnchor),
            scroll.topAnchor.constraint(equalTo: topAnchor),
            scroll.bottomAnchor.constraint(equalTo: bottomAnchor),
            stack.leadingAnchor.constraint(equalTo: scroll.contentLayoutGuide.leadingAnchor, constant: 6),
            stack.trailingAnchor.constraint(equalTo: scroll.contentLayoutGuide.trailingAnchor, constant: -6),
            stack.topAnchor.constraint(equalTo: scroll.contentLayoutGuide.topAnchor, constant: 4),
            stack.bottomAnchor.constraint(equalTo: scroll.contentLayoutGuide.bottomAnchor, constant: -4),
            stack.heightAnchor.constraint(equalTo: scroll.frameLayoutGuide.heightAnchor, constant: -8),
        ])

        registerForTraitChanges([UITraitPreferredContentSizeCategory.self]) { (view: KeyRowView, _: UITraitCollection) in
            view.invalidateIntrinsicContentSize()
        }
        accessibilityLabel = "Terminal keys"
        rebuild()
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    deinit { repeatTimer?.invalidate() }

    override var intrinsicContentSize: CGSize {
        let font = UIFont.preferredFont(forTextStyle: .body)
        return CGSize(width: UIView.noIntrinsicMetric, height: max(48, ceil(font.lineHeight) + 24))
    }

    /// Sets the items (from the settings); an empty list means the default row.
    func setItems(_ newItems: [KeyRowItem]) {
        let resolved = newItems.isEmpty ? TerminalKeyMapping.defaultKeyRow : newItems
        guard resolved != items else { return }
        items = resolved
        showingFunctions = false
        rebuild()
    }

    /// Shows the sticky modifier state on the Ctrl and Alt keys.
    func setSticky(_ state: StickyModifiers) {
        guard state != sticky else { return }
        sticky = state
        for case let button as KeyRowButton in stack.arrangedSubviews {
            if case .item(.ctrl) = button.kind { button.applyStyle(state: state.ctrl.state) }
            if case .item(.alt) = button.kind { button.applyStyle(state: state.alt.state) }
        }
    }

    // MARK: Building

    private func rebuild() {
        stopRepeat()
        stack.arrangedSubviews.forEach { $0.removeFromSuperview() }
        if showingFunctions {
            let back = KeyRowButton(kind: .back, title: "\u{2190} Keys", spoken: "Back to keys")
            back.addTarget(self, action: #selector(tapped(_:)), for: .touchUpInside)
            stack.addArrangedSubview(back)
            for (i, code) in TerminalKeyMapping.functionKeys.enumerated() {
                let b = KeyRowButton(kind: .function(code), title: "F\(i + 1)", spoken: "F\(i + 1)")
                b.addTarget(self, action: #selector(tapped(_:)), for: .touchUpInside)
                stack.addArrangedSubview(b)
            }
        } else {
            for item in items {
                let b = KeyRowButton(
                    kind: .item(item),
                    title: TerminalKeyMapping.title(for: item),
                    spoken: TerminalKeyMapping.accessibilityName(for: item)
                )
                if case .key(let code) = TerminalKeyMapping.action(for: item), KeyRepeat.repeats(code) {
                    b.addTarget(self, action: #selector(pressedDown(_:)), for: .touchDown)
                    b.addTarget(self, action: #selector(released(_:)), for: [.touchUpInside, .touchUpOutside, .touchCancel, .touchDragExit])
                } else {
                    b.addTarget(self, action: #selector(tapped(_:)), for: .touchUpInside)
                }
                if item == .ctrl { b.applyStyle(state: sticky.ctrl.state) }
                if item == .alt { b.applyStyle(state: sticky.alt.state) }
                stack.addArrangedSubview(b)
            }
        }
        scroll.setContentOffset(.zero, animated: false)
    }

    // MARK: Actions

    @objc private func tapped(_ sender: KeyRowButton) {
        UIDevice.current.playInputClick()
        switch sender.kind {
        case .back:
            showingFunctions = false
            rebuild()
        case .function(let code):
            onKey?(code, false)
        case .item(let item):
            let action = TerminalKeyMapping.action(for: item)
            if action == .functionPage {
                showingFunctions = true
                rebuild()
                return
            }
            onAction?(action)
        }
    }

    @objc private func pressedDown(_ sender: KeyRowButton) {
        guard case .item(let item) = sender.kind, case .key(let code) = TerminalKeyMapping.action(for: item) else { return }
        UIDevice.current.playInputClick()
        onAction?(.key(code))
        stopRepeat()
        // Timers on the main run loop fire on the main thread.
        let first = Timer(timeInterval: KeyRepeat.initialDelay, repeats: false) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self else { return }
                let again = Timer(timeInterval: KeyRepeat.interval, repeats: true) { [weak self] _ in
                    MainActor.assumeIsolated { self?.onKey?(code, true) }
                }
                RunLoop.main.add(again, forMode: .common)
                self.repeatTimer = again
            }
        }
        RunLoop.main.add(first, forMode: .common)
        repeatTimer = first
    }

    @objc private func released(_ sender: KeyRowButton) {
        stopRepeat()
    }

    private func stopRepeat() {
        repeatTimer?.invalidate()
        repeatTimer = nil
    }
}

extension KeyRowView: UIInputViewAudioFeedback {
    var enableInputClicksWhenVisible: Bool { true }
}

/// One key of the row: at least 44 × 44 pt (14.4), the body text style (follows the system
/// text size), a spoken name.
final class KeyRowButton: UIButton {
    enum Kind {
        case item(KeyRowItem)
        case function(KeyCode)
        case back
    }

    let kind: Kind

    init(kind: Kind, title: String, spoken: String) {
        self.kind = kind
        super.init(frame: .zero)
        var config = UIButton.Configuration.filled()
        config.title = title
        config.baseForegroundColor = UIColor(terminalRGB: Brand.Palette.chalk)
        config.baseBackgroundColor = UIColor(terminalRGB: Brand.Palette.ink4)
        config.cornerStyle = .medium
        config.contentInsets = NSDirectionalEdgeInsets(top: 6, leading: 10, bottom: 6, trailing: 10)
        config.titleTextAttributesTransformer = UIConfigurationTextAttributesTransformer { attrs in
            var a = attrs
            a.font = UIFont.preferredFont(forTextStyle: .body)
            return a
        }
        configuration = config
        titleLabel?.adjustsFontForContentSizeCategory = true
        accessibilityLabel = spoken
        accessibilityTraits = [.button, .keyboardKey]
        translatesAutoresizingMaskIntoConstraints = false
        NSLayoutConstraint.activate([
            widthAnchor.constraint(greaterThanOrEqualToConstant: 44),
            heightAnchor.constraint(greaterThanOrEqualToConstant: 40),
        ])
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    /// Ctrl and Alt: off (plain), armed for one key (crimson), locked (bright crimson).
    func applyStyle(state: StickyModifier.State) {
        guard var config = configuration else { return }
        switch state {
        case .off:
            config.baseBackgroundColor = UIColor(terminalRGB: Brand.Palette.ink4)
            accessibilityValue = "Off"
            accessibilityTraits = [.button, .keyboardKey]
        case .once:
            config.baseBackgroundColor = UIColor(terminalRGB: Brand.Palette.crimson)
            accessibilityValue = "On for the next key"
            accessibilityTraits = [.button, .keyboardKey, .selected]
        case .locked:
            config.baseBackgroundColor = UIColor(terminalRGB: Brand.Palette.crimsonBright)
            accessibilityValue = "Locked"
            accessibilityTraits = [.button, .keyboardKey, .selected]
        }
        configuration = config
    }
}

extension UIColor {
    /// A colour from a 0xRRGGBB palette constant of `Brand.Palette`.
    convenience init(terminalRGB rgb: UInt32) {
        self.init(
            red: CGFloat((rgb >> 16) & 0xFF) / 255,
            green: CGFloat((rgb >> 8) & 0xFF) / 255,
            blue: CGFloat(rgb & 0xFF) / 255,
            alpha: 1
        )
    }
}
