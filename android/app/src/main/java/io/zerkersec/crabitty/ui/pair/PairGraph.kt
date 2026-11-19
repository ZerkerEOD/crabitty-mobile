package io.zerkersec.crabitty.ui.pair

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import io.zerkersec.crabitty.ui.app.Route

/**
 * Where the pairing screens lead (ANDAPP implements it over its `NavController`).
 */
interface PairNavigation {
    /** A host was paired: show it (the host list or its session list). */
    fun paired(hostId: String)

    /** Theme sync was joined from a re-join code (section 10). */
    fun syncJoined()

    /** From the scan screen to [Route.PairPaste]. */
    fun toPaste()

    /** From the scan or paste screen to [Route.PairShortCode]. */
    fun toShortCode()

    /** Leave the pairing screen. */
    fun back()
}

/**
 * The three pairing destinations of mobile.md 5.3 ([Route.PairScan], [Route.PairPaste],
 * [Route.PairShortCode]). ANDAPP calls this inside its `NavHost`:
 * `pairGraph(core = { pairingCore }, nav = pairNavigation)`, where `pairingCore` is
 * `MobileCorePairing(mobileCore)` or null when the core failed to start (the screens then say so).
 */
fun NavGraphBuilder.pairGraph(core: () -> PairingCore?, nav: PairNavigation) {
    composable(Route.PairScan.pattern) { WithCore(core, nav) { PairScanScreen(it, nav) } }
    composable(Route.PairPaste.pattern) { WithCore(core, nav) { PairPasteScreen(it, nav) } }
    composable(Route.PairShortCode.pattern) { WithCore(core, nav) { PairShortCodeScreen(it, nav) } }
}

@Composable
private fun WithCore(core: () -> PairingCore?, nav: PairNavigation, screen: @Composable (PairViewModel) -> Unit) {
    val c = core()
    if (c == null) {
        PairScaffold(PairText.TITLE_SCAN, nav::back) {
            ErrorBlock(TEXT_NO_CORE)
        }
        return
    }
    val vm: PairViewModel = viewModel { PairViewModel(c) }
    screen(vm)
}

private const val TEXT_NO_CORE = "The app could not start, so pairing is not possible. Restart the app and try again."
