package dev.valid7996.narcicgeteway.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.firefox_vpn_settings_subtitle
import dev.valid7996.narcicgeteway.shared.resources.tile_firefox_vpn_title
import dev.valid7996.narcicgeteway.ui.narcissus.NARCISSUS_ACCENT
import dev.valid7996.narcicgeteway.ui.narcissus.NarcissusAccountsAndSignInSection
import dev.valid7996.narcicgeteway.ui.narcissus.NarcissusBannerBox
import dev.valid7996.narcicgeteway.ui.narcissus.NarcissusCoreSettingsSection
import dev.valid7996.narcicgeteway.ui.narcissus.NarcissusStatusBanners
import dev.valid7996.narcicgeteway.ui.narcissus.rememberNarcissusManagementState
import dev.valid7996.narcicgeteway.ui.servers.LocalNarcissusActions
import org.jetbrains.compose.resources.stringResource

/**
 * Dedicated Settings page for managing Firefox VPN (`narcissus`) account profiles and core
 * protocol/relay configuration on both Mobile and Desktop.
 */
@Composable
fun FirefoxVpnSettingsPage(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val actions = LocalNarcissusActions.current
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val cardColor = if (isDark) Color(0xFF1C202E) else Color(0xFFF3F5FA)

    SettingsPageScaffold(
        title = stringResource(Res.string.tile_firefox_vpn_title),
        subtitle = stringResource(Res.string.firefox_vpn_settings_subtitle),
        contentPadding = contentPadding,
        modifier = modifier,
    ) {
        if (actions == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                NarcissusBannerBox(
                    text = tr(
                        "Firefox VPN (Narcissus) management is unavailable in this mode.",
                        "بخش مدیریت Firefox VPN (Narcissus) در این حالت در دسترس نیست.",
                        "إدارة Firefox VPN (Narcissus) غير متوفرة في هذا الوضع.",
                        "La gestión de Firefox VPN (Narcissus) no está disponible en este modo.",
                        "Управление Firefox VPN (Narcissus) недоступно в этом режиме.",
                        "当前模式下 Firefox VPN (Narcissus) 管理不可用。",
                    ),
                    color = NARCISSUS_ACCENT,
                )
            }
            return@SettingsPageScaffold
        }

        val accounts by dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime.accounts.collectAsStateWithLifecycle()
        val state = rememberNarcissusManagementState(actions = actions)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NarcissusStatusBanners(state = state, showIntroBanner = true)
        }

        SettingsGroup(tr("Firefox Profiles & Accounts", "مدیریت پروفایل و حساب‌های کاربری Firefox", "ملفات وحسابات Firefox", "Perfiles y cuentas de Firefox", "Профили и аккаунты Firefox", "Firefox 配置文件与账户")) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                NarcissusAccountsAndSignInSection(
                    state = state,
                    accounts = accounts,
                    cardColor = cardColor,
                    showRefreshHeader = true,
                )
            }
        }

        SettingsGroup(tr("Core & Bypass Settings (Narcissus Core)", "تنظیمات هسته و عبور از محدودیت (Narcissus Core)", "إعدادات النواة والتجاوز (Narcissus Core)", "Ajustes de núcleo y evasión (Narcissus Core)", "Настройки ядра и обхода (Narcissus Core)", "核心与绕过设置 (Narcissus Core)")) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                NarcissusCoreSettingsSection(
                    state = state,
                    cardColor = cardColor,
                    includeAdvanced = true,
                )
            }
        }
    }
}
