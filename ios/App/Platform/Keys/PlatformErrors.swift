import Foundation
import Security

/// Maps keychain and Security framework failures to the interface's `PlatformError`
/// (mobile.md 11.2). Messages name the operation and the status, never a value.
enum PlatformErrors {
    /// `errSecMissingEntitlement` (not exported to Swift on every SDK).
    static let missingEntitlement: OSStatus = -34018

    static func from(_ status: OSStatus, operation: String) -> PlatformError {
        switch status {
        case errSecUserCanceled:
            return .Cancelled
        case errSecInteractionNotAllowed:
            return .Unavailable(message: "\(operation): the keychain is locked until the phone is unlocked once")
        case missingEntitlement:
            return .Unavailable(message: "\(operation): the app is not entitled to its keychain group")
        case errSecNotAvailable:
            return .Unavailable(message: "\(operation): the keychain is not available")
        case errSecAuthFailed:
            return .Denied(message: "\(operation): not allowed")
        default:
            return .Failed(message: "\(operation) failed (status \(status))")
        }
    }

    static func from(_ failure: KeychainFailure) -> PlatformError {
        from(failure.status, operation: "keychain \(failure.operation)")
    }

    /// A `CFError` from the `SecKey` functions: its code is an `OSStatus`.
    static func from(_ error: Unmanaged<CFError>?, operation: String) -> PlatformError {
        guard let error = error?.takeRetainedValue() else {
            return .Failed(message: "\(operation) failed")
        }
        return from(OSStatus(truncatingIfNeeded: CFErrorGetCode(error)), operation: operation)
    }
}
