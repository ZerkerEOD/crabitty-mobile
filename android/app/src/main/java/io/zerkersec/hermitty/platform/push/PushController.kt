package io.zerkersec.hermitty.platform.push

import android.content.Context
import io.zerkersec.hermitty.brand.Brand
import io.zerkersec.hermitty.core.CoreException
import io.zerkersec.hermitty.core.CoreLibrary
import io.zerkersec.hermitty.core.MobileCore
import io.zerkersec.hermitty.core.PushProvider
import io.zerkersec.hermitty.core.PushRegistration
import io.zerkersec.hermitty.core.RelayPushInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.UUID

/** One choice in the settings screen's delivery picker (5.8). */
sealed class DeliveryOption {
    abstract val delivery: Delivery

    data object Off : DeliveryOption() {
        override val delivery: Delivery get() = Delivery.None
    }

    /** Firebase; offered on the `play` flavour only, [available] false without the owner's configuration (O4). */
    data class Firebase(val available: Boolean) : DeliveryOption() {
        override val delivery: Delivery get() = Delivery.Fcm
    }

    data class UnifiedPush(val distributor: Distributor) : DeliveryOption() {
        override val delivery: Delivery get() = Delivery.UnifiedPush(distributor.packageName)
    }
}

/** What the settings screen shows about push. */
data class PushStatus(
    val state: RegState,
    /**
     * True when the user's relay lists its push providers (`MobileCore.relayPushInfo`) without
     * the chosen one (hosts on other relays may still deliver); null when unknown.
     */
    val relayLacksProvider: Boolean?,
)

/**
 * Drives push registration on Android (mobile.md 8.2 step 1, 8.4): runs the
 * [RegistrationMachine], persists its state, talks to Firebase (play flavour) and to the
 * UnifiedPush distributor, and hands tokens to `MobileCore.pushRegister`, which does steps 2
 * to 5 (relay registration, grants, `PushTarget` to the hosts).
 *
 * Seams (ANDAPP's settings screen and application):
 * - `PushController.onAppStart(context)` from `Application.onCreate` (channels, renewal
 *   schedule, token refresh).
 * - [status] for the notifications section; [options] for the picker; [choose] when the user
 *   picks; [retry] for "Try again"; [showMissedAlerts] on every `ON_START` (8.3, 12.2).
 * - Ask POST_NOTIFICATIONS (Android 13 and later) before calling [choose] with a delivery;
 *   [PushNotifier.canPost] tells whether it is granted.
 *
 * Threading: state changes run one at a time on [actor]; network and core calls run on IO.
 */
class PushController private constructor(private val app: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val actor = Dispatchers.IO.limitedParallelism(1)

    private val machine = RegistrationMachine { UUID.randomUUID().toString() }
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val connector = UnifiedPushConnector(app)
    private val notifier = PushNotifier(app)

    /** Confined to [actor]. */
    private var state: RegState? = null

    @Volatile
    private var relayLacks: Boolean? = null

    private val _status = MutableStateFlow(PushStatus(RegState.Off, null))
    val status: StateFlow<PushStatus> = _status.asStateFlow()

    private val host: PushHost? get() = app as? PushHost

    /** Feeds an event to the machine (any thread). */
    fun dispatch(event: RegEvent) {
        scope.launch(actor) { handle(event) }
    }

    /** The user picked a delivery in settings. */
    fun choose(delivery: Delivery) {
        relayLacks = null
        dispatch(RegEvent.Choose(delivery))
        checkRelay(delivery)
    }

    /**
     * Settings > Notifications turned off (5.8): clears the delivery choice (letting go of the
     * Firebase token or the UnifiedPush registration) and removes the push registration from
     * the relay and the hosts through `MobileCore.pushUnregister`, also when no delivery was
     * chosen (a registration left by an earlier install or a failed unregister goes too).
     */
    fun turnOff() {
        relayLacks = null
        scope.launch(actor) {
            val wasOff = load() is RegState.Off
            handle(RegEvent.Choose(Delivery.None))
            // Choose(None) from a delivery already unregisters; from Off it has nothing to do.
            if (wasOff) run(RegEffect.CoreUnregister)
        }
    }

    /** "Try again" in settings. */
    fun retry() = dispatch(RegEvent.Refresh)

    /** The choices to offer: none, Firebase (play flavour), each installed distributor. */
    suspend fun options(): List<DeliveryOption> = withContext(Dispatchers.IO) {
        val list = ArrayList<DeliveryOption>()
        list.add(DeliveryOption.Off)
        FlavorPush.fcm(app)?.let { list.add(DeliveryOption.Firebase(it.available)) }
        connector.distributors().forEach { list.add(DeliveryOption.UnifiedPush(it)) }
        list
    }

    /**
     * Alerts the provider lost (8.3): polls each watch's inbox once through the core and
     * posts what it returns. Call on every foreground (12.2).
     */
    fun showMissedAlerts() {
        scope.launch {
            val core = core() ?: return@launch
            val missed = try {
                core.missedAlerts()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch
            }
            val details = lockscreenDetails(core)
            missed.forEach { notifier.show(it, details) }
        }
    }

    /**
     * The current UnifiedPush distributor and connector token, or null when UnifiedPush is not
     * the delivery (the receiver drops broadcasts with any other token). Blocks briefly to
     * load the state in a cold process: call off the main thread.
     */
    fun currentConnector(): Pair<String, String>? = runBlocking(actor) {
        val s = load()
        val d = s.delivery as? Delivery.UnifiedPush ?: return@runBlocking null
        val ct = RegistrationMachine.connectorOf(s) ?: return@runBlocking null
        d.distributor to ct
    }

    /**
     * From `Application.onCreate`, on the main thread: only the channels are made there. The
     * core library is loaded on a worker (loading it takes long enough to delay the first frame,
     * and another component of a cold process may be loading it already), and the state follows.
     */
    private fun start() {
        notifier.ensureChannels()
        scope.launch {
            try {
                CoreLibrary.ensureLoaded()
            } catch (e: LinkageError) {
                // A build without its native library still starts; the screens say what is missing.
                return@launch
            }
            val s = withContext(actor) {
                handle(RegEvent.Refresh)
                load()
            }
            checkRelay(s.delivery)
            core()?.let { TicketRenewal.sync(app, it) }
        }
    }

    // ------------------------------------------------------------------ state

    private fun handle(event: RegEvent) {
        val before = load()
        val t = machine.reduce(before, event)
        if (t.state != before) save(t.state)
        state = t.state
        publish()
        t.effects.forEach { run(it) }
    }

    private fun load(): RegState {
        state?.let { return it }
        val record = RegStateCodec.run {
            listOf(K_DELIVERY, K_DISTRIBUTOR, K_PHASE, K_HASH, K_REASON).associateWith { prefs.getString(it, null) }
        }
        val ct = try {
            host?.pushKeyStore?.get(KEY_SERVICE, KEY_CONNECTOR)?.takeIf { it.length <= UnifiedPushProtocol.MAX_TOKEN_CHARS }
        } catch (_: Exception) {
            null
        }
        val s = RegStateCodec.decode(record, ct)
        state = s
        publish()
        return s
    }

    private fun save(s: RegState) {
        val e = prefs.edit().clear()
        RegStateCodec.encode(s).forEach { (k, v) -> e.putString(k, v) }
        e.apply()
        val ct = RegistrationMachine.connectorOf(s)
        try {
            val store = host?.pushKeyStore ?: return
            if (ct == null) store.delete(KEY_SERVICE, KEY_CONNECTOR) else store.set(KEY_SERVICE, KEY_CONNECTOR, ct)
        } catch (_: Exception) {
            // The machine still holds the token in memory; a later save retries.
        }
    }

    private fun publish() {
        _status.value = PushStatus(state ?: RegState.Off, relayLacks)
    }

    // ------------------------------------------------------------------ effects

    private fun run(effect: RegEffect) {
        when (effect) {
            RegEffect.RequestFcmToken -> {
                val fcm = FlavorPush.fcm(app)
                if (fcm == null || !fcm.available) {
                    dispatch(RegEvent.FcmUnavailable)
                } else {
                    fcm.requestToken { token ->
                        dispatch(if (token.isNullOrEmpty()) RegEvent.FcmNoToken else RegEvent.FcmToken(token))
                    }
                }
            }
            RegEffect.DropFcmToken -> FlavorPush.fcm(app)?.takeIf { it.available }?.dropToken()
            is RegEffect.UpRegister -> scope.launch {
                if (!connector.isInstalled(effect.distributor)) {
                    dispatch(RegEvent.DistributorMissing)
                    return@launch
                }
                val vapid = relayInfo()?.let { vapidOf(it) }
                connector.register(effect.distributor, effect.connectorToken, vapid)
            }
            is RegEffect.UpUnregister -> connector.unregister(effect.distributor, effect.connectorToken)
            is RegEffect.CoreRegisterFcm -> scope.launch {
                register(effect.tokenHash) { PushRegistration(PushProvider.FCM, effect.token) }
            }
            is RegEffect.CoreRegisterWebPush -> scope.launch {
                register(effect.tokenHash) { core ->
                    val keys = core.webpushKeys()
                    WebPushToken.build(effect.endpoint, keys.p256dh, keys.auth)
                        ?.let { PushRegistration(PushProvider.WEB_PUSH, it) }
                }
            }
            RegEffect.CoreUnregister -> scope.launch {
                try {
                    core()?.pushUnregister()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Best effort; the core retries deletions at the next connection (8.2 step 5).
                }
            }
        }
    }

    private suspend fun register(hash: String, build: (MobileCore) -> PushRegistration?) {
        val core = core() ?: return dispatch(RegEvent.CoreFailed(hash, FailReason.CORE_UNAVAILABLE))
        val reason = try {
            val registration = build(core) ?: return dispatch(RegEvent.CoreFailed(hash, FailReason.BAD_ENDPOINT))
            core.pushRegister(registration)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: CoreException) {
            reasonOf(e)
        } catch (_: Exception) {
            FailReason.INTERNAL
        }
        dispatch(if (reason == null) RegEvent.CoreRegistered(hash) else RegEvent.CoreFailed(hash, reason))
    }

    private fun checkRelay(delivery: Delivery) {
        val wanted = when (delivery) {
            Delivery.None -> return
            Delivery.Fcm -> PROVIDER_FCM
            is Delivery.UnifiedPush -> PROVIDER_WEBPUSH
        }
        scope.launch {
            relayLacks = relayInfo()?.let { lacksProvider(it, wanted) }
            withContext(actor) { publish() }
        }
    }

    private fun core(): MobileCore? = try {
        CoreLibrary.ensureLoaded()
        host?.pushCore()
    } catch (_: Exception) {
        null
    } catch (_: UnsatisfiedLinkError) {
        null
    }

    /**
     * The user's relay's push routes, read by the core over its verified HTTPS (11.2
     * `relay_push_info`); null when the core is missing, no relay is set or the relay does not
     * answer. Advisory only: a failure never blocks a registration.
     */
    private suspend fun relayInfo(): RelayPushInfo? {
        val core = core() ?: return null
        return try {
            core.relayPushInfo()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val PREFS = "push.registration"

        /** Wire names of the relay's providers (18.5), as `RelayPushInfo.providers` lists them. */
        const val PROVIDER_FCM = "fcm"
        const val PROVIDER_WEBPUSH = "webpush"

        /**
         * Whether the relay's provider list leaves out [wanted]; null when the relay did not
         * say (`providers` null: it predates the route and may still accept a registration).
         */
        fun lacksProvider(info: RelayPushInfo, wanted: String): Boolean? =
            info.providers?.let { wanted !in it }

        /**
         * The relay's VAPID key for a UnifiedPush distributor when it is an uncompressed P-256
         * point (base64url of 65 bytes); null otherwise.
         */
        fun vapidOf(info: RelayPushInfo): String? =
            info.vapidKey?.takeIf { WebPushToken.p256dhAcceptable(it) }

        /** Key store entry of the UnifiedPush connector token (next to the core's `webpush-*` entries, 6.2). */
        val KEY_SERVICE = Brand.APP_ID + ".push"
        const val KEY_CONNECTOR = "unifiedpush-connector"

        @Volatile
        private var instance: PushController? = null

        fun get(context: Context): PushController =
            instance ?: synchronized(this) {
                instance ?: PushController(context.applicationContext).also { instance = it }
            }

        /**
         * Call once from `Application.onCreate`: creates the notification channels, refreshes
         * the registration (a token may have changed while the app was not running) and
         * schedules or cancels the ticket renewal.
         */
        fun onAppStart(context: Context) = get(context).start()

        /** Lock-screen details setting (5.8; default off), off when the core cannot answer. */
        fun lockscreenDetails(core: MobileCore?): Boolean = try {
            core?.settings()?.lockscreenDetails ?: false
        } catch (_: Exception) {
            false
        }

        fun reasonOf(e: CoreException): FailReason = when (e) {
            is CoreException.Unreachable -> FailReason.RELAY_UNREACHABLE
            is CoreException.Refused, is CoreException.Limited, is CoreException.Expired -> FailReason.RELAY_REFUSED
            is CoreException.Invalid -> FailReason.BAD_ENDPOINT
            is CoreException.NotImplemented -> FailReason.CORE_UNAVAILABLE
            else -> FailReason.INTERNAL
        }

        /** Constant-time comparison of connector tokens. */
        fun sameToken(a: String, b: String): Boolean =
            MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    }
}
