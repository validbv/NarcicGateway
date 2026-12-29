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
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.domain.i18n.tr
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
            onRescan = ::runBridgeScan,
            onDismiss = { bridgeTesterOpen = false },
        )
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!binaryStatus.torReady) {
            TorAlertCard(
                text = tr(
                    "Tor binary (libtor.so) is missing from this build.",
                    "فایل اجرایی Tor (libtor.so) در این بیلد موجود نیست.",
                    "ملف Tor التنفيذي (libtor.so) غير موجود في هذا الإصدار.",
                    "Falta el binario de Tor (libtor.so) en esta compilación.",
                    "Исполняемый файл Tor (libtor.so) отсутствует в этой сборке.",
                    "此版本缺少 Tor 二进制文件 (libtor.so)。",
                ),
            )
        }
        if (!binaryStatus.webtunnelReady) {
            TorAlertCard(
                text = tr(
                    "WebTunnel transport plugin (libwebtunnel.so) is missing from this build.",
                    "پلاگین WebTunnel (libwebtunnel.so) در این بیلد پیدا نشد.",
                    "ملحق نقل WebTunnel (libwebtunnel.so) غير موجود في هذا الإصدار.",
                    "Falta el complemento WebTunnel (libwebtunnel.so) en esta compilación.",
                    "Плагин WebTunnel (libwebtunnel.so) отсутствует в этой сборке.",
                    "此版本缺少 WebTunnel 传输插件 (libwebtunnel.so)。",
                ),
            )
        }

        TorStatusBannerCard(
            phase = torStatus.phase,
            progress = torStatus.bootstrapPercent,
            described = lastConnect.describe(),
            palette = palette,
        )

        TorLiveFlowButton(
            accent = accent,
            palette = palette,
            onClick = { flowVisible = true },
        )

        val exitTitle = when {
            torSettings.exitCountryCode.isNotEmpty() ->
                "${TorExitCountry.displayName(torSettings.exitCountryCode)} (${torSettings.exitCountryCode.uppercase()})"
            torSettings.fastExit -> tr(
                "Fastest nearby (DE · NL · CH…)",
                "سریع‌ترین نزدیک (DE · NL · CH…)",
                "الأسرع القريب (DE · NL · CH…)",
                "Más rápido cercano (DE · NL · CH…)",
                "Ближайший быстрый (DE · NL · CH…)",
                "最近最快节点 (DE · NL · CH…)",
            )
            else -> tr(
                "Automatic",
                "خودکار (انتخاب هوشمند Tor)",
                "تلقائي (اختيار ذكي)",
                "Automático",
                "Автоматически",
                "自动选择",
            )
        }

        val watchdogLabel = if (torSettings.watchdog) {
            tr("on", "روشن", "يعمل", "activo", "вкл", "开")
        } else {
            tr("off", "خاموش", "متوقف", "inactivo", "выкл", "关")
        }
        TorAccordionCard(
            title = tr(
                "Connection & Exit",
                "اتصال و کشور خروجی",
                "الاتصال ودولة الخروج",
                "Conexión y salida",
                "Подключение и выход",
                "连接与出口国家",
            ),
            summary = tr(
                "$exitTitle · watchdog $watchdogLabel",
                "$exitTitle · نگهبان $watchdogLabel",
                "$exitTitle · المراقب $watchdogLabel",
                "$exitTitle · supervisor $watchdogLabel",
                "$exitTitle · сторож $watchdogLabel",
                "$exitTitle · 守护 $watchdogLabel",
            ),
            accent = accent,
            palette = palette,
            initiallyExpanded = true,
        ) {
            TorActionRow(
                title = tr(
                    "Exit country",
                    "کشور خروجی (Exit Node)",
                    "دولة الخروج",
                    "País de salida",
                    "Страна выхода",
                    "出口国家",
                ),
                value = exitTitle,
                accent = accent,
                palette = palette,
                onClick = { countryDialogOpen = true },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = tr(
                    "Light watchdog",
                    "نگهبان سبک مدار",
                    "مراقب المسار الخفيف",
                    "Supervisor ligero",
                    "Лёгкий контроль цепочек",
                    "轻量电路守护",
                ),
                subtitle = tr(
                    "Periodic SOCKS health probe & NEWNYM recovery",
                    "تست دوره‌ای SOCKS و بازیابی خودکار مدار بدون قطع و وصل",
                    "فحص دوري لـ SOCKS واستعادة المسار تلقائيًا عبر NEWNYM",
                    "Sondeo periódico de SOCKS y recuperación NEWNYM",
                    "Периодическая проверка SOCKS и восстановление NEWNYM",
                    "定期探测 SOCKS 并自动发送 NEWNYM 恢复",
                ),
                checked = torSettings.watchdog,
                accent = accent,
                palette = palette,
                onCheckedChange = { checked -> saveTor { it.copy(watchdog = checked) } },
            )
        }

        val customLinesText = if (parsedBridges.isEmpty()) {
            tr("No custom lines", "بدون پل دستی", "بلا جسور مخصصة", "Sin líneas propias", "Без своих мостов", "无自定义网桥")
        } else {
            tr(
                "${parsedBridges.size} pasted",
                "${parsedBridges.size} پل دستی",
                "${parsedBridges.size} مضافة يدويًا",
                "${parsedBridges.size} personalizadas",
                "${parsedBridges.size} добавлено",
                "${parsedBridges.size} 条自定义",
            )
        }
        val bundledText = tr(
            " · ${bundledBridges.size} bundled WebTunnel",
            " · ${bundledBridges.size} پل داخلی WebTunnel",
            " · ${bundledBridges.size} جسر WebTunnel مدمج",
            " · ${bundledBridges.size} WebTunnel integrados",
            " · ${bundledBridges.size} встроенных WebTunnel",
            " · ${bundledBridges.size} 个内置 WebTunnel",
        )
        val invalidText = if (ignoredBridgeLines > 0) {
            tr(
                " · $ignoredBridgeLines invalid",
                " · $ignoredBridgeLines خط نامعتبر",
                " · $ignoredBridgeLines غير صالحة",
                " · $ignoredBridgeLines no válidas",
                " · $ignoredBridgeLines неверных",
                " · $ignoredBridgeLines 条无效",
            )
        } else {
            ""
        }
        val bridgeSummary = customLinesText + bundledText + invalidText

        TorAccordionCard(
            title = tr("WebTunnel Bridges", "پل‌های WebTunnel", "جسور WebTunnel", "Puentes WebTunnel", "Мосты WebTunnel", "WebTunnel 网桥"),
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
                    text = tr(
                        "Your webtunnel bridge lines run first; the bundled WebTunnel list always stays active.",
                        "خطوط webtunnel شما اول امتحان می‌شوند؛ فهرست داخلی همیشه به‌عنوان پشتیبان فعال است.",
                        "يتم تجربة جسور webtunnel الخاصة بك أولاً، مع إبقاء القائمة المدمجة احتياطية.",
                        "Tus líneas webtunnel se prueban primero; la lista integrada sigue activa de respaldo.",
                        "Сначала пробуются ваши строки webtunnel; встроенный список всегда работает как резерв.",
                        "将优先尝试你的 webtunnel 网桥；内置列表始终保持备份。",
                    ),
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
                            text = tr(
                                "Browse (${bundledBridges.size})",
                                "فهرست پل‌ها (${bundledBridges.size})",
                                "استعراض (${bundledBridges.size})",
                                "Explorar (${bundledBridges.size})",
                                "Список (${bundledBridges.size})",
                                "浏览 (${bundledBridges.size})",
                            ),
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
                            text = if (scanning) {
                                tr("Probing…", "در حال تست…", "جارٍ الفحص…", "Probando…", "Проверка…", "探测中…")
                            } else {
                                tr("Probe HTTP 101", "تست HTTP 101", "فحص HTTP 101", "Sondar HTTP 101", "Зонд HTTP 101", "探测 HTTP 101")
                            },
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
            TorRowDivider(palette)
            TorSwitchRow(
                title = tr(
                    "Daily bridge refresh",
                    "تازه‌سازی روزانه پل‌ها از Tor Moat",
                    "تحديث الجسور يوميًا",
                    "Actualización diaria de puentes",
                    "Ежедневное обновление мостов",
                    "每日刷新网桥",
                ),
                subtitle = tr(
                    "Once a day, fetch fresh WebTunnel bridges through Tor",
                    "در پس‌زمینه از خود شبکه Tor پل‌های WebTunnel تازه می‌گیرد",
                    "يجلب جسور WebTunnel جديدة يوميًا عبر شبكة Tor",
                    "Obtiene puentes WebTunnel nuevos una vez al día mediante Tor",
                    "Раз в день загружает свежие мосты WebTunnel через Tor",
                    "每天一次通过 Tor 获取新的 WebTunnel 网桥",
                ),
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
                                text = tr(
                                    "Refresh URL (blank = Tor Moat)",
                                    "آدرس فهرست پل (خالی = Moat رسمی Tor)",
                                    "رابط التحديث (فارغ = Tor Moat)",
                                    "URL de actualización (vacío = Tor Moat)",
                                    "URL обновления (пусто = Tor Moat)",
                                    "刷新地址 (留空 = Tor Moat)",
                                ),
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
            TorEngineSettings.FRAGMENT_ON -> tr("On", "روشن", "تشغيل", "Activado", "Вкл", "开启")
            TorEngineSettings.FRAGMENT_OFF -> tr("Off", "خاموش", "إيقاف", "Desactivado", "Выкл", "关闭")
            else -> tr("Auto", "خودکار", "تلقائي", "Auto", "Авто", "自动")
        }

        TorAccordionCard(
            title = tr(
                "DPI Bypass (WebTunnel Fragment)",
                "دور زدن DPI (تکه‌سازی ClientHello)",
                "تجاوز DPI (تجزئة WebTunnel)",
                "Evasión DPI (Fragmento WebTunnel)",
                "Обход DPI (Фрагмент WebTunnel)",
                "DPI 绕过 (WebTunnel 分片)",
            ),
            summary = if (torSettings.fragmentEnabled) {
                "$fragModeLabel · ${torSettings.fragmentLength}B · ${torSettings.fragmentDelayMs}ms"
            } else {
                fragModeLabel
            },
            accent = accent,
            palette = palette,
        ) {
            TorSegmentRow(
                title = tr(
                    "Fragment mode",
                    "حالت فرگمنت WebTunnel",
                    "وضع التجزئة",
                    "Modo de fragmentación",
                    "Режим фрагментации",
                    "分片模式",
                ),
                options = listOf(
                    TorEngineSettings.FRAGMENT_AUTO to tr("Auto", "خودکار", "تلقائي", "Auto", "Авто", "自动"),
                    TorEngineSettings.FRAGMENT_ON to tr("On", "روشن", "تشغيل", "Sí", "Вкл", "开"),
                    TorEngineSettings.FRAGMENT_OFF to tr("Off", "خاموش", "إيقاف", "No", "Выкл", "关"),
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
                        label = tr("Packet", "بسته", "الحزمة", "Paquete", "Пакет", "包类型"),
                        value = torSettings.fragmentPacket,
                        onChange = { v -> saveTor { it.copy(fragmentPacket = v) } },
                        accent = accent,
                        palette = palette,
                        modifier = Modifier.weight(1.2f),
                    )
                    TorCompactField(
                        label = tr("Bytes", "بایت", "بايت", "Bytes", "Байты", "字节"),
                        value = torSettings.fragmentLength.toString(),
                        onChange = { raw -> raw.toIntOrNull()?.let { len -> saveTor { it.copy(fragmentLength = len) } } },
                        keyboardType = KeyboardType.Number,
                        accent = accent,
                        palette = palette,
                        modifier = Modifier.weight(0.8f),
                    )
                    TorCompactField(
                        label = tr("Delay ms", "تأخیر ms", "التأخير ms", "Retardo ms", "Задержка мс", "延迟 ms"),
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

        val defaultMtuLabel = tr("default", "پیش‌فرض", "افتراضي", "predet.", "умолч.", "默认")
        TorAccordionCard(
            title = tr("Speed & Stability", "سرعت و پایداری", "السرعة والاستقرار", "Velocidad y estabilidad", "Скорость и стабильность", "速度与稳定性"),
            summary = tr(
                "Guards ${if (torSettings.dualGuards) "2" else "1"} · MTU ${if (torSettings.tunMtu == 0) defaultMtuLabel else torSettings.tunMtu}",
                "${if (torSettings.dualGuards) "۲ گارد Conflux" else "۱ گارد"} · MTU ${if (torSettings.tunMtu == 0) defaultMtuLabel else torSettings.tunMtu}",
                "الحراس ${if (torSettings.dualGuards) "2" else "1"} · MTU ${if (torSettings.tunMtu == 0) defaultMtuLabel else torSettings.tunMtu}",
                "Guardas ${if (torSettings.dualGuards) "2" else "1"} · MTU ${if (torSettings.tunMtu == 0) defaultMtuLabel else torSettings.tunMtu}",
                "Узлов ${if (torSettings.dualGuards) "2" else "1"} · MTU ${if (torSettings.tunMtu == 0) defaultMtuLabel else torSettings.tunMtu}",
                "守卫 ${if (torSettings.dualGuards) "2" else "1"} · MTU ${if (torSettings.tunMtu == 0) defaultMtuLabel else torSettings.tunMtu}",
            ),
            accent = accent,
            palette = palette,
        ) {
            TorSwitchRow(
                title = tr("Two bridges at once", "دو پل همزمان (Conflux)", "جسران معًا (Conflux)", "Dos puentes a la vez", "Два моста одновременно", "双网桥并发 (Conflux)"),
                subtitle = tr(
                    "2 primary guards + Conflux throughput",
                    "۲ گارد همزمان برای افزایش پهنای باند",
                    "حارسان أساسيان مع Conflux لزيادة السرعة",
                    "2 guardas principales + rendimiento Conflux",
                    "2 основных узла + пропускная способность Conflux",
                    "2 个主守卫节点 + Conflux 吞吐提升",
                ),
                checked = torSettings.dualGuards,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(dualGuards = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = tr("Rank bridges by speed", "رتبه‌بندی با تست سرعت", "ترتيب الجسور حسب السرعة", "Ordenar puentes por velocidad", "Сортировка мостов по скорости", "按速度排序网桥"),
                subtitle = tr(
                    "256 KB session speed probe",
                    "تست ۲۵۶KB در هر نشست برای انتخاب سریع‌ترین پل",
                    "فحص سرعة 256 KB لاختيار أسرع جسر",
                    "Sonda de velocidad de 256 KB por sesión",
                    "Тест 256 КБ для выбора быстрейшего моста",
                    "每次会话进行 256 KB 测速以挑选最快网桥",
                ),
                checked = torSettings.throughputScoring,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(throughputScoring = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = tr("Fast middle relays", "رله‌های میانی پرسرعت", "مُرحّلات وسطى سريعة", "Relés intermedios rápidos", "Быстрые средние реле", "高速中继节点"),
                subtitle = tr(
                    "Pin MiddleNodes to top consensus bandwidth",
                    "انتخاب گره‌های میانی از رله‌های پرظرفیت Fast+Stable",
                    "تثبيت العقد الوسطى لأعلى عرض نطاق متاح",
                    "Fija MiddleNodes a relés de mayor ancho de banda",
                    "Выбор MiddleNodes с максимальной пропускной способностью",
                    "固定 MiddleNodes 为高带宽稳定节点",
                ),
                checked = torSettings.fastRelays,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(fastRelays = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = tr("Multi-circuit", "چند مداره (IsolateDestAddr)", "متعدد المسارات (IsolateDestAddr)", "Multicircuito", "Мультицепочка (IsolateDestAddr)", "多电路隔离 (IsolateDestAddr)"),
                subtitle = tr(
                    "Separate circuit per destination host",
                    "مدار جدا برای هر مقصد جهت بارگذاری موازی سریع‌تر",
                    "مسار منفصل لكل وجهة لتحميل أسرع بالتوازي",
                    "Circuito separado por destino para carga paralela",
                    "Отдельная цепочка на каждый хост",
                    "每个目标主机使用独立电路以加速并发",
                ),
                checked = torSettings.multiCircuit,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(multiCircuit = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = tr("Replace slow circuits", "تعویض خودکار مدار کند", "استبدال المسارات البطيئة", "Reemplazar circuitos lentos", "Замена медленных цепочек", "自动替换慢速电路"),
                subtitle = tr(
                    "Trigger NEWNYM when load stays below 150 KB/s",
                    "ارسال NEWNYM هنگام افت سرعت زیر ۱۵۰ KB/s",
                    "إرسال NEWNYM عندما تقل السرعة عن 150 KB/s",
                    "Activa NEWNYM si la carga baja de 150 KB/s",
                    "Отправка NEWNYM при падении скорости ниже 150 КБ/с",
                    "速率低于 150 KB/s 时自动触发 NEWNYM",
                ),
                checked = torSettings.slowCircuitSwap,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(slowCircuitSwap = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = tr("Larger 256 KB buffers", "بافر بزرگ‌تر ۲۵۶KB و TCP_NODELAY", "مخازن أكبر 256 KB", "Búferes de 256 KB", "Буферы 256 КБ и TCP_NODELAY", "更大 256 KB 缓冲区"),
                subtitle = tr(
                    "256 KB fragment proxy & tunnel buffers",
                    "کاهش تأخیر استریم و پخش روان ویدیو",
                    "مخازن 256 KB للنفق وتقليل تأخير البث",
                    "Búferes de 256 KB para fragmentación y túnel",
                    "Буферы 256 КБ для фрагментации и туннеля",
                    "256 KB 分片代理与隧道缓冲区",
                ),
                checked = torSettings.bigBuffers,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(bigBuffers = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = tr("Reduced connection padding", "پدینگ کمتر (مصرف باتری کمتر)", "تقليل حشو الاتصال", "Relleno de conexión reducido", "Сниженный паддинг", "减少连接填充 (省电)"),
                subtitle = "ReducedConnectionPadding 1 · " + tr(
                    "lower background control traffic",
                    "کاهش ترافیک کنترلی اضافه در پس‌زمینه",
                    "تقليل حركة التحكم الإضافية في الخلفية",
                    "menos tráfico de control en segundo plano",
                    "меньше служебного фонового трафика",
                    "减少后台控制流量",
                ),
                checked = torSettings.reducedPadding,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(reducedPadding = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = tr("Swap bridges via ControlPort", "تعویض پل بدون ری‌استارت هسته", "تبديل الجسور عبر ControlPort", "Cambiar puentes por ControlPort", "Смена мостов через ControlPort", "通过 ControlPort 热切换网桥"),
                subtitle = tr(
                    "Single Tor process; swap batch via SETCONF",
                    "آزمون دسته بعدی پل‌ها روی همان پردازش Tor",
                    "عملية Tor واحدة؛ تبديل الدفعة عبر SETCONF",
                    "Un solo proceso Tor; cambio de lote vía SETCONF",
                    "Один процесс Tor; смена пакета через SETCONF",
                    "单 Tor 进程；通过 SETCONF 切换网桥批次",
                ),
                checked = torSettings.singleProcess,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(singleProcess = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = tr("Stage timeouts", "مهلت مرحله‌ای (Stage Timeouts)", "مهلات المراحل", "Tiempos límite por etapa", "Таймауты этапов", "阶段超时"),
                subtitle = tr(
                    "Drop slow WebTunnel handshakes early",
                    "حذف سریع پل‌های کند هنگام دست‌دهی اولیه",
                    "إسقاط مصافحات WebTunnel البطيئة مبكرًا",
                    "Descarta saludos WebTunnel lentos pronto",
                    "Быстрый отсев медленных рукопожатий WebTunnel",
                    "尽早放弃缓慢的 WebTunnel 握手",
                ),
                checked = torSettings.stageTimeouts,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(stageTimeouts = v) } },
            )
            TorRowDivider(palette)
            TorSwitchRow(
                title = tr("Block dead UDP", "مسدودسازی UDP مرده", "حظر UDP المعلق", "Bloquear UDP inactivo", "Блокировать зависший UDP", "阻断无效 UDP"),
                subtitle = tr(
                    "Fast UDP fallback to TCP",
                    "Tor فقط TCP حمل می‌کند؛ برنامه‌ها سریع‌تر به TCP سوئیچ می‌کنند",
                    "يحمل Tor حركة TCP فقط؛ تنتقل التطبيقات إلى TCP أسرع",
                    "Cambio rápido de UDP a TCP",
                    "Tor передаёт только TCP; быстрый откат на TCP",
                    "Tor 仅传输 TCP；应用更快回退至 TCP",
                ),
                checked = torSettings.blockUdp,
                accent = accent,
                palette = palette,
                onCheckedChange = { v -> saveTor { it.copy(blockUdp = v) } },
            )
            TorRowDivider(palette)
            TorSegmentRow(
                title = "MTU",
                options = listOf(
                    "0" to tr("Default", "پیش‌فرض", "افتراضي", "Predet.", "Умолч.", "默认"),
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
        TorPhase.CONNECTED -> tr("Tor · WebTunnel Connected", "Tor · WebTunnel متصل", "Tor · WebTunnel متصل", "Tor · WebTunnel conectado", "Tor · WebTunnel подключён", "Tor · WebTunnel 已连接")
        TorPhase.FAILED -> tr("Connection Failed", "اتصال Tor ناموفق", "فشل اتصال Tor", "Error de conexión", "Ошибка подключения", "连接失败")
        TorPhase.STARTING, TorPhase.BOOTSTRAPPING, TorPhase.BRIDGING -> tr("Connecting Tor…", "در حال اتصال Tor…", "جارٍ اتصال Tor…", "Conectando Tor…", "Подключение Tor…", "正在连接 Tor…")
        TorPhase.IDLE -> tr("Tor WebTunnel 0.4.9.11 Ready", "Tor WebTunnel 0.4.9.11 آماده", "Tor WebTunnel 0.4.9.11 جاهز", "Tor WebTunnel 0.4.9.11 listo", "Tor WebTunnel 0.4.9.11 готов", "Tor WebTunnel 0.4.9.11 就绪")
    }
    val detail = when {
        connecting && progress > 0 -> TorStatusCopy.bootstrapHint(progress)
        described.isNotBlank() -> tr("Last: ", "آخرین: ", "الأخير: ", "Último: ", "Последний: ", "上次: ") + described
        else -> tr(
            "Transport: WebTunnel HTTPS + ClientHello fragment",
            "حمل‌ونقل: WebTunnel HTTPS + تکه‌سازی ClientHello",
            "النقل: WebTunnel HTTPS + تجزئة ClientHello",
            "Transporte: WebTunnel HTTPS + fragmento ClientHello",
            "Транспорт: WebTunnel HTTPS + фрагмент ClientHello",
            "传输: WebTunnel HTTPS + ClientHello 分片",
        )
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
                        text = tr("Tor Exit Country", "کشور خروجی Tor", "دولة خروج Tor", "País de salida Tor", "Страна выхода Tor", "Tor 出口国家"),
                        color = palette.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    TextButton(onClick = onDismiss) { Text(tr("Close", "بستن", "إغلاق", "Cerrar", "Закрыть", "关闭")) }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            tr(
                                "Search country or ISO code",
                                "جستجوی کشور یا کد (de, nl…)",
                                "ابحث عن الدولة أو الرمز (de, nl…)",
                                "Buscar país o código ISO",
                                "Поиск страны или кода (de, nl…)",
                                "搜索国家或代码 (de, nl…)",
                            ),
                        )
                    },
                    colors = torInputColors(accent, palette),
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    item {
                        CountryRow(
                            title = tr("Automatic (any exit)", "خودکار (انتخاب هوشمند)", "تلقائي (اختيار ذكي)", "Automático (cualquier salida)", "Автоматически", "自动选择"),
                            selected = selectedCode.isEmpty() && !fastExit,
                            accent = accent,
                            palette = palette,
                            onClick = onSelectAuto,
                        )
                        CountryRow(
                            title = tr("Fastest nearby (DE · NL · CH…)", "سریع‌ترین نزدیک (DE · NL · CH · AT · FR…)", "الأسرع القريب (DE · NL · CH…)", "Más rápido cercano (DE · NL · CH…)", "Ближайший быстрый (DE · NL · CH…)", "最近最快节点 (DE · NL · CH…)"),
                            selected = selectedCode.isEmpty() && fastExit,
                            accent = accent,
                            palette = palette,
                            onClick = onSelectFast,
                        )
                        HorizontalDivider(color = palette.hairline.copy(alpha = 0.4f))
                    }
                    itemsIndexed(codes, key = { index, code -> "code-$index-$code" }) { _, code ->
                        CountryRow(
                            title = "${TorExitCountry.displayName(code)} (${code.uppercase()})",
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
                            text = tr(
                                "WebTunnel Bridges (${bridges.size})",
                                "پل‌های WebTunnel (${bridges.size})",
                                "جسور WebTunnel (${bridges.size})",
                                "Puentes WebTunnel (${bridges.size})",
                                "Мосты WebTunnel (${bridges.size})",
                                "WebTunnel 网桥 (${bridges.size})",
                            ),
                            color = palette.textPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        val liveCount = scanResults.size
                        if (liveCount > 0) {
                            Text(
                                text = tr(
                                    "$liveCount live (HTTP 101)",
                                    "$liveCount پل با پاسخ HTTP 101 زنده",
                                    "$liveCount جسور حية (HTTP 101)",
                                    "$liveCount vivos (HTTP 101)",
                                    "$liveCount активных (HTTP 101)",
                                    "$liveCount 个可用 (HTTP 101)",
                                ),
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
                                Text(tr("Probe", "تست زنده", "فحص", "Sondar", "Тест", "探测"), fontSize = 12.sp)
                            }
                        }
                        TextButton(onClick = onDismiss) { Text(tr("Close", "بستن", "إغلاق", "Cerrar", "Закрыть", "关闭")) }
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val ordered = bridges.sortedBy { b -> scanResults[b.url.lowercase()] ?: Int.MAX_VALUE }
                    itemsIndexed(ordered, key = { index, bridge -> "bridge-$index-${bridge.raw.hashCode()}" }) { _, bridge ->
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
                                    text = bridge.label + if (isCustom) tr(" · custom", " · دستی", " · مخصص", " · propio", " · свой", " · 自定义") else "",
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
