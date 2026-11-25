package dev.valid7996.narcicgeteway.ui.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.valid7996.narcicgeteway.core.ConnectionFault
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.data.net.PingService
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.RunMode
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.device_code_copied
import dev.valid7996.narcicgeteway.shared.resources.device_code_label
import dev.valid7996.narcicgeteway.shared.resources.fault_auth
import dev.valid7996.narcicgeteway.shared.resources.fault_auth_hint
import dev.valid7996.narcicgeteway.shared.resources.fault_certificate
import dev.valid7996.narcicgeteway.shared.resources.fault_certificate_hint
import dev.valid7996.narcicgeteway.shared.resources.fault_dns
import dev.valid7996.narcicgeteway.shared.resources.fault_dns_hint
import dev.valid7996.narcicgeteway.shared.resources.fault_heading_connect
import dev.valid7996.narcicgeteway.shared.resources.fault_heading_health
import dev.valid7996.narcicgeteway.shared.resources.fault_reality
import dev.valid7996.narcicgeteway.shared.resources.fault_reality_hint
import dev.valid7996.narcicgeteway.shared.resources.fault_refused
import dev.valid7996.narcicgeteway.shared.resources.fault_refused_hint
import dev.valid7996.narcicgeteway.shared.resources.fault_reset
import dev.valid7996.narcicgeteway.shared.resources.fault_reset_hint
import dev.valid7996.narcicgeteway.shared.resources.fault_server_closed
import dev.valid7996.narcicgeteway.shared.resources.fault_server_closed_hint
import dev.valid7996.narcicgeteway.shared.resources.fault_timeout
import dev.valid7996.narcicgeteway.shared.resources.fault_timeout_hint
import dev.valid7996.narcicgeteway.shared.resources.fault_tls
import dev.valid7996.narcicgeteway.shared.resources.fault_tls_hint
import dev.valid7996.narcicgeteway.shared.resources.fault_transport
import dev.valid7996.narcicgeteway.shared.resources.fault_transport_hint
import dev.valid7996.narcicgeteway.shared.resources.fault_unknown
import dev.valid7996.narcicgeteway.shared.resources.fault_unreachable
import dev.valid7996.narcicgeteway.shared.resources.fault_unreachable_hint
import dev.valid7996.narcicgeteway.shared.resources.ic_bolt
import dev.valid7996.narcicgeteway.shared.resources.ic_dns
import dev.valid7996.narcicgeteway.shared.resources.ic_lock
import dev.valid7996.narcicgeteway.shared.resources.ic_public
import dev.valid7996.narcicgeteway.shared.resources.ic_speed
import dev.valid7996.narcicgeteway.shared.resources.ic_sync
import dev.valid7996.narcicgeteway.shared.resources.ic_tune
import dev.valid7996.narcicgeteway.shared.resources.ic_visibility
import dev.valid7996.narcicgeteway.shared.resources.ic_visibility_off
import dev.valid7996.narcicgeteway.shared.resources.mode_socks
import dev.valid7996.narcicgeteway.shared.resources.mode_system_proxy
import dev.valid7996.narcicgeteway.shared.resources.mode_tun
import dev.valid7996.narcicgeteway.ui.components.FlagBadge
import dev.valid7996.narcicgeteway.ui.connection.ConnectionViewModel
import dev.valid7996.narcicgeteway.ui.format.formatBytes
import dev.valid7996.narcicgeteway.ui.format.formatElapsed
import dev.valid7996.narcicgeteway.ui.format.formatRate
import dev.valid7996.narcicgeteway.ui.home.HomeViewModel
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.platform.appVerticalScroll
import dev.valid7996.narcicgeteway.ui.theme.HarmonizedThemePalette
import dev.valid7996.narcicgeteway.ui.theme.pingColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * Dedicated Workstation Connection Home Screen for Desktop.
 * Features the orbital Connect element paired side-by-side with the Active Country Card
 * and a clean 3-state Connection Mode Dashboard, followed by live telemetry tiles,
 * real-time traffic visualizer, exit IP check, and inline .nrg device code widget.
 */
@Composable
fun DesktopHomeScreen(
    connectionVm: ConnectionViewModel,
    activeProfile: VpnProfile?,
    activeConfigName: String?,
    activeConfigDetail: String?,
    activeLocked: Boolean,
    activeCountryCode: String?,
    exitGeneration: Int,
    reduceMotion: Boolean,
    settings: AppSettings,
    repository: ConfigRepository,
    palette: HarmonizedThemePalette,
    isDark: Boolean,
    onToggleConnection: () -> Unit,
    onBrowseConfigs: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    modifier: Modifier = Modifier,
    homeVm: HomeViewModel = viewModel { HomeViewModel() },
) {
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()
    val ui by connectionVm.ui.collectAsStateWithLifecycle()
    val info by homeVm.info.collectAsStateWithLifecycle()

    LaunchedEffect(ui.state, ui.sessionId, exitGeneration, settings.ipApiUrl, settings.delayTestUrl) {
        homeVm.preferredIpApiUrl = settings.ipApiUrl.ifBlank { null }
        homeVm.preferredDelayUrl = settings.delayTestUrl.ifBlank { null }
        when {
            ui.state == ConnectionState.Connected -> homeVm.refresh(settleDelayMs = 300L)
            ui.state.isActive -> Unit
            else -> homeVm.clear()
        }
    }

    var testingPing by remember { mutableStateOf(false) }
    val showConnectionInfo = activeProfile?.isDnsTunnel != true

    fun triggerPingTest() {
        if (testingPing) return
        if (ui.state == ConnectionState.Connected) {
            homeVm.refresh()
            return
        }
        val target = activeProfile ?: run {
            scope.launch { platform.toast("ابتدا یک سرور انتخاب کنید") }
            return
        }
        testingPing = true
        scope.launch(Dispatchers.Default) {
            try {
                PingService.measureAll(
                    profiles = listOf(target),
                    useRealDelay = true,
                    concurrency = 1,
                    delayUrl = settings.delayTestUrl,
                    chainConfig = repository::chainProbeConfig,
                    detectCountry = !target.isLocked,
                ) { id, ms, cc ->
                    repository.setPing(id, ms ?: PingService.FAILED_PING, cc, persist = true)
                }
            } finally {
                testingPing = false
            }
        }
    }

    val effectivePingMs: Int? = if (ui.state == ConnectionState.Connected) {
        info.pingMs ?: activeProfile?.lastPingMs?.takeIf { it > 0 }
    } else {
        activeProfile?.lastPingMs
    }

    val fault: ConnectionFault? = when {
        ui.state == ConnectionState.Error -> ui.error?.takeIf { it.isNotBlank() }?.let { ConnectionFault.classify(it) }
        ui.state == ConnectionState.Connected -> info.fault
        else -> null
    }

    val scrollState = rememberScrollState()
    val deviceCode = remember(repository) { repository.nrgDeviceId() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(palette.bgTop, palette.bgBottom))
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .appVerticalScroll(scrollState)
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. Top Workstation Status Strip
            DesktopStatusHeader(
                state = ui.state,
                elapsedSeconds = ui.elapsedSeconds,
                activeConfigDetail = activeConfigDetail,
                palette = palette,
                isDark = isDark,
            )

            // Diagnostic fault banner when connection or exit check fails
            if (fault != null) {
                DesktopFaultBanner(
                    fault = fault,
                    connected = ui.state == ConnectionState.Connected,
                    palette = palette,
                )
            }

            // 2. Hero Card: Orbital Element + Active Country & Server + 3-State Connection Mode Dashboard
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = palette.dashBg,
                border = BorderStroke(1.dp, palette.subtleBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(26.dp),
                ) {
                    // Animated Orbital Sphere Element
                    DesktopConnectOrb(
                        state = ui.state,
                        elapsedSeconds = ui.elapsedSeconds,
                        palette = palette,
                        isDark = isDark,
                        reduceMotion = reduceMotion,
                        onToggle = onToggleConnection,
                    )

                    // Right/End Column: Country/Server Card + 3-State Connection Mode Dashboard
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        ActiveCountryServerCard(
                            serverName = activeConfigName ?: "هیچ سروری انتخاب نشده است",
                            serverDetail = activeConfigDetail ?: "برای انتخاب پیکربندی وارد بخش سرورها شوید",
                            countryCode = activeCountryCode,
                            locked = activeLocked,
                            pingMs = effectivePingMs,
                            isMeasuringPing = testingPing || (ui.state == ConnectionState.Connected && info.loading && info.pingMs == null),
                            palette = palette,
                            isDark = isDark,
                            onTestPing = ::triggerPingTest,
                            onBrowseServers = onBrowseConfigs,
                        )

                        DesktopModeDashboard(
                            selectedMode = settings.runMode,
                            supportsTun = platform.supportsTun,
                            palette = palette,
                            isDark = isDark,
                            onSelectMode = { mode ->
                                if (settings.runMode != mode) {
                                    onUpdateSettings { it.copy(runMode = mode) }
                                }
                            },
                        )
                    }
                }
            }

            // 3. 4 Telemetry Metrics Row (Download, Upload, Total Volume, Exit Ping)
            DesktopTelemetryRow(
                connected = ui.state.isActive,
                elapsedSeconds = ui.elapsedSeconds,
                downloadBps = ui.downloadBps,
                uploadBps = ui.uploadBps,
                totalBytes = ui.totalDownload + ui.totalUpload,
                pingMs = effectivePingMs,
                isMeasuringPing = testingPing || (ui.state == ConnectionState.Connected && info.loading && info.pingMs == null),
                palette = palette,
                isDark = isDark,
                onClickPing = ::triggerPingTest,
            )

            // 4. Bottom Analytics Row: Live Traffic Card + Exit Gateway & .nrg Device Code Card
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                DesktopTrafficCard(
                    downloadBps = ui.downloadBps,
                    uploadBps = ui.uploadBps,
                    totalDownload = ui.totalDownload,
                    totalUpload = ui.totalUpload,
                    style = settings.trafficCardStyle,
                    palette = palette,
                    isDark = isDark,
                    modifier = Modifier.weight(1.15f),
                )

                DesktopExitAndDeviceCard(
                    connected = ui.state.isActive,
                    showConnectionInfo = showConnectionInfo,
                    ipv4 = info.ipv4,
                    ipv6 = info.ipv6,
                    isp = info.isp,
                    locationLabel = listOfNotNull(info.city, info.country).joinToString(", ").ifBlank { null },
                    loading = info.loading,
                    deviceCode = deviceCode,
                    palette = palette,
                    isDark = isDark,
                    onRefreshExit = { homeVm.refresh() },
                    onCopyDeviceCode = {
                        platform.copyToClipboard(deviceCode)
                        scope.launch {
                            platform.toast(getString(Res.string.device_code_copied))
                        }
                    },
                    modifier = Modifier.weight(0.85f),
                )
            }
        }
    }
}

@Composable
private fun DesktopStatusHeader(
    state: ConnectionState,
    elapsedSeconds: Int,
    activeConfigDetail: String?,
    palette: HarmonizedThemePalette,
    isDark: Boolean,
) {
    val dotColor by animateColorAsState(
        targetValue = when (state) {
            ConnectionState.Connected -> palette.connected
            ConnectionState.Connecting, ConnectionState.Reconnecting -> Color(0xFFF59E0B)
            ConnectionState.Disconnecting -> palette.secondary
            ConnectionState.Error -> Color(0xFFEF4444)
            ConnectionState.Idle -> palette.subInk.copy(alpha = 0.7f)
        },
        animationSpec = tween(250),
        label = "header-dot",
    )

    val titleText = when (state) {
        ConnectionState.Connected -> "تونل فعال و ترافیک رمزگذاری شده"
        ConnectionState.Connecting -> "در حال برقراری ارتباط با سرور..."
        ConnectionState.Reconnecting -> "در حال اتصال مجدد..."
        ConnectionState.Disconnecting -> "در حال قطع نشست..."
        ConnectionState.Error -> "خطا در برقراری اتصال"
        ConnectionState.Idle -> "آماده برای اتصال امن"
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = palette.cardBg,
                border = BorderStroke(1.dp, palette.subtleBorder),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = palette.ink,
                    )
                }
            }

            if (state.isActive) {
                Surface(
                    shape = CircleShape,
                    color = palette.connected.copy(alpha = if (isDark) 0.16f else 0.12f),
                    border = BorderStroke(1.dp, palette.connected.copy(alpha = 0.4f)),
                ) {
                    Text(
                        text = "⏱ ${formatElapsed(elapsedSeconds)}",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = palette.connected,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }

        if (!activeConfigDetail.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.cardElevated,
                border = BorderStroke(1.dp, palette.subtleBorder),
            ) {
                Text(
                    text = activeConfigDetail,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.subInk,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun ActiveCountryServerCard(
    serverName: String,
    serverDetail: String,
    countryCode: String?,
    locked: Boolean,
    pingMs: Int?,
    isMeasuringPing: Boolean,
    palette: HarmonizedThemePalette,
    isDark: Boolean,
    onTestPing: () -> Unit,
    onBrowseServers: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = palette.cardBg,
        border = BorderStroke(1.dp, palette.subtleBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                FlagBadge(countryCode = countryCode, size = 44.dp)

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = serverName,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.5.sp,
                            ),
                            color = palette.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (locked) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_lock),
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = serverDetail,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                            color = palette.subInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (pingMs != null) {
                            val resolvedColor = pingColor(pingMs, palette.cardBg)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(resolvedColor.copy(alpha = 0.14f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = if (pingMs > 0) "${pingMs} ms" else "خطا",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.5.sp,
                                    ),
                                    color = resolvedColor,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Real delay ping button right beside active country card
                Surface(
                    onClick = onTestPing,
                    enabled = !isMeasuringPing,
                    shape = RoundedCornerShape(12.dp),
                    color = palette.cardElevated,
                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.45f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isMeasuringPing) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = palette.accent,
                                modifier = Modifier.size(14.dp),
                            )
                        } else {
                            Icon(
                                painter = painterResource(Res.drawable.ic_speed),
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        Text(
                            text = if (isMeasuringPing) "در حال تست..." else "تست پینگ",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = palette.ink,
                        )
                    }
                }

                // Switch / Browse servers button
                Surface(
                    onClick = onBrowseServers,
                    shape = RoundedCornerShape(12.dp),
                    color = palette.accent.copy(alpha = if (isDark) 0.18f else 0.12f),
                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.65f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_dns),
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "تغییر سرور",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (isDark) palette.ink else palette.accent,
                        )
                    }
                }
            }
        }
    }
}

private data class DesktopModeOption(
    val mode: RunMode,
    val titleRes: StringResource,
    val subtitle: String,
    val icon: DrawableResource,
    val enabled: Boolean,
)

@Composable
private fun DesktopModeDashboard(
    selectedMode: RunMode,
    supportsTun: Boolean,
    palette: HarmonizedThemePalette,
    isDark: Boolean,
    onSelectMode: (RunMode) -> Unit,
) {
    val options = listOf(
        DesktopModeOption(
            mode = RunMode.SystemProxy,
            titleRes = Res.string.mode_system_proxy,
            subtitle = "مرورگرها و اپ‌ها بدون ادمین",
            icon = Res.drawable.ic_public,
            enabled = true,
        ),
        DesktopModeOption(
            mode = Res.string.mode_tun.let { RunMode.Vpn },
            titleRes = Res.string.mode_tun,
            subtitle = if (supportsTun) "تونل کامل کارت شبکه سیستم" else "نیازمند دسترسی درایور TUN",
            icon = Res.drawable.ic_tune,
            enabled = supportsTun,
        ),
        DesktopModeOption(
            mode = RunMode.ProxyOnly,
            titleRes = Res.string.mode_socks,
            subtitle = "پورت محلی SOCKS5 / HTTP",
            icon = Res.drawable.ic_bolt,
            enabled = true,
        ),
    )

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "حالت اتصال دسکتاپ",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = palette.subInk,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            options.forEach { opt ->
                val isSelected = selectedMode == opt.mode
                val cardColor = when {
                    isSelected -> palette.accent.copy(alpha = if (isDark) 0.17f else 0.11f)
                    else -> palette.cardBg
                }
                val borderColor = when {
                    isSelected -> palette.accent
                    else -> palette.subtleBorder
                }

                Surface(
                    onClick = { if (opt.enabled) onSelectMode(opt.mode) },
                    enabled = opt.enabled,
                    shape = RoundedCornerShape(14.dp),
                    color = cardColor,
                    border = BorderStroke(if (isSelected) 1.4.dp else 1.dp, borderColor),
                    modifier = Modifier.weight(1f),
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
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    painter = painterResource(opt.icon),
                                    contentDescription = null,
                                    tint = if (isSelected) palette.accent else palette.subInk,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = stringResource(opt.titleRes),
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        fontSize = 12.5.sp,
                                    ),
                                    color = if (opt.enabled) palette.ink else palette.subInk.copy(alpha = 0.55f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) palette.accent else palette.subtleBorder),
                            )
                        }
                        Text(
                            text = opt.subtitle,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = palette.subInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopTelemetryRow(
    connected: Boolean,
    elapsedSeconds: Int,
    downloadBps: Long,
    uploadBps: Long,
    totalBytes: Long,
    pingMs: Int?,
    isMeasuringPing: Boolean,
    palette: HarmonizedThemePalette,
    isDark: Boolean,
    onClickPing: () -> Unit,
) {
    val (downVal, downUnit) = formatRate(downloadBps)
    val (upVal, upUnit) = formatRate(uploadBps)

    val pingText = when {
        isMeasuringPing -> "…"
        pingMs == null -> "---"
        pingMs < 0 -> "تایم‌اوت"
        else -> "$pingMs ms"
    }
    val pingSub = when {
        isMeasuringPing -> "در حال سنجش تأخیر..."
        pingMs == null -> "برای سنجش کلیک کنید"
        pingMs < 0 -> "عدم پاسخ — کلیک برای تلاش مجدد"
        pingMs < 200 -> "کیفیت ممتاز"
        pingMs < 500 -> "کیفیت قابل قبول"
        else -> "تأخیر بالا"
    }
    val resolvedPingColor = if (pingMs != null) {
        pingColor(pingMs, palette.cardBg)
    } else {
        palette.subInk
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MetricTileCard(
            title = "سرعت دانلود",
            value = "↓ $downVal $downUnit",
            subtitle = if (connected) "دریافت زنده ترافیک" else "در انتظار اتصال",
            accent = palette.download,
            palette = palette,
            modifier = Modifier.weight(1f),
        )
        MetricTileCard(
            title = "سرعت آپلود",
            value = "↑ $upVal $upUnit",
            subtitle = if (connected) "ارسال زنده ترافیک" else "در انتظار اتصال",
            accent = palette.upload,
            palette = palette,
            modifier = Modifier.weight(1f),
        )
        MetricTileCard(
            title = "حجم مصرفی نشست",
            value = if (connected || totalBytes > 0L) formatBytes(totalBytes) else "0.0 MB",
            subtitle = if (connected) "زمان نشست: ${formatElapsed(elapsedSeconds)}" else "آمار دوره جاری",
            accent = palette.accent,
            palette = palette,
            modifier = Modifier.weight(1f),
        )
        MetricTileCard(
            title = "پینگ واقعی خروج",
            value = pingText,
            subtitle = pingSub,
            accent = resolvedPingColor,
            palette = palette,
            onClick = onClickPing,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun MetricTileCard(
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
    palette: HarmonizedThemePalette,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.dashBg,
        border = BorderStroke(1.dp, palette.subtleBorder),
        modifier = modifier.then(
            if (onClick != null) Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick) else Modifier
        ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = palette.subInk,
                )
                Box(Modifier.size(7.dp).clip(CircleShape).background(accent))
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Black,
                    fontSize = 16.sp,
                ),
                color = palette.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = if (onClick != null && value != "---") accent else palette.subInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DesktopExitAndDeviceCard(
    connected: Boolean,
    showConnectionInfo: Boolean,
    ipv4: String?,
    ipv6: String?,
    isp: String?,
    locationLabel: String?,
    loading: Boolean,
    deviceCode: String,
    palette: HarmonizedThemePalette,
    isDark: Boolean,
    onRefreshExit: () -> Unit,
    onCopyDeviceCode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showCode by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = palette.dashBg,
        border = BorderStroke(1.dp, palette.subtleBorder),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (connected) palette.connected else palette.subInk.copy(alpha = 0.6f))
                    )
                    Text(
                        text = "خروجی گیت‌وی و کد دستگاه",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.ink,
                    )
                }

                if (showConnectionInfo && connected) {
                    Surface(
                        onClick = onRefreshExit,
                        enabled = !loading,
                        shape = RoundedCornerShape(8.dp),
                        color = palette.cardElevated,
                        border = BorderStroke(1.dp, palette.subtleBorder),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_sync),
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = if (loading) "..." else "بروزرسانی",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = palette.ink,
                            )
                        }
                    }
                }
            }

            if (showConnectionInfo) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ExitAddressCell(
                        label = "آدرس IPv4",
                        value = when {
                            !connected -> "---.---.---.---"
                            !ipv4.isNullOrBlank() -> ipv4
                            !ipv6.isNullOrBlank() -> "فاقد IPv4"
                            else -> "در حال بررسی..."
                        },
                        valueColor = if (connected && !ipv4.isNullOrBlank()) palette.download else palette.subInk,
                        palette = palette,
                        modifier = Modifier.weight(1f),
                    )
                    ExitAddressCell(
                        label = "آدرس IPv6",
                        value = when {
                            !connected -> "---"
                            !ipv6.isNullOrBlank() -> ipv6
                            else -> "فاقد IPv6"
                        },
                        valueColor = if (connected && !ipv6.isNullOrBlank()) palette.connected else palette.subInk,
                        palette = palette,
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "میزبان / دیتاسنتر:",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.subInk,
                    )
                    val hostSummary = listOfNotNull(locationLabel, isp).joinToString(" · ")
                    Text(
                        text = if (connected) (hostSummary.ifBlank { "در حال شناسایی..." }) else "---",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    text = "به‌دلیل ماهیت تونل DNS، استعلام خودکار IP غیرفعال است.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.subInk,
                )
            }

            HorizontalDivider(color = palette.subtleBorder.copy(alpha = 0.65f))

            // Compact Device Code (.nrg locked server receiver ID)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.cardBg)
                    .border(1.dp, palette.subtleBorder, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(Res.string.device_code_label),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = palette.subInk,
                    )
                    Text(
                        text = if (showCode) deviceCode else "••••-••••-••••",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = palette.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(
                        onClick = { showCode = !showCode },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            painter = painterResource(if (showCode) Res.drawable.ic_visibility_off else Res.drawable.ic_visibility),
                            contentDescription = null,
                            tint = palette.subInk,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Surface(
                        onClick = onCopyDeviceCode,
                        shape = RoundedCornerShape(8.dp),
                        color = palette.accent.copy(alpha = if (isDark) 0.18f else 0.12f),
                    ) {
                        Text(
                            text = "کپی کد",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.5.sp),
                            color = palette.accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExitAddressCell(
    label: String,
    value: String,
    valueColor: Color,
    palette: HarmonizedThemePalette,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(palette.cardBg)
            .border(1.dp, palette.subtleBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = palette.subInk)
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DesktopFaultBanner(
    fault: ConnectionFault,
    connected: Boolean,
    palette: HarmonizedThemePalette,
) {
    var expanded by remember(fault.raw) { mutableStateOf(false) }
    val known = fault.cause != ConnectionFault.Cause.Unknown
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = stringResource(if (connected) Res.string.fault_heading_health else Res.string.fault_heading_connect),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
            )
            if (known) {
                Text(
                    text = stringResource(desktopFaultTitle(fault.cause)),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = stringResource(desktopFaultHint(fault.cause)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            if (fault.raw.isNotBlank()) {
                Text(
                    text = fault.raw,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.78f),
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun desktopFaultTitle(c: ConnectionFault.Cause) = when (c) {
    ConnectionFault.Cause.Timeout -> Res.string.fault_timeout
    ConnectionFault.Cause.ServerClosed -> Res.string.fault_server_closed
    ConnectionFault.Cause.Refused -> Res.string.fault_refused
    ConnectionFault.Cause.Reset -> Res.string.fault_reset
    ConnectionFault.Cause.Unreachable -> Res.string.fault_unreachable
    ConnectionFault.Cause.DnsFailed -> Res.string.fault_dns
    ConnectionFault.Cause.TlsHandshake -> Res.string.fault_tls
    ConnectionFault.Cause.Certificate -> Res.string.fault_certificate
    ConnectionFault.Cause.Reality -> Res.string.fault_reality
    ConnectionFault.Cause.Auth -> Res.string.fault_auth
    ConnectionFault.Cause.Transport -> Res.string.fault_transport
    ConnectionFault.Cause.Unknown -> Res.string.fault_unknown
}

private fun desktopFaultHint(c: ConnectionFault.Cause) = when (c) {
    ConnectionFault.Cause.Timeout -> Res.string.fault_timeout_hint
    ConnectionFault.Cause.ServerClosed -> Res.string.fault_server_closed_hint
    ConnectionFault.Cause.Refused -> Res.string.fault_refused_hint
    ConnectionFault.Cause.Reset -> Res.string.fault_reset_hint
    ConnectionFault.Cause.Unreachable -> Res.string.fault_unreachable_hint
    ConnectionFault.Cause.DnsFailed -> Res.string.fault_dns_hint
    ConnectionFault.Cause.TlsHandshake -> Res.string.fault_tls_hint
    ConnectionFault.Cause.Certificate -> Res.string.fault_certificate_hint
    ConnectionFault.Cause.Reality -> Res.string.fault_reality_hint
    ConnectionFault.Cause.Auth -> Res.string.fault_auth_hint
    ConnectionFault.Cause.Transport -> Res.string.fault_transport_hint
    ConnectionFault.Cause.Unknown -> Res.string.fault_unknown
}
