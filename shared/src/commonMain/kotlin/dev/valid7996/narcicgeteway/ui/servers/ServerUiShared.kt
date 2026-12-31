// Adapted from the incoming theme pack for validbv/NarcicGateway main.
// Minimal safe wiring: this file is appearance only (hero/header art).
// All list logic, callbacks and protections stay in the existing screen.
package dev.valid7996.narcicgeteway.ui.servers

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.valid7996.narcicgeteway.ui.components.FlagBadge
import dev.valid7996.narcicgeteway.ui.theme.LocalLotusTheme
import dev.valid7996.narcicgeteway.ui.theme.LocalNarcicTheme
import dev.valid7996.narcicgeteway.ui.theme.LocalShellTheme

/**
 * Flag for a profile country. [code] is nullable in the real model
 * (VpnProfile.countryCode: String?); FlagBadge already renders a neutral
 * code badge for null/unknown codes.
 */
@Composable
internal fun ServerFlag(code: String?, modifier: Modifier = Modifier) {
    FlagBadge(countryCode = code, size = 30.dp, modifier = modifier)
}

/**
 * Theme dispatch for the servers hero/header, keyed by the same composition
 * locals MainScaffold provides from settings.homeTheme:
 * Narcic -> Narges (black/white/gold), Lotus -> Niloufar (green),
 * Shell -> Orb (navy), Classic -> no hero (existing header untouched).
 */
@Composable
internal fun ThemedServersHeader(
    serverCount: Int,
    groupCount: Int,
    activeName: String?,
    activePingMs: Int?,
    isConnecting: Boolean,
    isConnected: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    when {
        LocalNarcicTheme.current -> NargesServersHeroHeader(
            serverCount, groupCount, activeName, activePingMs, isConnecting, isConnected, reducedMotion, modifier,
        )
        LocalLotusTheme.current -> NiloufarServersHeroHeader(
            serverCount, groupCount, activeName, activePingMs, isConnecting, isConnected, reducedMotion, modifier,
        )
        LocalShellTheme.current -> OrbServersHeroHeader(
            serverCount, groupCount, activeName, activePingMs, isConnecting, isConnected, reducedMotion, modifier,
        )
        else -> Unit
    }
}
