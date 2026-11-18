package io.zerkersec.hermitty.ui.terminal

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import io.zerkersec.hermitty.core.CoreLibrary
import io.zerkersec.hermitty.core.MobileCoreInterface
import io.zerkersec.hermitty.core.NetworkKind
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The process-wide calls of mobile.md 12.2 and 7.5, and their only caller in the app:
 * `AppCore` installs it (main thread) when the core starts and removes it at `shutdown`:
 *
 * | Android event                                  | core call            |
 * |------------------------------------------------|----------------------|
 * | process `ON_START` (`ProcessLifecycleOwner`)   | `on_foreground`      |
 * | process `ON_STOP`                              | `on_background`      |
 * | `onTrimMemory(RUNNING_LOW)` and worse          | `on_memory_warning`  |
 * | default network changed (`NetworkCallback`)    | `on_network_changed` |
 *
 * `shutdown` (the last activity destroyed for good) stays with the app package, which owns
 * the core's life. The terminal screen adds its own per-screen hooks (surface visibility,
 * re-attach) in [TerminalScreen].
 */
object CoreLifecycleHooks {
    @Volatile
    private var installed: MobileCoreInterface? = null

    /**
     * The calls run here, one at a time and in order, never on the main thread: the events
     * arrive on the main thread, and a core call can block (the first `on_foreground` comes
     * right after the core started, while the first screen is being drawn).
     */
    private val calls: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "core-lifecycle").apply { isDaemon = true }
    }

    private fun call(block: (MobileCoreInterface) -> Unit) {
        val core = installed ?: return
        calls.execute {
            // A call queued before an uninstall still goes to the core it was made for, unless
            // that core has been replaced meanwhile.
            if (installed === core) runCatching { block(core) }
        }
    }
    private var roaming: RoamingMonitor? = null

    fun install(app: Application, core: MobileCoreInterface) {
        if (installed === core) return
        uninstall(app)
        CoreLibrary.ensureLoaded()
        installed = core
        ProcessLifecycleOwner.get().lifecycle.addObserver(processObserver)
        app.registerComponentCallbacks(memoryCallbacks)
        roaming = RoamingMonitor(app) { kind -> call { it.onNetworkChanged(kind) } }
            .also { it.start() }
    }

    fun uninstall(app: Application) {
        if (installed == null) return
        ProcessLifecycleOwner.get().lifecycle.removeObserver(processObserver)
        app.unregisterComponentCallbacks(memoryCallbacks)
        roaming?.stop()
        roaming = null
        installed = null
    }

    private val processObserver = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_START -> call { it.onForeground() }
            Lifecycle.Event.ON_STOP -> call { it.onBackground() }
            else -> Unit
        }
    }

    private val memoryCallbacks = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            if (TrimPolicy.dropsCaches(level)) call { it.onMemoryWarning() }
        }

        override fun onConfigurationChanged(newConfig: Configuration) = Unit

        @Deprecated("Deprecated in the platform; onTrimMemory covers it")
        override fun onLowMemory() {
            call { it.onMemoryWarning() }
        }
    }
}

/** Which `onTrimMemory` levels drop caches (12.2: `TRIM_MEMORY_RUNNING_LOW` and worse). Pure. */
object TrimPolicy {
    @Suppress("DEPRECATION")
    fun dropsCaches(level: Int): Boolean = when {
        level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> true
        level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> true
        level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> true
        else -> false // RUNNING_MODERATE, UI_HIDDEN
    }
}

/**
 * Turns default-network callbacks into `on_network_changed` calls (7.5): one call per change
 * of the default network or its kind, `None` when it is lost. Pure.
 */
class RoamingTracker {
    private var current: Pair<Long, NetworkKind>? = null

    /** The default network is [handle] with [kind]; returns the kind to report, or null if nothing changed. */
    fun changed(handle: Long, kind: NetworkKind): NetworkKind? {
        val next = handle to kind
        if (next == current) return null
        current = next
        return kind
    }

    /** The network [handle] was lost; reports `None` if it was the default one. */
    fun lost(handle: Long): NetworkKind? {
        if (current?.first != handle) return null
        current = null
        return NetworkKind.NONE
    }

    companion object {
        fun kindOf(wifi: Boolean, cellular: Boolean): NetworkKind = when {
            wifi -> NetworkKind.WIFI
            cellular -> NetworkKind.CELLULAR
            else -> NetworkKind.OTHER
        }
    }
}

/** `ConnectivityManager.registerDefaultNetworkCallback` on the main thread, through [RoamingTracker]. */
class RoamingMonitor(context: Context, private val report: (NetworkKind) -> Unit) {
    private val manager: ConnectivityManager? = context.getSystemService(ConnectivityManager::class.java)
    private val tracker = RoamingTracker()
    private var started = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            val kind = RoamingTracker.kindOf(
                wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                cellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
            )
            tracker.changed(network.networkHandle, kind)?.let(report)
        }

        override fun onLost(network: Network) {
            tracker.lost(network.networkHandle)?.let(report)
        }
    }

    fun start() {
        val cm = manager ?: return
        if (started) return
        try {
            cm.registerDefaultNetworkCallback(callback, Handler(Looper.getMainLooper()))
            started = true
        } catch (e: RuntimeException) {
            // Too many callbacks registered or a platform refusal: roaming falls back to the
            // links' keepalive (7.5); nothing else depends on it.
        }
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { manager?.unregisterNetworkCallback(callback) }
    }
}
