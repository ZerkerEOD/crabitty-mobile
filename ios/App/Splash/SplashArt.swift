import ImageIO
import SwiftUI
import UIKit

/// The splash picture: THE one place to swap it (owner item O9).
///
/// Until the owner approves the avatar animation's licence, no picture ships: `load()` finds
/// no file, and the splash omits the circle and centres the text (mobile.md 5.1). To add it,
/// copy the 512 x 512 GIF as `avatar.gif` into `ios/App/Resources/` (bundled with the app's
/// sources by project.yml); nothing else changes. Decoded with the platform's `CGImageSource`
/// (no library).
enum SplashArt {
    static let resourceName = "avatar"
    static let resourceExtension = "gif"

    /// The animated picture, or nil when none is bundled or it cannot be decoded.
    static func load(bundle: Bundle = .main) -> UIImage? {
        guard let url = bundle.url(forResource: resourceName, withExtension: resourceExtension),
              let data = try? Data(contentsOf: url) else {
            return nil
        }
        return animatedImage(from: data)
    }

    /// All frames of a GIF with their delays; a single frame gives a still image.
    static func animatedImage(from data: Data) -> UIImage? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil) else { return nil }
        let count = CGImageSourceGetCount(source)
        guard count > 0 else { return nil }
        var frames: [UIImage] = []
        var duration: Double = 0
        for index in 0..<count {
            guard let frame = CGImageSourceCreateImageAtIndex(source, index, nil) else { continue }
            frames.append(UIImage(cgImage: frame))
            duration += frameDelay(source: source, index: index)
        }
        guard let first = frames.first else { return nil }
        if frames.count == 1 { return first }
        return UIImage.animatedImage(with: frames, duration: duration)
    }

    /// A frame's delay in seconds; browsers' convention of 0.1 s for missing or tiny delays.
    private static func frameDelay(source: CGImageSource, index: Int) -> Double {
        guard let properties = CGImageSourceCopyPropertiesAtIndex(source, index, nil) as? [CFString: Any],
              let gif = properties[kCGImagePropertyGIFDictionary] as? [CFString: Any] else {
            return 0.1
        }
        let unclamped = gif[kCGImagePropertyGIFUnclampedDelayTime] as? Double
        let clamped = gif[kCGImagePropertyGIFDelayTime] as? Double
        let delay = unclamped ?? clamped ?? 0.1
        return delay < 0.02 ? 0.1 : delay
    }
}

/// Shows the (possibly animated) splash picture; a still first frame with Reduce Motion.
struct SplashArtView: UIViewRepresentable {
    let image: UIImage
    let animate: Bool

    func makeUIView(context: Context) -> UIImageView {
        let view = UIImageView()
        view.contentMode = .scaleAspectFill
        view.clipsToBounds = true
        view.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        view.setContentCompressionResistancePriority(.defaultLow, for: .vertical)
        view.isAccessibilityElement = false
        return view
    }

    func updateUIView(_ view: UIImageView, context: Context) {
        if animate {
            view.image = image
        } else {
            view.image = image.images?.first ?? image
        }
    }
}
