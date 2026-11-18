package io.zerkersec.hermitty.ui.app

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.zerkersec.hermitty.core.CoreConfig
import io.zerkersec.hermitty.core.CoreEvents
import io.zerkersec.hermitty.core.CoreLibrary
import io.zerkersec.hermitty.core.HostAlert
import io.zerkersec.hermitty.core.LogLevel
import io.zerkersec.hermitty.core.MobileCore
import io.zerkersec.hermitty.core.MobileCoreInterface
import io.zerkersec.hermitty.core.MobilePlatform
import io.zerkersec.hermitty.core.PlatformKeyStore
import io.zerkersec.hermitty.core.PlatformSigner
import io.zerkersec.hermitty.core.PlatformTrust
import io.zerkersec.hermitty.core.Settings
import io.zerkersec.hermitty.core.SyncInfo
import io.zerkersec.hermitty.platform.keys.KeystoreSigner
import io.zerkersec.hermitty.platform.push.PushController
import io.zerkersec.hermitty.platform.push.TicketRenewal
import io.zerkersec.hermitty.ui.terminal.CoreLifecycleHooks
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/**
 * The platform objects the core needs (ANDPLAT's `KeystoreSigner`, `WrappedKeyStore`,
 * `SystemTrust`); [FeatureWiring] registers the factory in [AppCore.platform] at app start.
 */
interface PlatformServices {
    fun signer(): PlatformSigner
    fun keyStore(): PlatformKeyStore
    fun trust(): PlatformTrust
}

/** A warning about one host, as the core raised it (`CoreEvents.on_host_alert`). */
data class HostAlertEvent(val host: String, val alert: HostAlert)

/** The core could not be started; [message] is a plain sentence for the user. */
class CoreUnavailableException(message: String) : Exception(message)

/** Where view models get the core from (production: [AppCore]; tests: a fake). */
fun interface CoreSource {
    /** The started core; throws [CoreUnavailableException] when it cannot start. */
    fun get(): MobileCoreInterface
}

/**
 * The process-wide core (mobile.md 4.2, 12): one [MobileCore] per process, started lazily on
 * first use so that the splash shows before the core starts (5.1). Every package reaches it
 * through [get] (or [startedOrNull] for lifecycle calls that must not start it).
 *
 * The core's events arrive on core threads (11.1); they are forwarded into flows without
 * blocking, and collectors hop to the main thread themselves.
 *
 * Process-wide lifecycle calls (`on_foreground`, `on_background`, `on_memory_warning`,
 * `on_network_changed`) have one owner, [CoreLifecycleHooks], installed here when the core
 * starts and removed when it shuts down; `shutdown` itself is made here only.
 */
object AppCore : CoreSource {
    private const val TAG = "core"

    /** Registered by the app's start (ANDPLAT's implementations), before the first [get]. */
    @Volatile
    var platform: ((Context) -> PlatformServices)? = null

    private val hostsChangedFlow = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private val alertsFlow = MutableSharedFlow<HostAlertEvent>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private val syncFlow = MutableStateFlow<SyncInfo?>(null)
    private val revokedFlow = MutableStateFlow<Set<String>>(emptySet())
    private val secureScreenFlow = MutableStateFlow(true)

    /** `on_hosts_changed`: re-read `hosts()`. */
    val hostsChanged: SharedFlow<Unit> get() = hostsChangedFlow

    /** `on_host_alert`. */
    val alerts: SharedFlow<HostAlertEvent> get() = alertsFlow

    /**
     * Hosts that refused this device as not paired: the core's persisted marks
     * (`HostSummary.revoked`, read when the core starts) and every `HostAlert::Revoked` since.
     * The core re-raises the alert whenever something asks for a marked host, and clears its
     * mark when the host is paired again ([pairedAgain]).
     */
    val revoked: StateFlow<Set<String>> get() = revokedFlow

    /** A pairing with [host] succeeded: it is no longer revoked. */
    fun pairedAgain(host: String) {
        revokedFlow.update { it - host }
    }

    /** `on_sync`: the latest theme sync status, null before the first. */
    val sync: StateFlow<SyncInfo?> get() = syncFlow

    /** The "hide content in the app switcher and screenshots" setting (default on, 5.8). */
    val secureScreen: StateFlow<Boolean> get() = secureScreenFlow

    @Volatile
    private var core: MobileCore? = null

    @Volatile
    private var lastFailure: String? = null

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var debuggable = false

    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** Called once from [PhoneApplication.onCreate] on the main thread. */
    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        debuggable = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }

    /** `CoreConfig.state_dir`; the push code opens the same directory (PushHost.pushStateDir). */
    fun stateDir(context: Context): String = context.filesDir.absolutePath

    /** The core if it is already running; never starts it. */
    fun startedOrNull(): MobileCore? = core

    /**
     * Whether the device key (`device-identity`, mobile.md 6.1) is in the Android keystore yet;
     * null when the keystore cannot be read. Blocking: call it off the main thread.
     */
    fun deviceKeyExists(): Boolean? = KeystoreSigner.exists(KeystoreSigner.DEVICE_KEY_ALIAS)

    /** Why the last start failed, as a plain sentence; null when it has not failed. */
    fun failure(): String? = lastFailure

    override fun get(): MobileCoreInterface = core()

    /**
     * The started core, starting it on first use. Blocks while it starts: never call it on the
     * main thread. Throws [CoreUnavailableException] when it cannot start.
     */
    fun core(): MobileCore {
        core?.let { return it }
        if (debuggable && Looper.getMainLooper().isCurrentThread) {
            // A start here blocks the first frames (seconds on an emulator): find the caller.
            Log.w(TAG, "the core is being started or awaited on the main thread", Throwable())
        }
        synchronized(this) {
            core?.let { return it }
            val started = start()
            core = started
            lastFailure = null
            main.post { if (core === started) installHooks(started) }
            return started
        }
    }

    /** 12.2: the last activity is destroyed. A later [get] starts a fresh core. Main thread. */
    fun shutdown() {
        val running = synchronized(this) { core.also { core = null } } ?: return
        (appContext as? Application)?.let { CoreLifecycleHooks.uninstall(it) }
        safely { running.shutdown() }
        safely { running.close() }
    }

    /**
     * The settings as the core holds them after a read or a successful `update_settings`: the
     * screenshot setting ([secureScreen]) and the app lock's copy of its settings.
     */
    fun noteSettings(settings: Settings) {
        secureScreenFlow.value = settings.secureScreen
        val app = appContext as? PhoneApplication ?: return
        app.lockSettings.remember(settings)
        main.post { app.lock.settingsChanged() }
    }

    /**
     * Settings > Notifications was turned off: the push delivery is cleared and the
     * registration removed (8.2 step 5; [PushController.turnOff]).
     */
    fun pushTurnedOff() {
        val app = appContext ?: return
        PushController.get(app).turnOff()
    }

    /**
     * A host was paired or forgotten: the ticket renewal job follows the hosts (7.4). Runs on
     * a worker thread; does nothing when the core is not running.
     */
    fun hostsEdited() {
        val app = appContext ?: return
        val running = core ?: return
        Thread({ safely { TicketRenewal.sync(app, running) } }, "hosts-edited").start()
    }

    private fun installHooks(started: MobileCore) {
        val app = appContext as? Application ?: return
        safely { CoreLifecycleHooks.install(app, started) }
    }

    private fun start(): MobileCore {
        val context = appContext ?: fail("The app has not finished starting. Try again.")
        try {
            CoreLibrary.ensureLoaded()
        } catch (e: LinkageError) {
            fail("This build of the app is missing its core library.")
        }
        val factory = platform ?: fail("The phone's secure key storage is not connected in this build.")
        val services = try {
            factory(context)
        } catch (e: Exception) {
            fail("The phone's secure key storage could not be opened.")
        }
        val config = CoreConfig(
            stateDir = stateDir(context),
            cacheDir = context.cacheDir.absolutePath,
            fontsDir = BundledFonts.prepare(context).absolutePath,
            platform = MobilePlatform.ANDROID,
            deviceName = Build.MODEL ?: "",
            appVersion = appVersion(context),
        )
        val started = try {
            MobileCore(config, services.signer(), services.keyStore(), services.trust(), Events)
        } catch (e: LinkageError) {
            fail("This build of the app is missing its core library.")
        } catch (e: Exception) {
            fail("The app could not start: " + userMessage(e))
        }
        safely { noteSettings(started.settings()) }
        // A host revoked in an earlier run is "no longer paired" from the first screen on,
        // including a session reopened at the start (5.9) before the host list was read.
        safely {
            val marked = started.hosts().filter { it.revoked }.map { it.id }
            if (marked.isNotEmpty()) revokedFlow.update { it + marked }
        }
        return started
    }

    private fun fail(message: String): Nothing {
        lastFailure = message
        throw CoreUnavailableException(message)
    }

    /** Lifecycle calls must never crash the app; a failure here is logged in debug builds. */
    private fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            if (debuggable) Log.w(TAG, "core call failed: ${e.javaClass.simpleName}")
        }
    }

    @Suppress("DEPRECATION")
    fun appVersion(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }

    /** The core's events (11.2 `CoreEvents`), on core threads: forward, never block. */
    private object Events : CoreEvents {
        override fun onHostsChanged() {
            hostsChangedFlow.tryEmit(Unit)
        }

        override fun onHostAlert(host: String, alert: HostAlert) {
            if (alert is HostAlert.Revoked) revokedFlow.update { it + host }
            alertsFlow.tryEmit(HostAlertEvent(host, alert))
            hostsChangedFlow.tryEmit(Unit)
        }

        override fun onSync(info: SyncInfo) {
            syncFlow.value = info
        }

        override fun onLog(level: LogLevel, message: String) {
            // Redacted by the core; printed in debug builds only (11.2, 15.2 P17).
            if (!debuggable) return
            when (level) {
                LogLevel.ERROR -> Log.e(TAG, message)
                LogLevel.WARN -> Log.w(TAG, message)
                LogLevel.INFO -> Log.i(TAG, message)
                LogLevel.DEBUG -> Log.d(TAG, message)
            }
        }
    }
}

/**
 * The bundled terminal font (`assets/fonts/`, Noto Sans Mono, OFL-1.1) copied out of the APK
 * into a directory the core can read by path (`CoreConfig.fonts_dir`). Missing assets leave
 * the directory empty; the renderer then falls back to its own choice.
 */
internal object BundledFonts {
    fun prepare(context: Context): File {
        val dir = File(context.noBackupFilesDir, "fonts")
        if (!dir.isDirectory) dir.mkdirs()
        val names = try {
            context.assets.list("fonts").orEmpty()
        } catch (e: Exception) {
            emptyArray()
        }
        for (name in names) {
            if (!name.endsWith(".ttf") && !name.endsWith(".otf")) continue
            val target = File(dir, name)
            if (target.isFile && target.length() > 0) continue
            try {
                val tmp = File(dir, "$name.tmp")
                context.assets.open("fonts/$name").use { input ->
                    tmp.outputStream().use { input.copyTo(it) }
                }
                tmp.renameTo(target)
            } catch (e: Exception) {
                // A font that cannot be copied is skipped; the core reports what it found.
            }
        }
        return dir
    }
}
