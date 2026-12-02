package dev.valid7996.narcicgeteway.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.data.update.Distribution
import dev.valid7996.narcicgeteway.domain.model.AnimationMode
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.RunMode
import dev.valid7996.narcicgeteway.platform.AppInfo
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.*
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import dev.valid7996.narcicgeteway.ui.update.ManualUpdateCheckHost
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private enum class SettingsCategory { All, Network, AntiCensorship, Appearance, System }

private data class SettingsEntry(
    val id: String,
    val category: SettingsCategory,
    val title: String,
    val subtitle: String,
    val badge: String? = null,
    val icon: DrawableResource,
    val accent: Color,
    val keywords: String,
    val onClick: () -> Unit,
)

/**
 * Natural Light/Dark iOS-inset Settings root with Deep Search, Clipped Category Filter Pills,
 * live status badges, and direct access to every real configuration module.
 */
@Composable
fun NaturalSettingsRoot(
    settings: AppSettings,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    onOpen: (SettingsPage) -> Unit,
    onAbout: () -> Unit,
    onDeviceCode: (() -> Unit)? = null,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    hasAi: Boolean,
) {
    val platform = LocalPlatform.current
    val palette = rememberNaturalPalette(settings.amoledBlack)
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf(SettingsCategory.All) }

    var checking by remember { mutableStateOf(false) }
    var checkTrigger by remember { mutableIntStateOf(0) }
    var showLogs by remember { mutableStateOf(false) }
    var showRstaSpoof by remember { mutableStateOf(false) }

    val animBadge = when (settings.animationMode) {
        AnimationMode.Normal -> "Normal"
        AnimationMode.Medium -> "Medium"
        AnimationMode.Off -> "Off"
    }
    val runModeBadge = when (settings.runMode) {
        RunMode.Vpn -> "VPN"
        RunMode.ProxyOnly -> "Proxy"
        RunMode.SystemProxy -> "System"
    }

    val allEntries = listOfNotNull(
        SettingsEntry(
            id = "ui",
            category = SettingsCategory.Appearance,
            title = stringResource(Res.string.tile_ui_title),
            subtitle = stringResource(Res.string.tile_ui_sub),
            badge = animBadge,
            icon = Res.drawable.ic_palette,
            accent = palette.accent,
            keywords = "theme dark light amoled animation motion gallery background lines font language ظاهر تم انیمیشن پس‌زمینه گالری خطوط زبان فونت",
            onClick = { onOpen(SettingsPage.Ui) },
        ),
        SettingsEntry(
            id = "mode",
            category = SettingsCategory.Network,
            title = stringResource(Res.string.tile_mode_title),
            subtitle = stringResource(Res.string.tile_mode_sub),
            badge = runModeBadge,
            icon = Res.drawable.ic_tune,
            accent = Color(0xFF2563EB),
            keywords = "run mode vpn proxy system حالت اجرا پروکسی وی‌پی‌ان",
            onClick = { onOpen(SettingsPage.Mode) },
        ),
        SettingsEntry(
            id = "vpn",
            category = SettingsCategory.Network,
            title = stringResource(Res.string.tile_vpn_title),
            subtitle = stringResource(Res.string.tile_vpn_sub),
            badge = "MTU ${settings.vpnMtu}",
            icon = Res.drawable.ic_key,
            accent = Color(0xFFDC2626),
            keywords = "vpn mtu ipv6 hevtun zeptun dns kill switch تونل آی‌پی‌وی۶",
            onClick = { onOpen(SettingsPage.Vpn) },
        ),
        SettingsEntry(
            id = "dns",
            category = SettingsCategory.Network,
            title = stringResource(Res.string.tile_dns_title),
            subtitle = stringResource(Res.string.tile_dns_sub),
            icon = Res.drawable.ic_public,
            accent = Color(0xFF0891B2),
            keywords = "dns doh dot doq resolver pool دی‌ان‌اس",
            onClick = { onOpen(SettingsPage.DnsProtocols) },
        ),
        SettingsEntry(
            id = "routing",
            category = SettingsCategory.Network,
            title = stringResource(Res.string.tile_routing_title),
            subtitle = stringResource(Res.string.tile_routing_sub),
            icon = Res.drawable.ic_map,
            accent = Color(0xFF0EA5E9),
            keywords = "routing geoip geosite bypass iran ads مسیریابی فیلتر ایران تبلیغ",
            onClick = { onOpen(SettingsPage.Routing) },
        ),
        if (platform.supportsPerAppProxy) {
            SettingsEntry(
                id = "perapp",
                category = SettingsCategory.Network,
                title = stringResource(Res.string.tile_per_app_title),
                subtitle = stringResource(Res.string.tile_per_app_sub),
                badge = if (settings.perAppProxyEnabled) "${settings.perAppPackages.size}" else null,
                icon = Res.drawable.ic_tune,
                accent = Color(0xFF7C3AED),
                keywords = "per app split tunnel bypass برنامه تقسیم تونل",
                onClick = { onOpen(SettingsPage.PerApp) },
            )
        } else null,
        SettingsEntry(
            id = "core",
            category = SettingsCategory.Network,
            title = stringResource(Res.string.tile_ports_title),
            subtitle = stringResource(Res.string.tile_ports_sub),
            badge = ":${settings.socksPort}",
            icon = Res.drawable.ic_tune,
            accent = Color(0xFF059669),
            keywords = "core socks port sniffing lan share پورت محلی اسنیفینگ",
            onClick = { onOpen(SettingsPage.Core) },
        ),
        SettingsEntry(
            id = "singbox",
            category = SettingsCategory.Network,
            title = stringResource(Res.string.tile_singbox_title),
            subtitle = stringResource(Res.string.tile_singbox_sub),
            icon = Res.drawable.ic_bolt,
            accent = Color(0xFFC026D3),
            keywords = "singbox gvisor system stack brutal utls uot سینگ‌باکس",
            onClick = { onOpen(SettingsPage.SingBox) },
        ),
        SettingsEntry(
            id = "fragment",
            category = SettingsCategory.AntiCensorship,
            title = stringResource(Res.string.tile_fragment_title),
            subtitle = stringResource(Res.string.tile_fragment_sub),
            badge = if (settings.fragmentEnabled) "ON" else null,
            icon = Res.drawable.ic_bolt,
            accent = Color(0xFFEA580C),
            keywords = "tls fragment packets split فرگمنت تکه‌تکه ضدفیلتر",
            onClick = { onOpen(SettingsPage.Fragment) },
        ),
        SettingsEntry(
            id = "mux",
            category = SettingsCategory.AntiCensorship,
            title = stringResource(Res.string.tile_mux_title),
            subtitle = stringResource(Res.string.tile_mux_sub),
            badge = if (settings.muxEnabled) "ON" else null,
            icon = Res.drawable.ic_sync,
            accent = Color(0xFFD97706),
            keywords = "mux xudp quic multiplex مالتی‌پلکس",
            onClick = { onOpen(SettingsPage.Mux) },
        ),
        SettingsEntry(
            id = "whitedns",
            category = SettingsCategory.AntiCensorship,
            title = stringResource(Res.string.tile_whitedns_title),
            subtitle = stringResource(Res.string.tile_whitedns_sub),
            icon = Res.drawable.ic_dns,
            accent = Color(0xFF4F46E5),
            keywords = "whitedns stormdns cotten soar وایت دی ان اس",
            onClick = { onOpen(SettingsPage.WhiteDns) },
        ),
        SettingsEntry(
            id = "tor",
            category = SettingsCategory.AntiCensorship,
            title = stringResource(Res.string.tile_tor_title),
            subtitle = stringResource(Res.string.tile_tor_sub),
            icon = Res.drawable.ic_encrypted,
            accent = Color(0xFF9333EA),
            keywords = "tor bridges obfs4 snowflake تور پل",
            onClick = { onOpen(SettingsPage.Tor) },
        ),
        SettingsEntry(
            id = "ssh",
            category = SettingsCategory.AntiCensorship,
            title = stringResource(Res.string.title_ssh_settings),
            subtitle = stringResource(Res.string.summary_ssh_settings),
            icon = Res.drawable.ic_key,
            accent = Color(0xFF0D9488),
            keywords = "ssh cipher compression اس‌اس‌اچ",
            onClick = { onOpen(SettingsPage.Ssh) },
        ),
        SettingsEntry(
            id = "rsta",
            category = SettingsCategory.AntiCensorship,
            title = stringResource(Res.string.rsta_title),
            subtitle = stringResource(Res.string.rsta_sub),
            icon = Res.drawable.ic_encrypted,
            accent = Color(0xFFBE185D),
            keywords = "rsta sni spoof fake دیپ اسپوف جعل",
            onClick = { showRstaSpoof = true },
        ),
        SettingsEntry(
            id = "firefox",
            category = SettingsCategory.AntiCensorship,
            title = stringResource(Res.string.tile_firefox_vpn_title),
            subtitle = stringResource(Res.string.tile_firefox_vpn_sub),
            icon = Res.drawable.ic_key,
            accent = Color(0xFFEA580C),
            keywords = "firefox vpn narcissus فایرفاکس نرسیسوس",
            onClick = { onOpen(SettingsPage.FirefoxVpn) },
        ),
        SettingsEntry(
            id = "urnetwork",
            category = SettingsCategory.AntiCensorship,
            title = stringResource(Res.string.tile_urnetwork_title),
            subtitle = stringResource(Res.string.tile_urnetwork_sub),
            icon = Res.drawable.ic_public,
            accent = Color(0xFF2563EB),
            keywords = "urnetwork 30gb یور نتورک",
            onClick = { onOpen(SettingsPage.Urnetwork) },
        ),
        SettingsEntry(
            id = "tunnelbear",
            category = SettingsCategory.AntiCensorship,
            title = stringResource(Res.string.tile_tunnelbear_title),
            subtitle = stringResource(Res.string.tile_tunnelbear_sub),
            icon = Res.drawable.ic_key,
            accent = Color(0xFFD97706),
            keywords = "tunnelbear openvpn tcp 7011 تانل‌بر",
            onClick = { onOpen(SettingsPage.TunnelBear) },
        ),
        SettingsEntry(
            id = "monitor",
            category = SettingsCategory.System,
            title = stringResource(Res.string.tile_monitor_title),
            subtitle = stringResource(Res.string.tile_monitor_sub),
            icon = Res.drawable.ic_speedometer,
            accent = palette.accent,
            keywords = "live monitor cpu memory traffic مانیتور زنده",
            onClick = { onOpen(SettingsPage.Monitor) },
        ),
        SettingsEntry(
            id = "observatory",
            category = SettingsCategory.System,
            title = stringResource(Res.string.tile_observatory_title),
            subtitle = stringResource(Res.string.tile_observatory_sub),
            icon = Res.drawable.ic_schedule,
            accent = Color(0xFF059669),
            keywords = "observatory auto select ping رصدخانه تست خودکار",
            onClick = { onOpen(SettingsPage.Observatory) },
        ),
        SettingsEntry(
            id = "scanner",
            category = SettingsCategory.System,
            title = stringResource(Res.string.tile_scanner_title),
            subtitle = stringResource(Res.string.tile_scanner_sub),
            icon = Res.drawable.ic_speed,
            accent = Color(0xFF0284C7),
            keywords = "ip scanner cloudflare warp اسکن آی‌پی کلودفلر",
            onClick = { onOpen(SettingsPage.IpScanner) },
        ),
        SettingsEntry(
            id = "patt",
            category = SettingsCategory.System,
            title = stringResource(Res.string.tile_patt_title),
            subtitle = stringResource(Res.string.tile_patt_sub),
            icon = Res.drawable.ic_tune,
            accent = Color(0xFFD97706),
            keywords = "patt endpoint speedtest پَت",
            onClick = { onOpen(SettingsPage.Patt) },
        ),
        SettingsEntry(
            id = "tgproxy",
            category = SettingsCategory.System,
            title = stringResource(Res.string.tile_telegram_title),
            subtitle = stringResource(Res.string.tile_telegram_sub),
            icon = Res.drawable.ic_public,
            accent = Color(0xFF0F766E),
            keywords = "telegram mtproxy پروکسی تلگرام",
            onClick = { onOpen(SettingsPage.TelegramProxy) },
        ),
        if (hasAi) {
            SettingsEntry(
                id = "ai",
                category = SettingsCategory.System,
                title = stringResource(Res.string.ai_title),
                subtitle = stringResource(Res.string.ai_subtitle),
                icon = Res.drawable.ic_bolt,
                accent = Color(0xFF6366F1),
                keywords = "ai assistant chat هوش مصنوعی دستیار",
                onClick = { onOpen(SettingsPage.Ai) },
            )
        } else null,
        SettingsEntry(
            id = "assets",
            category = SettingsCategory.System,
            title = stringResource(Res.string.assets_title),
            subtitle = stringResource(Res.string.assets_subtitle),
            icon = Res.drawable.ic_download,
            accent = Color(0xFF0284C7),
            keywords = "geoip geosite assets فایل جئو",
            onClick = { onOpen(SettingsPage.Assets) },
        ),
        SettingsEntry(
            id = "advanced",
            category = SettingsCategory.System,
            title = stringResource(Res.string.tile_advanced_title),
            subtitle = stringResource(Res.string.tile_advanced_sub),
            icon = Res.drawable.ic_settings,
            accent = palette.textSecondary,
            keywords = "advanced buffer socket expert پیشرفته بافر",
            onClick = { onOpen(SettingsPage.Advanced) },
        ),
        SettingsEntry(
            id = "backup",
            category = SettingsCategory.System,
            title = stringResource(Res.string.tile_backup_title),
            subtitle = stringResource(Res.string.tile_backup_sub),
            icon = Res.drawable.ic_ios_share,
            accent = palette.accent,
            keywords = "backup restore export پشتیبان بازیابی",
            onClick = { onOpen(SettingsPage.Backup) },
        ),
        if (onDeviceCode != null) {
            SettingsEntry(
                id = "device_code",
                category = SettingsCategory.System,
                title = stringResource(Res.string.device_code_title),
                subtitle = stringResource(Res.string.device_code_desc),
                icon = Res.drawable.ic_qr_code_2,
                accent = Color(0xFF0891B2),
                keywords = "device code id کد دستگاه",
                onClick = onDeviceCode,
            )
        } else null,
        SettingsEntry(
            id = "logs",
            category = SettingsCategory.System,
            title = stringResource(Res.string.tile_logs_title),
            subtitle = stringResource(Res.string.tile_logs_sub),
            icon = Res.drawable.ic_description,
            accent = palette.textSecondary,
            keywords = "logs debug kernel لاگ گزارش",
            onClick = { showLogs = true },
        ),
        SettingsEntry(
            id = "update",
            category = SettingsCategory.System,
            title = stringResource(Res.string.update_check_title),
            subtitle = when {
                checking -> stringResource(Res.string.update_checking)
                platform.distribution == Distribution.PlayStore -> stringResource(Res.string.update_check_summary)
                else -> stringResource(Res.string.update_check_summary_direct)
            },
            icon = Res.drawable.ic_sync,
            accent = palette.accent,
            keywords = "update version release آپدیت بروزرسانی",
            onClick = { if (!checking) { checking = true; checkTrigger++ } },
        ),
        SettingsEntry(
            id = "privacy",
            category = SettingsCategory.System,
            title = stringResource(Res.string.privacy_title),
            subtitle = stringResource(Res.string.privacy_settings_sub),
            icon = Res.drawable.ic_policy,
            accent = Color(0xFFDC2626),
            keywords = "privacy security حریم خصوصی",
            onClick = { onOpen(SettingsPage.Privacy) },
        ),
        SettingsEntry(
            id = "support",
            category = SettingsCategory.System,
            title = stringResource(Res.string.support_title),
            subtitle = stringResource(Res.string.support_subtitle),
            icon = Res.drawable.ic_favorite,
            accent = Color(0xFFE11D48),
            keywords = "support donate حمایت پشتیبانی",
            onClick = { onOpen(SettingsPage.Support) },
        ),
        SettingsEntry(
            id = "about",
            category = SettingsCategory.System,
            title = stringResource(Res.string.tile_about_title),
            subtitle = stringResource(Res.string.tile_about_sub, AppInfo.versionName),
            icon = Res.drawable.ic_info,
            accent = palette.accent,
            keywords = "about version telegram درباره نسخه",
            onClick = onAbout,
        ),
    )

    val q = searchQuery.trim()
    val filtered = allEntries.filter { entry ->
        val matchesCategory = selectedCategory == SettingsCategory.All || entry.category == selectedCategory || q.isNotEmpty()
        val matchesQuery = q.isEmpty() ||
            entry.title.contains(q, ignoreCase = true) ||
            entry.subtitle.contains(q, ignoreCase = true) ||
            entry.keywords.contains(q, ignoreCase = true)
        matchesCategory && matchesQuery
    }

    val groupedCategories = if (selectedCategory == SettingsCategory.All && q.isEmpty()) {
        listOf(
            SettingsCategory.Appearance to filtered.filter { it.category == SettingsCategory.Appearance },
            SettingsCategory.Network to filtered.filter { it.category == SettingsCategory.Network },
            SettingsCategory.AntiCensorship to filtered.filter { it.category == SettingsCategory.AntiCensorship },
            SettingsCategory.System to filtered.filter { it.category == SettingsCategory.System },
        ).filter { it.second.isNotEmpty() }
    } else {
        listOf(selectedCategory to filtered).filter { it.second.isNotEmpty() }
    }

    val scroll = rememberScrollState()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bgCanvas),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = contentPadding.calculateTopPadding())
                .verticalScroll(scroll)
                .padding(bottom = contentPadding.calculateBottomPadding() + 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .padding(horizontal = 16.dp),
            ) {
                Spacer(Modifier.height(10.dp))

                // Clean Native Header (no top shortcut card strip)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(Res.string.nav_settings),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Surface(
                        shape = CircleShape,
                        color = palette.accentSoft,
                    ) {
                        Text(
                            text = "${allEntries.size}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.onAccentSoft,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Deep Search Field
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "${stringResource(Res.string.action_search)} ${stringResource(Res.string.nav_settings)}…",
                            color = palette.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(Res.drawable.ic_search),
                            contentDescription = null,
                            tint = palette.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_close),
                                    contentDescription = null,
                                    tint = palette.textSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    } else null,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = palette.cardSurface,
                        unfocusedContainerColor = palette.cardSurface,
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.hairline,
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary,
                        cursorColor = palette.accent,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(10.dp))

                // Category Filter Pills
                if (q.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val tabs = listOf(
                            SettingsCategory.All to stringResource(Res.string.settings_cat_all),
                            SettingsCategory.Network to stringResource(Res.string.settings_cat_network),
                            SettingsCategory.AntiCensorship to stringResource(Res.string.settings_cat_anticensorship),
                            SettingsCategory.Appearance to stringResource(Res.string.settings_cat_appearance),
                            SettingsCategory.System to stringResource(Res.string.settings_cat_system),
                        )
                        tabs.forEach { (cat, label) ->
                            CategoryFilterChip(
                                label = label,
                                selected = selectedCategory == cat,
                                palette = palette,
                                onClick = { selectedCategory = cat },
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                } else {
                    Spacer(Modifier.height(6.dp))
                }

                if (groupedCategories.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(Res.string.settings_search_empty),
                            fontSize = 14.sp,
                            color = palette.textSecondary,
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        groupedCategories.forEach { (cat, rows) ->
                            val headerLabel = when (cat) {
                                SettingsCategory.Appearance -> stringResource(Res.string.settings_cat_appearance)
                                SettingsCategory.Network -> stringResource(Res.string.settings_cat_network)
                                SettingsCategory.AntiCensorship -> stringResource(Res.string.settings_cat_anticensorship)
                                SettingsCategory.System -> stringResource(Res.string.settings_cat_system)
                                SettingsCategory.All -> null
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (headerLabel != null) {
                                    Text(
                                        text = headerLabel,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textSecondary,
                                        modifier = Modifier.padding(horizontal = 6.dp),
                                    )
                                }
                                val groupShape = RoundedCornerShape(18.dp)
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, palette.hairline, groupShape),
                                    shape = groupShape,
                                    color = palette.cardSurface,
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        rows.forEachIndexed { idx, item ->
                                            SettingsInsetRow(entry = item, palette = palette)
                                            if (idx < rows.lastIndex) {
                                                HorizontalDivider(
                                                    thickness = 0.5.dp,
                                                    color = palette.hairline,
                                                    modifier = Modifier.padding(start = 58.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        ManualUpdateCheckHost(
            settings = settings,
            trigger = checkTrigger,
            onFinished = { checking = false },
        )

        if (showLogs) LogSheet(onDismiss = { showLogs = false })
        if (showRstaSpoof) {
            RstaSpoofSheet(
                settings = settings,
                onUpdate = { updated -> onUpdate { updated } },
                onDismiss = { showRstaSpoof = false },
            )
        }
    }
}

@Composable
private fun CategoryFilterChip(
    label: String,
    selected: Boolean,
    palette: NaturalPalette,
    onClick: () -> Unit,
) {
    val motion = LocalMotionPolicy.current
    val bg by animateColorAsState(
        targetValue = if (selected) palette.accent else palette.cardSurface,
        animationSpec = motion.easeSpec(160, 120),
        label = "cat-bg",
    )
    Surface(
        shape = CircleShape,
        color = bg,
        modifier = Modifier
            .clip(CircleShape)
            .border(1.dp, if (selected) palette.accent else palette.hairline, CircleShape)
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.White else palette.textSecondary,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun SettingsInsetRow(
    entry: SettingsEntry,
    palette: NaturalPalette,
) {
    val motion = LocalMotionPolicy.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !motion.isOff) 0.985f else 1f,
        animationSpec = motion.easeSpec(motion.pressDurationMs, 95),
        label = "row-press",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(interactionSource = interaction, indication = null, onClick = entry.onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(entry.accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(entry.icon),
                contentDescription = null,
                tint = entry.accent,
                modifier = Modifier.size(18.dp),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = entry.title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.subtitle.isNotBlank()) {
                Text(
                    text = entry.subtitle,
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (!entry.badge.isNullOrBlank()) {
            Surface(
                shape = CircleShape,
                color = palette.cardSecondary,
            ) {
                Text(
                    text = entry.badge,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }

        Icon(
            painter = painterResource(Res.drawable.ic_chevron_right),
            contentDescription = null,
            tint = palette.textTertiary,
            modifier = Modifier
                .size(16.dp)
                .graphicsLayer { scaleX = if (isRtl) -1f else 1f },
        )
    }
}
