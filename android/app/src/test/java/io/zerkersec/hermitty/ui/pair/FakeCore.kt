package io.zerkersec.hermitty.ui.pair

/** A scripted [PairingCore] that records every call (JVM tests). */
class FakeCore : PairingCore {
    val calls = mutableListOf<String>()
    var parsed: PairInput = PairInput.NotPairing
    var failNext: String? = null
    var found = HostFingerprint("0123456789abcdef0123456789abcdef", "SHA256:AAAAAAAAAAAAAAAAAAAAAA", "192.0.2.1:7300")

    override fun parse(text: String): PairInput {
        calls += "parse"
        return parsed
    }

    override suspend fun pair(uri: String): PairedHost {
        calls += "pair $uri"
        fail()
        return PairedHost("host-1", "desk")
    }

    override suspend fun check(endpoint: String, shortCode: String): HostFingerprint {
        calls += "check $endpoint $shortCode"
        fail()
        return found
    }

    override suspend fun confirm(endpoint: String, shortCode: String, keyId: String): PairedHost {
        calls += "confirm $endpoint $shortCode $keyId"
        fail()
        return PairedHost(keyId, "desk")
    }

    override suspend fun joinSync(uri: String) {
        calls += "joinSync $uri"
        fail()
    }

    private fun fail() {
        failNext?.let {
            failNext = null
            throw PairFailure(it)
        }
    }
}
