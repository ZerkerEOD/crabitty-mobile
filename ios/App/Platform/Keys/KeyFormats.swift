import Foundation

/// Byte formats at the signer boundary (mobile.md 6.1, 11.2), checked before anything crosses
/// to the core.
///
/// - `ensure_key` returns the SEC1 uncompressed point: `0x04 ‖ X ‖ Y`, 65 bytes. This is
///   exactly what `SecKeyCopyExternalRepresentation` gives for a P-256 public key (ANSI X9.63).
/// - `sign` returns "DER as the platform returns it": `SecKeyCreateSignature` with
///   `.ecdsaSignatureMessageX962SHA256` gives the X9.62 `ECDSA-Sig-Value`
///   (`SEQUENCE { r INTEGER, s INTEGER }`, DER), which the core converts to `r ‖ s`. It is
///   passed through unchanged; the check only refuses something that is not that structure.
enum KeyFormats {
    /// A P-256 public key in SEC1 uncompressed form.
    static func isUncompressedP256Point(_ data: Data) -> Bool {
        data.count == 65 && data.first == 0x04
    }

    /// A DER `ECDSA-Sig-Value` whose integers fit P-256 (each 1 to 33 bytes, positive,
    /// minimally encoded), with nothing after the sequence.
    static func isDERECDSASignature(_ data: Data) -> Bool {
        let bytes = [UInt8](data)
        // P-256 signatures are at most 72 bytes, so the short length form is the only one.
        guard bytes.count >= 8, bytes.count <= 72, bytes[0] == 0x30 else { return false }
        guard Int(bytes[1]) == bytes.count - 2 else { return false }
        var index = 2
        for _ in 0..<2 {
            guard index + 2 <= bytes.count, bytes[index] == 0x02 else { return false }
            let length = Int(bytes[index + 1])
            index += 2
            guard length >= 1, length <= 33, index + length <= bytes.count else { return false }
            let first = bytes[index]
            if first & 0x80 != 0 { return false }                     // negative
            if length > 1, first == 0x00, bytes[index + 1] & 0x80 == 0 { return false } // not minimal
            if length == 33, first != 0x00 { return false }           // more than 256 bits
            index += length
        }
        return index == bytes.count
    }
}
