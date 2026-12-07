package dev.valid7996.narcicgeteway.ui.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.data.update.Distribution
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.ThemeMode
import dev.valid7996.narcicgeteway.platform.AppInfo
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.ai_subtitle
import dev.valid7996.narcicgeteway.shared.resources.ai_title
import dev.valid7996.narcicgeteway.shared.resources.assets_subtitle
import dev.valid7996.narcicgeteway.shared.resources.assets_title
import dev.valid7996.narcicgeteway.shared.resources.device_code_desc
import dev.valid7996.narcicgeteway.shared.resources.device_code_title
import dev.valid7996.narcicgeteway.shared.resources.group_customization_network
import dev.valid7996.narcicgeteway.shared.resources.group_routing_advanced
import dev.valid7996.narcicgeteway.shared.resources.group_tools_monitoring
import dev.valid7996.narcicgeteway.shared.resources.ic_bolt
import dev.valid7996.narcicgeteway.shared.resources.ic_dark_mode
import dev.valid7996.narcicgeteway.shared.resources.ic_description
import dev.valid7996.narcicgeteway.shared.resources.ic_dns
import dev.valid7996.narcicgeteway.shared.resources.ic_download
import dev.valid7996.narcicgeteway.shared.resources.ic_encrypted
import dev.valid7996.narcicgeteway.shared.resources.ic_favorite
import dev.valid7996.narcicgeteway.shared.resources.ic_info
import dev.valid7996.narcicgeteway.shared.resources.ic_key
import dev.valid7996.narcicgeteway.shared.resources.ic_light_mode
import dev.valid7996.narcicgeteway.shared.resources.ic_map
import dev.valid7996.narcicgeteway.shared.resources.ic_menu
import dev.valid7996.narcicgeteway.shared.resources.ic_palette
import dev.valid7996.narcicgeteway.shared.resources.ic_policy
import dev.valid7996.narcicgeteway.shared.resources.ic_public
import dev.valid7996.narcicgeteway.shared.resources.ic_schedule
import dev.valid7996.narcicgeteway.shared.resources.ic_settings
import dev.valid7996.narcicgeteway.shared.resources.ic_speed
import dev.valid7996.narcicgeteway.shared.resources.ic_speedometer
import dev.valid7996.narcicgeteway.shared.resources.ic_star
import dev.valid7996.narcicgeteway.shared.resources.ic_sync
import dev.valid7996.narcicgeteway.shared.resources.ic_tune
import dev.valid7996.narcicgeteway.shared.resources.privacy_settings_sub
import dev.valid7996.narcicgeteway.shared.resources.privacy_title
import dev.valid7996.narcicgeteway.shared.resources.rsta_sub
import dev.valid7996.narcicgeteway.shared.resources.rsta_title
import dev.valid7996.narcicgeteway.shared.resources.settings_title
import dev.valid7996.narcicgeteway.shared.resources.summary_ssh_settings
import dev.valid7996.narcicgeteway.shared.resources.support_title
import dev.valid7996.narcicgeteway.shared.resources.tile_about_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_about_title
import dev.valid7996.narcicgeteway.shared.resources.tile_advanced_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_advanced_title
import dev.valid7996.narcicgeteway.shared.resources.tile_backup_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_backup_title
import dev.valid7996.narcicgeteway.shared.resources.tile_dns_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_dns_title
import dev.valid7996.narcicgeteway.shared.resources.tile_firefox_vpn_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_firefox_vpn_title
import dev.valid7996.narcicgeteway.shared.resources.tile_fragment_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_fragment_title
import dev.valid7996.narcicgeteway.shared.resources.tile_logs_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_logs_title
import dev.valid7996.narcicgeteway.shared.resources.tile_mode_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_mode_title
import dev.valid7996.narcicgeteway.shared.resources.tile_monitor_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_monitor_title
import dev.valid7996.narcicgeteway.shared.resources.tile_mux_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_mux_title
import dev.valid7996.narcicgeteway.shared.resources.tile_observatory_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_observatory_title
import dev.valid7996.narcicgeteway.shared.resources.tile_patt_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_patt_title
import dev.valid7996.narcicgeteway.shared.resources.tile_per_app_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_per_app_title
import dev.valid7996.narcicgeteway.shared.resources.tile_ports_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_ports_title
import dev.valid7996.narcicgeteway.shared.resources.tile_routing_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_routing_title
import dev.valid7996.narcicgeteway.shared.resources.tile_scanner_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_scanner_title
import dev.valid7996.narcicgeteway.shared.resources.tile_singbox_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_singbox_title
import dev.valid7996.narcicgeteway.shared.resources.tile_telegram_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_telegram_title
import dev.valid7996.narcicgeteway.shared.resources.tile_tor_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_tor_title
import dev.valid7996.narcicgeteway.shared.resources.tile_tunnelbear_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_tunnelbear_title
import dev.valid7996.narcicgeteway.shared.resources.tile_ui_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_ui_title
import dev.valid7996.narcicgeteway.shared.resources.tile_vpn_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_vpn_title
import dev.valid7996.narcicgeteway.shared.resources.tile_whitedns_sub
import dev.valid7996.narcicgeteway.shared.resources.tile_whitedns_title
import dev.valid7996.narcicgeteway.shared.resources.title_ssh_settings
import dev.valid7996.narcicgeteway.shared.resources.update_check_summary
import dev.valid7996.narcicgeteway.shared.resources.update_check_summary_direct
import dev.valid7996.narcicgeteway.shared.resources.update_check_title
import dev.valid7996.narcicgeteway.shared.resources.update_checking
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.platform.appVerticalScroll
import dev.valid7996.narcicgeteway.ui.settings.SettingsPage
import dev.valid7996.narcicgeteway.ui.theme.HarmonizedThemePalette
import dev.valid7996.narcicgeteway.ui.theme.harmonizedPaletteFor
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private data class DesktopSettingTileItem(
    val title: String,
    val subtitle: String,
    val icon: DrawableResource,
    val accent: Color,
    val onClick: () -> Unit,
)

/**
 * Clean, uniformly aligned Workstation Settings Grid for Desktop (`platform.isComputer`).
 * Organizes all full-featured Settings modules into balanced sections with consistent
 * Day & Night contrast, keeping the mobile Settings layout untouched.
 */
@Composable
fun DesktopSettingsRoot(
    settings: AppSettings,
    hasAi: Boolean,
    checkingUpdate: Boolean,
    onOpen: (SettingsPage) -> Unit,
    onAbout: () -> Unit,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onDeviceCode: (() -> Unit)?,
    onShowLogs: () -> Unit,
    onShowRstaSpoof: () -> Unit,
    onCheckUpdate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val platform = LocalPlatform.current
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val palette = harmonizedPaletteFor(
        profileId = settings.themeProfileId,
        dark = isDark,
        amoled = settings.amoledBlack,
    )
    val scrollState = rememberScrollState()

    val appearanceAndNetwork = listOfNotNull(
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_ui_title),
            subtitle = stringResource(Res.string.tile_ui_sub),
            icon = Res.drawable.ic_palette,
            accent = palette.accent,
            onClick = { onOpen(SettingsPage.Ui) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_mode_title),
            subtitle = stringResource(Res.string.tile_mode_sub),
            icon = Res.drawable.ic_tune,
            accent = Color(0xFF2563EB),
            onClick = { onOpen(SettingsPage.Mode) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_vpn_title),
            subtitle = stringResource(Res.string.tile_vpn_sub),
            icon = Res.drawable.ic_key,
            accent = Color(0xFFEF4444),
            onClick = { onOpen(SettingsPage.Vpn) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_dns_title),
            subtitle = stringResource(Res.string.tile_dns_sub),
            icon = Res.drawable.ic_public,
            accent = Color(0xFF06B6D4),
            onClick = { onOpen(SettingsPage.DnsProtocols) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_whitedns_title),
            subtitle = stringResource(Res.string.tile_whitedns_sub),
            icon = Res.drawable.ic_dns,
            accent = Color(0xFF6366F1),
            onClick = { onOpen(SettingsPage.WhiteDns) },
        ),
        if (platform.supportsPerAppProxy) {
            DesktopSettingTileItem(
                title = stringResource(Res.string.tile_per_app_title),
                subtitle = stringResource(Res.string.tile_per_app_sub),
                icon = Res.drawable.ic_menu,
                accent = Color(0xFF8B5CF6),
                onClick = { onOpen(SettingsPage.PerApp) },
            )
        } else null,
    )

    val toolsAndMonitoring = listOf(
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_monitor_title),
            subtitle = stringResource(Res.string.tile_monitor_sub),
            icon = Res.drawable.ic_speedometer,
            accent = Color(0xFF10B981),
            onClick = { onOpen(SettingsPage.Monitor) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_scanner_title),
            subtitle = stringResource(Res.string.tile_scanner_sub),
            icon = Res.drawable.ic_speed,
            accent = Color(0xFF0284C7),
            onClick = { onOpen(SettingsPage.IpScanner) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_patt_title),
            subtitle = stringResource(Res.string.tile_patt_sub),
            icon = Res.drawable.ic_tune,
            accent = Color(0xFFD97706),
            onClick = { onOpen(SettingsPage.Patt) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_telegram_title),
            subtitle = stringResource(Res.string.tile_telegram_sub),
            icon = Res.drawable.ic_public,
            accent = Color(0xFF0D9488),
            onClick = { onOpen(SettingsPage.TelegramProxy) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_observatory_title),
            subtitle = stringResource(Res.string.tile_observatory_sub),
            icon = Res.drawable.ic_schedule,
            accent = Color(0xFF059669),
            onClick = { onOpen(SettingsPage.Observatory) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.rsta_title),
            subtitle = stringResource(Res.string.rsta_sub),
            icon = Res.drawable.ic_bolt,
            accent = Color(0xFFF59E0B),
            onClick = onShowRstaSpoof,
        ),
    )

    val coreAndRouting = listOfNotNull(
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_routing_title),
            subtitle = stringResource(Res.string.tile_routing_sub),
            icon = Res.drawable.ic_map,
            accent = Color(0xFFDB2777),
            onClick = { onOpen(SettingsPage.Routing) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_fragment_title),
            subtitle = stringResource(Res.string.tile_fragment_sub),
            icon = Res.drawable.ic_bolt,
            accent = Color(0xFF0891B2),
            onClick = { onOpen(SettingsPage.Fragment) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_singbox_title),
            subtitle = stringResource(Res.string.tile_singbox_sub),
            icon = Res.drawable.ic_bolt,
            accent = Color(0xFFC026D3),
            onClick = { onOpen(SettingsPage.SingBox) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_ports_title),
            subtitle = stringResource(Res.string.tile_ports_sub),
            icon = Res.drawable.ic_tune,
            accent = Color(0xFF10B981),
            onClick = { onOpen(SettingsPage.Core) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_mux_title),
            subtitle = stringResource(Res.string.tile_mux_sub),
            icon = Res.drawable.ic_sync,
            accent = Color(0xFFEAB308),
            onClick = { onOpen(SettingsPage.Mux) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_tor_title),
            subtitle = stringResource(Res.string.tile_tor_sub),
            icon = Res.drawable.ic_encrypted,
            accent = Color(0xFF9333EA),
            onClick = { onOpen(SettingsPage.Tor) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.title_ssh_settings),
            subtitle = stringResource(Res.string.summary_ssh_settings),
            icon = Res.drawable.ic_encrypted,
            accent = Color(0xFF4F46E5),
            onClick = { onOpen(SettingsPage.Ssh) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.assets_title),
            subtitle = stringResource(Res.string.assets_subtitle),
            icon = Res.drawable.ic_download,
            accent = Color(0xFF0D9488),
            onClick = { onOpen(SettingsPage.Assets) },
        ),
        if (hasAi) {
            DesktopSettingTileItem(
                title = stringResource(Res.string.ai_title),
                subtitle = stringResource(Res.string.ai_subtitle),
                icon = Res.drawable.ic_star,
                accent = Color(0xFFA855F7),
                onClick = { onOpen(SettingsPage.Ai) },
            )
        } else null,
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_advanced_title),
            subtitle = stringResource(Res.string.tile_advanced_sub),
            icon = Res.drawable.ic_settings,
            accent = Color(0xFF64748B),
            onClick = { onOpen(SettingsPage.Advanced) },
        ),
    )

    val fromPlay = platform.distribution == Distribution.PlayStore
    val systemAndBackup = listOfNotNull(
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_backup_title),
            subtitle = stringResource(Res.string.tile_backup_sub),
            icon = Res.drawable.ic_sync,
            accent = Color(0xFF16A34A),
            onClick = { onOpen(SettingsPage.Backup) },
        ),
        onDeviceCode?.let { openDeviceCode ->
            DesktopSettingTileItem(
                title = stringResource(Res.string.device_code_title),
                subtitle = stringResource(Res.string.device_code_desc),
                icon = Res.drawable.ic_key,
                accent = Color(0xFFDB2777),
                onClick = openDeviceCode,
            )
        },
        DesktopSettingTileItem(
            title = stringResource(Res.string.update_check_title),
            subtitle = when {
                checkingUpdate -> stringResource(Res.string.update_checking)
                fromPlay -> stringResource(Res.string.update_check_summary)
                else -> stringResource(Res.string.update_check_summary_direct)
            },
            icon = Res.drawable.ic_sync,
            accent = Color(0xFF22C55E),
            onClick = onCheckUpdate,
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_logs_title),
            subtitle = stringResource(Res.string.tile_logs_sub),
            icon = Res.drawable.ic_description,
            accent = Color(0xFF64748B),
            onClick = onShowLogs,
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.privacy_title),
            subtitle = stringResource(Res.string.privacy_settings_sub),
            icon = Res.drawable.ic_policy,
            accent = Color(0xFFDC2626),
            onClick = { onOpen(SettingsPage.Privacy) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.support_title),
            subtitle = tr(
                "Support Narcic to keep servers alive and fund development",
                "حمایت مالی از پروژه نرسیس برای بقای سرورها و توسعه برنامه",
                "ادعم مشروع Narcic للحفاظ على الخوادم واستمرار التطوير",
                "Apoya el proyecto Narcic para mantener servidores y desarrollo",
                "Поддержите проект Narcic для работы серверов и развития",
                "支持 Narcic 项目，助力服务器维护与开发",
            ),
            icon = Res.drawable.ic_favorite,
            accent = Color(0xFFE11D48),
            onClick = { onOpen(SettingsPage.Support) },
        ),
        DesktopSettingTileItem(
            title = stringResource(Res.string.tile_about_title),
            subtitle = stringResource(Res.string.tile_about_sub, AppInfo.versionName),
            icon = Res.drawable.ic_info,
            accent = palette.accent,
            onClick = onAbout,
        ),
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(palette.bgTop, palette.bgBottom))),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .appVerticalScroll(scrollState)
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            // Top Settings Header + Quick Day/Night + Theme Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = stringResource(Res.string.settings_title),
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 24.sp,
                        ),
                        color = palette.ink,
                    )
                    Text(
                        text = tr(
                            "Manage appearance, protocols, network tools, and core configuration",
                            "مدیریت ظاهر، پروتکل‌ها، ابزارهای شبکه و پیکربندی هسته",
                            "إدارة المظهر والبروتوكولات وأدوات الشبكة وإعدادات النواة",
                            "Gestiona apariencia, protocolos, herramientas de red y núcleo",
                            "Управление внешним видом, протоколами, сетью и ядром",
                            "管理外观、协议、网络工具与核心配置",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.subInk,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        onClick = {
                            onUpdate {
                                it.copy(themeMode = if (isDark) ThemeMode.Light else ThemeMode.Dark)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = palette.cardBg,
                        border = BorderStroke(1.dp, palette.subtleBorder),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                painter = painterResource(if (isDark) Res.drawable.ic_dark_mode else Res.drawable.ic_light_mode),
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (isDark) {
                                    tr("Dark mode", "حالت شب", "الوضع الداكن", "Modo oscuro", "Тёмная тема", "深色模式")
                                } else {
                                    tr("Light mode", "حالت روز", "الوضع الفاتح", "Modo claro", "Светлая тема", "浅色模式")
                                },
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = palette.ink,
                            )
                        }
                    }

                    Surface(
                        onClick = { onOpen(SettingsPage.Ui) },
                        shape = RoundedCornerShape(12.dp),
                        color = palette.accent.copy(alpha = if (isDark) 0.18f else 0.12f),
                        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.55f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_palette),
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = palette.title,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (isDark) palette.ink else palette.accent,
                            )
                        }
                    }
                }
            }

            DesktopSettingsSection(
                title = stringResource(Res.string.group_customization_network),
                items = appearanceAndNetwork,
                palette = palette,
                isDark = isDark,
            )

            DesktopSettingsSection(
                title = stringResource(Res.string.group_tools_monitoring),
                items = toolsAndMonitoring,
                palette = palette,
                isDark = isDark,
            )

            DesktopSettingsSection(
                title = stringResource(Res.string.group_routing_advanced),
                items = coreAndRouting,
                palette = palette,
                isDark = isDark,
            )

            DesktopSettingsSection(
                title = tr(
                    "Backup, System & About",
                    "پشتیبان‌گیری، سیستم و درباره برنامه",
                    "النسخ الاحتياطي والنظام وحول التطبيق",
                    "Copia de seguridad, sistema y acerca de",
                    "Резервная копия, система и о программе",
                    "备份、系统与关于",
                ),
                items = systemAndBackup,
                palette = palette,
                isDark = isDark,
            )
        }
    }
}

@Composable
private fun DesktopSettingsSection(
    title: String,
    items: List<DesktopSettingTileItem>,
    palette: HarmonizedThemePalette,
    isDark: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(width = 4.dp, height = 18.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(palette.accent),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = palette.ink,
            )
        }

        // Clean 3-column uniform desktop grid rows
        val rows = items.chunked(3)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            rows.forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rowItems.forEach { item ->
                        DesktopSettingTileCard(
                            item = item,
                            palette = palette,
                            isDark = isDark,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(3 - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopSettingTileCard(
    item: DesktopSettingTileItem,
    palette: HarmonizedThemePalette,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val borderColor = if (hovered) item.accent.copy(alpha = 0.7f) else palette.subtleBorder
    val container = if (hovered) palette.cardElevated else palette.cardBg

    Row(
        modifier = modifier
            .height(94.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(container)
            .border(1.dp, borderColor, RoundedCornerShape(16.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = item.onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(item.accent.copy(alpha = if (isDark) 0.18f else 0.12f))
                .border(1.dp, item.accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(item.icon),
                contentDescription = null,
                tint = item.accent,
                modifier = Modifier.size(20.dp),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                ),
                color = palette.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = item.subtitle,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp),
                color = palette.subInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
