package io.zerkersec.crabitty.ui.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.rememberNavController
import io.zerkersec.crabitty.platform.lock.AppLock
import io.zerkersec.crabitty.platform.lock.AppLockGate
import io.zerkersec.crabitty.ui.splash.SplashSeenPrefs
import io.zerkersec.crabitty.ui.theme.AppTheme
import io.zerkersec.crabitty.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The app's only activity: theme, the app lock gate (ANDPLAT's [AppLockGate] over the
 * process's one [AppLock]), the navigation graph and notification taps ([DeepLink], the one
 * reader). A [FragmentActivity] because the lock's `BiometricPrompt` needs one. Screenshot
 * protection is held by the screens themselves through [SecureWindow].
 */
class MainActivity : FragmentActivity() {
    /** Routes from a notification tap, consumed by the composition; empty list = host list. */
    private val pendingLinks = MutableStateFlow<List<String>?>(null)

    /** A notification tap arrived after the start: it wins over reopening the last view. */
    @Volatile
    private var linkArrived = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val splash = SplashSeenPrefs(this)
        val start = Route.start(splash.isSeen())
        // A restored activity keeps its back stack; only a fresh start follows the intent.
        if (savedInstanceState == null) {
            val link = DeepLink.read(intent)
            pendingLinks.value = link
            // 5.9: a fresh start (not a notification tap, not a restored activity) reopens the
            // session that was on screen when the app went away (`last-view.json`).
            if (link == null && splash.isSeen()) reopenLastView()
        }
        val lock = (application as PhoneApplication).lock

        setContent {
            AppTheme {
                AppRoot(
                    start = start,
                    onSplashSeen = splash::markSeen,
                    pendingLinks = pendingLinks,
                    lock = lock,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        DeepLink.read(intent)?.let {
            linkArrived = true
            pendingLinks.value = it
        }
    }

    /** Reads the core's last view off the main thread (starting the core may block). */
    private fun reopenLastView() {
        lifecycleScope.launch {
            val (view, revoked) = withContext(Dispatchers.Default) {
                runCatching {
                    val core = AppCore.core()
                    val last = core.lastView() ?: return@runCatching null
                    last to (core.host(last.host)?.revoked == true || last.host in AppCore.revoked.value)
                }.getOrNull()
            } ?: return@launch
            if (linkArrived) return@launch
            // A host that no longer knows this phone is not dialled: open its session list,
            // which offers pairing again or removing the host.
            pendingLinks.value = if (revoked) listOf(Route.Sessions.of(view.host)) else Route.reopen(view.host, view.session)
        }
    }

    override fun onDestroy() {
        // 12.2: the last activity goes away for good (not a rotation): shut the core down.
        if (isFinishing && !isChangingConfigurations) AppCore.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun AppRoot(
    start: Route,
    onSplashSeen: () -> Unit,
    pendingLinks: MutableStateFlow<List<String>?>,
    lock: AppLock,
) {
    val nav = rememberNavController()
    val navigator = remember(nav) { NavControllerNavigator(nav) }
    val links by pendingLinks.collectAsStateWithLifecycle()

    LaunchedEffect(links) {
        val routes = links ?: return@LaunchedEffect
        navigator.home()
        routes.forEach(navigator::open)
        pendingLinks.value = null
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Palette.Ink),
    ) {
        AppLockGate(lock) { AppNavHost(nav, start, onSplashSeen) }
    }
}
