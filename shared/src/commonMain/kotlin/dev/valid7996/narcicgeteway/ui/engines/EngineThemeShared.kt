// Adapted from the incoming theme pack for validbv/NarcicGateway main.
// Minimal safe wiring: this file is appearance only (hero/header art).
// All list logic, callbacks and protections stay in the existing screen.
package dev.valid7996.narcicgeteway.ui.engines

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.valid7996.narcicgeteway.ui.theme.LocalLotusTheme
import dev.valid7996.narcicgeteway.ui.theme.LocalNarcicTheme
import dev.valid7996.narcicgeteway.ui.theme.LocalShellTheme

/**
 * Theme dispatch for the engines hero/header, keyed by the same composition
 * locals MainScaffold provides from settings.homeTheme:
 * Narcic -> Narges (black/white/gold), Lotus -> Niloufar (green),
 * Shell -> Orb (navy), Classic -> no hero (existing header untouched).
 */
@Composable
internal fun ThemedEnginesHeader(
    activeEngineTitle: String?,
    activeServerName: String?,
    stateLabel: String,
    isConnecting: Boolean,
    isConnected: Boolean,
    activePingMs: Int?,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    when {
        LocalNarcicTheme.current -> NargesEnginesHeroHeader(
            activeEngineTitle, activeServerName, stateLabel, isConnecting, isConnected, activePingMs, reducedMotion, modifier,
        )
        LocalLotusTheme.current -> NiloufarEnginesHeroHeader(
            activeEngineTitle, activeServerName, stateLabel, isConnecting, isConnected, activePingMs, reducedMotion, modifier,
        )
        LocalShellTheme.current -> OrbEnginesHeroHeader(
            activeEngineTitle, activeServerName, stateLabel, isConnecting, isConnected, activePingMs, reducedMotion, modifier,
        )
        else -> Unit
    }
}
