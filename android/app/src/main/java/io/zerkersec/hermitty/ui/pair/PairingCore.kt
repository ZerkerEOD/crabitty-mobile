package io.zerkersec.hermitty.ui.pair

/** The role a pairing offers or gave (mobile.md 5.2 wording). */
enum class PairRole { VIEW_ONLY, FULL_ACCESS, ADMIN }

/** What a pairing invitation says about the host (mobile.md 5.3 item 1). */
data class Invitation(
    val daemonName: String?,
    val fingerprint: String?,
    val role: PairRole?,
    /** Wall-clock expiry in ms since the epoch. */
    val expiresAtMs: Long?,
    val direct: List<String>,
    val hosted: Boolean,
    val joinsSync: Boolean,
)

/** What a scanned or pasted text is (`parse_pair_input`, offline). */
sealed interface PairInput {
    /** A pairing URI. [uri] is a secret: never logged, never shown. */
    class Pairing(val uri: String, val invitation: Invitation) : PairInput {
        override fun toString() = "Pairing(invitation=$invitation)"
    }

    /** A theme sync re-join URI (`k=join`, mobile.md 10). [uri] is a secret. */
    class SyncJoin(val uri: String) : PairInput {
        override fun toString() = "SyncJoin"
    }

    /** Anything else. */
    data object NotPairing : PairInput
}

/**
 * The daemon key the short-code check found (`FingerprintCheck`). [name] is the host's own name
 * when the check learnt one (`FingerprintCheck.daemon_name`; the short-code check learns none
 * today, so the screen shows the address instead).
 */
data class HostFingerprint(val keyId: String, val fingerprint: String, val endpoint: String, val name: String? = null)

/** A paired host. */
data class PairedHost(val id: String, val name: String)

/** A failed pairing step, as the plain sentence to show (mobile.md 5.3 item 4). */
class PairFailure(val sentence: String) : Exception(sentence)

/**
 * The part of `MobileCore` the pairing screens use. [MobileCorePairing] adapts the generated
 * bindings; the JVM tests use a fake. Every suspend function throws [PairFailure] on failure
 * (never a binding exception), and runs its work on the core's threads.
 */
interface PairingCore {
    /** Classifies a scanned or pasted text; offline and fast. */
    fun parse(text: String): PairInput

    /** `MobileCore::pair`: pairs with an invitation URI. */
    suspend fun pair(uri: String): PairedHost

    /** `MobileCore::pair_check`: dials [endpoint] unpinned, sends nothing, returns the key found. */
    suspend fun check(endpoint: String, shortCode: String): HostFingerprint

    /** `MobileCore::pair_confirmed`: dials pinned to [keyId] and sends the proof. */
    suspend fun confirm(endpoint: String, shortCode: String, keyId: String): PairedHost

    /** `MobileCore::sync_join` with a re-join URI. */
    suspend fun joinSync(uri: String)
}
