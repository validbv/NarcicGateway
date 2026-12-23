package dev.valid7996.narcicgeteway.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.tile_tunnelbear_title
import dev.valid7996.narcicgeteway.shared.resources.tunnelbear_settings_subtitle
import dev.valid7996.narcicgeteway.ui.tunnelbear.TunnelBearManagementContent
import org.jetbrains.compose.resources.stringResource

/**
 * Dedicated Settings page for managing TunnelBear OpenVPN credentials and TCP 7011 Split Relay mode
 * on both Mobile and Desktop.
 */
@Composable
fun TunnelBearSettingsPage(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    repository: ConfigRepository? = null,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val cardColor = if (isDark) Color(0xFF1C202E) else Color(0xFFF3F5FA)

    SettingsPageScaffold(
        title = stringResource(Res.string.tile_tunnelbear_title),
        subtitle = stringResource(Res.string.tunnelbear_settings_subtitle),
        contentPadding = contentPadding,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TunnelBearManagementContent(
                cardColor = cardColor,
                repository = repository,
                showConnectionOptionsExpanded = true,
            )
        }
    }
}
