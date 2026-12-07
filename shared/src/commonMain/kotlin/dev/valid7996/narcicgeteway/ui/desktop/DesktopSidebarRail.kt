package dev.valid7996.narcicgeteway.ui.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.RunMode
import dev.valid7996.narcicgeteway.domain.model.ThemeMode
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.ic_bolt
import dev.valid7996.narcicgeteway.shared.resources.ic_dark_mode
import dev.valid7996.narcicgeteway.shared.resources.ic_description
import dev.valid7996.narcicgeteway.shared.resources.ic_dns
import dev.valid7996.narcicgeteway.shared.resources.ic_home
import dev.valid7996.narcicgeteway.shared.resources.ic_light_mode
import dev.valid7996.narcicgeteway.shared.resources.ic_settings
import dev.valid7996.narcicgeteway.shared.resources.nav_engines
import dev.valid7996.narcicgeteway.shared.resources.nav_home
import dev.valid7996.narcicgeteway.shared.resources.nav_servers
import dev.valid7996.narcicgeteway.shared.resources.nav_settings
import dev.valid7996.narcicgeteway.shared.resources.tile_logs_title
import dev.valid7996.narcicgeteway.ui.navigation.NavConfig
import dev.valid7996.narcicgeteway.ui.navigation.TopDestination
import dev.valid7996.narcicgeteway.ui.theme.HarmonizedThemePalette
import dev.valid7996.narcicgeteway.ui.theme.localizedTitle
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * Start-aligned Workstation Sidebar Rail for the two-pane Desktop layout.
 * Displays brand header, navigation destinations, instant Night/Day switcher,
 * live core service indicator, and log sheet trigger.
 */
@Composable
fun DesktopSidebarRail(
    current: TopDestination,
    onSelect: (TopDestination) -> Unit,
    connectionState: ConnectionState,
    settings: AppSettings,
    serverCount: Int,
    appVersion: String,
    palette: HarmonizedThemePalette,
    isDark: Boolean,
    onToggleDayNight: () -> Unit,
    onOpenLogs: () -> Unit,
    onSecretUnlocked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stateDotColor by animateColorAsState(
        targetValue = when (connectionState) {
            ConnectionState.Connected -> palette.connected
            ConnectionState.Connecting, ConnectionState.Reconnecting -> Color(0xFFF59E0B)
            ConnectionState.Disconnecting -> palette.secondary
            ConnectionState.Error -> Color(0xFFEF4444)
            ConnectionState.Idle -> palette.subInk.copy(alpha = 0.6f)
        },
        animationSpec = tween(250),
        label = "sidebar-status-dot",
    )

    val stateLabel = when (connectionState) {
        ConnectionState.Connected -> tr("Connected & Secure", "متصل و ایمن", "متصل وآمن", "Conectado y seguro", "Подключено", "已安全连接")
        ConnectionState.Connecting -> tr("Connecting...", "در حال برقراری...", "جارٍ الاتصال...", "Conectando...", "Подключение...", "正在连接...")
        ConnectionState.Reconnecting -> tr("Reconnecting...", "اتصال مجدد...", "إعادة الاتصال...", "Reconectando...", "Переподключение...", "正在重连...")
        ConnectionState.Disconnecting -> tr("Disconnecting...", "در حال قطع...", "جارٍ القطع...", "Desconectando...", "Отключение...", "正在断开...")
        ConnectionState.Error -> tr("Connection Error", "خطای اتصال", "خطأ في الاتصال", "Error de conexión", "Ошибка", "连接错误")
        ConnectionState.Idle -> tr("Ready to Connect", "آماده اتصال", "جاهز للاتصال", "Listo para conectar", "Готов к работе", "准备连接")
    }

    val modeLabel = when (settings.runMode) {
        RunMode.SystemProxy -> tr("System Proxy", "پروکسی سیستم", "وكيل النظام", "Proxy del sistema", "Системный прокси", "系统代理")
        RunMode.Vpn -> tr("Full VPN Tunnel", "تونل کامل VPN", "نفق VPN الكامل", "Túnel VPN completo", "Полный VPN-туннель", "全局 VPN 隧道")
        RunMode.ProxyOnly -> tr("Local Proxy", "پروکسی محلی", "وكيل محلي", "Proxy local", "Локальный прокси", "本地代理")
    }

    Row(modifier = modifier.width(232.dp).fillMaxHeight()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(palette.navBg)
                .padding(horizontal = 14.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top section: Brand + Nav destinations
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SidebarBrandCard(
                    appVersion = appVersion,
                    palette = palette,
                    isDark = isDark,
                    onSecretUnlocked = onSecretUnlocked,
                )

                HorizontalDivider(color = palette.subtleBorder.copy(alpha = 0.65f))

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SidebarNavItem(
                        icon = Res.drawable.ic_home,
                        label = stringResource(Res.string.nav_home),
                        subtitle = tr("Control & live status", "کنترل و وضعیت زنده", "التحكم والحالة المباشرة", "Control y estado en vivo", "Управление и статус", "控制与实时状态"),
                        selected = current == TopDestination.Home,
                        palette = palette,
                        isDark = isDark,
                        onClick = { onSelect(TopDestination.Home) },
                    )
                    if (NavConfig.SHOW_SERVERS_TAB) {
                        SidebarNavItem(
                            icon = Res.drawable.ic_dns,
                            label = stringResource(Res.string.nav_servers),
                            subtitle = if (serverCount > 0) {
                                tr("$serverCount profiles", "$serverCount پیکربندی", "$serverCount ملفات", "$serverCount perfiles", "Профилей: $serverCount", "$serverCount 个节点")
                            } else {
                                tr("Subs & servers", "ساب و سرورها", "الاشتراكات والخوادم", "Subs y servidores", "Подписки и серверы", "订阅与服务器")
                            },
                            selected = current == TopDestination.Servers,
                            palette = palette,
                            isDark = isDark,
                            badge = if (serverCount > 0) serverCount.toString() else null,
                            onClick = { onSelect(TopDestination.Servers) },
                        )
                    }
                    SidebarNavItem(
                        icon = Res.drawable.ic_bolt,
                        label = stringResource(Res.string.nav_engines),
                        subtitle = tr(
                            "Windscribe, Firefox, Argo, Tor",
                            "ویندسکرایپ، فایرفاکس، آرگو، تور",
                            "Windscribe وFirefox وArgo وTor",
                            "Windscribe, Firefox, Argo, Tor",
                            "Windscribe, Firefox, Argo, Tor",
                            "Windscribe、Firefox、Argo、Tor",
                        ),
                        selected = current == TopDestination.Engines,
                        palette = palette,
                        isDark = isDark,
                        onClick = { onSelect(TopDestination.Engines) },
                    )
                    SidebarNavItem(
                        icon = Res.drawable.ic_settings,
                        label = stringResource(Res.string.nav_settings),
                        subtitle = tr("Appearance, core & network", "ظاهر، هسته و شبکه", "المظهر والنواة والشبكة", "Apariencia, núcleo y red", "Вид, ядро и сеть", "外观、核心与网络"),
                        selected = current == TopDestination.Settings,
                        palette = palette,
                        isDark = isDark,
                        onClick = { onSelect(TopDestination.Settings) },
                    )
                }
            }

            // Bottom section: Night/Day toggle, live service pill, logs button
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Quick Day / Night theme pill
                Surface(
                    onClick = onToggleDayNight,
                    shape = RoundedCornerShape(14.dp),
                    color = palette.cardBg,
                    border = BorderStroke(1.dp, palette.subtleBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                painter = painterResource(if (isDark) Res.drawable.ic_dark_mode else Res.drawable.ic_light_mode),
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(17.dp),
                            )
                            Column {
                                Text(
                                    text = if (isDark) {
                                        tr("Night mode (Dark)", "حالت شب (تاریک)", "الوضع الليلي (داكن)", "Modo noche (Oscuro)", "Ночной режим", "夜间模式 (深色)")
                                    } else {
                                        tr("Day mode (Light)", "حالت روز (روشن)", "الوضع النهاري (فاتح)", "Modo día (Claro)", "Дневной режим", "日间模式 (浅色)")
                                    },
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = palette.ink,
                                    maxLines = 1,
                                )
                                Text(
                                    text = palette.localizedTitle(),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = palette.subInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.accent.copy(alpha = if (isDark) 0.16f else 0.10f))
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = tr("Switch", "تغییر", "تبديل", "Cambiar", "Сменить", "切换"),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                color = palette.accent,
                            )
                        }
                    }
                }

                // Service Status Card
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.cardBg,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (connectionState.isActive) palette.connected.copy(alpha = 0.55f) else palette.subtleBorder,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(stateDotColor),
                                )
                                Text(
                                    text = stateLabel,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = palette.ink,
                                )
                            }
                            Icon(
                                painter = painterResource(Res.drawable.ic_bolt),
                                contentDescription = null,
                                tint = if (connectionState.isActive) palette.connected else palette.subInk,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = tr("Mode: $modeLabel", "حالت: $modeLabel", "الوضع: $modeLabel", "Modo: $modeLabel", "Режим: $modeLabel", "模式: $modeLabel"),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = palette.subInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Logs sheet trigger
                Surface(
                    onClick = onOpenLogs,
                    shape = RoundedCornerShape(13.dp),
                    color = palette.cardElevated.copy(alpha = if (isDark) 0.75f else 0.9f),
                    border = BorderStroke(1.dp, palette.subtleBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_description),
                            contentDescription = null,
                            tint = palette.subInk,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(Res.string.tile_logs_title),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.ink,
                        )
                    }
                }
            }
        }

        // Hairline separator between sidebar rail and main workstation stage
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(palette.navBorder.copy(alpha = 0.6f)),
        )
    }
}

@Composable
private fun SidebarBrandCard(
    appVersion: String,
    palette: HarmonizedThemePalette,
    isDark: Boolean,
    onSecretUnlocked: () -> Unit,
) {
    var taps by remember { mutableIntStateOf(0) }
    var lastTap by remember { mutableLongStateOf(0L) }
    val haptics = LocalHapticFeedback.current

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    val now = System.currentTimeMillis()
                    taps = if (now - lastTap < 1600L) taps + 1 else 1
                    lastTap = now
                    if (taps >= 7) {
                        taps = 0
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSecretUnlocked()
                    }
                }
                .padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            Box(
                modifier = Modifier.size(38.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val path = Path().apply {
                        moveTo(w * 0.5f, 1.5f)
                        lineTo(w - 1.5f, h * 0.25f)
                        lineTo(w - 1.5f, h * 0.75f)
                        lineTo(w * 0.5f, h - 1.5f)
                        lineTo(1.5f, h * 0.75f)
                        lineTo(1.5f, h * 0.25f)
                        close()
                    }
                    drawPath(path, color = palette.accent.copy(alpha = if (isDark) 0.18f else 0.12f), style = Fill)
                    drawPath(
                        path = path,
                        color = palette.accent,
                        style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
                Text(
                    text = "N",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black),
                    color = palette.accent,
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Narcic Getway",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp,
                    ),
                    color = palette.ink,
                    maxLines = 1,
                )
                Text(
                    text = if (appVersion.isNotBlank()) "Desktop v$appVersion" else "Desktop Client",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = palette.subInk,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SidebarNavItem(
    icon: DrawableResource,
    label: String,
    subtitle: String,
    selected: Boolean,
    palette: HarmonizedThemePalette,
    isDark: Boolean,
    badge: String? = null,
    onClick: () -> Unit,
) {
    val containerColor = if (selected) {
        palette.accent.copy(alpha = if (isDark) 0.16f else 0.11f)
    } else {
        Color.Transparent
    }
    val borderColor = if (selected) palette.accent.copy(alpha = 0.55f) else Color.Transparent

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = if (selected) BorderStroke(1.dp, borderColor) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(width = 3.5.dp, height = 26.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (selected) palette.accent else Color.Transparent),
            )
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (selected) {
                            Brush.linearGradient(listOf(palette.accent, palette.secondary))
                        } else {
                            Brush.linearGradient(listOf(palette.cardElevated, palette.cardBg))
                        }
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = label,
                    tint = if (selected) {
                        if (palette.accent.luminanceCheckDark()) Color(0xFF0F172A) else Color.White
                    } else {
                        palette.subInk
                    },
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        fontSize = 13.sp,
                    ),
                    color = if (selected) palette.ink else palette.ink.copy(alpha = 0.85f),
                    maxLines = 1,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = palette.subInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!badge.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) palette.accent.copy(alpha = 0.22f) else palette.cardElevated)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = if (selected) palette.accent else palette.subInk,
                    )
                }
            }
        }
    }
}

private fun Color.luminanceCheckDark(): Boolean =
    (0.299f * red + 0.587f * green + 0.114f * blue) > 0.62f
