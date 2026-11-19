package io.zerkersec.crabitty.ui.pair

import io.zerkersec.crabitty.core.CoreException
import io.zerkersec.crabitty.core.CoreLibrary
import io.zerkersec.crabitty.core.DeviceRole
import io.zerkersec.crabitty.core.FingerprintCheck
import io.zerkersec.crabitty.core.HostSummary
import io.zerkersec.crabitty.core.MobileCoreInterface
import io.zerkersec.crabitty.core.PairInputKind
import io.zerkersec.crabitty.core.PairPreview
import io.zerkersec.crabitty.core.parsePairInput
import io.zerkersec.crabitty.ui.app.CoreUnavailableException
import kotlin.coroutines.cancellation.CancellationException

/**
 * [PairingCore] over the generated bindings (mobile.md 11.2). [core] gives the app's one
 * `MobileCore`, started on first use by the app (`AppCore`), off the main thread. Every
 * `CoreException` becomes a [PairFailure] with a plain sentence ([sentenceOf]), and a core that
 * cannot start one with the app's sentence; the W0 stubs' `NotImplemented` reads "not
 * available yet", so the screens stay usable before the core is filled in.
 */
class MobileCorePairing(private val core: suspend () -> MobileCoreInterface) : PairingCore {
    constructor(core: MobileCoreInterface) : this({ core })

    override fun parse(text: String): PairInput {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return PairInput.NotPairing
        val preview = try {
            CoreLibrary.ensureLoaded()
            parsePairInput(trimmed)
        } catch (e: RuntimeException) {
            // Library missing or a binding failure: treat the text as unreadable.
            return PairInput.NotPairing
        } catch (e: UnsatisfiedLinkError) {
            return PairInput.NotPairing
        }
        return when (preview.kind) {
            PairInputKind.INVITATION -> PairInput.Pairing(trimmed, preview.toInvitation())
            PairInputKind.SYNC_JOIN -> PairInput.SyncJoin(trimmed)
            PairInputKind.UNKNOWN -> PairInput.NotPairing
        }
    }

    override suspend fun pair(uri: String): PairedHost = call { it.pair(uri).toPaired() }

    override suspend fun check(endpoint: String, shortCode: String): HostFingerprint =
        call { it.pairCheck(endpoint, shortCode).toFingerprint() }

    override suspend fun confirm(endpoint: String, shortCode: String, keyId: String): PairedHost =
        call { it.pairConfirmed(endpoint, shortCode, keyId).toPaired() }

    override suspend fun joinSync(uri: String) {
        call { it.syncJoin(uri) }
    }

    private suspend fun <T> call(block: suspend (MobileCoreInterface) -> T): T = try {
        block(core())
    } catch (e: CancellationException) {
        throw e
    } catch (e: CoreException) {
        throw PairFailure(sentenceOf(e))
    } catch (e: CoreUnavailableException) {
        throw PairFailure(e.message ?: ErrorText.UNEXPECTED)
    } catch (e: RuntimeException) {
        throw PairFailure(ErrorText.UNEXPECTED)
    }

    companion object {
        /** The sentence for a core error (mobile.md 5.3 item 4). */
        fun sentenceOf(e: CoreException): String = when (e) {
            is CoreException.KeyChanged -> ErrorText.KEY_CHANGED
            is CoreException.NotPaired -> ErrorText.NOT_PAIRED
            is CoreException.ReadOnly -> ErrorText.READ_ONLY
            is CoreException.NotImplemented -> ErrorText.NOT_AVAILABLE
            // Invalid, Unreachable, Refused, Expired, Exists, Limited, Platform, Storage,
            // Internal: the core's message is the sentence (sanitised, fixed texts).
            else -> ErrorText.sentence(ErrorText.detailText(e, ErrorText.UNEXPECTED))
        }

        internal fun PairPreview.toInvitation() = Invitation(
            daemonName = daemonName,
            fingerprint = fingerprint,
            role = role?.toPairRole(),
            expiresAtMs = expiresMs?.toLong(),
            direct = direct,
            hosted = hosted,
            joinsSync = joinsSync,
        )

        private fun DeviceRole.toPairRole() = when (this) {
            DeviceRole.READ_ONLY -> PairRole.VIEW_ONLY
            DeviceRole.READ_WRITE -> PairRole.FULL_ACCESS
            DeviceRole.ADMIN -> PairRole.ADMIN
        }

        private fun HostSummary.toPaired() = PairedHost(id = id, name = label ?: name)

        private fun FingerprintCheck.toFingerprint() =
            HostFingerprint(
                keyId = keyId,
                fingerprint = fingerprint,
                endpoint = endpoint,
                name = daemonName?.trim()?.takeIf { it.isNotEmpty() },
            )
    }
}
