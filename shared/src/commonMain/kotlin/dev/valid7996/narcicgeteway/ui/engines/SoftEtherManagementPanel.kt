package dev.valid7996.narcicgeteway.ui.engines

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.domain.softether.SoftEtherBuiltInServers
import dev.valid7996.narcicgeteway.domain.softether.SoftEtherProbeResult
import dev.valid7996.narcicgeteway.domain.softether.SoftEtherRuntime
import dev.valid7996.narcicgeteway.domain.softether.VpnGateListSource
import dev.valid7996.narcicgeteway.domain.softether.VpnGatePoolEntry
import dev.valid7996.narcicgeteway.domain.softether.VpnGateServer
import dev.valid7996.narcicgeteway.domain.softether.VpnGateSweepKind
import dev.valid7996.narcicgeteway.platform.currentTimeMillis
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.ic_bolt
import dev.valid7996.narcicgeteway.shared.resources.ic_check
import dev.valid7996.narcicgeteway.shared.resources.ic_close
import dev.valid7996.narcicgeteway.shared.resources.ic_search
import dev.valid7996.narcicgeteway.shared.resources.ic_sync
import dev.valid7996.narcicgeteway.ui.components.FlagBadge
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.MotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

internal val SOFTETHER_ACCENT = Color(0xFF5E5CE6)
private const val DEFAULT_VPNGATE_SOURCE_URL = "http://www.vpngate.net/api/iphone/"

internal enum class SoftEtherScope {
    MY_LIST,
    ARCHIVE,
}

internal enum class SoftEtherSort {
    TESTED,
    OFFICIAL,
    PING,
    SCORE,
    SPEED,
    SESSIONS,
    COUNTRY,
}

@Stable
internal class SoftEtherFilterState {
    var scope by mutableStateOf(SoftEtherScope.MY_LIST)
    var sort by mutableStateOf(SoftEtherSort.TESTED)
    var selectedCountry by mutableStateOf<String?>(null)
    var searchQuery by mutableStateOf("")
    var showSourceEditor by mutableStateOf(false)
    var probingHost by mutableStateOf<String?>(null)
}

@Composable
internal fun rememberSoftEtherFilterState(): SoftEtherFilterState =
    remember { SoftEtherFilterState() }

internal fun softEtherVisibleServers(
    scope: SoftEtherScope,
    sort: SoftEtherSort,
    selectedCountry: String?,
    searchQuery: String,
    liveServers: List<VpnGateServer>,
    pool: Map<String, VpnGatePoolEntry>,
    kept: Set<String>,
    hidden: Set<String>,
    pings: Map<String, Int>,
    handshakes: Map<String, SoftEtherProbeResult>,
): List<VpnGateServer> {
    val base: List<VpnGateServer> = when (scope) {
        SoftEtherScope.MY_LIST -> {
            val keptServers = kept.mapNotNull { pool[it]?.server }
            (liveServers + keptServers)
                .distinctBy { it.hostName }
                .filter { it.hostName !in hidden }
        }
        SoftEtherScope.ARCHIVE -> {
            val liveByHost = liveServers.associateBy { it.hostName }
            pool.values
                .map { entry -> liveByHost[entry.server.hostName] ?: entry.server }
                .ifEmpty { liveServers }
                .filter { it.hostName !in hidden }
        }
    }

    val byCountry = if (selectedCountry.isNullOrBlank()) {
        base
    } else {
        base.filter { it.countryShort.equals(selectedCountry, ignoreCase = true) }
    }

    val q = searchQuery.trim().lowercase()
    val filtered = if (q.isEmpty()) {
        byCountry
    } else {
        byCountry.filter { s ->
            s.hostName.lowercase().contains(q) ||
                s.ip.lowercase().contains(q) ||
                s.countryLong.lowercase().contains(q) ||
                s.countryShort.lowercase().contains(q) ||
                s.operator.lowercase().contains(q)
        }
    }

    fun effectivePing(s: VpnGateServer): Int {
        val hs = handshakes[s.hostName]
        if (hs is SoftEtherProbeResult.Ok) return hs.ms
        val tcp = pings[s.hostName]
        if (tcp != null && tcp > 0) return tcp
        return Int.MAX_VALUE
    }

    return when (sort) {
        SoftEtherSort.TESTED -> filtered.sortedWith(
            compareBy<VpnGateServer>(
                { SoftEtherRuntime.handshakeRank(handshakes[it.hostName]) },
                { effectivePing(it) },
                { if (it.isOfficialRelay) 0 else 1 },
                { -it.score },
            ),
        )
        SoftEtherSort.OFFICIAL -> filtered.sortedWith(
            compareBy<VpnGateServer>(
                { if (it.isOfficialRelay) 0 else 1 },
                { SoftEtherRuntime.handshakeRank(handshakes[it.hostName]) },
                { effectivePing(it) },
                { -it.score },
            ),
        )
        SoftEtherSort.PING -> filtered.sortedWith(
            compareBy<VpnGateServer>(
                { effectivePing(it) },
                { SoftEtherRuntime.handshakeRank(handshakes[it.hostName]) },
                { -it.score },
            ),
        )
        SoftEtherSort.SCORE -> filtered.sortedByDescending { it.score }
        SoftEtherSort.SPEED -> filtered.sortedByDescending { it.speedBps }
        SoftEtherSort.SESSIONS -> filtered.sortedByDescending { it.numSessions }
        SoftEtherSort.COUNTRY -> filtered.sortedWith(
            compareBy<VpnGateServer>(
                { it.countryLong.ifEmpty { it.countryShort }.lowercase() },
                { -it.score },
            ),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SoftEtherManagementPanel(
    repository: ConfigRepository,
    filterState: SoftEtherFilterState,
    cardColor: Color,
    palette: NaturalPalette,
    onToast: (String) -> Unit,
) {
    val platform = LocalPlatform.current
    val motion = LocalMotionPolicy.current
    val uiScope = rememberCoroutineScope()

    val servers by SoftEtherRuntime.servers.collectAsStateWithLifecycle()
    val pool by SoftEtherRuntime.pool.collectAsStateWithLifecycle()
    val kept by SoftEtherRuntime.kept.collectAsStateWithLifecycle()
    val hidden by SoftEtherRuntime.hidden.collectAsStateWithLifecycle()
    val pings by SoftEtherRuntime.pings.collectAsStateWithLifecycle()
    val handshakes by SoftEtherRuntime.handshakes.collectAsStateWithLifecycle()
    val sweep by SoftEtherRuntime.sweep.collectAsStateWithLifecycle()
    val loading by SoftEtherRuntime.loading.collectAsStateWithLifecycle()
    val error by SoftEtherRuntime.error.collectAsStateWithLifecycle()
    val source by SoftEtherRuntime.source.collectAsStateWithLifecycle()
    val fetchedAt by SoftEtherRuntime.fetchedAt.collectAsStateWithLifecycle()
    val lastRoute by SoftEtherRuntime.lastRoute.collectAsStateWithLifecycle()
    val newlyDiscovered by SoftEtherRuntime.newlyDiscovered.collectAsStateWithLifecycle()
    val udpAccel by SoftEtherRuntime.udpAcceleration.collectAsStateWithLifecycle()
    val udpChannelActive by SoftEtherRuntime.udpChannelActive.collectAsStateWithLifecycle()
    val customSourceUrl by SoftEtherRuntime.customSourceUrl.collectAsStateWithLifecycle()
    val vpnStatus by VpnManager.status.collectAsStateWithLifecycle()

    var sourceUrlDraft by remember(customSourceUrl) { mutableStateOf(customSourceUrl) }

    LaunchedEffect(Unit) {
        SoftEtherRuntime.ensureLoaded()
        val myList = SoftEtherRuntime.currentMyList()
        if (myList.isNotEmpty()) {
            repository.syncSoftEtherServers(myList, SoftEtherRuntime.fetchedAt.value)
        } else {
            repository.ensureBuiltInSoftEtherServers()
        }
    }

    val visibleServers = remember(
        filterState.scope,
        filterState.sort,
        filterState.selectedCountry,
        filterState.searchQuery,
        servers,
        pool,
        kept,
        hidden,
        pings,
        handshakes,
    ) {
        softEtherVisibleServers(
            scope = filterState.scope,
            sort = filterState.sort,
            selectedCountry = filterState.selectedCountry,
            searchQuery = filterState.searchQuery,
            liveServers = servers,
            pool = pool,
            kept = kept,
            hidden = hidden,
            pings = pings,
            handshakes = handshakes,
        )
    }

    val myListCount = remember(servers, pool, kept, hidden) {
        val keptHosts = kept.mapNotNull { pool[it]?.server }
        (servers + keptHosts).distinctBy { it.hostName }.count { it.hostName !in hidden }
    }
    val archiveCount = remember(servers, pool, hidden) {
        pool.values.count { it.server.hostName !in hidden }.takeIf { it > 0 }
            ?: servers.count { it.hostName !in hidden }
    }

    val failedHosts = remember(visibleServers, handshakes, pings) {
        visibleServers.mapNotNull { s ->
            val hs = handshakes[s.hostName]
            val tcp = pings[s.hostName]
            when {
                hs is SoftEtherProbeResult.Failed -> s.hostName
                hs == null && tcp != null && tcp < 0 -> s.hostName
                else -> null
            }
        }
    }

    val scopePool = remember(filterState.scope, servers, pool, kept, hidden) {
        when (filterState.scope) {
            SoftEtherScope.MY_LIST -> {
                val keptHosts = kept.mapNotNull { pool[it]?.server }
                (servers + keptHosts).distinctBy { it.hostName }.filter { it.hostName !in hidden }
            }
            SoftEtherScope.ARCHIVE -> {
                pool.values.map { it.server }.ifEmpty { servers }.filter { it.hostName !in hidden }
            }
        }
    }

    val topCountries = remember(scopePool) {
        scopePool.groupBy { it.countryShort.uppercase().ifBlank { "XX" } }
            .entries
            .map { (code, list) ->
                val label = list.firstOrNull()?.countryLong?.takeIf { it.isNotBlank() } ?: code
                Triple(code, label, list.size)
            }
            .sortedByDescending { it.third }
            .take(10)
    }

    val busyTunnel = vpnStatus.state.isActive ||
        vpnStatus.state == ConnectionState.Connecting ||
        vpnStatus.state == ConnectionState.Reconnecting

    val (ageText, isStale) = remember(fetchedAt) { formatAgeBadge(fetchedAt, currentTimeMillis()) }

    fun syncRepoFromRuntime() {
        val list = SoftEtherRuntime.currentMyList()
        if (list.isNotEmpty()) {
            repository.syncSoftEtherServers(list, SoftEtherRuntime.fetchedAt.value)
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. Source status + customizable API endpoint + refresh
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
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val (srcLabel, srcColor) = when (source) {
                            VpnGateListSource.LIVE -> tr("Live", "زنده", "مباشر", "En vivo", "Онлайн", "实时") to palette.accent
                            VpnGateListSource.CACHE -> tr("Cache", "کش", "مخبأة", "Caché", "Кэш", "缓存") to SOFTETHER_ACCENT
                            VpnGateListSource.BUNDLED, null -> tr("Bundled", "آفلاین", "مدمجة", "Incluida", "Встроенный", "内置") to palette.warning
                        }
                        SoftEtherPill(text = srcLabel, color = srcColor)
                        SoftEtherPill(
                            text = ageText,
                            color = if (isStale) palette.warning else palette.textSecondary,
                        )
                        if (newlyDiscovered > 0) {
                            SoftEtherPill(
                                text = "+$newlyDiscovered",
                                color = palette.accent,
                            )
                        }
                    }
                    Text(
                        text = "$myListCount / $archiveCount",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textSecondary,
                    )
                }

                if (!lastRoute.isNullOrBlank() || !error.isNullOrBlank()) {
                    val hasErr = !error.isNullOrBlank()
                    Text(
                        text = if (hasErr) {
                            error.orEmpty()
                        } else {
                            tr(
                                en = "Route: ${lastRoute.orEmpty()}",
                                fa = "مسیر دریافت: ${lastRoute.orEmpty()}",
                                ar = "المسار: ${lastRoute.orEmpty()}",
                                es = "Ruta: ${lastRoute.orEmpty()}",
                                ru = "Маршрут: ${lastRoute.orEmpty()}",
                                zh = "路线：${lastRoute.orEmpty()}",
                            )
                        },
                        fontSize = 11.5.sp,
                        color = if (hasErr) palette.warning else palette.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        enabled = !loading,
                        onClick = {
                            if (!loading) {
                                uiScope.launch(Dispatchers.IO) {
                                    SoftEtherRuntime.refresh(force = true)
                                        .onSuccess { count ->
                                            syncRepoFromRuntime()
                                            val msg = trRuntime(
                                                en = "Updated $count VPN Gate servers",
                                                fa = "$count سرور VPN Gate بروزرسانی شد",
                                                ar = "تم تحديث $count خادم VPN Gate",
                                                es = "Se actualizaron $count servidores VPN Gate",
                                                ru = "Обновлено серверов VPN Gate: $count",
                                                zh = "已更新 $count 台 VPN Gate 服务器",
                                            )
                                            onToast(msg)
                                            platform.toast(msg)
                                        }
                                        .onFailure { err ->
                                            syncRepoFromRuntime()
                                            val msg = err.message ?: trRuntime(
                                                en = "Failed to refresh VPN Gate list",
                                                fa = "بروزرسانی لیست VPN Gate ناموفق بود",
                                                ar = "فشل تحديث قائمة VPN Gate",
                                                es = "No se pudo actualizar la lista VPN Gate",
                                                ru = "Не удалось обновить список VPN Gate",
                                                zh = "刷新 VPN Gate 列表失败",
                                            )
                                            onToast(msg)
                                            platform.toast(msg)
                                        }
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SOFTETHER_ACCENT, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1.25f),
                    ) {
                        if (loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White,
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            text = tr("Update List", "بروزرسانی لیست", "تحديث القائمة", "Actualizar lista", "Обновить список", "更新列表"),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }

                    OutlinedButton(
                        onClick = { filterState.showSourceEditor = !filterState.showSourceEditor },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(0.95f),
                    ) {
                        Text(
                            text = if (filterState.showSourceEditor) {
                                tr("Close", "بستن", "إغلاق", "Cerrar", "Закрыть", "收起")
                            } else {
                                tr("Source URL", "منبع لیست", "رابط المصدر", "URL fuente", "Источник", "更新源")
                            },
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                    }
                }

                AnimatedVisibility(
                    visible = filterState.showSourceEditor,
                    enter = if (motion.isOff) fadeIn(snap()) else fadeIn(tween(160)) + expandVertically(tween(200, easing = MotionPolicy.EaseOutExpo)),
                    exit = if (motion.isOff) fadeOut(snap()) else fadeOut(tween(120)) + shrinkVertically(tween(160)),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HorizontalDivider(color = palette.hairline)
                        Text(
                            text = tr(
                                en = "Custom VPN Gate CSV API or mirror URL (leave blank for default + DoH + relays):",
                                fa = "آدرس دلخواه لیست CSV یا میرور (خالی بگذارید تا پیش‌فرض + DoH + رله‌ها استفاده شود):",
                                ar = "رابط CSV مخصص أو مرآة (اتركه فارغًا للمصدر الافتراضي و DoH والمرحلات):",
                                es = "URL de API CSV o espejo personalizado (vacío usa el predeterminado + DoH + relés):",
                                ru = "Свой URL CSV API или зеркала (пусто — по умолчанию + DoH + реле):",
                                zh = "自定义 VPN Gate CSV 接口或镜像 URL（留空使用默认源 + DoH + 中继）：",
                            ),
                            fontSize = 11.5.sp,
                            color = palette.textSecondary,
                        )
                        OutlinedTextField(
                            value = sourceUrlDraft,
                            onValueChange = { sourceUrlDraft = it },
                            singleLine = true,
                            placeholder = {
                                Text(
                                    DEFAULT_VPNGATE_SOURCE_URL,
                                    style = TextStyle(textDirection = TextDirection.Ltr),
                                    fontSize = 12.sp,
                                )
                            },
                            textStyle = TextStyle(textDirection = TextDirection.Ltr, fontSize = 13.sp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(
                                onClick = {
                                    sourceUrlDraft = ""
                                    SoftEtherRuntime.setCustomSourceUrl("")
                                    val msg = trRuntime(
                                        en = "Reset to default VPN Gate source",
                                        fa = "منبع به حالت پیش‌فرض بازگردانی شد",
                                        ar = "تمت إعادة تعيين المصدر إلى الافتراضي",
                                        es = "Fuente restablecida a la predeterminada",
                                        ru = "Источник сброшен на стандартный",
                                        zh = "已重置为默认 VPN Gate 源",
                                    )
                                    onToast(msg)
                                    platform.toast(msg)
                                },
                            ) {
                                Text(tr("Reset", "پیش‌فرض", "افتراضي", "Restablecer", "Сброс", "重置"), fontSize = 12.sp)
                            }
                            Button(
                                onClick = {
                                    SoftEtherRuntime.setCustomSourceUrl(sourceUrlDraft)
                                    val msg = trRuntime(
                                        en = "Source URL saved",
                                        fa = "آدرس منبع ذخیره شد",
                                        ar = "تم حفظ رابط المصدر",
                                        es = "URL de fuente guardada",
                                        ru = "URL источника сохранён",
                                        zh = "已保存源地址",
                                    )
                                    onToast(msg)
                                    platform.toast(msg)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = SOFTETHER_ACCENT, contentColor = Color.White),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text(tr("Save", "ذخیره", "حفظ", "Guardar", "Сохранить", "保存"), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // 2. Real 4-step SoftEther tester, TCP ping, sweep progress, delete/restore & UDP acceleration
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        enabled = sweep == null && visibleServers.isNotEmpty(),
                        onClick = {
                            uiScope.launch(Dispatchers.IO) {
                                SoftEtherRuntime.probeAll(visibleServers)
                                syncRepoFromRuntime()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccentColor()),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1.25f),
                    ) {
                        Text(
                            text = tr(
                                en = "Real SoftEther Test",
                                fa = "تست واقعی SoftEther",
                                ar = "اختبار SoftEther الحقيقي",
                                es = "Prueba real SoftEther",
                                ru = "Реальный тест SoftEther",
                                zh = "真实 SoftEther 握手测速",
                            ),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }

                    OutlinedButton(
                        enabled = sweep == null && visibleServers.isNotEmpty(),
                        onClick = {
                            uiScope.launch(Dispatchers.IO) {
                                SoftEtherRuntime.pingAll(visibleServers)
                                syncRepoFromRuntime()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(0.95f),
                    ) {
                        Text(
                            text = tr("TCP Ping", "پینگ TCP", "بينغ TCP", "Ping TCP", "TCP-пинг", "TCP 测速"),
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                    }
                }

                val activeSweep = sweep
                if (activeSweep != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = when (activeSweep.kind) {
                                    VpnGateSweepKind.PROBE -> tr(
                                        en = "Handshake test: ${activeSweep.done}/${activeSweep.total} (${activeSweep.percent}%)",
                                        fa = "تست هندشیک: ${activeSweep.done}/${activeSweep.total} (${activeSweep.percent}%)",
                                        ar = "فحص المصافحة: ${activeSweep.done}/${activeSweep.total} (${activeSweep.percent}%)",
                                        es = "Prueba handshake: ${activeSweep.done}/${activeSweep.total} (${activeSweep.percent}%)",
                                        ru = "Проверка рукопожатия: ${activeSweep.done}/${activeSweep.total} (${activeSweep.percent}%)",
                                        zh = "握手测试：${activeSweep.done}/${activeSweep.total} (${activeSweep.percent}%)",
                                    )
                                    VpnGateSweepKind.PING -> tr(
                                        en = "TCP ping: ${activeSweep.done}/${activeSweep.total} (${activeSweep.percent}%)",
                                        fa = "پینگ TCP: ${activeSweep.done}/${activeSweep.total} (${activeSweep.percent}%)",
                                        ar = "بينغ TCP: ${activeSweep.done}/${activeSweep.total} (${activeSweep.percent}%)",
                                        es = "Ping TCP: ${activeSweep.done}/${activeSweep.total} (${activeSweep.percent}%)",
                                        ru = "TCP-пинг: ${activeSweep.done}/${activeSweep.total} (${activeSweep.percent}%)",
                                        zh = "TCP 测速：${activeSweep.done}/${activeSweep.total} (${activeSweep.percent}%)",
                                    )
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                            )
                            Text(
                                text = tr("Cancel", "لغو", "إلغاء", "Cancelar", "Отмена", "取消"),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.danger,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { SoftEtherRuntime.cancelSweep() }
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                        LinearProgressIndicator(
                            progress = { activeSweep.fraction },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                            color = SOFTETHER_ACCENT,
                            trackColor = palette.cardSecondary,
                        )
                    }
                }

                if (failedHosts.isNotEmpty() || hidden.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (failedHosts.isNotEmpty()) {
                            SoftEtherActionChip(
                                text = tr(
                                    en = "Delete Failed (${failedHosts.size})",
                                    fa = "حذف ناموفق‌ها (${failedHosts.size})",
                                    ar = "حذف الفاشلة (${failedHosts.size})",
                                    es = "Eliminar fallidos (${failedHosts.size})",
                                    ru = "Удалить нерабочие (${failedHosts.size})",
                                    zh = "删除失败 (${failedHosts.size})",
                                ),
                                color = palette.danger,
                                onClick = {
                                    uiScope.launch(Dispatchers.IO) {
                                        SoftEtherRuntime.banAndPurge(failedHosts)
                                        syncRepoFromRuntime()
                                        val msg = trRuntime(
                                            en = "Removed ${failedHosts.size} failed server(s)",
                                            fa = "${failedHosts.size} سرور ناموفق حذف شد",
                                            ar = "تم حذف ${failedHosts.size} خادمًا فاشلًا",
                                            es = "Se eliminaron ${failedHosts.size} servidor(es) fallidos",
                                            ru = "Удалено нерабочих серверов: ${failedHosts.size}",
                                            zh = "已移除 ${failedHosts.size} 台失败服务器",
                                        )
                                        onToast(msg)
                                        platform.toast(msg)
                                    }
                                },
                            )
                        }
                        if (hidden.isNotEmpty()) {
                            SoftEtherActionChip(
                                text = tr(
                                    en = "Restore Deleted (${hidden.size})",
                                    fa = "بازگردانی حذف‌شده‌ها (${hidden.size})",
                                    ar = "استعادة المحذوفة (${hidden.size})",
                                    es = "Restaurar (${hidden.size})",
                                    ru = "Восстановить (${hidden.size})",
                                    zh = "恢复已隐藏 (${hidden.size})",
                                ),
                                color = SOFTETHER_ACCENT,
                                onClick = {
                                    SoftEtherRuntime.clearHidden()
                                    syncRepoFromRuntime()
                                },
                            )
                        }
                    }
                }

                HorizontalDivider(color = palette.hairline)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = tr(
                                    en = "UDP Acceleration",
                                    fa = "شتاب‌دهنده UDP",
                                    ar = "تسريع UDP",
                                    es = "Aceleración UDP",
                                    ru = "UDP-ускорение",
                                    zh = "UDP 加速",
                                ),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                            )
                            if (udpChannelActive) {
                                SoftEtherPill(
                                    text = tr("Active", "فعال", "نشط", "Activo", "Активно", "已启用"),
                                    color = palette.accent,
                                )
                            }
                        }
                        Text(
                            text = if (platform.isComputer) {
                                tr(
                                    en = "Desktop uses each server's OpenVPN profile (TCP/UDP); setting syncs to saved configs.",
                                    fa = "در دسکتاپ پروفایل OpenVPN سرور استفاده می‌شود؛ تغییر پس از قطع تونل اعمال می‌گردد.",
                                    ar = "يستخدم سطح المكتب ملف OpenVPN للخادم؛ يطبّق التغيير عند إيقاف النفق.",
                                    es = "Escritorio usa el perfil OpenVPN del servidor; el ajuste se sincroniza al desconectar.",
                                    ru = "На ПК используется профиль OpenVPN сервера; настройка применяется при отключении.",
                                    zh = "桌面端使用服务器内置 OpenVPN 配置；断开连接后可切换此设置。",
                                )
                            } else {
                                tr(
                                    en = "ChaCha20-Poly1305 UDP data channel over TLS tunnel (falls back to TCP automatically).",
                                    fa = "کانال دیتای UDP ChaCha20-Poly1305 برای سرعت بیشتر (در صورت بسته‌بودن به TCP برمی‌گردد).",
                                    ar = "قناة UDP ChaCha20-Poly1305 لسرعة أعلى مع تراجع تلقائي إلى TCP.",
                                    es = "Canal de datos UDP ChaCha20-Poly1305 con respaldo automático por TCP.",
                                    ru = "Канал данных UDP ChaCha20-Poly1305 с автооткатом на TCP.",
                                    zh = "ChaCha20-Poly1305 UDP 数据通道（受阻时自动回退到 TCP）。",
                                )
                            },
                            fontSize = 11.5.sp,
                            color = palette.textSecondary,
                            maxLines = 2,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    BlackdeySwitch(
                        checked = udpAccel,
                        onCheckedChange = { enabled ->
                            SoftEtherRuntime.setUdpAcceleration(enabled)
                            syncRepoFromRuntime()
                        },
                        enabled = !busyTunnel,
                        palette = palette,
                    )
                }
            }
        }

        // 3. Scope (My List / Archive), Sort, Country filter & Search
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SoftEtherChoicePill(
                        text = tr(
                            en = "My List ($myListCount)",
                            fa = "لیست من ($myListCount)",
                            ar = "قائمتي ($myListCount)",
                            es = "Mi lista ($myListCount)",
                            ru = "Мой список ($myListCount)",
                            zh = "我的列表 ($myListCount)",
                        ),
                        selected = filterState.scope == SoftEtherScope.MY_LIST,
                        accent = SOFTETHER_ACCENT,
                        palette = palette,
                        modifier = Modifier.weight(1f),
                        onClick = { filterState.scope = SoftEtherScope.MY_LIST },
                    )
                    SoftEtherChoicePill(
                        text = tr(
                            en = "Archive ($archiveCount)",
                            fa = "آرشیو ($archiveCount)",
                            ar = "الأرشيف ($archiveCount)",
                            es = "Archivo ($archiveCount)",
                            ru = "Архив ($archiveCount)",
                            zh = "归档库 ($archiveCount)",
                        ),
                        selected = filterState.scope == SoftEtherScope.ARCHIVE,
                        accent = SOFTETHER_ACCENT,
                        palette = palette,
                        modifier = Modifier.weight(1f),
                        onClick = { filterState.scope = SoftEtherScope.ARCHIVE },
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SoftEtherSort.entries.forEach { sortMode ->
                        SoftEtherFilterChip(
                            label = sortMode.localizedLabel(),
                            selected = filterState.sort == sortMode,
                            accent = SOFTETHER_ACCENT,
                            palette = palette,
                            onClick = { filterState.sort = sortMode },
                        )
                    }
                }

                if (topCountries.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SoftEtherFilterChip(
                            label = tr("All countries", "همه کشورها", "كل الدول", "Todos los países", "Все страны", "全部国家"),
                            selected = filterState.selectedCountry == null,
                            accent = palette.accent,
                            palette = palette,
                            onClick = { filterState.selectedCountry = null },
                        )
                        topCountries.forEach { (code, _, count) ->
                            val selected = filterState.selectedCountry.equals(code, ignoreCase = true)
                            SoftEtherFilterChip(
                                label = "$code ($count)",
                                selected = selected,
                                accent = palette.accent,
                                palette = palette,
                                onClick = {
                                    filterState.selectedCountry = if (selected) null else code
                                },
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = if (palette.isDark) Color(0x14FFFFFF) else Color(0x1F767680),
                    modifier = Modifier.fillMaxWidth().height(38.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painter = painterResourceCompat(Res.drawable.ic_search),
                            contentDescription = null,
                            tint = palette.textSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (filterState.searchQuery.isEmpty()) {
                                Text(
                                    text = tr(
                                        en = "Filter SoftEther host, IP, country or operator…",
                                        fa = "جستجوی هاست، IP، کشور یا اپراتور SoftEther…",
                                        ar = "تصفية المضيف أو IP أو الدولة…",
                                        es = "Filtrar host, IP, país u operador…",
                                        ru = "Фильтр по хосту, IP, стране…",
                                        zh = "筛选主机、IP、国家或运营商…",
                                    ),
                                    color = palette.textSecondary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = filterState.searchQuery,
                                onValueChange = { filterState.searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
                                cursorBrush = SolidColor(SOFTETHER_ACCENT),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (filterState.searchQuery.isNotEmpty()) {
                            Icon(
                                painter = painterResourceCompat(Res.drawable.ic_close),
                                contentDescription = "Clear",
                                tint = palette.textSecondary,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { filterState.searchQuery = "" },
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun LazyListScope.softEtherServerItems(
    sectionTitle: String,
    palette: NaturalPalette,
    repository: ConfigRepository,
    profiles: List<VpnProfile>,
    activeId: String?,
    filterState: SoftEtherFilterState,
    onSelectProfile: (VpnProfile) -> Unit,
    onToast: (String) -> Unit,
) {
    val customProfiles = profiles.filter {
        it.isSoftEther && it.subscriptionId != ConfigRepository.DEFAULT_SUB_SOFTETHER
    }

    if (customProfiles.isNotEmpty()) {
        item(key = "softether-custom-header") {
            Text(
                text = tr(
                    en = "My Custom SoftEther Servers",
                    fa = "سرورهای شخصی SoftEther من",
                    ar = "خوادم SoftEther المخصصة",
                    es = "Mis servidores SoftEther personalizados",
                    ru = "Мои серверы SoftEther",
                    zh = "我的自定义 SoftEther 服务器",
                ),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = SOFTETHER_ACCENT,
                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
            )
        }
        itemsIndexed(customProfiles, key = { index, profile -> "custom-$index-${profile.id}" }) { _, profile ->
            val scope = rememberCoroutineScope()
            val handshakes by SoftEtherRuntime.handshakes.collectAsStateWithLifecycle()
            val se = profile.softEtherSettings()
            val hs = se?.let { handshakes[it.hostName] ?: handshakes[it.ip] }
            SoftEtherCustomProfileRow(
                profile = profile,
                active = profile.id == activeId,
                handshake = hs,
                probing = se != null && filterState.probingHost == se.hostName,
                palette = palette,
                onProbe = {
                    if (se != null && filterState.probingHost == null) {
                        filterState.probingHost = se.hostName
                        scope.launch(Dispatchers.IO) {
                            try {
                                val res = SoftEtherRuntime.probeSingleAction?.invoke(se.dialHost(), se.effectivePort())
                                if (res != null) {
                                    SoftEtherRuntime.putHandshake(se.hostName, res)
                                    val ms = (res as? SoftEtherProbeResult.Ok)?.ms ?: -1
                                    repository.setPing(profile.id, ms, profile.countryCode, persist = true)
                                }
                            } finally {
                                filterState.probingHost = null
                            }
                        }
                    }
                },
                onSelect = { onSelectProfile(profile) },
                onDelete = { repository.remove(profile.id) },
            )
        }
    }

    item(key = "softether-vpngate-section-anchor") {
        SoftEtherServerListAnchor(
            sectionTitle = sectionTitle,
            palette = palette,
            repository = repository,
            profiles = profiles,
            activeId = activeId,
            filterState = filterState,
            onSelectProfile = onSelectProfile,
            onToast = onToast,
        )
    }
}

@Composable
private fun SoftEtherServerListAnchor(
    sectionTitle: String,
    palette: NaturalPalette,
    repository: ConfigRepository,
    profiles: List<VpnProfile>,
    activeId: String?,
    filterState: SoftEtherFilterState,
    onSelectProfile: (VpnProfile) -> Unit,
    onToast: (String) -> Unit,
) {
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()
    val liveServers by SoftEtherRuntime.servers.collectAsStateWithLifecycle()
    val pool by SoftEtherRuntime.pool.collectAsStateWithLifecycle()
    val kept by SoftEtherRuntime.kept.collectAsStateWithLifecycle()
    val hidden by SoftEtherRuntime.hidden.collectAsStateWithLifecycle()
    val pings by SoftEtherRuntime.pings.collectAsStateWithLifecycle()
    val handshakes by SoftEtherRuntime.handshakes.collectAsStateWithLifecycle()
    val udpAccel by SoftEtherRuntime.udpAcceleration.collectAsStateWithLifecycle()

    val visibleServers = remember(
        filterState.scope,
        filterState.sort,
        filterState.selectedCountry,
        filterState.searchQuery,
        liveServers,
        pool,
        kept,
        hidden,
        pings,
        handshakes,
    ) {
        softEtherVisibleServers(
            scope = filterState.scope,
            sort = filterState.sort,
            selectedCountry = filterState.selectedCountry,
            searchQuery = filterState.searchQuery,
            liveServers = liveServers,
            pool = pool,
            kept = kept,
            hidden = hidden,
            pings = pings,
            handshakes = handshakes,
        )
    }

    val existingById = remember(profiles) { profiles.associateBy { it.id } }

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = sectionTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                )
                Surface(shape = CircleShape, color = SOFTETHER_ACCENT.copy(alpha = 0.14f)) {
                    Text(
                        text = "${visibleServers.size}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = SOFTETHER_ACCENT,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }

        if (visibleServers.isEmpty()) {
            Surface(
                color = palette.cardSurface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = tr(
                        en = "No SoftEther server matched this filter.",
                        fa = "سروری با این فیلتر پیدا نشد.",
                        ar = "لم يتم العثور على خادم SoftEther مطابق.",
                        es = "Ningún servidor SoftEther coincide con este filtro.",
                        ru = "Подходящих серверов SoftEther не найдено.",
                        zh = "未找到匹配的 SoftEther 服务器。",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(14.dp),
                )
            }
        } else {
            visibleServers.forEach { server ->
                val profileId = server.id
                val existing = existingById[profileId]
                val isKept = server.hostName in kept
                val workingPort = SoftEtherRuntime.workingPortFor(server.hostName)
                val hs = handshakes[server.hostName]
                val tcpPing = pings[server.hostName]

                VpnGateServerRowCard(
                    server = server,
                    workingPort = workingPort,
                    active = profileId == activeId,
                    kept = isKept,
                    inArchiveMode = filterState.scope == SoftEtherScope.ARCHIVE,
                    handshake = hs,
                    tcpPing = tcpPing,
                    probing = filterState.probingHost == server.hostName,
                    palette = palette,
                    onProbe = {
                        if (filterState.probingHost == null) {
                            filterState.probingHost = server.hostName
                            scope.launch(Dispatchers.IO) {
                                try {
                                    val res = SoftEtherRuntime.probeServer(server)
                                    val okPort = (res as? SoftEtherProbeResult.Ok)?.port ?: workingPort
                                    val ms = (res as? SoftEtherProbeResult.Ok)?.ms ?: -1
                                    if (existing != null) {
                                        repository.setPing(existing.id, ms, existing.countryCode, persist = true)
                                    } else if (okPort != SoftEtherBuiltInServers.DEFAULT_SSL_PORT) {
                                        SoftEtherRuntime.keep(listOf(server.hostName))
                                        repository.syncSoftEtherServers(SoftEtherRuntime.currentMyList(), SoftEtherRuntime.fetchedAt.value)
                                    }
                                } finally {
                                    filterState.probingHost = null
                                }
                            }
                        }
                    },
                    onKeep = {
                        SoftEtherRuntime.keep(listOf(server.hostName))
                        repository.syncSoftEtherServers(SoftEtherRuntime.currentMyList(), SoftEtherRuntime.fetchedAt.value)
                        val msg = trRuntime(
                            en = "${server.hostName} added to My List",
                            fa = "${server.hostName} به لیست من اضافه شد",
                            ar = "تمت إضافة ${server.hostName} إلى قائمتي",
                            es = "${server.hostName} añadido a Mi lista",
                            ru = "${server.hostName} добавлен в Мой список",
                            zh = "${server.hostName} 已添加到我的列表",
                        )
                        onToast(msg)
                        platform.toast(msg)
                    },
                    onHide = {
                        scope.launch(Dispatchers.IO) {
                            SoftEtherRuntime.banAndPurge(listOf(server.hostName))
                            repository.syncSoftEtherServers(SoftEtherRuntime.currentMyList(), SoftEtherRuntime.fetchedAt.value)
                        }
                    },
                    onSelect = {
                        if (server.hostName !in kept && filterState.scope == SoftEtherScope.ARCHIVE) {
                            SoftEtherRuntime.keep(listOf(server.hostName))
                        }
                        val vp = repository.addSoftEther(
                            settings = server.toProfile(udpAcceleration = udpAccel, overridePort = workingPort),
                            name = if (server.countryLong.isNotBlank()) {
                                if (server.isOfficialRelay) "${server.countryLong} · ${server.hostName}"
                                else "${server.countryLong} (${server.ip})"
                            } else {
                                server.hostName
                            },
                            id = profileId,
                            subscriptionId = ConfigRepository.DEFAULT_SUB_SOFTETHER,
                        )
                        onSelectProfile(vp)
                    },
                )
            }
        }
    }
}

@Composable
private fun VpnGateServerRowCard(
    server: VpnGateServer,
    workingPort: Int,
    active: Boolean,
    kept: Boolean,
    inArchiveMode: Boolean,
    handshake: SoftEtherProbeResult?,
    tcpPing: Int?,
    probing: Boolean,
    palette: NaturalPalette,
    onProbe: () -> Unit,
    onKeep: () -> Unit,
    onHide: () -> Unit,
    onSelect: () -> Unit,
) {
    val borderColor = if (active) SOFTETHER_ACCENT else palette.hairline
    Surface(
        color = if (active) SOFTETHER_ACCENT.copy(alpha = 0.08f) else palette.cardSurface,
        shape = RoundedCornerShape(13.dp),
        border = BorderStroke(if (active) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .clickable(onClick = onSelect),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FlagBadge(countryCode = server.countryShort, size = 26.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = server.countryLong.ifBlank { server.countryShort.ifBlank { server.hostName } },
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (server.isOfficialRelay) {
                            SoftEtherPill(
                                text = tr("Official", "رسمی", "رسمي", "Oficial", "Офиц.", "官方"),
                                color = SOFTETHER_ACCENT,
                            )
                        }
                        if (active) {
                            Icon(
                                painter = painterResourceCompat(Res.drawable.ic_check),
                                contentDescription = null,
                                tint = SOFTETHER_ACCENT,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Text(
                        text = buildString {
                            append(server.ip.ifBlank { server.hostName })
                            append(":")
                            append(workingPort)
                            if (server.speedBps > 0L) {
                                append(" · ")
                                append(formatMbps(server.speedBps))
                            }
                            if (server.numSessions > 0) {
                                append(" · ")
                                append(server.numSessions)
                                append("s")
                            }
                        },
                        fontSize = 11.5.sp,
                        color = palette.textSecondary,
                        style = TextStyle(textDirection = TextDirection.Ltr),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                SoftEtherProbeBadge(
                    handshake = handshake,
                    tcpPing = tcpPing,
                    palette = palette,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = server.operator.ifBlank { server.hostName },
                    fontSize = 11.sp,
                    color = palette.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (inArchiveMode && !kept) {
                        SoftEtherActionChip(
                            text = tr("+ Keep", "+ نگهبان", "+ حفظ", "+ Guardar", "+ Сохранить", "+ 保留"),
                            color = palette.accent,
                            onClick = onKeep,
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = palette.cardSecondary,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !probing, onClick = onProbe),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (probing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 2.dp,
                                    color = SOFTETHER_ACCENT,
                                )
                            } else {
                                Icon(
                                    painter = painterResourceCompat(Res.drawable.ic_bolt),
                                    contentDescription = "Test SoftEther handshake",
                                    tint = SOFTETHER_ACCENT,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = palette.cardSecondary,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onHide),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResourceCompat(Res.drawable.ic_close),
                                contentDescription = "Hide server",
                                tint = palette.textTertiary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SoftEtherCustomProfileRow(
    profile: VpnProfile,
    active: Boolean,
    handshake: SoftEtherProbeResult?,
    probing: Boolean,
    palette: NaturalPalette,
    onProbe: () -> Unit,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        color = if (active) SOFTETHER_ACCENT.copy(alpha = 0.08f) else palette.cardSurface,
        shape = RoundedCornerShape(13.dp),
        border = BorderStroke(if (active) 1.5.dp else 1.dp, if (active) SOFTETHER_ACCENT else palette.hairline),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .clickable(onClick = onSelect),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FlagBadge(countryCode = profile.countryCode, size = 26.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    text = profile.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${profile.address}:${profile.port}",
                    fontSize = 11.5.sp,
                    color = palette.textSecondary,
                    style = TextStyle(textDirection = TextDirection.Ltr),
                    maxLines = 1,
                )
            }
            SoftEtherProbeBadge(
                handshake = handshake,
                tcpPing = profile.lastPingMs,
                palette = palette,
            )
            Surface(
                shape = CircleShape,
                color = palette.cardSecondary,
                modifier = Modifier.size(28.dp).clip(CircleShape).clickable(enabled = !probing, onClick = onProbe),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (probing) {
                        CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp, color = SOFTETHER_ACCENT)
                    } else {
                        Icon(
                            painter = painterResourceCompat(Res.drawable.ic_bolt),
                            contentDescription = null,
                            tint = SOFTETHER_ACCENT,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
            Surface(
                shape = CircleShape,
                color = palette.cardSecondary,
                modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onDelete),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResourceCompat(Res.drawable.ic_close),
                        contentDescription = null,
                        tint = palette.textTertiary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SoftEtherProbeBadge(
    handshake: SoftEtherProbeResult?,
    tcpPing: Int?,
    palette: NaturalPalette,
) {
    val (label, tint) = when (handshake) {
        is SoftEtherProbeResult.Ok -> {
            val portTag = if (handshake.port != SoftEtherBuiltInServers.DEFAULT_SSL_PORT) ":${handshake.port}" else ""
            val speedLabel = when {
                handshake.ms < 180 -> tr("Fast", "سریع", "سريع", "Rápido", "Быстро", "快速") to palette.accent
                handshake.ms < 450 -> tr("OK", "متوسط", "متوسط", "Medio", "Средне", "良好") to palette.warning
                else -> tr("Slow", "کند", "بطيء", "Lento", "Медленно", "较慢") to palette.warning
            }
            "${speedLabel.first} ${handshake.ms}ms$portTag" to speedLabel.second
        }
        is SoftEtherProbeResult.Failed -> when (handshake.reason) {
            SoftEtherProbeResult.Failure.TLS_BLOCKED ->
                tr("TLS Blocked", "بسته TLS", "حظر TLS", "TLS bloqueado", "TLS заблок.", "TLS 阻断") to palette.danger
            SoftEtherProbeResult.Failure.NOT_SOFTETHER ->
                tr("Disabled", "غیرفعال", "معطل", "No SoftEther", "Не SoftEther", "非 SoftEther") to palette.warning
            SoftEtherProbeResult.Failure.REFUSED ->
                tr("Refused", "رد شد", "مرفوض", "Rechazado", "Отказ", "已拒绝") to palette.danger
            SoftEtherProbeResult.Failure.TIMEOUT ->
                tr("Timeout", "تایم‌اوت", "مهلة", "Tiempo ag.", "Таймаут", "超时") to palette.warning
            SoftEtherProbeResult.Failure.UNREACHABLE ->
                tr("Offline", "دسترس‌ناپذیر", "غير متاح", "Inaccesible", "Недоступен", "不可达") to palette.textTertiary
        }
        null -> when {
            tcpPing != null && tcpPing > 0 -> "${tcpPing}ms" to if (tcpPing < 220) palette.accent else palette.warning
            tcpPing != null && tcpPing < 0 -> tr("Blocked", "بسته", "محجوب", "Bloqueado", "Блок", "已阻断") to palette.danger
            else -> tr("Untested", "تست‌نشده", "غير مختبر", "Sin probar", "Не проверен", "未测试") to palette.textTertiary
        }
    }
    SoftEtherPill(text = label, color = tint)
}

@Composable
private fun SoftEtherPill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
private fun SoftEtherActionChip(
    text: String,
    color: Color,
    onClick: () -> Unit,
) {
    Surface(
        color = color.copy(alpha = 0.12f),
        shape = RoundedCornerShape(9.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = text,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = color,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            maxLines = 1,
        )
    }
}

@Composable
private fun SoftEtherChoicePill(
    text: String,
    selected: Boolean,
    accent: Color,
    palette: NaturalPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        color = if (selected) accent.copy(alpha = 0.16f) else palette.cardSecondary,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (selected) accent else palette.hairline),
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) accent else palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SoftEtherFilterChip(
    label: String,
    selected: Boolean,
    accent: Color,
    palette: NaturalPalette,
    onClick: () -> Unit,
) {
    Surface(
        color = if (selected) accent.copy(alpha = 0.16f) else palette.cardSecondary,
        shape = RoundedCornerShape(9.dp),
        border = BorderStroke(1.dp, if (selected) accent else palette.hairline),
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) accent else palette.textPrimary,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            maxLines = 1,
        )
    }
}

@Composable
private fun SoftEtherSort.localizedLabel(): String = when (this) {
    SoftEtherSort.TESTED -> tr("Tested", "تست‌شده", "المختبرة", "Probados", "Проверен.", "已测优选")
    SoftEtherSort.OFFICIAL -> tr("Official", "رسمی", "الرسمية", "Oficiales", "Офиц.", "官方节点")
    SoftEtherSort.PING -> tr("Ping", "پینگ", "البينغ", "Ping", "Пинг", "延迟")
    SoftEtherSort.SCORE -> tr("Score", "امتیاز", "التقييم", "Puntuación", "Рейтинг", "评分")
    SoftEtherSort.SPEED -> tr("Speed", "سرعت", "السرعة", "Velocidad", "Скорость", "速度")
    SoftEtherSort.SESSIONS -> tr("Sessions", "کاربران", "الجلسات", "Sesiones", "Сессии", "会话数")
    SoftEtherSort.COUNTRY -> tr("Country", "کشور", "الدولة", "País", "Страна", "国家")
}

private fun formatMbps(bps: Long): String {
    val mbps10 = (bps * 80L / 1_000_000L).coerceAtLeast(0L)
    val whole = mbps10 / 10L
    val frac = mbps10 % 10L
    return if (frac == 0L || whole >= 100L) "${whole}M" else "${whole}.${frac}M"
}

private fun formatAgeBadge(fetchedAtMs: Long, nowMs: Long): Pair<String, Boolean> {
    if (fetchedAtMs <= 0L) {
        return trRuntime("Unfetched", "تازه‌نشده", "غير محدث", "Sin actualizar", "Не обнов.", "未刷新") to true
    }
    val ageMs = (nowMs - fetchedAtMs).coerceAtLeast(0L)
    val mins = ageMs / 60_000L
    val hours = mins / 60L
    val days = hours / 24L
    val stale = days >= 3L
    val text = when {
        mins < 2L -> trRuntime("Just now", "هم‌اکنون", "الآن", "Ahora", "Только что", "刚刚")
        hours < 1L -> trRuntime("${mins}m", "${mins}د پیش", "منذ ${mins}د", "Hace ${mins}m", "${mins}м", "${mins}分前")
        days < 1L -> trRuntime("${hours}h", "${hours}س پیش", "منذ ${hours}س", "Hace ${hours}h", "${hours}ч", "${hours}时前")
        else -> trRuntime("${days}d", "${days}ر پیش", "منذ ${days}ي", "Hace ${days}d", "${days}д", "${days}天前")
    }
    return text to stale
}

@Composable
private fun painterResourceCompat(resource: org.jetbrains.compose.resources.DrawableResource) =
    org.jetbrains.compose.resources.painterResource(resource)
