package dev.valid7996.narcicgeteway.ui.argo

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.argo.ArgoBuiltInServers
import dev.valid7996.narcicgeteway.domain.argo.ArgoProfile
import dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.ui.engines.tactilePressClick
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.MotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import kotlinx.coroutines.launch

val ARGO_ACCENT = Color(0xFF34D399)
private val ARGO_WARN = Color(0xFFF59E0B)
private val ARGO_BAD = Color(0xFFEF4444)

private enum class ArgoSection {
    Main,
    Mine,
    CleanIp,
    Add,
    Sources,
    ;

    @Composable
    fun label(): String = when (this) {
        Main -> tr("Servers & Countries", "فهرست و کشورها", "الخوادم والدول", "Servidores y países", "Серверы и страны", "服务器与国家")
        Mine -> tr("My Bridges & Falcons", "پل و فالکن شخصی", "جسوري وفالكون", "Mis puentes y falcons", "Мои мосты и Falcons", "我的网桥与 Falcon")
        CleanIp -> tr("Clean IP", "آی‌پی تمیز", "IP النظيف", "IP limpia", "Чистый IP", "干净 IP")
        Add -> tr("Add / Custom Falcon", "افزودن / فالکن شخصی", "إضافة / Falcon مخصص", "Añadir / Falcon", "Добавить / свой Falcon", "添加 / 自建 Falcon")
        Sources -> tr("Sources & Log", "منابع و لاگ", "المصادر والسجل", "Fuentes y registro", "Источники и журнал", "来源与日志")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArgoManagementPanel(
    repository: ConfigRepository,
    cardColor: Color,
    palette: NaturalPalette = rememberNaturalPalette(),
    onActivateProfile: ((VpnProfile) -> Unit)? = null,
) {
    val platform = LocalPlatform.current
    val motion = LocalMotionPolicy.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val settings by ArgoRuntime.settings.collectAsState()
    val job by ArgoRuntime.job.collectAsState()
    val cleanScan by ArgoRuntime.cleanScan.collectAsState()
    val events by ArgoRuntime.events.collectAsState()
    val profiles by repository.profiles.collectAsState()

    val argoPairs = remember(profiles) {
        profiles.mapNotNull { vp -> vp.argoSettings()?.let { vp to it } }
    }
    val manualPairs = remember(argoPairs) { argoPairs.filter { it.second.userAdded } }
    val publicPoolPairs = remember(argoPairs) { argoPairs.filterNot { it.second.userAdded } }
    val bridgeCount = remember(argoPairs) { argoPairs.count { it.second.kind == ArgoProfile.KIND_BRIDGE } }
    val falconCount = remember(argoPairs) { argoPairs.count { it.second.kind == ArgoProfile.KIND_FALCON } }
    val publicCount = remember(argoPairs) { argoPairs.count { it.second.kind == ArgoProfile.KIND_PUBLIC } }

    val healthyPairs = remember(argoPairs, settings.results) {
        argoPairs.mapNotNull { (vp, ep) ->
            val r = settings.results[ep.endpointId]
            if (r != null && r.ok && r.ms > 0L) Triple(vp, ep, r) else null
        }.sortedBy { it.third.ms }
    }
    val testedCount = remember(argoPairs, settings.results) {
        argoPairs.count { (_, ep) -> settings.results.containsKey(ep.endpointId) }
    }
    val frozenCount = remember(argoPairs, settings.results) {
        argoPairs.count { (_, ep) -> settings.results[ep.endpointId]?.frozen == true }
    }
    val deadCount = remember(argoPairs, settings.results) {
        argoPairs.count { (_, ep) ->
            val r = settings.results[ep.endpointId]
            r != null && !r.ok && !r.frozen && r.fails >= 2
        }
    }
    val verifiedBundleCount = remember(argoPairs) { argoPairs.count { (_, ep) -> ep.v0 > 0L } }

    val fastestToConnect = remember(healthyPairs, argoPairs) {
        healthyPairs.firstOrNull()?.first
            ?: argoPairs.filter { it.second.v0 > 0L }
                .sortedByDescending { it.second.seen }
                .firstOrNull()?.first
            ?: argoPairs.firstOrNull()?.first
    }

    var activeSection by rememberSaveable { mutableStateOf(ArgoSection.Main) }
    var filterKind by rememberSaveable { mutableStateOf("all") }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var manualCleanIp by rememberSaveable { mutableStateOf(settings.cleanIp) }
    var customImportText by rememberSaveable { mutableStateOf("") }
    var sourceInput by rememberSaveable { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }

    val enterAnim = remember(motion) {
        if (motion.isOff) {
            fadeIn(snap())
        } else {
            scaleIn(
                initialScale = 0.96f,
                animationSpec = tween(motion.fastDurationMs, easing = MotionPolicy.EaseOutExpo),
            ) + fadeIn(tween(motion.fastDurationMs, easing = MotionPolicy.EaseOutExpo))
        }
    }
    val exitAnim = remember(motion) {
        if (motion.isOff) {
            fadeOut(snap())
        } else {
            scaleOut(
                targetScale = 0.96f,
                animationSpec = tween(140, easing = MotionPolicy.EaseOutExpo),
            ) + fadeOut(tween(140, easing = MotionPolicy.EaseOutExpo))
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Hero summary & one-tap fastest connect card
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, ARGO_ACCENT.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = tr("Argo VPN", "آرگو VPN", "Argo VPN", "Argo VPN", "Argo VPN", "Argo VPN"),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                        )
                        Text(
                            text = tr(
                                en = "$bridgeCount bridges, $falconCount falcons, $publicCount public Argo servers",
                                fa = "$bridgeCount پل، $falconCount فالکن و $publicCount سرور عمومی آرگو",
                                ar = "$bridgeCount جسور، $falconCount فالكون و $publicCount خادم Argo عام",
                                es = "$bridgeCount puentes, $falconCount falcons y $publicCount servidores públicos Argo",
                                ru = "$bridgeCount мостов, $falconCount falcons и $publicCount публичных серверов Argo",
                                zh = "$bridgeCount 个网桥、$falconCount 个 Falcon、$publicCount 个公共服务器",
                            ),
                            fontSize = 12.sp,
                            color = palette.textSecondary,
                        )
                    }
                    if (settings.cleanIp.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(ARGO_ACCENT.copy(alpha = 0.14f))
                                .tactilePressClick(motion) { activeSection = ArgoSection.CleanIp }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = tr(
                                    en = "Clean IP · ${settings.cleanIp}",
                                    fa = "آی‌پی تمیز · ${settings.cleanIp}",
                                    ar = "IP النظيف · ${settings.cleanIp}",
                                    es = "IP limpia · ${settings.cleanIp}",
                                    ru = "Чистый IP · ${settings.cleanIp}",
                                    zh = "干净 IP · ${settings.cleanIp}",
                                ),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ARGO_ACCENT,
                            )
                        }
                    }
                }

                Text(
                    text = when {
                        healthyPairs.isNotEmpty() ->
                            tr(
                                en = "${healthyPairs.size} verified carrying real data on this network. One tap connects the fastest healthy one.",
                                fa = "${healthyPairs.size} مورد روی همین اینترنت واقعاً داده رد کرده‌اند. یک ضربه سریع‌ترینِ سالم را وصل می‌کند.",
                                ar = "${healthyPairs.size} خوادم تنقل البيانات فعلياً على هذه الشبكة. نقرة واحدة تتصل بالأسرع.",
                                es = "${healthyPairs.size} verificados con datos reales en esta red. Un toque conecta el más rápido.",
                                ru = "${healthyPairs.size} реально передают данные в этой сети. Одно касание подключает самый быстрый.",
                                zh = "${healthyPairs.size} 台在当前网络下实测可传输数据，一键连接最快可用节点。",
                            )
                        verifiedBundleCount > 0 ->
                            tr(
                                en = "Not tested on this network yet — $verifiedBundleCount verified endpoints ready; tap Test or one-tap connect.",
                                fa = "هنوز روی این اینترنت سنجیده نشده — $verifiedBundleCount مورد تأییدشده روی اینترنت ایران آماده است؛ «سنجش» را بزنید یا یک‌ضربه وصل شوید.",
                                ar = "لم يُفحص على هذه الشبكة بعد — $verifiedBundleCount خادماً جاهزاً؛ اضغط فحص أو اتصال مباشر.",
                                es = "Aún no probado en esta red — $verifiedBundleCount verificados listos; pulsa Probar o conecta directo.",
                                ru = "Ещё не проверено в этой сети — готово $verifiedBundleCount проверенных узлов; нажмите Проверка или Подключить.",
                                zh = "当前网络尚未测试 — $verifiedBundleCount 台已验证节点就绪；点击测试或一键连接。",
                            )
                        else ->
                            tr(
                                en = "Tap Refresh to fetch the latest bridges and public servers.",
                                fa = "«به‌روزرسانی» پل‌ها و سرورهای عمومی تازه را می‌گیرد.",
                                ar = "اضغط «تحديث» لجلب أحدث الجسور والخوادم العامة.",
                                es = "Pulsa «Actualizar» para obtener nuevos puentes y servidores públicos.",
                                ru = "Нажмите «Обновить» для загрузки новых мостов и публичных серверов.",
                                zh = "点击「刷新」获取最新网桥和公共服务器。",
                            )
                    },
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    lineHeight = 18.sp,
                )

                if (fastestToConnect != null && onActivateProfile != null) {
                    val bestPing = healthyPairs.firstOrNull()?.third?.ms
                    val bestHost = fastestToConnect.argoSettings()?.displayName ?: fastestToConnect.name
                    Button(
                        onClick = { onActivateProfile(fastestToConnect) },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ARGO_ACCENT,
                            contentColor = Color(0xFF06281E),
                        ),
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                    ) {
                        Text(
                            text = if (bestPing != null) {
                                tr(
                                    en = "Connect fastest · $bestHost ($bestPing ms)",
                                    fa = "اتصال به سریع‌ترین · $bestHost ($bestPing ms)",
                                    ar = "الاتصال بالأسرع · $bestHost ($bestPing ms)",
                                    es = "Conectar más rápido · $bestHost ($bestPing ms)",
                                    ru = "Быстрейший · $bestHost ($bestPing ms)",
                                    zh = "连接最快 · $bestHost ($bestPing ms)",
                                )
                            } else {
                                tr(
                                    en = "Smart Argo connect · $bestHost",
                                    fa = "اتصال هوشمند آرگو · $bestHost",
                                    ar = "اتصال Argo ذكي · $bestHost",
                                    es = "Conexión inteligente Argo · $bestHost",
                                    ru = "Умное подключение Argo · $bestHost",
                                    zh = "Argo 智能连接 · $bestHost",
                                )
                            },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // Test & Refresh card (matching screenshot controls)
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, palette.hairline, RoundedCornerShape(14.dp)),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = tr(
                            en = "Test & refresh — ${argoPairs.size} · ${healthyPairs.size} healthy",
                            fa = "سنجش و به‌روزرسانی — ${argoPairs.size} · ${healthyPairs.size} سالم",
                            ar = "الفحص والتحديث — ${argoPairs.size} · ${healthyPairs.size} صالح",
                            es = "Probar y actualizar — ${argoPairs.size} · ${healthyPairs.size} saludables",
                            ru = "Проверка и обновление — ${argoPairs.size} · ${healthyPairs.size} рабочих",
                            zh = "测试与刷新 — 共 ${argoPairs.size} 台 · ${healthyPairs.size} 台可用",
                        ),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                    )
                    if (testedCount > 0) {
                        Text(
                            text = tr(
                                en = "$testedCount tested",
                                fa = "$testedCount سنجیده‌شده",
                                ar = "تم فحص $testedCount",
                                es = "$testedCount probados",
                                ru = "Проверено: $testedCount",
                                zh = "已测 $testedCount",
                            ),
                            fontSize = 11.sp,
                            color = palette.textSecondary,
                        )
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val busy = job.running || cleanScan.running
                    OutlinedButton(
                        enabled = !busy && argoPairs.isNotEmpty(),
                        onClick = {
                            scope.launch {
                                ArgoRuntime.testServersAction?.invoke("all", null, null)
                                    ?.onFailure {
                                        platform.toast(
                                            it.message ?: trRuntime("Test failed", "سنجش ناموفق بود", "فشل الفحص", "Error en la prueba", "Ошибка проверки", "测试失败"),
                                        )
                                    }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(tr("Test all", "سنجش همه", "فحص الكل", "Probar todo", "Проверить все", "测试全部"), fontSize = 12.sp)
                    }
                    OutlinedButton(
                        enabled = !busy && argoPairs.isNotEmpty(),
                        onClick = {
                            scope.launch {
                                ArgoRuntime.testServersAction?.invoke("untested", null, null)
                                    ?.onFailure {
                                        platform.toast(
                                            it.message ?: trRuntime("Test failed", "سنجش ناموفق بود", "فشل الفحص", "Error en la prueba", "Ошибка проверки", "测试失败"),
                                        )
                                    }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(tr("Test untested", "سنجش نسنجیده‌ها", "فحص غير المفحوص", "Probar pendientes", "Проверить новые", "仅测试未测项"), fontSize = 12.sp)
                    }
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            scope.launch {
                                ArgoRuntime.refreshSourcesAction?.invoke(null)
                                    ?.onSuccess { platform.toast(it) }
                                    ?.onFailure {
                                        platform.toast(
                                            it.message ?: trRuntime("Refresh failed", "به‌روزرسانی ناموفق بود", "فشل التحديث", "Error al actualizar", "Ошибка обновления", "刷新失败"),
                                        )
                                    }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(tr("Refresh bridges & falcons", "به‌روزرسانی پل‌ها و فالکن‌ها", "تحديث الجسور وفالكون", "Actualizar puentes y falcons", "Обновить мосты и Falcons", "刷新网桥与 Falcon"), fontSize = 12.sp)
                    }
                    if (job.running) {
                        TextButton(
                            onClick = {
                                if (job.kind == "update") {
                                    ArgoRuntime.stopRefreshAction?.invoke()
                                } else {
                                    ArgoRuntime.stopTestAction?.invoke()
                                }
                            },
                        ) {
                            Text(tr("Stop", "توقف", "إيقاف", "Detener", "Стоп", "停止"), color = ARGO_BAD, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                AnimatedVisibility(visible = job.running, enter = enterAnim, exit = exitAnim) {
                    val rawFrac = if (job.total > 0) job.done.toFloat() / job.total.toFloat() else 0f
                    val animFrac by animateFloatAsState(
                        targetValue = rawFrac.coerceIn(0f, 1f),
                        animationSpec = if (motion.isOff) snap() else tween(180, easing = MotionPolicy.EaseOutExpo),
                        label = "argoJobFrac",
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        LinearProgressIndicator(
                            progress = { animFrac },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                            color = ARGO_ACCENT,
                            trackColor = palette.hairline,
                        )
                        val progText = tr(
                            en = "${job.done} of ${job.total} · ${job.alive} healthy",
                            fa = "${job.done} از ${job.total} · ${job.alive} سالم",
                            ar = "${job.done} من ${job.total} · ${job.alive} صالح",
                            es = "${job.done} de ${job.total} · ${job.alive} saludables",
                            ru = "${job.done} из ${job.total} · ${job.alive} рабочих",
                            zh = "${job.done} / ${job.total} · ${job.alive} 可用",
                        )
                        val frozenPart = if (job.frozen > 0) {
                            tr(
                                en = " · ${job.frozen} stalled",
                                fa = " · ${job.frozen} قطع‌وسط",
                                ar = " · ${job.frozen} متوقف",
                                es = " · ${job.frozen} cortados",
                                ru = " · ${job.frozen} обрыв",
                                zh = " · ${job.frozen} 中断",
                            )
                        } else ""
                        Text(
                            text = progText + frozenPart + (if (job.label.isNotBlank()) " — ${job.label}" else ""),
                            fontSize = 11.sp,
                            color = palette.textSecondary,
                        )
                    }
                }

                AnimatedVisibility(visible = frozenCount > 0 && !job.running, enter = enterAnim, exit = exitAnim) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ARGO_WARN.copy(alpha = 0.12f))
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = tr(
                                en = "$frozenCount responded but stalled mid-download — a Cloudflare Clean IP unblocks them all.",
                                fa = "$frozenCount مورد جواب داد ولی وسط دانلود قطع شد — یک آی‌پی تمیز کلادفلر همه را رفع فیلتر می‌کند.",
                                ar = "استجاب $frozenCount لكن انقطع أثناء التنزيل — IP نظيف من Cloudflare يحل المشكلة.",
                                es = "$frozenCount respondieron pero se cortaron al descargar — una IP limpia de Cloudflare los desbloquea.",
                                ru = "$frozenCount ответили, но оборвались при загрузке — чистый IP Cloudflare исправит это.",
                                zh = "$frozenCount 台有响应但下载中断 — 使用 Cloudflare 干净 IP 即可解锁。",
                            ),
                            fontSize = 11.sp,
                            color = ARGO_WARN,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { activeSection = ArgoSection.CleanIp }) {
                            Text(tr("Scan Clean IP", "اسکن آی‌پی تمیز", "فحص IP النظيف", "Escanear IP limpia", "Скан чистых IP", "扫描干净 IP"), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = ARGO_WARN)
                        }
                    }
                }
            }
        }

        // Section switcher pills (instant/crossfade per animate-expo rules)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ArgoSection.entries.forEach { sec ->
                val selected = activeSection == sec
                val badge = if (sec == ArgoSection.Mine && manualPairs.isNotEmpty()) {
                    " (${manualPairs.size})"
                } else {
                    ""
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) ARGO_ACCENT.copy(alpha = 0.16f) else cardColor)
                        .border(
                            1.dp,
                            if (selected) ARGO_ACCENT else palette.hairline,
                            RoundedCornerShape(10.dp),
                        )
                        .tactilePressClick(motion) { activeSection = sec }
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = "${sec.label()}$badge",
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) ARGO_ACCENT else palette.textPrimary,
                    )
                }
            }
        }

        when (activeSection) {
            ArgoSection.Main -> ArgoListSectionCard(
                argoPairs = publicPoolPairs,
                results = settings.results,
                cardColor = cardColor,
                palette = palette,
                motion = motion,
                filterKind = filterKind,
                onFilterKindChange = { filterKind = it },
                searchQuery = searchQuery,
                onSearchQueryChange = { searchQuery = it },
                deadCount = deadCount,
                onRemoveDead = {
                    scope.launch {
                        val removed = ArgoRuntime.removeDeadAction?.invoke() ?: 0
                        platform.toast(
                            trRuntime(
                                en = "$removed dead item(s) removed",
                                fa = "$removed مورد مرده حذف شد",
                                ar = "تمت إزالة $removed عناصر معطلة",
                                es = "$removed inactivos eliminados",
                                ru = "Удалено $removed нерабочих",
                                zh = "已移除 $removed 项",
                            ),
                        )
                    }
                },
                onTestOne = { ep ->
                    scope.launch {
                        ArgoRuntime.testServersAction?.invoke("one", null, listOf(ep.endpointId))
                            ?.onSuccess { platform.toast(it) }
                            ?.onFailure { platform.toast(it.message ?: trRuntime("Test failed", "سنجش ناموفق", "فشل الفحص", "Error en prueba", "Ошибка проверки", "测试失败")) }
                    }
                },
                onConnect = { vp -> onActivateProfile?.invoke(vp) },
            )

            ArgoSection.Mine -> ArgoManualPoolCard(
                manualPairs = manualPairs,
                results = settings.results,
                cardColor = cardColor,
                palette = palette,
                motion = motion,
                jobRunning = job.running,
                onTestAllManual = {
                    val ids = manualPairs.map { it.second.endpointId }
                    if (ids.isNotEmpty()) {
                        scope.launch {
                            ArgoRuntime.testServersAction?.invoke("all", null, ids)
                                ?.onFailure { platform.toast(it.message ?: trRuntime("Test failed", "سنجش ناموفق", "فشل الفحص", "Error en prueba", "Ошибка проверки", "测试失败")) }
                        }
                    }
                },
                onTestOne = { ep ->
                    scope.launch {
                        ArgoRuntime.testServersAction?.invoke("one", null, listOf(ep.endpointId))
                            ?.onSuccess { platform.toast(it) }
                            ?.onFailure { platform.toast(it.message ?: trRuntime("Test failed", "سنجش ناموفق", "فشل الفحص", "Error en prueba", "Ошибка проверки", "测试失败")) }
                    }
                },
                onDeleteOne = { vp ->
                    repository.remove(vp.id)
                    platform.toast(
                        trRuntime(
                            en = "Removed from My Bridges & Falcons",
                            fa = "از پل‌ها و فالکن‌های شخصی حذف شد",
                            ar = "تمت الإزالة من الجسور وفالكون الشخصية",
                            es = "Eliminado de Mis puentes y falcons",
                            ru = "Удалено из ваших мостов и Falcons",
                            zh = "已从我的网桥与 Falcon 中移除",
                        ),
                    )
                },
                onConnect = { vp -> onActivateProfile?.invoke(vp) },
                onGoAdd = { activeSection = ArgoSection.Add },
            )

            ArgoSection.CleanIp -> ArgoCleanIpCard(
                settings = settings,
                cleanScan = cleanScan,
                cardColor = cardColor,
                palette = palette,
                motion = motion,
                manualIp = manualCleanIp,
                onManualIpChange = { manualCleanIp = it },
                onUseIp = { ip ->
                    manualCleanIp = ip
                    ArgoRuntime.updateSettings { it.copy(cleanIp = ip.trim()) }
                    platform.toast(
                        if (ip.isBlank()) {
                            trRuntime("Clean IP cleared", "آی‌پی تمیز برداشته شد", "تمت إزالة IP النظيف", "IP limpia eliminada", "Чистый IP очищен", "已清除干净 IP")
                        } else {
                            trRuntime("Clean IP set to $ip", "آی‌پی تمیز روی $ip تنظیم شد", "تم ضبط IP النظيف على $ip", "IP limpia establecida en $ip", "Чистый IP установлен: $ip", "干净 IP 已设为 $ip")
                        },
                    )
                },
                onToggleAuto = { on ->
                    ArgoRuntime.updateSettings { st ->
                        val nextIp = if (on && st.cleanIp.isBlank() && st.cleanIps.isNotEmpty()) {
                            st.cleanIps.first().ip
                        } else {
                            st.cleanIp
                        }
                        st.copy(autoCleanIp = on, cleanIp = nextIp)
                    }
                },
                onStartScan = {
                    scope.launch {
                        ArgoRuntime.scanCleanIpsAction?.invoke(80, true)
                            ?.onSuccess { platform.toast(it) }
                            ?.onFailure { platform.toast(it.message ?: trRuntime("Scan failed", "اسکن ناموفق", "فشل الفحص", "Error al escanear", "Ошибка сканирования", "扫描失败")) }
                    }
                },
                onStopScan = { ArgoRuntime.stopCleanScanAction?.invoke() },
                onRetestCut = {
                    scope.launch {
                        ArgoRuntime.testServersAction?.invoke(
                            if (frozenCount > 0) "cut" else "all",
                            null,
                            null,
                        )
                    }
                },
            )

            ArgoSection.Add -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ArgoAddAndFalconCard(
                    settings = settings,
                    cardColor = cardColor,
                    palette = palette,
                    motion = motion,
                    inputText = customImportText,
                    onInputTextChange = { customImportText = it },
                    importing = importing,
                    onPaste = {
                        val clip = clipboard.getText()?.text.orEmpty()
                        if (clip.isNotBlank()) customImportText = clip
                        else platform.toast(trRuntime("Clipboard is empty", "کلیپ‌بورد خالی است", "الحافظة فارغة", "El portapapeles está vacío", "Буфер обмена пуст", "剪贴板为空"))
                    },
                    onImport = { connectAfter ->
                        if (customImportText.isBlank()) {
                            platform.toast(
                                trRuntime(
                                    en = "Enter a bridge block or Falcon domain first",
                                    fa = "ابتدا بلاک پل یا دامنهٔ فالکن را وارد کنید",
                                    ar = "أدخل كتلة الجسر أو نطاق Falcon أولاً",
                                    es = "Introduce primero un bloque puente o dominio Falcon",
                                    ru = "Сначала введите блок моста или домен Falcon",
                                    zh = "请先输入网桥块或 Falcon 域名",
                                ),
                            )
                            return@ArgoAddAndFalconCard
                        }
                        importing = true
                        scope.launch {
                            ArgoRuntime.importCustomTextAction?.invoke(customImportText, null)
                                ?.onSuccess { out ->
                                    val base = trRuntime(
                                        en = "Added ${out.bridges} bridge(s) and ${out.falcons} falcon(s)",
                                        fa = "${out.bridges} پل و ${out.falcons} فالکن اضافه شد",
                                        ar = "تمت إضافة ${out.bridges} جسر و ${out.falcons} فالكون",
                                        es = "${out.bridges} puente(s) y ${out.falcons} falcon(s) añadidos",
                                        ru = "Добавлено мостов: ${out.bridges}, falcons: ${out.falcons}",
                                        zh = "已添加 ${out.bridges} 个网桥和 ${out.falcons} 个 Falcon",
                                    )
                                    val invalid = if (out.invalidBlocks > 0) {
                                        trRuntime(
                                            en = " (${out.invalidBlocks} invalid block(s))",
                                            fa = " (${out.invalidBlocks} بلاک نامعتبر)",
                                            ar = " (${out.invalidBlocks} كتل غير صالحة)",
                                            es = " (${out.invalidBlocks} bloque(s) no válidos)",
                                            ru = " (${out.invalidBlocks} неверных блоков)",
                                            zh = "（${out.invalidBlocks} 个无效块）",
                                        )
                                    } else ""
                                    platform.toast(base + invalid)
                                    customImportText = ""
                                    if (connectAfter && out.firstProfileId != null && onActivateProfile != null) {
                                        repository.profiles.value.firstOrNull { it.id == out.firstProfileId }?.let { vp ->
                                            onActivateProfile(vp)
                                        }
                                    }
                                }
                                ?.onFailure { platform.toast(it.message ?: trRuntime("Add failed", "افزودن ناموفق", "فشلت الإضافة", "Error al añadir", "Ошибка добавления", "添加失败")) }
                            importing = false
                        }
                    },
                    onCopyOriginIp = { ip ->
                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(ip))
                        platform.toast(
                            trRuntime(
                                en = "IP copied: $ip",
                                fa = "آی‌پی کپی شد: $ip",
                                ar = "تم نسخ IP: $ip",
                                es = "IP copiada: $ip",
                                ru = "IP скопирован: $ip",
                                zh = "已复制 IP：$ip",
                            ),
                        )
                    },
                )
                if (manualPairs.isNotEmpty()) {
                    ArgoManualPoolCard(
                        manualPairs = manualPairs,
                        results = settings.results,
                        cardColor = cardColor,
                        palette = palette,
                        motion = motion,
                        jobRunning = job.running,
                        onTestAllManual = {
                            val ids = manualPairs.map { it.second.endpointId }
                            if (ids.isNotEmpty()) {
                                scope.launch {
                                    ArgoRuntime.testServersAction?.invoke("all", null, ids)
                                        ?.onFailure { platform.toast(it.message ?: trRuntime("Test failed", "سنجش ناموفق", "فشل الفحص", "Error en prueba", "Ошибка проверки", "测试失败")) }
                                }
                            }
                        },
                        onTestOne = { ep ->
                            scope.launch {
                                ArgoRuntime.testServersAction?.invoke("one", null, listOf(ep.endpointId))
                                    ?.onSuccess { platform.toast(it) }
                                    ?.onFailure { platform.toast(it.message ?: trRuntime("Test failed", "سنجش ناموفق", "فشل الفحص", "Error en prueba", "Ошибка проверки", "测试失败")) }
                            }
                        },
                        onDeleteOne = { vp ->
                            repository.remove(vp.id)
                            platform.toast(
                                trRuntime(
                                    en = "Removed from My Bridges & Falcons",
                                    fa = "از پل‌ها و فالکن‌های شخصی حذف شد",
                                    ar = "تمت الإزالة من الجسور وفالكون الشخصية",
                                    es = "Eliminado de Mis puentes y falcons",
                                    ru = "Удалено из ваших мостов и Falcons",
                                    zh = "已从我的网桥与 Falcon 中移除",
                                ),
                            )
                        },
                        onConnect = { vp -> onActivateProfile?.invoke(vp) },
                        onGoAdd = null,
                    )
                }
            }

            ArgoSection.Sources -> ArgoSourcesAndLogCard(
                cardColor = cardColor,
                palette = palette,
                motion = motion,
                sourceInput = sourceInput,
                onSourceInputChange = { sourceInput = it },
                events = events,
                jobRunning = job.running,
                onAddSource = {
                    scope.launch {
                        ArgoRuntime.addSourceAction?.invoke(sourceInput)
                            ?.onSuccess {
                                platform.toast(
                                    trRuntime(
                                        en = "Source added: $it",
                                        fa = "منبع اضافه شد: $it",
                                        ar = "تمت إضافة المصدر: $it",
                                        es = "Fuente añadida: $it",
                                        ru = "Источник добавлен: $it",
                                        zh = "已添加来源：$it",
                                    ),
                                )
                                sourceInput = ""
                            }
                            ?.onFailure { platform.toast(it.message ?: trRuntime("Failed to add source", "خطا در افزودن منبع", "تعذّرت إضافة المصدر", "Error al añadir fuente", "Ошибка добавления источника", "添加来源失败")) }
                    }
                },
                onFetchOne = { srcId ->
                    scope.launch {
                        ArgoRuntime.refreshSourcesAction?.invoke(listOf(srcId))
                            ?.onSuccess { platform.toast(it) }
                            ?.onFailure { platform.toast(it.message ?: trRuntime("Fetch failed", "دریافت ناموفق", "فشل الجلب", "Error al obtener", "Ошибка загрузки", "获取失败")) }
                    }
                },
                onToggleSource = { srcId, on -> ArgoRuntime.toggleSourceAction?.invoke(srcId, on) },
                onRemoveSource = { srcId ->
                    ArgoRuntime.removeSourceAction?.invoke(srcId)
                    platform.toast(trRuntime("Source removed", "منبع حذف شد", "تمت إزالة المصدر", "Fuente eliminada", "Источник удалён", "已移除来源"))
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArgoListSectionCard(
    argoPairs: List<Pair<VpnProfile, ArgoProfile>>,
    results: Map<String, dev.valid7996.narcicgeteway.domain.argo.ArgoProbeResult>,
    cardColor: Color,
    palette: NaturalPalette,
    motion: MotionPolicy,
    filterKind: String,
    onFilterKindChange: (String) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    deadCount: Int,
    onRemoveDead: () -> Unit,
    onTestOne: (ArgoProfile) -> Unit,
    onConnect: (VpnProfile) -> Unit,
) {
    val filtered = remember(argoPairs, results, filterKind, searchQuery) {
        val q = searchQuery.trim().lowercase()
        argoPairs.filter { (_, ep) ->
            val kindOk = when (filterKind) {
                "alive" -> results[ep.endpointId]?.ok == true
                "public" -> ep.kind == ArgoProfile.KIND_PUBLIC
                "bridge" -> ep.kind == ArgoProfile.KIND_BRIDGE
                "falcon" -> ep.kind == ArgoProfile.KIND_FALCON
                else -> true
            }
            val qOk = q.isEmpty() || ep.host.contains(q) || ep.cc0.lowercase().contains(q)
            kindOk && qOk
        }.sortedWith(
            compareByDescending<Pair<VpnProfile, ArgoProfile>> { results[it.second.endpointId]?.ok == true }
                .thenBy { results[it.second.endpointId]?.let { r -> if (r.ok && r.ms > 0L) r.ms else Long.MAX_VALUE } ?: Long.MAX_VALUE }
                .thenByDescending { it.second.v0 > 0L }
                .thenByDescending { it.second.seen },
        )
    }

    val bestHealthyId = remember(filtered, results) {
        filtered.firstOrNull { results[it.second.endpointId]?.ok == true }?.second?.endpointId
    }

    Surface(
        color = cardColor,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.hairline, RoundedCornerShape(14.dp)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    "all" to tr("All", "همه", "الكل", "Todos", "Все", "全部"),
                    "alive" to tr("Healthy", "سالم‌ها", "السليمة", "Saludables", "Рабочие", "可用"),
                    "public" to tr("Public", "عمومی", "العامة", "Públicos", "Публичные", "公共"),
                    "bridge" to tr("Bridges", "پل‌ها", "الجسور", "Puentes", "Мосты", "网桥"),
                    "falcon" to tr("Falcons", "فالکن‌ها", "فالكون", "Falcons", "Falcons", "Falcon"),
                ).forEach { (id, label) ->
                    val sel = filterKind == id
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) ARGO_ACCENT.copy(alpha = 0.16f) else Color.Transparent)
                            .border(1.dp, if (sel) ARGO_ACCENT else palette.hairline, RoundedCornerShape(8.dp))
                            .tactilePressClick(motion) { onFilterKindChange(id) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(label, fontSize = 11.sp, color = if (sel) ARGO_ACCENT else palette.textPrimary)
                    }
                }
                if (deadCount > 0) {
                    TextButton(onClick = onRemoveDead) {
                        Text(
                            tr(
                                en = "Remove dead ($deadCount)",
                                fa = "حذف مرده‌ها ($deadCount)",
                                ar = "حذف المعطلة ($deadCount)",
                                es = "Eliminar inactivos ($deadCount)",
                                ru = "Удалить мёртвые ($deadCount)",
                                zh = "移除失效 ($deadCount)",
                            ),
                            fontSize = 11.sp,
                            color = ARGO_BAD,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                singleLine = true,
                placeholder = { Text(tr("Search domain or country code…", "جست‌وجوی دامنه یا کد کشور…", "ابحث عن النطاق أو رمز البلد…", "Buscar dominio o código de país…", "Поиск домена или кода страны…", "搜索域名或国家代码…"), fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
            )

            val shown = remember(filtered) { filtered.take(35) }
            if (shown.isEmpty()) {
                Text(
                    text = tr("No item matched this filter.", "موردی مطابق این فیلتر پیدا نشد.", "لم يتم العثور على عنصر مطابق لهذا الفلتر.", "Ningún elemento coincide con este filtro.", "По этому фильтру ничего не найдено.", "未找到符合此筛选条件的内容。"),
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                )
            } else {
                val fastestTag = tr("fastest", "سریع‌ترین", "الأسرع", "más rápido", "быстрейший", "最快")
                val stalledTag = tr("stalled mid-download", "وسط دانلود قطع شد", "انقطع أثناء التنزيل", "cortado al descargar", "обрыв при загрузке", "下载中断")
                val noRespTag = tr("No response", "جواب نداد", "لا استجابة", "Sin respuesta", "Нет ответа", "无响应")
                val verifiedTag = tr("Verified on restricted network", "تأییدشده در ایران", "مُتحقَّق منه", "Verificado", "Проверено", "已验证")
                val untestedTag = tr("Untested", "سنجیده‌نشده", "غير مفحوص", "Sin probar", "Не проверено", "未测试")
                val testBtnLabel = tr("Test", "سنجش", "فحص", "Probar", "Тест", "测试")
                shown.forEach { (vp, ep) ->
                    val r = results[ep.endpointId]
                    val cc = r?.cc?.takeIf { it.isNotBlank() } ?: ep.cc0
                    val flag = flagForCountry(cc)
                    val isFastest = ep.endpointId == bestHealthyId
                    val kindLbl = ep.kindLabelFa
                    val statusSub = when {
                        r != null && r.ok -> "${r.ms} ms · $kindLbl" +
                            (if (cc.isNotBlank()) " · $cc" else "") +
                            (if (isFastest) " · $fastestTag" else "")
                        r != null && r.frozen -> "$stalledTag · $kindLbl"
                        r != null -> (r.error.ifBlank { noRespTag }) + " · $kindLbl"
                        ep.v0 > 0L -> "$verifiedTag · $kindLbl" +
                            (if (cc.isNotBlank()) " · $cc" else "")
                        else -> "$untestedTag · $kindLbl"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.hairline.copy(alpha = 0.16f))
                            .tactilePressClick(motion) { onConnect(vp) }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        r?.ok == true -> ARGO_ACCENT
                                        r?.frozen == true -> ARGO_WARN
                                        r != null -> ARGO_BAD
                                        ep.v0 > 0L -> ARGO_ACCENT.copy(alpha = 0.55f)
                                        else -> palette.textSecondary.copy(alpha = 0.4f)
                                    },
                                ),
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "$flag ${ep.displayName}".trim(),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = statusSub,
                                fontSize = 11.sp,
                                color = if (r?.ok == true) ARGO_ACCENT else if (r?.frozen == true) ARGO_WARN else palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(onClick = { onTestOne(ep) }) {
                            Text(testBtnLabel, fontSize = 11.sp)
                        }
                    }
                }
                if (filtered.size > shown.size) {
                    Text(
                        text = tr(
                            en = "Showing first ${shown.size} of ${filtered.size} (healthy & recent first); search to narrow down.",
                            fa = "${shown.size} مورد اول از ${filtered.size} (سالم‌ها و تازه‌ترها اول)؛ برای بقیه جست‌وجو کنید.",
                            ar = "عرض أول ${shown.size} من أصل ${filtered.size} (السليمة والأحدث أولاً)؛ ابحث للوصول للباقي.",
                            es = "Mostrando los primeros ${shown.size} de ${filtered.size} (saludables y recientes primero); busca para filtrar.",
                            ru = "Показаны первые ${shown.size} из ${filtered.size} (сначала рабочие); воспользуйтесь поиском.",
                            zh = "显示前 ${shown.size} / ${filtered.size} 项（可用和较新的优先）；请搜索查看更多。",
                        ),
                        fontSize = 11.sp,
                        color = palette.textSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun ArgoCleanIpCard(
    settings: dev.valid7996.narcicgeteway.domain.argo.ArgoSettings,
    cleanScan: dev.valid7996.narcicgeteway.domain.argo.ArgoCleanScanProgress,
    cardColor: Color,
    palette: NaturalPalette,
    motion: MotionPolicy,
    manualIp: String,
    onManualIpChange: (String) -> Unit,
    onUseIp: (String) -> Unit,
    onToggleAuto: (Boolean) -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onRetestCut: () -> Unit,
) {
    Surface(
        color = cardColor,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.hairline, RoundedCornerShape(14.dp)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = tr(
                    en = "Cloudflare Clean IP — unblock & faster speed",
                    fa = "آی‌پی تمیز کلادفلر — رفع فیلتر و سرعت بیشتر",
                    ar = "IP نظيف من Cloudflare — فك الحجب وسرعة أعلى",
                    es = "IP limpia de Cloudflare — desbloqueo y mayor velocidad",
                    ru = "Чистый IP Cloudflare — обход блокировок и скорость",
                    zh = "Cloudflare 干净 IP — 突破封锁与提速",
                ),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
            )
            Text(
                text = tr(
                    en = "All Argo bridges, falcons and public servers sit behind Cloudflare. Scan runs 3 real checks: TLS handshake, Argo handshake, and 256 KB real download (IPv4 + IPv6).",
                    fa = "همهٔ پل‌ها، فالکن‌ها و سرورهای آرگو پشت کلادفلرند. اسکن سه مرحلهٔ واقعی دارد: دست‌دهی TLS، دست‌دهی آرگو، و دانلود واقعی ۲۵۶ کیلوبایت (IPv4 + IPv6 جدا).",
                    ar = "جميع جسور وفالكون وخوادم Argo تقع خلف Cloudflare. يفحص 3 مراحل حقيقية: مصافحة TLS، مصافحة Argo، وتنزيل 256 كيلوبايت.",
                    es = "Todos los puentes, falcons y servidores de Argo están detrás de Cloudflare. El escaneo realiza 3 pruebas reales: TLS, Argo y descarga de 256 KB.",
                    ru = "Все мосты, falcons и серверы Argo работают за Cloudflare. Сканирование проверяет TLS, рукопожатие Argo и реальную загрузку 256 КБ.",
                    zh = "所有 Argo 网桥、Falcon 与服务器均位于 Cloudflare 后方。扫描包含 3 项真实测试：TLS 握手、Argo 握手以及 256 KB 真实下载。",
                ),
                fontSize = 12.sp,
                color = palette.textSecondary,
                lineHeight = 18.sp,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    enabled = !cleanScan.running,
                    onClick = onStartScan,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ARGO_ACCENT, contentColor = Color(0xFF06281E)),
                ) {
                    Text(
                        text = if (cleanScan.running) {
                            tr("Scanning…", "در حال اسکن…", "جارٍ الفحص…", "Escaneando…", "Сканирование…", "正在扫描…")
                        } else {
                            tr("Scan Clean IP for Argo", "اسکن آی‌پی تمیز برای آرگو", "فحص IP نظيف لـ Argo", "Escanear IP limpia para Argo", "Найти чистый IP для Argo", "为 Argo 扫描干净 IP")
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (cleanScan.running) {
                    TextButton(onClick = onStopScan) {
                        Text(tr("Stop scan", "توقف اسکن", "إيقاف الفحص", "Detener", "Остановить", "停止扫描"), color = ARGO_BAD, fontSize = 12.sp)
                    }
                }
                if (settings.cleanIp.isNotBlank()) {
                    OutlinedButton(onClick = { onUseIp("") }, shape = RoundedCornerShape(10.dp)) {
                        Text(tr("Clear Clean IP", "حذف آی‌پی تمیز", "إزالة IP النظيف", "Quitar IP limpia", "Сбросить IP", "清除干净 IP"), fontSize = 11.sp)
                    }
                }
            }

            if (cleanScan.running) {
                val animFrac by animateFloatAsState(
                    targetValue = if (cleanScan.total > 0) (cleanScan.done.toFloat() / cleanScan.total.toFloat()).coerceIn(0f, 1f) else 0f,
                    animationSpec = if (motion.isOff) snap() else tween(160, easing = MotionPolicy.EaseOutExpo),
                    label = "argoCleanFrac",
                )
                val phaseLabel = when (cleanScan.phase) {
                    "tls" -> tr("Stage 1: TLS handshake", "مرحله ۱: دست‌دهی TLS", "المرحلة 1: مصافحة TLS", "Paso 1: Handshake TLS", "Этап 1: TLS рукопожатие", "阶段 1：TLS 握手")
                    "auth" -> tr("Stage 2: Argo handshake", "مرحله ۲: دست‌دهی آرگو", "المرحلة 2: مصافحة Argo", "Paso 2: Handshake Argo", "Этап 2: рукопожатие Argo", "阶段 2：Argo 握手")
                    else -> tr("Stage 3: 256 KB real download", "مرحله ۳: دانلود واقعی ۲۵۶ کیلوبایت", "المرحلة 3: تنزيل 256 كيلوبايت", "Paso 3: Descarga real 256 KB", "Этап 3: загрузка 256 КБ", "阶段 3：256 KB 真实下载")
                }
                LinearProgressIndicator(
                    progress = { animFrac },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = ARGO_ACCENT,
                )
                Text(
                    text = "$phaseLabel · ${cleanScan.done} / ${cleanScan.total}",
                    fontSize = 11.sp,
                    color = palette.textSecondary,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("Auto-apply fastest IP", "بهترین را خودکار بگذار", "تطبيق الأسرع تلقائياً", "Aplicar mejor IP automático", "Автовыбор лучшего IP", "自动使用最优 IP"), fontSize = 12.sp, color = palette.textPrimary)
                Switch(
                    checked = settings.autoCleanIp,
                    onCheckedChange = onToggleAuto,
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = ARGO_ACCENT),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = manualIp,
                    onValueChange = onManualIpChange,
                    singleLine = true,
                    placeholder = { Text(tr("Manual IP, e.g. 104.16.12.34", "آی‌پی دستی مثلاً 104.16.12.34", "IP يدوي مثل 104.16.12.34", "IP manual, ej. 104.16.12.34", "Ручной IP, напр. 104.16.12.34", "手动 IP，例如 104.16.12.34"), fontSize = 12.sp) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                )
                OutlinedButton(
                    onClick = { onUseIp(manualIp.trim()) },
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(tr("Save", "ذخیره", "حفظ", "Guardar", "Сохранить", "保存"), fontSize = 12.sp)
                }
            }

            if (cleanScan.note.isNotBlank() || settings.cleanScanNote.isNotBlank()) {
                Text(
                    text = cleanScan.note.ifBlank { settings.cleanScanNote },
                    fontSize = 11.sp,
                    color = ARGO_WARN,
                )
            }

            val ips = if (cleanScan.found.isNotEmpty()) cleanScan.found else settings.cleanIps
            if (ips.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        tr(
                            en = "${ips.size} healthy IP(s)",
                            fa = "${ips.size} آی‌پی سالم",
                            ar = "${ips.size} عنوان سليم",
                            es = "${ips.size} IPs saludables",
                            ru = "${ips.size} рабочих IP",
                            zh = "${ips.size} 个可用 IP",
                        ),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ARGO_ACCENT,
                    )
                    TextButton(onClick = onRetestCut) {
                        Text(tr("Retest with this IP", "سنجش دوباره با این آی‌پی", "إعادة الفحص بهذا الـ IP", "Reprobar con esta IP", "Повторить с этим IP", "使用此 IP 重测"), fontSize = 11.sp)
                    }
                }
                val inUseLbl = tr("In use", "در حال استفاده", "قيد الاستخدام", "En uso", "Активен", "使用中")
                val useLbl = tr("Use", "استفاده", "استخدام", "Usar", "Использовать", "使用")
                ips.take(10).forEach { entry ->
                    val inUse = entry.ip == settings.cleanIp
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (inUse) ARGO_ACCENT.copy(alpha = 0.14f) else palette.hairline.copy(alpha = 0.16f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = entry.ip + if (entry.ip.contains(':')) " (IPv6)" else " (IPv4)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                            )
                            Text(
                                text = "TLS ${entry.tlsMs}ms · Argo ${entry.authMs}ms · ${entry.kbps} KB/s",
                                fontSize = 11.sp,
                                color = palette.textSecondary,
                            )
                        }
                        TextButton(onClick = { onUseIp(if (inUse) "" else entry.ip) }) {
                            Text(if (inUse) inUseLbl else useLbl, fontSize = 11.sp, color = ARGO_ACCENT)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArgoManualPoolCard(
    manualPairs: List<Pair<VpnProfile, ArgoProfile>>,
    results: Map<String, dev.valid7996.narcicgeteway.domain.argo.ArgoProbeResult>,
    cardColor: Color,
    palette: NaturalPalette,
    motion: MotionPolicy,
    jobRunning: Boolean,
    onTestAllManual: () -> Unit,
    onTestOne: (ArgoProfile) -> Unit,
    onDeleteOne: (VpnProfile) -> Unit,
    onConnect: (VpnProfile) -> Unit,
    onGoAdd: (() -> Unit)?,
) {
    val sorted = remember(manualPairs, results) {
        manualPairs.sortedWith(
            compareByDescending<Pair<VpnProfile, ArgoProfile>> { results[it.second.endpointId]?.ok == true }
                .thenBy { results[it.second.endpointId]?.let { r -> if (r.ok && r.ms > 0L) r.ms else Long.MAX_VALUE } ?: Long.MAX_VALUE }
                .thenByDescending { it.second.seen },
        )
    }

    Surface(
        color = cardColor,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, ARGO_ACCENT.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = tr(
                            en = "My Bridges & Falcons (${manualPairs.size})",
                            fa = "پل‌ها و فالکن‌های شخصی (${manualPairs.size})",
                            ar = "الجسور وفالكون الخاصة بي (${manualPairs.size})",
                            es = "Mis puentes y falcons (${manualPairs.size})",
                            ru = "Мои мосты и Falcons (${manualPairs.size})",
                            zh = "我的网桥与 Falcon (${manualPairs.size})",
                        ),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = tr(
                            en = "Kept separate from public and scraped servers",
                            fa = "جدا از سرورهای عمومی و استخراج‌شده",
                            ar = "منفصلة عن الخوادم العامة والمستخرجة",
                            es = "Separados de los servidores públicos",
                            ru = "Отдельно от публичных и собранных серверов",
                            zh = "与公共和抓取服务器分开存放",
                        ),
                        fontSize = 11.sp,
                        color = palette.textSecondary,
                    )
                }
                if (manualPairs.isNotEmpty()) {
                    OutlinedButton(
                        enabled = !jobRunning,
                        onClick = onTestAllManual,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(tr("Test mine", "سنجش شخصی‌ها", "فحص الخاصة", "Probar míos", "Проверить мои", "测试我的"), fontSize = 11.sp)
                    }
                }
            }

            if (sorted.isEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = tr(
                            en = "You haven't added any manual bridges or falcons yet.",
                            fa = "هنوز پل یا فالکن دستی اضافه نکرده‌اید.",
                            ar = "لم تضف أي جسور أو فالكون يدوياً بعد.",
                            es = "Aún no has añadido ningún puente o falcon manual.",
                            ru = "Вы ещё не добавили ручных мостов или Falcons.",
                            zh = "尚未添加手动网桥或 Falcon。",
                        ),
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                    )
                    if (onGoAdd != null) {
                        OutlinedButton(onClick = onGoAdd, shape = RoundedCornerShape(10.dp)) {
                            Text(tr("Add bridge or falcon", "افزودن پل یا فالکن شخصی", "إضافة جسر أو فالكون", "Añadir puente o falcon", "Добавить мост или Falcon", "添加网桥或 Falcon"), fontSize = 12.sp)
                        }
                    }
                }
            } else {
                val bridgeBadge = tr("Manual Bridge", "پل دستی", "جسر يدوي", "Puente manual", "Ручной мост", "手动网桥")
                val falconBadge = tr("Manual Falcon", "فالکن شخصی", "فالكون خاص", "Falcon personal", "Свой Falcon", "自建 Falcon")
                val stalledTxt = tr("Stalled mid-download", "وسط دانلود قطع شد", "انقطع أثناء التنزيل", "Cortado al descargar", "Обрыв загрузки", "下载中断")
                val noRespTxt = tr("No response", "جواب نداد", "لا استجابة", "Sin respuesta", "Нет ответа", "无响应")
                val readyTxt = tr("Ready to test", "آماده سنجش", "جاهز للفحص", "Listo para probar", "Готов к проверке", "待测试")
                val testBtn = tr("Test", "سنجش", "فحص", "Probar", "Тест", "测试")
                val delBtn = tr("Delete", "حذف", "حذف", "Eliminar", "Удалить", "删除")
                sorted.forEach { (vp, ep) ->
                    val r = results[ep.endpointId]
                    val cc = r?.cc?.takeIf { it.isNotBlank() } ?: ep.cc0
                    val flag = flagForCountry(cc)
                    val kindBadge = if (ep.kind == ArgoProfile.KIND_BRIDGE) bridgeBadge else falconBadge
                    val sub = when {
                        r != null && r.ok -> "${r.ms} ms · $kindBadge" + (if (cc.isNotBlank()) " · $cc" else "")
                        r != null && r.frozen -> "$stalledTxt · $kindBadge"
                        r != null -> (r.error.ifBlank { noRespTxt }) + " · $kindBadge"
                        else -> "$readyTxt · $kindBadge"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.hairline.copy(alpha = 0.16f))
                            .tactilePressClick(motion) { onConnect(vp) }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        r?.ok == true -> ARGO_ACCENT
                                        r?.frozen == true -> ARGO_WARN
                                        r != null -> ARGO_BAD
                                        else -> palette.textSecondary.copy(alpha = 0.4f)
                                    },
                                ),
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "$flag ${ep.displayName}".trim(),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = sub,
                                fontSize = 11.sp,
                                color = if (r?.ok == true) ARGO_ACCENT else if (r?.frozen == true) ARGO_WARN else palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(onClick = { onTestOne(ep) }) {
                            Text(testBtn, fontSize = 11.sp)
                        }
                        TextButton(onClick = { onDeleteOne(vp) }) {
                            Text(delBtn, fontSize = 11.sp, color = ARGO_BAD)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArgoAddAndFalconCard(
    settings: dev.valid7996.narcicgeteway.domain.argo.ArgoSettings,
    cardColor: Color,
    palette: NaturalPalette,
    motion: MotionPolicy,
    inputText: String,
    onInputTextChange: (String) -> Unit,
    importing: Boolean,
    onPaste: () -> Unit,
    onImport: (connectAfter: Boolean) -> Unit,
    onCopyOriginIp: (String) -> Unit,
) {
    val inspected = remember(inputText) {
        if (inputText.isBlank()) null else ArgoRuntime.inspectCustomTextAction?.invoke(inputText)
    }
    val origins = remember(settings.falconOrigins) {
        settings.falconOrigins.ifEmpty { ArgoBuiltInServers.bundledSnapshot.falconOrigins }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, palette.hairline, RoundedCornerShape(14.dp)),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(tr("Your Bridge or Falcon", "پل یا فالکن خودتان", "جسرك أو Falcon الخاص بك", "Tu puente o Falcon", "Ваш мост или Falcon", "自定义网桥或 Falcon"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                Text(
                    text = tr(
                        en = "Paste a bridge block (BEGIN ARGO VPN BRIDGE BLOCK) or Falcon domain(s), one per line:",
                        fa = "بلاک پل (BEGIN ARGO VPN BRIDGE BLOCK) یا دامنهٔ فالکن (هر کدام در یک خط) را وارد کنید:",
                        ar = "أدخل كتلة الجسر (BEGIN ARGO VPN BRIDGE BLOCK) أو نطاق Falcon (واحداً في كل سطر):",
                        es = "Pega un bloque de puente (BEGIN ARGO VPN BRIDGE BLOCK) o dominio(s) Falcon, uno por línea:",
                        ru = "Вставьте блок моста (BEGIN ARGO VPN BRIDGE BLOCK) или домен Falcon (по одному в строке):",
                        zh = "输入网桥块 (BEGIN ARGO VPN BRIDGE BLOCK) 或 Falcon 域名（每行一个）：",
                    ),
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                )
                OutlinedTextField(
                    value = inputText,
                    onValueChange = onInputTextChange,
                    minLines = 3,
                    maxLines = 6,
                    placeholder = {
                        Text(
                            "-----BEGIN ARGO VPN BRIDGE BLOCK-----\neJ...\n-----END ARGO VPN BRIDGE BLOCK-----\n\nfalcon.example.com",
                            fontSize = 11.sp,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                )

                inspected?.let { prev ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (prev.items.isEmpty()) {
                            Text(
                                text = tr(
                                    en = "No Argo bridge block or Falcon domain detected in this text.",
                                    fa = "در این متن نه بلاک پل آرگو پیدا شد و نه دامنهٔ فالکن.",
                                    ar = "لم يُعثر على كتلة جسر Argo أو نطاق Falcon في هذا النص.",
                                    es = "No se encontró ningún bloque de puente Argo ni dominio Falcon.",
                                    ru = "Блок моста Argo или домен Falcon не обнаружены.",
                                    zh = "未在此文本中检测到 Argo 网桥块或 Falcon 域名。",
                                ),
                                fontSize = 11.sp,
                                color = ARGO_WARN,
                            )
                        } else {
                            val bWord = tr("Bridge", "پل", "جسر", "Puente", "Мост", "网桥")
                            val fWord = tr("Falcon", "فالکن", "فالكون", "Falcon", "Falcon", "Falcon")
                            prev.items.take(5).forEach { it ->
                                Text(
                                    text = "${if (it.kind == ArgoProfile.KIND_BRIDGE) bWord else fWord} · ${it.host} — ${it.note}",
                                    fontSize = 11.sp,
                                    color = if (it.sigOk) ARGO_ACCENT else ARGO_BAD,
                                )
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPaste, shape = RoundedCornerShape(10.dp)) {
                        Text(tr("Paste", "چسباندن", "لصق", "Pegar", "Вставить", "粘贴"), fontSize = 12.sp)
                    }
                    Button(
                        enabled = !importing,
                        onClick = { onImport(false) },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ARGO_ACCENT, contentColor = Color(0xFF06281E)),
                    ) {
                        Text(tr("Add to list", "افزودن به فهرست", "إضافة إلى القائمة", "Añadir a la lista", "Добавить в список", "添加到列表"), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        enabled = !importing,
                        onClick = { onImport(true) },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(tr("Add & Connect", "افزودن و اتصال", "إضافة واتصال", "Añadir y conectar", "Добавить и подключиться", "添加并连接"), fontSize = 12.sp)
                    }
                }
            }
        }

        // Personal Falcon Builder guide & live origin IPs
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, palette.hairline, RoundedCornerShape(14.dp)),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(tr("Create personal Falcon (official Argo method)", "ساخت فالکن شخصی (روش رسمی آرگو)", "إنشاء Falcon خاص (طريقة Argo الرسمية)", "Crear Falcon personal (método oficial)", "Свой Falcon (официальный метод Argo)", "创建私人 Falcon（Argo 官方方法）"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                Text(
                    text = tr(
                        en = "1) Add a domain to Cloudflare.\n2) Create an A record to one of the official origin IPs below with Proxied (orange cloud) ON.\n3) Set Cloudflare SSL/TLS mode to Full.\n4) Enter that domain above.",
                        fa = "۱) دامنه‌ای را روی کلادفلر بگذارید.\n۲) رکورد A بسازید به یکی از آی‌پی‌های رسمی زیر با «Proxied» (ابر نارنجی) روشن.\n۳) در کلادفلر SSL/TLS را روی Full بگذارید.\n۴) همان دامنه را بالا وارد کنید.",
                        ar = "1) أضف نطاقاً على Cloudflare.\n2) أنشئ سجل A يشير إلى أحد عناوين الأصل أدناه مع تفعيل Proxied.\n3) اضبط SSL/TLS على Full.\n4) أدخل النطاق أعلاه.",
                        es = "1) Pon un dominio en Cloudflare.\n2) Crea un registro A hacia una IP oficial de abajo con Proxied activado.\n3) Configura SSL/TLS en Full.\n4) Introduce el dominio arriba.",
                        ru = "1) Добавьте домен в Cloudflare.\n2) Создайте A-запись на один из официальных IP ниже с включённым Proxied.\n3) Установите SSL/TLS в Full.\n4) Введите домен выше.",
                        zh = "1) 将域名托管到 Cloudflare。\n2) 添加指向下方官方源站 IP 的 A 记录并开启 Proxied。\n3) 将 SSL/TLS 模式设为 Full。\n4) 在上方输入该域名。",
                    ),
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    lineHeight = 18.sp,
                )
                Text(
                    tr(
                        en = "${origins.size} official Falcon origin servers (tap to copy IP):",
                        fa = "${origins.size} سرور فالکن رسمی (ضربه برای کپی IP):",
                        ar = "${origins.size} خادم Falcon رسمي (انقر لنسخ IP):",
                        es = "${origins.size} servidores Falcon oficiales (toca para copiar IP):",
                        ru = "${origins.size} официальных серверов Falcon (нажмите, чтобы скопировать IP):",
                        zh = "${origins.size} 台官方 Falcon 源站（点击复制 IP）：",
                    ),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                )
                val loadLbl = tr("Load", "بار", "الحمل", "Carga", "Нагрузка", "负载")
                origins.sortedBy { it.load }.take(10).forEach { orig ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(palette.hairline.copy(alpha = 0.16f))
                            .tactilePressClick(motion) { onCopyOriginIp(orig.ip) }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${flagForCountry(orig.cc)} ${orig.ip} (${orig.cc})", fontSize = 12.sp, color = palette.textPrimary)
                        Text("$loadLbl ${orig.load}", fontSize = 11.sp, color = ARGO_ACCENT)
                    }
                }
            }
        }
    }
}

@Composable
private fun ArgoSourcesAndLogCard(
    cardColor: Color,
    palette: NaturalPalette,
    motion: MotionPolicy,
    sourceInput: String,
    onSourceInputChange: (String) -> Unit,
    events: List<String>,
    jobRunning: Boolean,
    onAddSource: () -> Unit,
    onFetchOne: (String) -> Unit,
    onToggleSource: (String, Boolean) -> Unit,
    onRemoveSource: (String) -> Unit,
) {
    val sources = ArgoRuntime.effectiveSources(ArgoRuntime.settings.collectAsState().value)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, palette.hairline, RoundedCornerShape(14.dp)),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(tr("Official, Telegram & GitHub sources", "منابع رسمی، تلگرام و گیت‌هاب", "المصادر الرسمية وتيليجرام و GitHub", "Fuentes oficiales, Telegram y GitHub", "Официальные, Telegram и GitHub источники", "官方、Telegram 与 GitHub 来源"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                Text(
                    text = tr(
                        en = "If Telegram or GitHub is blocked on your network, connect any engine (or Argo itself) first; refresh traffic automatically routes through it.",
                        fa = "اگر تلگرام یا گیت‌هاب روی اینترنت شما فیلتر است، یکی از موتورهای برنامه (یا خود آرگو) را وصل کنید؛ دریافت خودکار از داخل آن عبور می‌کند.",
                        ar = "إذا كان تيليجرام أو GitHub محجوباً على شبكتك، اتصل بأي محرك (أو Argo) أولاً ليمر الجلب التلقائي عبره.",
                        es = "Si Telegram o GitHub está bloqueado en tu red, conecta cualquier motor (o Argo) primero para descargar a través de él.",
                        ru = "Если Telegram или GitHub заблокированы, сначала подключите любой движок (или Argo); обновление пойдёт через него.",
                        zh = "如果当前网络屏蔽了 Telegram 或 GitHub，请先连接任意引擎（或 Argo）；刷新时将自动经其拉取。",
                    ),
                    fontSize = 11.sp,
                    color = palette.textSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = sourceInput,
                        onValueChange = onSourceInputChange,
                        singleLine = true,
                        placeholder = { Text(tr("@channel or GitHub / file URL", "@channel یا لینک گیت‌هاب / فایل", "@channel أو رابط GitHub / ملف", "@channel o enlace de GitHub / archivo", "@channel или ссылка GitHub / файл", "@channel 或 GitHub / 文件链接"), fontSize = 12.sp) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                    )
                    Button(
                        enabled = !jobRunning && sourceInput.isNotBlank(),
                        onClick = onAddSource,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ARGO_ACCENT, contentColor = Color(0xFF06281E)),
                    ) {
                        Text(tr("Add & Fetch", "افزودن و دریافت", "إضافة وجلب", "Añadir y obtener", "Добавить и загрузить", "添加并获取"), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                val builtInTag = tr("Built-in", "همراه برنامه", "مدمج", "Integrado", "Встроенный", "内置")
                val userAddedTag = tr("User-added", "افزودهٔ شما", "مضاف يدوياً", "Añadido", "Добавлено вами", "用户添加")
                val foundWord = tr("items", "مورد", "عنصر", "elementos", "шт.", "项")
                val fetchLbl = tr("Fetch", "دریافت", "جلب", "Obtener", "Загрузить", "获取")
                val delLbl = tr("Delete", "حذف", "حذف", "Eliminar", "Удалить", "删除")
                sources.forEach { src ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.hairline.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = src.label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                            )
                            val sub = buildString {
                                append(if (src.builtin) builtInTag else userAddedTag)
                                if (src.lastFound > 0) append(" · ${src.lastFound} $foundWord")
                                if (src.lastError.isNotBlank()) append(" · ${src.lastError}")
                            }
                            Text(
                                text = sub,
                                fontSize = 11.sp,
                                color = if (src.lastError.isNotBlank()) ARGO_WARN else palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(enabled = !jobRunning, onClick = { onFetchOne(src.id) }) {
                            Text(fetchLbl, fontSize = 11.sp)
                        }
                        if (!src.builtin) {
                            TextButton(onClick = { onRemoveSource(src.id) }) {
                                Text(delLbl, fontSize = 11.sp, color = ARGO_BAD)
                            }
                        }
                        Switch(
                            checked = src.enabled,
                            onCheckedChange = { onToggleSource(src.id, it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = ARGO_ACCENT),
                        )
                    }
                }
            }
        }

        if (events.isNotEmpty()) {
            Surface(
                color = cardColor,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, palette.hairline, RoundedCornerShape(14.dp)),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(tr("Argo event log", "رویدادهای آرگو", "سجل أحداث Argo", "Registro de Argo", "Журнал событий Argo", "Argo 事件日志"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    events.take(15).forEach { line ->
                        Text(line, fontSize = 11.sp, color = palette.textSecondary)
                    }
                }
            }
        }
    }
}

private fun flagForCountry(code: String): String {
    val clean = code.trim().uppercase()
    if (clean.length != 2 || clean.any { it !in 'A'..'Z' }) return ""
    val cp1 = 0x1F1E6 + (clean[0].code - 'A'.code)
    val cp2 = 0x1F1E6 + (clean[1].code - 'A'.code)
    return buildString(4) {
        append((0xD800 + ((cp1 - 0x10000) ushr 10)).toChar())
        append((0xDC00 + ((cp1 - 0x10000) and 0x3FF)).toChar())
        append((0xD800 + ((cp2 - 0x10000) ushr 10)).toChar())
        append((0xDC00 + ((cp2 - 0x10000) and 0x3FF)).toChar())
    }
}
