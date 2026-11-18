package io.zerkersec.hermitty.ui.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.zerkersec.hermitty.ui.splash.SplashSeenPrefs
import io.zerkersec.hermitty.ui.theme.AppTheme
import io.zerkersec.hermitty.ui.theme.Palette
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The app's only activity: theme, app lock gate (ANDPLAT's slot), the navigation graph,
 * notification deep links ([DeepLink]) and the screenshot protection of the terminal and
 * agents screens (FLAG_SECURE, 15.2 P3, while the "hide content" setting is on).
 */
class MainActivity : ComponentActivity() {
    /** Routes from a notification tap, consumed by the composition. */
    private val pendingLinks = MutableStateFlow<List<String>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val splash = SplashSeenPrefs(this)
        val start = Route.start(splash.isSeen())
        // A restored activity keeps its back stack; only a fresh start follows the intent.
        if (savedInstanceState == null) pendingLinks.value = DeepLink.routesFor(intent)

        setContent {
            AppTheme {
                AppRoot(
                    start = start,
                    onSplashSeen = splash::markSeen,
                    pendingLinks = pendingLinks,
                    onSecure = ::applySecure,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val routes = DeepLink.routesFor(intent)
        if (routes.isNotEmpty()) pendingLinks.value = routes
    }

    override fun onDestroy() {
        // 12.2: the last activity goes away for good (not a rotation): shut the core down.
        if (isFinishing && !isChangingConfigurations) AppCore.shutdown()
        super.onDestroy()
    }

    private fun applySecure(secure: Boolean) {
        if (secure) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}

/** Pure, for tests: FLAG_SECURE on the terminal and agents screens while the setting is on (15.2 P3). */
object SecurePolicy {
    fun secureWindow(route: String?, setting: Boolean): Boolean =
        setting && route != null && route in Route.sensitive
}

@Composable
private fun AppRoot(
    start: Route,
    onSplashSeen: () -> Unit,
    pendingLinks: MutableStateFlow<List<String>>,
    onSecure: (Boolean) -> Unit,
) {
    val nav = rememberNavController()
    val navigator = remember(nav) { NavControllerNavigator(nav) }
    val entry by nav.currentBackStackEntryAsState()
    val secureSetting by AppCore.secureScreen.collectAsStateWithLifecycle()
    val links by pendingLinks.collectAsStateWithLifecycle()

    val secure = SecurePolicy.secureWindow(entry?.destination?.route, secureSetting)
    LaunchedEffect(secure) { onSecure(secure) }

    LaunchedEffect(links) {
        if (links.isNotEmpty()) {
            navigator.home()
            links.forEach(navigator::open)
            pendingLinks.value = emptyList()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Palette.Ink),
    ) {
        val content: @Composable () -> Unit = { AppNavHost(nav, start, onSplashSeen) }
        val gate = FeatureScreens.lockGate
        if (gate == null) content() else gate(content)
    }
}
