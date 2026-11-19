package io.zerkersec.crabitty.platform.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The registration state machine (mobile.md 8.2 step 1, 8.4). */
class RegistrationMachineTest {
    private var counter = 0
    private val machine = RegistrationMachine { "ct-${++counter}" }
    private val up = Delivery.UnifiedPush("org.example.distributor")
    private val up2 = Delivery.UnifiedPush("org.example.other")
    private val endpoint = "https://push.example.org/up/1"

    /** Runs events from [start]; returns the final state and every effect in order. */
    private fun run(start: RegState, vararg events: RegEvent): Pair<RegState, List<RegEffect>> {
        var s = start
        val effects = mutableListOf<RegEffect>()
        for (e in events) {
            val t = machine.reduce(s, e)
            s = t.state
            effects += t.effects
        }
        return s to effects
    }

    @Test
    fun fcmHappyPath() {
        val (s, fx) = run(RegState.Off, RegEvent.Choose(Delivery.Fcm), RegEvent.FcmToken("tok"))
        val hash = RegistrationMachine.sha256Hex("tok")
        assertEquals(RegState.Registering(Delivery.Fcm, hash), s)
        assertEquals(listOf(RegEffect.RequestFcmToken, RegEffect.CoreRegisterFcm("tok", hash)), fx)
        val (done, fx2) = run(s, RegEvent.CoreRegistered(hash))
        assertEquals(RegState.Registered(Delivery.Fcm, hash), done)
        assertTrue(fx2.isEmpty())
    }

    @Test
    fun sameFcmTokenIsNotRegisteredTwiceButANewOneIs() {
        val hash = RegistrationMachine.sha256Hex("tok")
        val registered = RegState.Registered(Delivery.Fcm, hash)
        assertEquals(Transition(registered), machine.reduce(registered, RegEvent.FcmToken("tok")))
        val t = machine.reduce(registered, RegEvent.FcmToken("tok2"))
        val hash2 = RegistrationMachine.sha256Hex("tok2")
        assertEquals(RegState.Registering(Delivery.Fcm, hash2), t.state)
        assertEquals(listOf<RegEffect>(RegEffect.CoreRegisterFcm("tok2", hash2)), t.effects)
    }

    @Test
    fun refreshAlwaysReRegisters() {
        val hash = RegistrationMachine.sha256Hex("tok")
        val (s, fx) = run(RegState.Registered(Delivery.Fcm, hash), RegEvent.Refresh, RegEvent.FcmToken("tok"))
        assertEquals(RegState.Registering(Delivery.Fcm, hash), s)
        assertEquals(listOf(RegEffect.RequestFcmToken, RegEffect.CoreRegisterFcm("tok", hash)), fx)
    }

    @Test
    fun fcmTokenIgnoredWhenNotChosen() {
        assertEquals(Transition(RegState.Off), machine.reduce(RegState.Off, RegEvent.FcmToken("tok")))
        val upState = RegState.AwaitingToken(up, "ct-9")
        assertEquals(Transition(upState), machine.reduce(upState, RegEvent.FcmToken("tok")))
    }

    @Test
    fun fcmUnavailableFails() {
        val (s, _) = run(RegState.Off, RegEvent.Choose(Delivery.Fcm), RegEvent.FcmUnavailable)
        assertEquals(RegState.Failed(Delivery.Fcm, FailReason.FCM_UNAVAILABLE), s)
        val (s2, _) = run(RegState.Off, RegEvent.Choose(Delivery.Fcm), RegEvent.FcmNoToken)
        assertEquals(RegState.Failed(Delivery.Fcm, FailReason.FCM_NO_TOKEN), s2)
    }

    @Test
    fun unifiedPushHappyPath() {
        val (s, fx) = run(RegState.Off, RegEvent.Choose(up), RegEvent.UpEndpoint("ct-1", endpoint))
        val hash = RegistrationMachine.sha256Hex(endpoint)
        assertEquals(RegState.Registering(up, hash, "ct-1"), s)
        assertEquals(
            listOf(RegEffect.UpRegister(up.distributor, "ct-1"), RegEffect.CoreRegisterWebPush(endpoint, hash)),
            fx,
        )
        val (done, _) = run(s, RegEvent.CoreRegistered(hash))
        assertEquals(RegState.Registered(up, hash, "ct-1"), done)
    }

    @Test
    fun foreignConnectorTokensAreDropped() {
        val waiting = RegState.AwaitingToken(up, "ct-1")
        for (e in listOf(
            RegEvent.UpEndpoint("forged", endpoint),
            RegEvent.UpFailed("forged"),
            RegEvent.UpUnregistered("forged"),
        )) {
            assertEquals(e.toString(), Transition(waiting), machine.reduce(waiting, e))
        }
        assertEquals(Transition(RegState.Off), machine.reduce(RegState.Off, RegEvent.UpEndpoint("ct-1", endpoint)))
    }

    @Test
    fun badEndpointFails() {
        val (s, fx) = run(RegState.Off, RegEvent.Choose(up), RegEvent.UpEndpoint("ct-1", "http://push.example.org/x"))
        assertEquals(RegState.Failed(up, FailReason.BAD_ENDPOINT, "ct-1"), s)
        assertEquals(listOf<RegEffect>(RegEffect.UpRegister(up.distributor, "ct-1")), fx)
    }

    @Test
    fun distributorRefusalAndDrop() {
        val (s, _) = run(RegState.Off, RegEvent.Choose(up), RegEvent.UpFailed("ct-1"))
        assertEquals(RegState.Failed(up, FailReason.DISTRIBUTOR_REFUSED, "ct-1"), s)

        val hash = RegistrationMachine.sha256Hex(endpoint)
        val t = machine.reduce(RegState.Registered(up, hash, "ct-1"), RegEvent.UpUnregistered("ct-1"))
        assertEquals(RegState.Failed(up, FailReason.DISTRIBUTOR_DROPPED, null), t.state)
        assertEquals(listOf<RegEffect>(RegEffect.CoreUnregister), t.effects)

        val m = machine.reduce(RegState.Registered(up, hash, "ct-1"), RegEvent.DistributorMissing)
        assertEquals(RegState.Failed(up, FailReason.DISTRIBUTOR_MISSING, null), m.state)
        assertEquals(listOf<RegEffect>(RegEffect.CoreUnregister), m.effects)
    }

    @Test
    fun reChoosingTheSameDistributorKeepsTheConnectorToken() {
        val hash = RegistrationMachine.sha256Hex(endpoint)
        val t = machine.reduce(RegState.Registered(up, hash, "ct-7"), RegEvent.Choose(up))
        assertEquals(RegState.AwaitingToken(up, "ct-7"), t.state)
        assertEquals(listOf<RegEffect>(RegEffect.UpRegister(up.distributor, "ct-7")), t.effects)
        // The distributor answers with the same endpoint: registered again with the core.
        val t2 = machine.reduce(t.state, RegEvent.UpEndpoint("ct-7", endpoint))
        assertEquals(listOf<RegEffect>(RegEffect.CoreRegisterWebPush(endpoint, hash)), t2.effects)
    }

    @Test
    fun switchingReleasesThePreviousDelivery() {
        val hash = RegistrationMachine.sha256Hex(endpoint)
        val fromUp = machine.reduce(RegState.Registered(up, hash, "ct-7"), RegEvent.Choose(up2))
        assertEquals(RegState.AwaitingToken(up2, "ct-1"), fromUp.state)
        assertEquals(
            listOf(RegEffect.UpUnregister(up.distributor, "ct-7"), RegEffect.UpRegister(up2.distributor, "ct-1")),
            fromUp.effects,
        )
        // The old distributor's UNREGISTERED answer carries the old token and is ignored.
        assertEquals(Transition(fromUp.state), machine.reduce(fromUp.state, RegEvent.UpUnregistered("ct-7")))

        val fromFcm = machine.reduce(RegState.Registered(Delivery.Fcm, "h"), RegEvent.Choose(up))
        assertEquals(listOf(RegEffect.DropFcmToken, RegEffect.UpRegister(up.distributor, "ct-2")), fromFcm.effects)

        val toFcm = machine.reduce(RegState.Registered(up, hash, "ct-7"), RegEvent.Choose(Delivery.Fcm))
        assertEquals(listOf(RegEffect.UpUnregister(up.distributor, "ct-7"), RegEffect.RequestFcmToken), toFcm.effects)
    }

    @Test
    fun turningOffUnregisters() {
        val hash = RegistrationMachine.sha256Hex(endpoint)
        val t = machine.reduce(RegState.Registered(up, hash, "ct-7"), RegEvent.Choose(Delivery.None))
        assertEquals(RegState.Off, t.state)
        assertEquals(listOf(RegEffect.UpUnregister(up.distributor, "ct-7"), RegEffect.CoreUnregister), t.effects)

        val f = machine.reduce(RegState.Registered(Delivery.Fcm, "h"), RegEvent.Choose(Delivery.None))
        assertEquals(listOf(RegEffect.DropFcmToken, RegEffect.CoreUnregister), f.effects)

        assertEquals(Transition(RegState.Off), machine.reduce(RegState.Off, RegEvent.Choose(Delivery.None)))
    }

    @Test
    fun coreAnswersForAnOldTokenAreIgnored() {
        val registering = RegState.Registering(Delivery.Fcm, "new")
        assertEquals(Transition(registering), machine.reduce(registering, RegEvent.CoreRegistered("old")))
        assertEquals(Transition(registering), machine.reduce(registering, RegEvent.CoreFailed("old", FailReason.INTERNAL)))
        val failed = machine.reduce(registering, RegEvent.CoreFailed("new", FailReason.RELAY_UNREACHABLE))
        assertEquals(RegState.Failed(Delivery.Fcm, FailReason.RELAY_UNREACHABLE), failed.state)
    }

    @Test
    fun retryAfterFailureAsksAgain() {
        val failed = RegState.Failed(up, FailReason.RELAY_UNREACHABLE, "ct-4")
        val t = machine.reduce(failed, RegEvent.Refresh)
        assertEquals(RegState.AwaitingToken(up, "ct-4"), t.state)
        assertEquals(listOf<RegEffect>(RegEffect.UpRegister(up.distributor, "ct-4")), t.effects)
        // A dropped registration has no token left: a new one is made.
        val dropped = RegState.Failed(up, FailReason.DISTRIBUTOR_DROPPED, null)
        assertEquals(RegState.AwaitingToken(up, "ct-1"), machine.reduce(dropped, RegEvent.Refresh).state)
        assertEquals(Transition(RegState.Off), machine.reduce(RegState.Off, RegEvent.Refresh))
    }
}
