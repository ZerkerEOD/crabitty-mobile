import AVFoundation

/// The camera permission for QR pairing (mobile.md 5.3 item 6): asked when the scan screen
/// opens; refused, the screen offers paste and short code instead.
enum CameraPermission: Equatable {
    case authorized
    case notDetermined
    case denied
    case restricted
    /// No camera on this device (or the simulator).
    case unavailable

    static func current() -> CameraPermission {
        guard AVCaptureDevice.default(for: .video) != nil else { return .unavailable }
        return from(AVCaptureDevice.authorizationStatus(for: .video))
    }

    /// Asks the user when the answer is not known yet; otherwise returns the known answer.
    static func request() async -> CameraPermission {
        let now = current()
        guard now == .notDetermined else { return now }
        let granted = await withCheckedContinuation { (done: CheckedContinuation<Bool, Never>) in
            AVCaptureDevice.requestAccess(for: .video) { done.resume(returning: $0) }
        }
        return granted ? .authorized : .denied
    }

    /// Pure mapping (tested).
    static func from(_ status: AVAuthorizationStatus) -> CameraPermission {
        switch status {
        case .authorized: return .authorized
        case .notDetermined: return .notDetermined
        case .denied: return .denied
        case .restricted: return .restricted
        @unknown default: return .denied
        }
    }

    /// The sentence the scan screen shows when it cannot scan, nil when it can.
    var refusal: String? {
        switch self {
        case .authorized, .notDetermined: return nil
        case .denied: return "The camera is turned off for this app. Paste the pairing link or type the short code instead, or allow the camera in Settings."
        case .restricted: return "The camera is not allowed on this phone. Paste the pairing link or type the short code instead."
        case .unavailable: return "This device has no camera. Paste the pairing link or type the short code instead."
        }
    }
}
