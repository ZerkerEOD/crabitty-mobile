package io.zerkersec.hermitty.ui.app

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import io.zerkersec.hermitty.R
import io.zerkersec.hermitty.ui.about.AboutScreen
import io.zerkersec.hermitty.ui.hosts.HostsScreen
import io.zerkersec.hermitty.ui.sessions.SessionsScreen
import io.zerkersec.hermitty.ui.settings.KeyRowEditorScreen
import io.zerkersec.hermitty.ui.settings.SettingsScreen
import io.zerkersec.hermitty.ui.splash.SplashScreen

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
 * The app's navigation graph. [start] is [Route.Splash] on the first open, else [Route.Hosts]
 * (5.1); [onSplashSeen] writes the seen-once flag when the first-open splash ends.
 */
@Composable
fun AppNavHost(nav: NavHostController, start: Route, onSplashSeen: () -> Unit) {
    val navigator = remember(nav) { NavControllerNavigator(nav) }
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
        composable(Route.Sessions.pattern, arguments = listOf(hostArg)) { entry ->
            val host = entry.arg(Route.ARG_HOST)
            SessionsScreen(host = host, onOpen = navigator::open, onBack = navigator::back)
        }
        composable(
            Route.Terminal.pattern,
            arguments = listOf(hostArg, navArgument(Route.ARG_SESSION) { type = NavType.StringType }),
        ) { entry ->
            val slot = FeatureScreens.terminal
            if (slot == null) Missing(navigator) else slot(
                entry.arg(Route.ARG_HOST),
                TerminalTarget.Existing(entry.arg(Route.ARG_SESSION)),
                navigator,
            )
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
            val slot = FeatureScreens.terminal
            if (slot == null) Missing(navigator) else slot(
                entry.arg(Route.ARG_HOST),
                TerminalTarget.New(entry.arguments?.getString(Route.ARG_NAME)),
                navigator,
            )
        }
        composable(Route.Agents.pattern, arguments = listOf(hostArg)) { entry ->
            val slot = FeatureScreens.agents
            if (slot == null) Missing(navigator) else slot(entry.arg(Route.ARG_HOST), navigator)
        }
        composable(Route.PairScan.pattern) { PairSlot(FeatureScreens.pairScan, navigator) }
        composable(Route.PairPaste.pattern) { PairSlot(FeatureScreens.pairPaste, navigator) }
        composable(Route.PairShortCode.pattern) { PairSlot(FeatureScreens.pairShortCode, navigator) }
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

@Composable
private fun PairSlot(slot: PairEntry?, navigator: AppNavigator) {
    if (slot == null) Missing(navigator) else slot(navigator)
}

/** A destination whose package is not in this build (before integration). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Missing(navigator: AppNavigator) {
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { BackButton(navigator::back) },
                title = { Text(stringResource(R.string.missing_title), modifier = Modifier.semantics { heading() }) },
            )
        },
    ) { padding ->
        Problem(stringResource(R.string.missing_body), onRetry = null, modifier = Modifier.padding(padding))
    }
}
