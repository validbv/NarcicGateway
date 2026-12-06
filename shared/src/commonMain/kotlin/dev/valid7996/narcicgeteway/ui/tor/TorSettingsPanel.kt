package dev.valid7996.narcicgeteway.ui.tor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.domain.tor.TorEngineSettings
import dev.valid7996.narcicgeteway.domain.tor.TorExitCountry
import dev.valid7996.narcicgeteway.domain.tor.TorPhase
import dev.valid7996.narcicgeteway.domain.tor.TorRuntime
import dev.valid7996.narcicgeteway.domain.tor.TorStatusStore
import dev.valid7996.narcicgeteway.domain.tor.WebTunnelBridge
import dev.valid7996.narcicgeteway.domain.tor.WebTunnelBridgeParser
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

val TOR_ACCENT = Color(0xFF9333EA)
private val TOR_OK = Color(0xFF10B981)
private val TOR_WARN = Color(0xFFF59E0B)
private val TOR_BAD = Color(0xFFEF4444)

@Composable
fun TorSettingsPanel(
    torSettings: TorEngineSettings,
    onUpdateTor: ((TorEngineSettings) -> TorEngineSettings) -> Unit,
    palette: NaturalPalette = rememberNaturalPalette(),
    accent: Color = TOR_ACCENT,
    modifier: Modifier = Modifier,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val motion = LocalMotionPolicy.current
    val scope = rememberCoroutineScope()

    val torStatus by TorStatusStore.status.collectAsStateWithLifecycle()
    val lastConnect by TorRuntime.lastConnect.collectAsStateWithLifecycle()
    val refreshedBridges by TorRuntime.refreshedBridges.collectAsStateWithLifecycle()
    val binaryStatus by TorRuntime.binaryStatus.collectAsStateWithLifecycle()
    val vpnStatus by VpnManager.status.collectAsStateWithLifecycle()

    var bundledBridges by remember { mutableStateOf<List<WebTunnelBridge>>(emptyList()) }
    LaunchedEffect(Unit) { bundledBridges = TorRuntime.loadBundledBridges() }

    val parsedBridges = remember(torSettings.bridgeLines) {
        WebTunnelBridgeParser.parseAll(torSettings.bridgeLines)
    }
    val ignoredBridgeLines = remember(torSettings.bridgeLines, parsedBridges) {
        torSettings.bridgeLines.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .count() - parsedBridges.size
    }

    var flowVisible by remember { mutableStateOf(false) }
    var countryDialogOpen by remember { mutableStateOf(false) }
    var bridgeTesterOpen by remember { mutableStateOf(false) }
    var scanResults by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var scanning by remember { mutableStateOf(false) }

    fun saveTor(transform: (TorEngineSettings) -> TorEngineSettings) {
        onUpdateTor { current -> transform(current).validated() }
    }

    fun applyExitChoice(next: TorEngineSettings) {
        saveTor { next }
        if (vpnStatus.state == ConnectionState.Connected || vpnStatus.state.isTransitioning) {
            scope.launch(Dispatchers.Default) {
                TorRuntime.applyLiveExit(next)
            }
        }
    }

    fun runBridgeScan() {
        if (scanning) return
        scanning = true
        scope.launch(Dispatchers.Default) {
            val all = (parsedBridges + refreshedBridges + bundledBridges).distinctBy { it.raw.lowercase() }
            val live = runCatching { TorRuntime.scanBridges(all) }.getOrDefault(emptyMap())
            scanResults = live.entries.associate { it.key.url.lowercase() to it.value }
            scanning = false
        }
    }

    TorLiveFlowDialog(
        visible = flowVisible,
        accent = accent,
        palette = palette,
        onDismissRequest = { flowVisible = false },
    )

    if (countryDialogOpen) {
        ExitCountryPickerDialog(
            selectedCode = torSettings.exitCountryCode,
            fastExit = torSettings.fastExit,
            accent = accent,
            palette = palette,
            rtl = rtl,
            onSelectAuto = {
                countryDialogOpen = false
                applyExitChoice(torSettings.copy(exitCountryCode = "", exitStrict = false, fastExit = false))
            },
            onSelectFast = {
                countryDialogOpen = false
                applyExitChoice(torSettings.copy(exitCountryCode = "", exitStrict = false, fastExit = true))
            },
            onSelectCountry = { code ->
                countryDialogOpen = false
                applyExitChoice(torSettings.copy(exitCountryCode = code, exitStrict = true, fastExit = false))
            },
            onDismiss = { countryDialogOpen = false },
        )
    }

    if (bridgeTesterOpen) {
        WebTunnelBridgeListDialog(
            bridges = (parsedBridges + refreshedBridges + bundledBridges).distinctBy { it.raw.lowercase() },
            userBridgeUrls = parsedBridges.map { it.url.lowercase() }.toSet(),
            scanResults = scanResults,
            scanning = scanning,
            accent = accent,
            palette = palette,
            rtl = rtl,
            onRescan = ::runBridgeScan,
            onDismiss = { bridgeTesterOpen = false },
        )
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!binaryStatus.torReady) {
            TorAlertCard(
                text = if (rtl) {
                    "فایل اجرایی Tor (libtor.so) در این بیلد موجود نیست."
                } else {
                    "Tor binary (libtor.so) is missing from this build."
                },
            )
        }
        if (!binaryStatus.webtunnelReady) {
            TorAlertCard(
                text = if (rtl) {
                    "پلاگین WebTunnel (libwebtunnel.so) در این بیلد پیدا نشد."
                } else {
                    "WebTunnel transport plugin (libwebtunnel.so) is missing from this build."
                },
            )
        }

        TorStatusBannerCard(
            phase = torStatus.phase,
            progress = torStatus.bootstrapPercent,
            described = lastConnect.describe(),
            rtl = rtl,
            palette = palette,
        )

        TorLiveFlowButton(
            accent = accent,
            palette = palette,
            onClick = { flowVisible = true },
        )

        val exitTitle = when {
            torSettings.exitCountryCode.isNotEmpty() ->
                "${TorExitCountry.displayName(torSettings.exitCountryCode, rtl)} (${torSettings.exitCountryCode.uppercase()})"
            torSettings.fastExit ->
                if (rtl) "سریع‌ترین نزدیک (DE · NL · CH…)" else "Fastest nearby (DE · NL · CH…)"
            else -> if (rtl) "خودکار (انتخاب هوشمند Tor)" else "Automatic"
        }

        TorAccordionCard(
            title = if (rtl) "اتصال و کشور خروجی" else "Connection & Exit",
            summary = if (rtl) {
                "$exitTitle · نگهبان ${if (torSettings.watchdog) "روشن" else "خاموش"}"
            } else {
                "$exitTitle · watchdog ${if (torSettings.watchdog) "on" else "off"}"
            },
            accent = accent,
            palette = palette,
            initiallyExpanded = true,
        ) {
            TorActionRow(
                title = if (rtl) "کشور خروجی (Exit Node)" else "Exit country",
                value = exitTitle,
                accent = accent,
                palette = palette,
                onClick = { countryDialogOpen = true },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = if (rtl) "نگهبان سبک مدار" else "Light watchdog",
                subtitle = if (rtl) {
                    "تست دوره‌ای SOCKS و بازیابی خودکار مدار بدون قطع و وصل"
                } else {
                    "Periodic SOCKS health probe & NEWNYM recovery"
                },
                checked = torSettings.watchdog,
                accent = accent,
                palette = palette,
                onCheckedChange = { checked -> saveTor { it.copy(watchdog = checked) } },
            )
        }

        val bridgeSummary = buildString {
            append(
                if (parsedBridges.isEmpty()) {
                    if (rtl) "بدون پل دستی" else "No custom lines"
                } else {
                    if (rtl) "${parsedBridges.size} پل دستی" else "${parsedBridges.size} pasted"
                },
            )
            append(if (rtl) " · ${bundledBridges.size} پل داخلی WebTunnel" else " · ${bundledBridges.size} bundled WebTunnel")
            if (ignoredBridgeLines > 0) {
                append(if (rtl) " · $ignoredBridgeLines خط نامعتبر" else " · $ignoredBridgeLines invalid")
            }
        }

        TorAccordionCard(
            title = if (rtl) "پل‌های WebTunnel" else "WebTunnel Bridges",
            summary = bridgeSummary,
            summaryColor = if (ignoredBridgeLines > 0) TOR_BAD else palette.textSecondary,
            accent = accent,
            palette = palette,
            initiallyExpanded = false,
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (rtl) {
                        "خطوط webtunnel شما اول امتحان می‌شوند؛ فهرست داخلی همیشه به‌عنوان پشتیبان فعال است."
                    } else {
                        "Your webtunnel bridge lines run first; the bundled WebTunnel list always stays active."
                    },
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                )
                OutlinedTextField(
                    value = torSettings.bridgeLines,
                    onValueChange = { raw -> saveTor { it.copy(bridgeLines = raw) } },
                    modifier = Modifier.fillMaxWidth().height(136.dp),
                    placeholder = {
                        Text(
                            text = "webtunnel 192.0.2.10:443 FINGERPRINT url=https://example.com/path",
                            color = palette.textSecondary.copy(alpha = 0.65f),
                            fontSize = 11.5.sp,
                        )
                    },
                    textStyle = TextStyle(
                        color = palette.textPrimary,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 17.sp,
                    ),
                    colors = torInputColors(accent, palette),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { bridgeTesterOpen = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = if (rtl) "فهرست پل‌ها (${bundledBridges.size})" else "Browse (${bundledBridges.size})",
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = {
                            bridgeTesterOpen = true
                            runBridgeScan()
                        },
                        enabled = !scanning,
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = when {
                                scanning -> if (rtl) "در حال تست…" else "Probing…"
                                else -> if (rtl) "تست HTTP 101" else "Probe HTTP 101"
                            },
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
            TorRowDivider(palette)
            TorSwitchRow(
                title = if (rtl) "تازه‌سازی روزانه پل‌ها از Tor Moat" else "Daily bridge refresh",
                subtitle = if (rtl) {
                    "در پس‌زمینه از خود شبکه Tor پل‌های WebTunnel تازه می‌گیرد"
                } else {
                    "Once a day, fetch fresh WebTunnel bridges through Tor"
                },
                checked = torSettings.bridgeRefresh,
                accent = accent,
                palette = palette,
                onCheckedChange = { checked -> saveTor { it.copy(bridgeRefresh = checked) } },
            )
            if (torSettings.bridgeRefresh) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    OutlinedTextField(
                        value = torSettings.bridgeRefreshUrl,
                        onValueChange = { url -> saveTor { it.copy(bridgeRefreshUrl = url) } },
                        singleLine = true,
                        label = {
                            Text(
                                text = if (rtl) "آدرس فهرست پل (خالی = Moat رسمی Tor)" else "Refresh URL (blank = Tor Moat)",
                                fontSize = 11.sp,
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        colors = torInputColors(accent, palette),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        val fragModeLabel = when (torSettings.fragmentMode) {
            TorEngineSettings.FRAGMENT_ON -> if (rtl) "روشن" else "On"
            TorEngineSettings.FRAGMENT_OFF -> if (rtl) "خاموش" else "Off"
            else -> if (rtl) "خودکار" else "Auto"
        }

        TorAccordionCard(
            title = if (rtl) "دور زدن DPI (تکه‌سازی ClientHello)" else "DPI Bypass (WebTunnel Fragment)",
            summary = if (torSettings.fragmentEnabled) {
                "$fragModeLabel · ${torSettings.fragmentLength}B · ${torSettings.fragmentDelayMs}ms"
            } else {
                fragModeLabel
            },
            accent = accent,
            palette = palette,
        ) {
            TorSegmentRow(
                title = if (rtl) "حالت فرگمنت WebTunnel" else "Fragment mode",
                options = listOf(
                    TorEngineSettings.FRAGMENT_AUTO to if (rtl) "خودکار" else "Auto",
                    TorEngineSettings.FRAGMENT_ON to if (rtl) "روشن" else "On",
                    TorEngineSettings.FRAGMENT_OFF to if (rtl) "خاموش" else "Off",
                ),
                selected = torSettings.fragmentMode,
                accent = accent,
                palette = palette,
                onSelect = { mode -> saveTor { it.copy(fragmentMode = mode) } },
            )
            if (torSettings.fragmentEnabled) {
                TorRowDivider(palette)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TorCompactField(
                        label = if (rtl) "بسته" else "Packet",
                        value = torSettings.fragmentPacket,
                        onChange = { v -> saveTor { it.copy(fragmentPacket = v) } },
                        accent = accent,
                        palette = palette,
                        modifier = Modifier.weight(1.2f),
                    )
                    TorCompactField(
                        label = if (rtl) "بایت" else "Bytes",
                        value = torSettings.fragmentLength.toString(),
                        onChange = { raw -> raw.toIntOrNull()?.let { len -> saveTor { it.copy(fragmentLength = len) } } },
                        keyboardType = KeyboardType.Number,
                        accent = accent,
                        palette = palette,
                        modifier = Modifier.weight(0.8f),
                    )
                    TorCompactField(
                        label = if (rtl) "تأخیر ms" else "Delay ms",
                        value = torSettings.fragmentDelayMs.toString(),
                        onChange = { raw ->
                            if (raw.isBlank()) saveTor { it.copy(fragmentDelayMs = 0) }
                            else raw.toIntOrNull()?.let { d -> saveTor { it.copy(fragmentDelayMs = d) } }
                        },
                        keyboardType = KeyboardType.Number,
                        accent = accent,
                        palette = palette,
                        modifier = Modifier.weight(0.9f),
                    )
                }
            }
        }

        TorAccordionCard(
            title = if (rtl) "سرعت و پایداری" else "Speed & Stability",
            summary = if (rtl) {
                "${if (torSettings.dualGuards) "۲ گارد Conflux" else "۱ گارد"} · MTU ${if (torSettings.tunMtu == 0) "پیش‌فرض" else torSettings.tunMtu}"
            } else {
                "Guards ${if (torSettings.dualGuards) "2" else "1"} · MTU ${if (torSettings.tunMtu == 0) "default" else torSettings.tunMtu}"
            },
            accent = accent,
            palette = palette,
        ) {
            TorSwitchRow(
                title = if (rtl) "دو پل همزمان (Conflux)" else "Two bridges at once",
                subtitle = if (rtl) "۲ گارد همزمان برای افزایش پهنای باند" else "2 primary guards + Conflux throughput",
                checked = torSettings.dualGuards,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(dualGuards = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = if (rtl) "رتبه‌بندی با تست سرعت" else "Rank bridges by speed",
                subtitle = if (rtl) "تست ۲۵۶KB در هر نشست برای انتخاب سریع‌ترین پل" else "256 KB session speed probe",
                checked = torSettings.throughputScoring,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(throughputScoring = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = if (rtl) "رله‌های میانی پرسرعت" else "Fast middle relays",
                subtitle = if (rtl) "انتخاب گره‌های میانی از رله‌های پرظرفیت Fast+Stable" else "Pin MiddleNodes to top consensus bandwidth",
                checked = torSettings.fastRelays,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(fastRelays = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = if (rtl) "چند مداره (IsolateDestAddr)" else "Multi-circuit",
                subtitle = if (rtl) "مدار جدا برای هر مقصد جهت بارگذاری موازی سریع‌تر" else "Separate circuit per destination host",
                checked = torSettings.multiCircuit,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(multiCircuit = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = if (rtl) "تعویض خودکار مدار کند" else "Replace slow circuits",
                subtitle = if (rtl) "ارسال NEWNYM هنگام افت سرعت زیر ۱۵۰ KB/s" else "Trigger NEWNYM when load stays below 150 KB/s",
                checked = torSettings.slowCircuitSwap,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(slowCircuitSwap = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = if (rtl) "بافر بزرگ‌تر ۲۵۶KB و TCP_NODELAY" else "Larger 256 KB buffers",
                subtitle = if (rtl) "کاهش تأخیر استریم و پخش روان ویدیو" else "256 KB fragment proxy & tunnel buffers",
                checked = torSettings.bigBuffers,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(bigBuffers = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = if (rtl) "پدینگ کمتر (مصرف باتری کمتر)" else "Reduced connection padding",
                subtitle = if (rtl) "کاهش ترافیک کنترلی اضافه در پس‌زمینه" else "ReducedConnectionPadding 1",
                checked = torSettings.reducedPadding,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(reducedPadding = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = if (rtl) "تعویض پل بدون ری‌استارت هسته" else "Swap bridges via ControlPort",
                subtitle = if (rtl) "آزمون دسته بعدی پل‌ها روی همان پردازش Tor" else "Single Tor process; swap batch via SETCONF",
                checked = torSettings.singleProcess,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(singleProcess = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = if (rtl) "مهلت مرحله‌ای (Stage Timeouts)" else "Stage timeouts",
                subtitle = if (rtl) "حذف سریع پل‌های کند هنگام دست‌دهی اولیه" else "Drop slow WebTunnel handshakes early",
                checked = torSettings.stageTimeouts,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(stageTimeouts = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = if (rtl) "مسدودسازی UDP مرده" else "Block dead UDP",
                subtitle = if (rtl) "Tor فقط TCP حمل می‌کند؛ برنامه‌ها سریع‌تر به TCP سوئیچ می‌کنند" else "Fast UDP fallback to TCP",
                checked = torSettings.blockUdp,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(blockUdp = v) } },
            )
            TorRowDivider(palette)
            TorSegmentRow(
                title = "MTU",
                options = listOf(
                    "0" to if (rtl) "پیش‌فرض" else "Default",
                    "1280" to "1280",
                    "1350" to "1350",
                    "1400" to "1400",
                ),
                selected = torSettings.tunMtu.toString(),
                accent = accent,
                palette = palette,
                onSelect = { raw -> saveTor { it.copy(tunMtu = raw.toIntOrNull() ?: 0) } },
            )
        }
    }
}

@Composable
private fun TorStatusBannerCard(
    phase: TorPhase,
    progress: Int,
    described: String,
    rtl: Boolean,
    palette: NaturalPalette,
) {
    val motion = LocalMotionPolicy.current
    val connecting = phase == TorPhase.STARTING || phase == TorPhase.BOOTSTRAPPING || phase == TorPhase.BRIDGING
    val tone = when (phase) {
        TorPhase.CONNECTED -> TOR_OK
        TorPhase.FAILED -> TOR_BAD
        TorPhase.STARTING, TorPhase.BOOTSTRAPPING, TorPhase.BRIDGING -> TOR_WARN
        TorPhase.IDLE -> palette.textSecondary
    }
    val title = when (phase) {
        TorPhase.CONNECTED -> if (rtl) "Tor · WebTunnel متصل" else "Tor · WebTunnel Connected"
        TorPhase.FAILED -> if (rtl) "اتصال Tor ناموفق" else "Connection Failed"
        TorPhase.STARTING, TorPhase.BOOTSTRAPPING, TorPhase.BRIDGING -> if (rtl) "در حال اتصال Tor…" else "Connecting Tor…"
        TorPhase.IDLE -> if (rtl) "Tor WebTunnel 0.4.9.11 آماده" else "Tor WebTunnel 0.4.9.11 Ready"
    }
    val detail = when {
        connecting && progress > 0 -> TorStatusCopy.bootstrapHint(progress, rtl)
        described.isNotBlank() -> (if (rtl) "آخرین: " else "Last: ") + described
        else -> if (rtl) "حمل‌ونقل: WebTunnel HTTPS + تکه‌سازی ClientHello" else "Transport: WebTunnel HTTPS + ClientHello fragment"
    }
    val pulseAlpha = if (connecting && motion.allowLoops) {
        rememberInfiniteTransition(label = "torDotPulse").animateFloat(
            initialValue = 1f,
            targetValue = 0.28f,
            animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
            label = "torDotAlpha",
        ).value
    } else 1f

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tone.copy(alpha = 0.1f))
            .border(1.dp, tone.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier.size(12.dp).alpha(pulseAlpha).background(tone, CircleShape),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (phase == TorPhase.IDLE) palette.textPrimary else tone,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = detail,
                color = palette.textSecondary,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TorAccordionCard(
    title: String,
    summary: String,
    accent: Color,
    palette: NaturalPalette,
    initiallyExpanded: Boolean = false,
    summaryColor: Color = palette.textSecondary,
    content: @Composable ColumnScope.() -> Unit,
) {
    val motion = LocalMotionPolicy.current
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !motion.isOff) 0.985f else 1f,
        animationSpec = tween(120, easing = FastOutSlowInEasing),
        label = "torCardScale",
    )
    val rot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(if (motion.isOff) 0 else 220, easing = FastOutSlowInEasing),
        label = "torChevron",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(14.dp))
            .background(palette.cardSurface)
            .border(
                1.dp,
                if (expanded) accent.copy(alpha = 0.35f) else palette.hairline.copy(alpha = 0.5f),
                RoundedCornerShape(14.dp),
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(interactionSource = interaction, indication = null) { expanded = !expanded }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    color = palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = summary,
                    color = summaryColor,
                    fontSize = 11.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "⌄",
                color = if (expanded) accent else palette.textSecondary,
                fontSize = 18.sp,
                modifier = Modifier.padding(start = 8.dp).graphicsLayer { rotationZ = rot },
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = if (motion.isOff) fadeIn(tween(0)) else fadeIn(tween(180)) + expandVertically(tween(220)),
            exit = if (motion.isOff) fadeOut(tween(0)) else fadeOut(tween(140)) + shrinkVertically(tween(180)),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                TorRowDivider(palette)
                content()
            }
        }
    }
}

@Composable
private fun TorActionRow(
    title: String,
    value: String,
    accent: Color,
    palette: NaturalPalette,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = palette.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
        Text(
            text = value,
            color = accent,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TorSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    accent: Color,
    palette: NaturalPalette,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = palette.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = palette.textSecondary, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedTrackColor = accent),
        )
    }
}

@Composable
private fun TorSegmentRow(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    accent: Color,
    palette: NaturalPalette,
    onSelect: (String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = palette.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { (id, label) ->
                val active = id == selected
                Surface(
                    onClick = { onSelect(id) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (active) accent.copy(alpha = 0.18f) else Color.Transparent,
                    border = BorderStroke(1.dp, if (active) accent else palette.hairline),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = if (active) accent else palette.textSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TorCompactField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    accent: Color,
    palette: NaturalPalette,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        label = { Text(label, fontSize = 10.5.sp) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = torInputColors(accent, palette),
    )
}

@Composable
private fun TorAlertCard(text: String) {
    Text(
        text = text,
        color = TOR_BAD,
        fontSize = 12.sp,
        modifier = Modifier
            .fillMaxWidth()
            .background(TOR_BAD.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .border(1.dp, TOR_BAD.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .padding(12.dp),
    )
}

@Composable
private fun TorRowDivider(palette: NaturalPalette) {
    HorizontalDivider(
        color = palette.hairline.copy(alpha = 0.45f),
        thickness = 0.5.dp,
        modifier = Modifier.padding(horizontal = 14.dp),
    )
}

@Composable
private fun torInputColors(accent: Color, palette: NaturalPalette) = OutlinedTextFieldDefaults.colors(
    focusedTextColor = palette.textPrimary,
    unfocusedTextColor = palette.textPrimary,
    focusedBorderColor = accent,
    unfocusedBorderColor = palette.hairline,
    focusedLabelColor = palette.textSecondary,
    unfocusedLabelColor = palette.textSecondary,
    cursorColor = accent,
)

@Composable
private fun ExitCountryPickerDialog(
    selectedCode: String,
    fastExit: Boolean,
    accent: Color,
    palette: NaturalPalette,
    rtl: Boolean,
    onSelectAuto: () -> Unit,
    onSelectFast: () -> Unit,
    onSelectCountry: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val codes = remember(query) {
        val ordered = (TorExitCountry.RECOMMENDED + TorExitCountry.allCodes).distinct()
        ordered.filter { TorExitCountry.matches(it, query) }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.92f).fillMaxHeight(0.82f),
            shape = RoundedCornerShape(18.dp),
            color = palette.cardSurface,
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (rtl) "کشور خروجی Tor" else "Tor Exit Country",
                        color = palette.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    TextButton(onClick = onDismiss) { Text(if (rtl) "بستن" else "Close") }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text(if (rtl) "جستجوی کشور یا کد (de, nl…)" else "Search country or ISO code") },
                    colors = torInputColors(accent, palette),
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    item {
                        CountryRow(
                            title = if (rtl) "خودکار (انتخاب هوشمند)" else "Automatic (any exit)",
                            selected = selectedCode.isEmpty() && !fastExit,
                            accent = accent,
                            palette = palette,
                            onClick = onSelectAuto,
                        )
                        CountryRow(
                            title = if (rtl) "سریع‌ترین نزدیک (DE · NL · CH · AT · FR…)" else "Fastest nearby (DE · NL · CH…)",
                            selected = selectedCode.isEmpty() && fastExit,
                            accent = accent,
                            palette = palette,
                            onClick = onSelectFast,
                        )
                        HorizontalDivider(color = palette.hairline.copy(alpha = 0.4f))
                    }
                    items(codes, key = { it }) { code ->
                        CountryRow(
                            title = "${TorExitCountry.displayName(code, rtl)} (${code.uppercase()})",
                            selected = selectedCode.equals(code, ignoreCase = true),
                            accent = accent,
                            palette = palette,
                            onClick = { onSelectCountry(code) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CountryRow(
    title: String,
    selected: Boolean,
    accent: Color,
    palette: NaturalPalette,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = if (selected) accent else palette.textPrimary,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
        if (selected) {
            Text("✓", color = accent, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun WebTunnelBridgeListDialog(
    bridges: List<WebTunnelBridge>,
    userBridgeUrls: Set<String>,
    scanResults: Map<String, Int>,
    scanning: Boolean,
    accent: Color,
    palette: NaturalPalette,
    rtl: Boolean,
    onRescan: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.84f),
            shape = RoundedCornerShape(18.dp),
            color = palette.cardSurface,
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (rtl) "پل‌های WebTunnel (${bridges.size})" else "WebTunnel Bridges (${bridges.size})",
                            color = palette.textPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        val liveCount = scanResults.size
                        if (liveCount > 0) {
                            Text(
                                text = if (rtl) "$liveCount پل با پاسخ HTTP 101 زنده" else "$liveCount live (HTTP 101)",
                                color = TOR_OK,
                                fontSize = 11.5.sp,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = onRescan,
                            enabled = !scanning,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White),
                        ) {
                            if (scanning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White,
                                )
                            } else {
                                Text(if (rtl) "تست زنده" else "Probe", fontSize = 12.sp)
                            }
                        }
                        TextButton(onClick = onDismiss) { Text(if (rtl) "بستن" else "Close") }
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val ordered = bridges.sortedBy { b -> scanResults[b.url.lowercase()] ?: Int.MAX_VALUE }
                    items(ordered, key = { it.raw }) { bridge ->
                        val ms = scanResults[bridge.url.lowercase()]
                        val isCustom = bridge.url.lowercase() in userBridgeUrls
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.hairline.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = bridge.label + if (isCustom) (if (rtl) " · دستی" else " · custom") else "",
                                    color = palette.textPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = bridge.url,
                                    color = palette.textSecondary,
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (ms != null) {
                                Text(
                                    text = "$ms ms",
                                    color = if (ms < 800) TOR_OK else TOR_WARN,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            } else {
                                Text(
                                    text = if (scanning) "…" else "—",
                                    color = palette.textSecondary,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
