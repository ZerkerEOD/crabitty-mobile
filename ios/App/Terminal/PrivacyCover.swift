import UIKit

/// The cover over terminal content in the app switcher and while the screen is recorded or
/// mirrored (mobile.md 15.2 P3, 5.8 "hide content in the app switcher and screenshots",
/// default on). UIKit, added to the window synchronously in `sceneWillResignActive`, so the
/// switcher's snapshot (taken after that callback) shows the cover, not the terminal.
///
/// iOS has no equivalent of Android's `FLAG_SECURE` for screenshots: a screenshot taken while
/// the app is active is not blocked (15.2 names the cover and the capture notification only).
@MainActor
enum PrivacyCover {
    private static weak var cover: UIView?

    static func show(on window: UIWindow?) {
        guard let window else { return }
        if let existing = cover, existing.window === window {
            window.bringSubviewToFront(existing)
            return
        }
        cover?.removeFromSuperview()
        let view = UIView(frame: window.bounds)
        view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.backgroundColor = UIColor(terminalRGB: Brand.Palette.ink)
        let mark = UIImageView(image: UIImage(systemName: "lock.fill"))
        mark.tintColor = UIColor(terminalRGB: Brand.Palette.crimson)
        mark.preferredSymbolConfiguration = UIImage.SymbolConfiguration(pointSize: 40, weight: .regular)
        mark.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(mark)
        NSLayoutConstraint.activate([
            mark.centerXAnchor.constraint(equalTo: view.centerXAnchor),
            mark.centerYAnchor.constraint(equalTo: view.centerYAnchor),
        ])
        view.isAccessibilityElement = false
        window.addSubview(view)
        cover = view
    }

    static func hide() {
        cover?.removeFromSuperview()
        cover = nil
    }
}
