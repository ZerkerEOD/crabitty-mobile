import Foundation

/// The APNs device token as the relay takes it (mobile.md 8.1): lower-case hex, no separators.
enum PushToken {
    private static let digits = Array("0123456789abcdef".utf8)

    static func hex(_ token: Data) -> String {
        var bytes = [UInt8]()
        bytes.reserveCapacity(token.count * 2)
        for byte in token {
            bytes.append(digits[Int(byte >> 4)])
            bytes.append(digits[Int(byte & 0x0F)])
        }
        return String(decoding: bytes, as: UTF8.self)
    }
}
