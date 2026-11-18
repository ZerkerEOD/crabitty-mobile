package io.zerkersec.hermitty.ui.app

/**
 * The one place where the other packages' screens and platform objects are registered at app
 * start (called from [PhoneApplication.onCreate]). Written by ANDAPP with no neighbour code, so
 * it compiles alone; the integration owner fills in one line per merged package (J1), for
 * example:
 *
 * ```
 * AppCore.platform = { ctx -> <ANDPLAT's PlatformServices implementation>(ctx) }
 * FeatureScreens.terminal = { host, target, nav -> TerminalScreen(host, target, nav) }       // ANDTERM
 * FeatureScreens.pairScan = { nav -> PairScanScreen(nav) }                                  // ANDPLAT
 * FeatureScreens.pairPaste = { nav -> PairPasteScreen(nav) }                                // ANDPLAT
 * FeatureScreens.pairShortCode = { nav -> PairShortCodeScreen(nav) }                        // ANDPLAT
 * FeatureScreens.lockGate = { content -> AppLockGate(content) }                             // ANDPLAT
 * FeatureScreens.agents = { host, nav -> AgentsScreen(host, nav) }                          // ANDAGENTS
 * FeatureScreens.pushDelivery = { PushDeliverySection() }                                   // ANDPUSH
 * ```
 */
internal object FeatureWiring {
    fun install() {
        // Filled at integration (J1).
    }
}
