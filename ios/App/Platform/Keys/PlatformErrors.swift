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
            return .unavailable("\(operation): the keychain is locked until the phone is unlocked once")
        case missingEntitlement:
            return .unavailable("\(operation): the app is not entitled to its keychain group")
        case errSecNotAvailable:
            return .unavailable("\(operation): the keychain is not available")
        case errSecAuthFailed:
            return .denied("\(operation): not allowed")
        default:
            return .failed("\(operation) failed (status \(status))")
        }
    }

    static func from(_ failure: KeychainFailure) -> PlatformError {
        from(failure.status, operation: "keychain \(failure.operation)")
    }

    /// A `CFError` from the `SecKey` functions: its code is an `OSStatus`.
    static func from(_ error: Unmanaged<CFError>?, operation: String) -> PlatformError {
        guard let error = error?.takeRetainedValue() else {
            return .failed("\(operation) failed")
        }
        return from(OSStatus(truncatingIfNeeded: CFErrorGetCode(error)), operation: operation)
    }
}
