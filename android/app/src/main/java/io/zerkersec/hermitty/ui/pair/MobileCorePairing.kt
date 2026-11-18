package io.zerkersec.hermitty.ui.pair

import io.zerkersec.hermitty.core.CoreException
import io.zerkersec.hermitty.core.CoreLibrary
import io.zerkersec.hermitty.core.DeviceRole
import io.zerkersec.hermitty.core.FingerprintCheck
import io.zerkersec.hermitty.core.HostSummary
import io.zerkersec.hermitty.core.MobileCoreInterface
import io.zerkersec.hermitty.core.PairInputKind
import io.zerkersec.hermitty.core.PairPreview
import io.zerkersec.hermitty.core.parsePairInput
import kotlin.coroutines.cancellation.CancellationException

/**
 * [PairingCore] over the generated bindings (mobile.md 11.2). [core] is the app's one
 * `MobileCore` (ANDAPP creates it). Every `CoreException` becomes a [PairFailure] with a plain
 * sentence ([sentenceOf]); the W0 stubs' `NotImplemented` reads "not available yet", so the
 * screens stay usable before the core is filled in.
 */
class MobileCorePairing(private val core: MobileCoreInterface) : PairingCore {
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

    override suspend fun pair(uri: String): PairedHost = call { core.pair(uri).toPaired() }

    override suspend fun check(endpoint: String, shortCode: String): HostFingerprint =
        call { core.pairCheck(endpoint, shortCode).toFingerprint() }

    override suspend fun confirm(endpoint: String, shortCode: String, keyId: String): PairedHost =
        call { core.pairConfirmed(endpoint, shortCode, keyId).toPaired() }

    override suspend fun joinSync(uri: String) {
        call { core.syncJoin(uri) }
    }

    private inline fun <T> call(block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: CoreException) {
        throw PairFailure(sentenceOf(e))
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
            else -> ErrorText.sentence(ErrorText.fieldText(e.message, ErrorText.UNEXPECTED))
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
            HostFingerprint(keyId = keyId, fingerprint = fingerprint, endpoint = endpoint)
    }
}
