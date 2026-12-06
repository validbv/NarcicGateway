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

private enum class ArgoSection(val labelFa: String) {
    Main("فهرست و کشورها"),
    CleanIp("آی‌پی تمیز"),
    Add("افزودن / فالکن شخصی"),
    Sources("منابع و لاگ"),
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
                            text = "آرگو VPN",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                        )
                        Text(
                            text = "$bridgeCount پل، $falconCount فالکن و $publicCount سرور عمومی آرگو",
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
                                text = "آی‌پی تمیز · ${settings.cleanIp}",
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
                            "${healthyPairs.size} مورد روی همین اینترنت واقعاً داده رد کرده‌اند. یک ضربه سریع‌ترینِ سالم را وصل می‌کند."
                        verifiedBundleCount > 0 ->
                            "هنوز روی این اینترنت سنجیده نشده — $verifiedBundleCount مورد تأییدشده روی اینترنت ایران آماده است؛ «سنجش» را بزنید یا یک‌ضربه وصل شوید."
                        else ->
                            "«به‌روزرسانی» پل‌ها و سرورهای عمومی تازه را می‌گیرد."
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
                                "اتصال به سریع‌ترین · $bestHost ($bestPing ms)"
                            } else {
                                "اتصال هوشمند آرگو · $bestHost"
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
                        text = "سنجش و به‌روزرسانی — ${argoPairs.size} · ${healthyPairs.size} سالم",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                    )
                    if (testedCount > 0) {
                        Text(
                            text = "$testedCount سنجیده‌شده",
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
                                    ?.onFailure { platform.toast(it.message ?: "سنجش ناموفق بود") }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("سنجش همه", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        enabled = !busy && argoPairs.isNotEmpty(),
                        onClick = {
                            scope.launch {
                                ArgoRuntime.testServersAction?.invoke("untested", null, null)
                                    ?.onFailure { platform.toast(it.message ?: "سنجش ناموفق بود") }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("سنجش نسنجیده‌ها", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            scope.launch {
                                ArgoRuntime.refreshSourcesAction?.invoke(null)
                                    ?.onSuccess { platform.toast(it) }
                                    ?.onFailure { platform.toast(it.message ?: "به‌روزرسانی ناموفق بود") }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("به‌روزرسانی پل‌ها و فالکن‌ها", fontSize = 12.sp)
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
                            Text("توقف", color = ARGO_BAD, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
                        Text(
                            text = "${job.done} از ${job.total} · ${job.alive} سالم" +
                                (if (job.frozen > 0) " · ${job.frozen} قطع‌وسط" else "") +
                                (if (job.label.isNotBlank()) " — ${job.label}" else ""),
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
                            text = "$frozenCount مورد جواب داد ولی وسط دانلود قطع شد — یک آی‌پی تمیز کلادفلر همه را رفع فیلتر می‌کند.",
                            fontSize = 11.sp,
                            color = ARGO_WARN,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { activeSection = ArgoSection.CleanIp }) {
                            Text("اسکن آی‌پی تمیز", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = ARGO_WARN)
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
                        text = sec.labelFa,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) ARGO_ACCENT else palette.textPrimary,
                    )
                }
            }
        }

        when (activeSection) {
            ArgoSection.Main -> ArgoListSectionCard(
                argoPairs = argoPairs,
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
                        platform.toast("$removed مورد مرده حذف شد")
                    }
                },
                onTestOne = { ep ->
                    scope.launch {
                        ArgoRuntime.testServersAction?.invoke("one", null, listOf(ep.endpointId))
                            ?.onSuccess { platform.toast(it) }
                            ?.onFailure { platform.toast(it.message ?: "سنجش ناموفق") }
                    }
                },
                onConnect = { vp -> onActivateProfile?.invoke(vp) },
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
                        if (ip.isBlank()) "آی‌پی تمیز برداشته شد" else "آی‌پی تمیز روی $ip تنظیم شد",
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
                            ?.onFailure { platform.toast(it.message ?: "اسکن ناموفق") }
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

            ArgoSection.Add -> ArgoAddAndFalconCard(
                settings = settings,
                cardColor = cardColor,
                palette = palette,
                motion = motion,
                inputText = customImportText,
                onInputTextChange = { customImportText = it },
                importing = importing,
                onPaste = {
                    val clip = clipboard.getText()?.text.orEmpty()
                    if (clip.isNotBlank()) customImportText = clip else platform.toast("کلیپ‌بورد خالی است")
                },
                onImport = { connectAfter ->
                    if (customImportText.isBlank()) {
                        platform.toast("ابتدا بلاک پل یا دامنهٔ فالکن را وارد کنید")
                        return@ArgoAddAndFalconCard
                    }
                    importing = true
                    scope.launch {
                        ArgoRuntime.importCustomTextAction?.invoke(customImportText, null)
                            ?.onSuccess { out ->
                                val msg = "${out.bridges} پل و ${out.falcons} فالکن اضافه شد" +
                                    if (out.invalidBlocks > 0) " (${out.invalidBlocks} بلاک نامعتبر)" else ""
                                platform.toast(msg)
                                customImportText = ""
                                if (connectAfter && out.firstProfileId != null && onActivateProfile != null) {
                                    repository.profiles.value.firstOrNull { it.id == out.firstProfileId }?.let { vp ->
                                        onActivateProfile(vp)
                                    }
                                }
                            }
                            ?.onFailure { platform.toast(it.message ?: "افزودن ناموفق") }
                        importing = false
                    }
                },
                onCopyOriginIp = { ip ->
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(ip))
                    platform.toast("آی‌پی کپی شد: $ip")
                },
            )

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
                                platform.toast("منبع اضافه شد: $it")
                                sourceInput = ""
                            }
                            ?.onFailure { platform.toast(it.message ?: "خطا در افزودن منبع") }
                    }
                },
                onFetchOne = { srcId ->
                    scope.launch {
                        ArgoRuntime.refreshSourcesAction?.invoke(listOf(srcId))
                            ?.onSuccess { platform.toast(it) }
                            ?.onFailure { platform.toast(it.message ?: "دریافت ناموفق") }
                    }
                },
                onToggleSource = { srcId, on -> ArgoRuntime.toggleSourceAction?.invoke(srcId, on) },
                onRemoveSource = { srcId ->
                    ArgoRuntime.removeSourceAction?.invoke(srcId)
                    platform.toast("منبع حذف شد")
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
                    "all" to "همه",
                    "alive" to "سالم‌ها",
                    "public" to "عمومی",
                    "bridge" to "پل‌ها",
                    "falcon" to "فالکن‌ها",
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
                        Text("حذف مرده‌ها ($deadCount)", fontSize = 11.sp, color = ARGO_BAD)
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                singleLine = true,
                placeholder = { Text("جست‌وجوی دامنه یا کد کشور…", fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
            )

            val shown = remember(filtered) { filtered.take(35) }
            if (shown.isEmpty()) {
                Text(
                    text = "موردی مطابق این فیلتر پیدا نشد.",
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                )
            } else {
                shown.forEach { (vp, ep) ->
                    val r = results[ep.endpointId]
                    val cc = r?.cc?.takeIf { it.isNotBlank() } ?: ep.cc0
                    val flag = flagForCountry(cc)
                    val isFastest = ep.endpointId == bestHealthyId
                    val statusSub = when {
                        r != null && r.ok -> "${r.ms} ms · ${ep.kindLabelFa}" +
                            (if (cc.isNotBlank()) " · $cc" else "") +
                            (if (isFastest) " · سریع‌ترین" else "")
                        r != null && r.frozen -> "وسط دانلود قطع شد · ${ep.kindLabelFa}"
                        r != null -> (r.error.ifBlank { "جواب نداد" }) + " · ${ep.kindLabelFa}"
                        ep.v0 > 0L -> "تأییدشده در ایران · ${ep.kindLabelFa}" +
                            (if (cc.isNotBlank()) " · $cc" else "")
                        else -> "سنجیده‌نشده · ${ep.kindLabelFa}"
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
                            Text("سنجش", fontSize = 11.sp)
                        }
                    }
                }
                if (filtered.size > shown.size) {
                    Text(
                        text = "${shown.size} مورد اول از ${filtered.size} (سالم‌ها و تازه‌ترها اول)؛ برای بقیه جست‌وجو کنید.",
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
                text = "آی‌پی تمیز کلادفلر — رفع فیلتر و سرعت بیشتر",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
            )
            Text(
                text = "همهٔ پل‌ها، فالکن‌ها و سرورهای آرگو پشت کلادفلرند. اسکن سه مرحلهٔ واقعی دارد: دست‌دهی TLS، دست‌دهی آرگو، و دانلود واقعی ۲۵۶ کیلوبایت (IPv4 + IPv6 جدا).",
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
                    Text(if (cleanScan.running) "در حال اسکن…" else "اسکن آی‌پی تمیز برای آرگو", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                if (cleanScan.running) {
                    TextButton(onClick = onStopScan) {
                        Text("توقف اسکن", color = ARGO_BAD, fontSize = 12.sp)
                    }
                }
                if (settings.cleanIp.isNotBlank()) {
                    OutlinedButton(onClick = { onUseIp("") }, shape = RoundedCornerShape(10.dp)) {
                        Text("حذف آی‌پی تمیز", fontSize = 11.sp)
                    }
                }
            }

            if (cleanScan.running) {
                val animFrac by animateFloatAsState(
                    targetValue = if (cleanScan.total > 0) (cleanScan.done.toFloat() / cleanScan.total.toFloat()).coerceIn(0f, 1f) else 0f,
                    animationSpec = if (motion.isOff) snap() else tween(160, easing = MotionPolicy.EaseOutExpo),
                    label = "argoCleanFrac",
                )
                val phaseFa = when (cleanScan.phase) {
                    "tls" -> "مرحله ۱: دست‌دهی TLS"
                    "auth" -> "مرحله ۲: دست‌دهی آرگو"
                    else -> "مرحله ۳: دانلود واقعی ۲۵۶ کیلوبایت"
                }
                LinearProgressIndicator(
                    progress = { animFrac },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = ARGO_ACCENT,
                )
                Text(
                    text = "$phaseFa · ${cleanScan.done} از ${cleanScan.total}",
                    fontSize = 11.sp,
                    color = palette.textSecondary,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("بهترین را خودکار بگذار", fontSize = 12.sp, color = palette.textPrimary)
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
                    placeholder = { Text("آی‌پی دستی مثلاً 104.16.12.34", fontSize = 12.sp) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                )
                OutlinedButton(
                    onClick = { onUseIp(manualIp.trim()) },
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("ذخیره", fontSize = 12.sp)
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
                    Text("${ips.size} آی‌پی سالم", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ARGO_ACCENT)
                    TextButton(onClick = onRetestCut) {
                        Text("سنجش دوباره با این آی‌پی", fontSize = 11.sp)
                    }
                }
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
                                text = "TLS ${entry.tlsMs}ms · آرگو ${entry.authMs}ms · ${entry.kbps} KB/s",
                                fontSize = 11.sp,
                                color = palette.textSecondary,
                            )
                        }
                        TextButton(onClick = { onUseIp(if (inUse) "" else entry.ip) }) {
                            Text(if (inUse) "در حال استفاده" else "استفاده", fontSize = 11.sp, color = ARGO_ACCENT)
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
                Text("پل یا فالکن خودتان", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                Text(
                    text = "بلاک پل (BEGIN ARGO VPN BRIDGE BLOCK) یا دامنهٔ فالکن (هر کدام در یک خط) را وارد کنید:",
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
                                text = "در این متن نه بلاک پل آرگو پیدا شد و نه دامنهٔ فالکن.",
                                fontSize = 11.sp,
                                color = ARGO_WARN,
                            )
                        } else {
                            prev.items.take(5).forEach { it ->
                                Text(
                                    text = "${if (it.kind == ArgoProfile.KIND_BRIDGE) "پل" else "فالکن"} · ${it.host} — ${it.note}",
                                    fontSize = 11.sp,
                                    color = if (it.sigOk) ARGO_ACCENT else ARGO_BAD,
                                )
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPaste, shape = RoundedCornerShape(10.dp)) {
                        Text("چسباندن", fontSize = 12.sp)
                    }
                    Button(
                        enabled = !importing,
                        onClick = { onImport(false) },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ARGO_ACCENT, contentColor = Color(0xFF06281E)),
                    ) {
                        Text("افزودن به فهرست", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        enabled = !importing,
                        onClick = { onImport(true) },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("افزودن و اتصال", fontSize = 12.sp)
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
                Text("ساخت فالکن شخصی (روش رسمی آرگو)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                Text(
                    text = "۱) دامنه‌ای را روی کلادفلر بگذارید.\n" +
                        "۲) رکورد A بسازید به یکی از آی‌پی‌های رسمی زیر با «Proxied» (ابر نارنجی) روشن.\n" +
                        "۳) در کلادفلر SSL/TLS را روی Full بگذارید.\n" +
                        "۴) همان دامنه را بالا وارد کنید.",
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    lineHeight = 18.sp,
                )
                Text("${origins.size} سرور فالکن رسمی (ضربه برای کپی IP):", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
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
                        Text("بار ${orig.load}", fontSize = 11.sp, color = ARGO_ACCENT)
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
                Text("منابع رسمی، تلگرام و گیت‌هاب", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                Text(
                    text = "اگر تلگرام یا گیت‌هاب روی اینترنت شما فیلتر است، یکی از موتورهای برنامه (یا خود آرگو) را وصل کنید؛ دریافت خودکار از داخل آن عبور می‌کند.",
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
                        placeholder = { Text("@channel یا لینک گیت‌هاب / فایل", fontSize = 12.sp) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                    )
                    Button(
                        enabled = !jobRunning && sourceInput.isNotBlank(),
                        onClick = onAddSource,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ARGO_ACCENT, contentColor = Color(0xFF06281E)),
                    ) {
                        Text("افزودن و دریافت", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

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
                                append(if (src.builtin) "همراه برنامه" else "افزودهٔ شما")
                                if (src.lastFound > 0) append(" · ${src.lastFound} مورد")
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
                            Text("دریافت", fontSize = 11.sp)
                        }
                        if (!src.builtin) {
                            TextButton(onClick = { onRemoveSource(src.id) }) {
                                Text("حذف", fontSize = 11.sp, color = ARGO_BAD)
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
                    Text("رویدادهای آرگو", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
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
