package io.zerkersec.hermitty.ui.app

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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.rememberNavController
import io.zerkersec.hermitty.platform.lock.AppLock
import io.zerkersec.hermitty.platform.lock.AppLockGate
import io.zerkersec.hermitty.ui.splash.SplashSeenPrefs
import io.zerkersec.hermitty.ui.theme.AppTheme
import io.zerkersec.hermitty.ui.theme.Palette
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The app's only activity: theme, the app lock gate (ANDPLAT's [AppLockGate] over the
 * process's one [AppLock]), the navigation graph and notification taps ([DeepLink], the one
 * reader). A [FragmentActivity] because the lock's `BiometricPrompt` needs one. Screenshot
 * protection is held by the screens themselves through [SecureWindow].
 */
class MainActivity : FragmentActivity() {
    /** Routes from a notification tap, consumed by the composition; empty list = host list. */
    private val pendingLinks = MutableStateFlow<List<String>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val splash = SplashSeenPrefs(this)
        val start = Route.start(splash.isSeen())
        // A restored activity keeps its back stack; only a fresh start follows the intent.
        if (savedInstanceState == null) pendingLinks.value = DeepLink.read(intent)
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
        DeepLink.read(intent)?.let { pendingLinks.value = it }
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
