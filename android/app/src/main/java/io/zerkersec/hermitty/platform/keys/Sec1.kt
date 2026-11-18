package io.zerkersec.hermitty.platform.keys

import java.math.BigInteger
import java.security.interfaces.ECPublicKey

/**
 * The SEC1 uncompressed encoding of a P-256 public key, `0x04 ‖ x ‖ y` with 32-byte
 * big-endian coordinates (65 bytes), which `PlatformSigner.ensure_key` returns (mobile.md 11.2).
 * Pure JVM code.
 */
object Sec1 {
    /** Bytes per P-256 coordinate. */
    const val COORDINATE_BYTES = 32

    /** Bytes of an uncompressed point. */
    const val POINT_BYTES = 1 + 2 * COORDINATE_BYTES

    /** The uncompressed point of [key]; refuses a key on a curve other than a 256-bit one. */
    fun uncompressed(key: ECPublicKey): ByteArray {
        val fieldBits = key.params.curve.field.fieldSize
        require(fieldBits == COORDINATE_BYTES * 8) { "not a P-256 key" }
        return uncompressed(key.w.affineX, key.w.affineY)
    }

    /** The uncompressed point of the affine coordinates [x] and [y]. */
    fun uncompressed(x: BigInteger, y: BigInteger): ByteArray {
        val out = ByteArray(POINT_BYTES)
        out[0] = 0x04
        writeCoordinate(x, out, 1)
        writeCoordinate(y, out, 1 + COORDINATE_BYTES)
        return out
    }

    private fun writeCoordinate(v: BigInteger, out: ByteArray, at: Int) {
        require(v.signum() >= 0 && v.bitLength() <= COORDINATE_BYTES * 8) { "coordinate out of range" }
        // Big-endian two's complement: at most one leading zero byte beyond 32, or fewer bytes.
        val raw = v.toByteArray()
        val start = if (raw.size > COORDINATE_BYTES) raw.size - COORDINATE_BYTES else 0
        val len = raw.size - start
        System.arraycopy(raw, start, out, at + COORDINATE_BYTES - len, len)
    }
}
