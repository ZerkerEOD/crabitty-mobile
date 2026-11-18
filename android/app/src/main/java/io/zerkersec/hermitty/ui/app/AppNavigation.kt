package io.zerkersec.hermitty.ui.app

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import io.zerkersec.hermitty.core.MobileCoreInterface
import io.zerkersec.hermitty.ui.about.AboutScreen
import io.zerkersec.hermitty.ui.agents.AgentsDestination
import io.zerkersec.hermitty.ui.agents.AgentsNav
import io.zerkersec.hermitty.ui.hosts.HostsScreen
import io.zerkersec.hermitty.ui.pair.MobileCorePairing
import io.zerkersec.hermitty.ui.pair.PairNavigation
import io.zerkersec.hermitty.ui.pair.pairGraph
import io.zerkersec.hermitty.ui.sessions.SessionsScreen
import io.zerkersec.hermitty.ui.settings.KeyRowEditorScreen
import io.zerkersec.hermitty.ui.settings.SettingsScreen
import io.zerkersec.hermitty.ui.splash.SplashScreen
import io.zerkersec.hermitty.ui.terminal.TerminalScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** [AppNavigator] over the NavHost's controller. */
class NavControllerNavigator(private val nav: NavHostController) : AppNavigator {
    override fun open(route: String) {
        nav.navigate(route) { launchSingleTop = true }
    }

    override fun back() {
        if (!nav.popBackStack()) home()
    }

    override fun home() {
        nav.navigate(Route.Hosts.pattern) {
            popUpTo(nav.graph.id) { inclusive = true }
            launchSingleTop = true
        }
    }

    override fun paired(host: String) {
        home()
        open(Route.Sessions.of(host))
    }
}

/**
 * Where the pairing screens lead (ANDPLAT's [PairNavigation]): after a pairing the host's
 * session list, and the ticket renewal follows the hosts (7.4).
 */
private class PairNav(private val navigator: AppNavigator) : PairNavigation {
    override fun paired(hostId: String) {
        AppCore.pairedAgain(hostId)
        AppCore.hostsEdited()
        navigator.paired(hostId)
    }

    override fun syncJoined() = navigator.back()
    override fun toPaste() = navigator.open(Route.PairPaste.pattern)
    override fun toShortCode() = navigator.open(Route.PairShortCode.pattern)
    override fun back() = navigator.back()
}

/**
 * The app's navigation graph. [start] is [Route.Splash] on the first open, else [Route.Hosts]
 * (5.1); [onSplashSeen] writes the seen-once flag when the first-open splash ends. Every
 * package's screens are destinations here: the terminal (ANDTERM), the pairing graph and its
 * pairing core (ANDPLAT), the agents screens (ANDAGENTS).
 */
@Composable
fun AppNavHost(nav: NavHostController, start: Route, onSplashSeen: () -> Unit) {
    val navigator = remember(nav) { NavControllerNavigator(nav) }
    val pairNav = remember(navigator) { PairNav(navigator) }
    // The pairing screens start the core off the main thread on their first call.
    val pairing = remember { MobileCorePairing { withContext(Dispatchers.Default) { AppCore.get() } } }
    val hostArg = navArgument(Route.ARG_HOST) { type = NavType.StringType }

    NavHost(navController = nav, startDestination = start.pattern) {
        composable(Route.Splash.pattern) {
            SplashScreen(onFinished = {
                onSplashSeen()
                navigator.home()
            })
        }
        composable(Route.SplashReplay.pattern) {
            SplashScreen(onFinished = { navigator.back() })
        }
        composable(Route.Hosts.pattern) {
            HostsScreen(onOpen = navigator::open)
        }
        composable(
            Route.Sessions.pattern,
            arguments = listOf(
                hostArg,
                navArgument(Route.ARG_OPEN) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { entry ->
            val host = entry.arg(Route.ARG_HOST)
            SessionsScreen(
                host = host,
                onOpen = navigator::open,
                onBack = navigator::back,
                openName = entry.arguments?.getString(Route.ARG_OPEN),
            )
        }
        composable(
            Route.Terminal.pattern,
            arguments = listOf(hostArg, navArgument(Route.ARG_SESSION) { type = NavType.StringType }),
        ) { entry ->
            val host = entry.arg(Route.ARG_HOST)
            val target = TerminalTarget.Existing(entry.arg(Route.ARG_SESSION))
            WithCore(navigator::back) { core -> TerminalScreen(core, host, target, navigator::back) }
        }
        composable(
            Route.TerminalNew.pattern,
            arguments = listOf(
                hostArg,
                navArgument(Route.ARG_NAME) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { entry ->
            val host = entry.arg(Route.ARG_HOST)
            val target = TerminalTarget.New(entry.arguments?.getString(Route.ARG_NAME))
            WithCore(navigator::back) { core -> TerminalScreen(core, host, target, navigator::back) }
        }
        composable(AgentsNav.pattern, arguments = AgentsNav.arguments) { entry ->
            WithCore(navigator::back) { core -> AgentsDestination(entry, core, navigator::back) }
        }
        // A core whose start failed (and is not running) leads to the pairing screens'
        // "could not start" notice instead of a pairing that fails at its first step.
        pairGraph(core = { pairing.takeUnless { AppCore.startedOrNull() == null && AppCore.failure() != null } }, nav = pairNav)
        composable(Route.Settings.pattern) {
            SettingsScreen(onOpen = navigator::open, onBack = navigator::back, onForgotten = navigator::home)
        }
        composable(Route.SettingsKeyRow.pattern) {
            KeyRowEditorScreen(onBack = navigator::back)
        }
        composable(Route.About.pattern) {
            AboutScreen(onBack = navigator::back, onShowWelcome = { navigator.open(Route.SplashReplay.pattern) })
        }
    }
}

private fun NavBackStackEntry.arg(name: String): String = arguments?.getString(name).orEmpty()

/**
 * Gives [content] the started core. The core starts off the main thread (on first use, 5.1);
 * meanwhile a spinner shows, and a core that cannot start shows why, with "Try again".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WithCore(onBack: () -> Unit, content: @Composable (MobileCoreInterface) -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    val started: Result<MobileCoreInterface>? by produceState(
        initialValue = AppCore.startedOrNull()?.let { Result.success<MobileCoreInterface>(it) },
        attempt,
    ) {
        if (value?.isSuccess == true) return@produceState
        value = null
        value = withContext(Dispatchers.Default) {
            try {
                Result.success(AppCore.get())
            } catch (e: CoreUnavailableException) {
                Result.failure<MobileCoreInterface>(e)
            } catch (e: RuntimeException) {
                Result.failure<MobileCoreInterface>(e)
            }
        }
    }
    val result = started
    when {
        result == null -> Loading()
        result.isSuccess -> content(result.getOrThrow())
        else -> Scaffold(topBar = { TopAppBar(navigationIcon = { BackButton(onBack) }, title = {}) }) { padding ->
            Problem(
                userMessage(result.exceptionOrNull() ?: IllegalStateException()),
                onRetry = { attempt++ },
                modifier = Modifier.padding(padding),
            )
        }
    }
}
