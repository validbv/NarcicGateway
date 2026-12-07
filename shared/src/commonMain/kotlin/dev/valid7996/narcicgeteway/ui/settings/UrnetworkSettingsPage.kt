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
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.ui.urnetwork.UrnetworkManagementPanel

/**
 * Legacy Settings wrapper delegating directly to the shared [UrnetworkManagementPanel]
 * (now surfaced inside the dedicated Engines tab).
 */
@Composable
fun UrnetworkSettingsPage(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val cardColor = if (isDark) Color(0xFF1C202E) else Color(0xFFF3F5FA)

    SettingsPageScaffold(
        title = "URnetwork",
        subtitle = tr(
            "URnetwork account, daily quota, and exit location",
            "حساب URnetwork، سهمیه روزانه و مکان خروج",
            "حساب URnetwork والحصة اليومية وموقع الخروج",
            "Cuenta URnetwork, cuota diaria y ubicación",
            "Аккаунт URnetwork, дневная квота и локация",
            "URnetwork 账户、每日配额与出口地区",
        ),
        contentPadding = contentPadding,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            UrnetworkManagementPanel(
                cardColor = cardColor,
                showExpandedConfig = true,
            )
        }
    }
}
