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
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.tor.TorFlowBranch
import dev.valid7996.narcicgeteway.domain.tor.TorFlowStage
import dev.valid7996.narcicgeteway.domain.tor.TorFlowStageId
import dev.valid7996.narcicgeteway.domain.tor.TorFlowState
import dev.valid7996.narcicgeteway.domain.tor.TorLiveFlow
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import kotlinx.coroutines.delay

private val FlowDone = Color(0xFF10B981)
private val FlowRunning = Color(0xFFF59E0B)
private val FlowFailed = Color(0xFFEF4444)
private val FlowPending = Color(0xFF6B7280)

private fun TorFlowState.tone(): Color = when (this) {
    TorFlowState.DONE -> FlowDone
    TorFlowState.RUNNING -> FlowRunning
    TorFlowState.FAILED -> FlowFailed
    TorFlowState.SKIPPED, TorFlowState.PENDING -> FlowPending
}

private fun TorFlowState.label(): String = when (this) {
    TorFlowState.DONE -> trRuntime("done", "انجام شد", "تم", "hecho", "готово", "完成")
    TorFlowState.RUNNING -> trRuntime("running", "در حال اجرا", "قيد التشغيل", "en ejecución", "выполняется", "运行中")
    TorFlowState.FAILED -> trRuntime("failed", "ناموفق", "فشل", "falló", "ошибка", "失败")
    TorFlowState.SKIPPED -> trRuntime("skipped", "رد شد", "تم التخطي", "omitido", "пропущено", "已跳过")
    TorFlowState.PENDING -> trRuntime("waiting", "در انتظار", "قيد الانتظار", "en espera", "ожидание", "等待中")
}

private fun TorFlowStageId.title(): String = when (this) {
    TorFlowStageId.ARCH -> trRuntime("Architecture", "بررسی معماری", "فحص المعمارية", "Arquitectura", "Архитектура", "架构检查")
    TorFlowStageId.POOL -> trRuntime("Bridge pool", "مخزن پل‌ها", "مخزن الجسور", "Grupo de puentes", "Пул мостов", "网桥池")
    TorFlowStageId.SCAN -> trRuntime("WebTunnel HTTP 101 probe", "پیش‌اسکن HTTP 101", "فحص HTTP 101", "Sonda HTTP 101", "Зонд HTTP 101", "HTTP 101 探测")
    TorFlowStageId.BATCH -> trRuntime("Bridge batch", "دسته پل", "دفعة الجسور", "Lote de puentes", "Пакет мостов", "网桥批次")
    TorFlowStageId.FRAGMENT -> trRuntime("ClientHello fragment", "پروکسی فرگمنت ClientHello", "تجزئة ClientHello", "Fragmento ClientHello", "Фрагмент ClientHello", "ClientHello 分片")
    TorFlowStageId.PT -> trRuntime("WebTunnel PT launch", "اجرای WebTunnel", "تشغيل WebTunnel", "Inicio WebTunnel PT", "Запуск WebTunnel PT", "启动 WebTunnel PT")
    TorFlowStageId.HANDSHAKE -> trRuntime("TLS handshake", "دست‌دهی TLS", "مصافحة TLS", "Saludo TLS", "Рукопожатие TLS", "TLS 握手")
    TorFlowStageId.DIRECTORY -> trRuntime("Directory / consensus", "کانسنسوس دایرکتوری", "دليل الشبكة / الإجماع", "Directorio / consenso", "Каталог / консенсус", "目录 / 共识")
    TorFlowStageId.BOOTSTRAP -> trRuntime("Bootstrap", "بوت‌استرپ Tor", "تمهيد Tor", "Arranque", "Инициализация", "引导加载")
    TorFlowStageId.CIRCUITS -> trRuntime("Circuits", "ساخت مدارها", "بناء المسارات", "Circuitos", "Цепочки", "电路建立")
    TorFlowStageId.TUN -> trRuntime("Tunnel bridge", "مسیر تونل", "جسر النفق", "Puente de túnel", "Туннельный мост", "隧道桥接")
    TorFlowStageId.THROUGHPUT -> trRuntime("Throughput test", "تست سرعت", "اختبار السرعة", "Prueba de rendimiento", "Тест скорости", "吞吐测试")
    TorFlowStageId.WATCHDOG -> trRuntime("Watchdog", "نگهبان مدار", "مراقب المسار", "Supervisor", "Сторожевой таймер", "守护监控")
}

@Composable
internal fun TorLiveFlowButton(
    accent: Color,
    palette: NaturalPalette,
    onClick: () -> Unit,
) {
    val snap by TorLiveFlow.snapshot.collectAsStateWithLifecycle()
    val anyRunning = snap.stages.values.any { it.state == TorFlowState.RUNNING }
    val doneCount = snap.stages.values.count { it.state == TorFlowState.DONE }
    val runningText = tr(
        "Running · ${snap.percent}%",
        "در حال اجرا · ${snap.percent}%",
        "قيد التشغيل · ${snap.percent}%",
        "En ejecución · ${snap.percent}%",
        "Выполняется · ${snap.percent}%",
        "运行中 · ${snap.percent}%",
    )
    val defaultText = tr(
        "Live Tor / WebTunnel graph",
        "مسیر زندهٔ اتصال WebTunnel",
        "مسار اتصال WebTunnel المباشر",
        "Gráfico en vivo Tor / WebTunnel",
        "Граф Tor / WebTunnel в реальном времени",
        "Tor / WebTunnel 实时链路图",
    )
    val statusText = when {
        anyRunning -> runningText
        snap.bridge.isNotBlank() -> "${snap.bridge} · $doneCount/${snap.stages.size}"
        else -> defaultText
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = palette.cardSurface,
        border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = tr("Live Flow", "مسیر زنده (Live Flow)", "المسار المباشر", "Flujo en vivo", "Живой поток", "实时链路"),
                    color = palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = statusText,
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = tr("Open", "نمایش", "فتح", "Abrir", "Открыть", "打开"),
                color = accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
internal fun TorLiveFlowDialog(
    visible: Boolean,
    accent: Color,
    palette: NaturalPalette,
    onDismissRequest: () -> Unit,
) {
    if (!visible) return
    val snap by TorLiveFlow.snapshot.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val running = snap.stages.values.any { it.state == TorFlowState.RUNNING }

    LaunchedEffect(visible, running) {
        while (visible && running) {
            delay(500)
            now = System.currentTimeMillis()
        }
        now = System.currentTimeMillis()
    }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.84f),
            shape = RoundedCornerShape(18.dp),
            color = palette.cardSurface,
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tr(
                                "Tor + WebTunnel Live Flow",
                                "مسیر زنده WebTunnel و Tor",
                                "مسار Tor + WebTunnel المباشر",
                                "Flujo en vivo Tor + WebTunnel",
                                "Живой поток Tor + WebTunnel",
                                "Tor + WebTunnel 实时链路",
                            ),
                            color = palette.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        val meta = buildString {
                            append(tr("Bootstrap ", "مرحله ", "التمهيد ", "Arranque ", "Инициализация ", "引导 "))
                            append("${snap.percent}%")
                            if (snap.bridge.isNotBlank()) append(" · ${snap.bridge}")
                        }
                        Text(meta, color = accent, fontSize = 12.sp)
                    }
                    TextButton(onClick = onDismissRequest) {
                        Text(tr("Close", "بستن", "إغلاق", "Cerrar", "Закрыть", "关闭"))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val order = TorFlowStageId.entries
                    order.forEachIndexed { idx, id ->
                        val stage = snap.stage(id)
                        TorFlowNode(
                            stage = stage,
                            isLast = idx == order.lastIndex,
                            now = now,
                            palette = palette,
                        )
                    }
                    if (snap.branches.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = tr(
                                "Fallback Branches",
                                "مسیرهای جایگزین و تلاش مجدد",
                                "الفروع الاحتياطية",
                                "Ramas de respaldo",
                                "Резервные ветви",
                                "备用分支",
                            ),
                            color = palette.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(6.dp))
                        snap.branches.forEach { branch ->
                            BranchCard(branch, palette)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TorFlowNode(
    stage: TorFlowStage,
    isLast: Boolean,
    now: Long,
    palette: NaturalPalette,
) {
    val motion = LocalMotionPolicy.current
    var expanded by remember { mutableStateOf(stage.state == TorFlowState.RUNNING || stage.state == TorFlowState.FAILED) }
    val tone = stage.state.tone()
    val pulse = if (stage.state == TorFlowState.RUNNING && motion.allowLoops) {
        rememberInfiniteTransition(label = "stageDot").animateFloat(
            initialValue = 1f,
            targetValue = 0.3f,
            animationSpec = infiniteRepeatable(tween(650, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "stageDotAlpha",
        ).value
    } else 1f
    val elapsedMs = stage.elapsedMs(now)
    val timeLabel = if (elapsedMs > 0L) "${(elapsedMs / 100.0).toInt() / 10.0}s" else ""

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { expanded = !expanded }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .alpha(pulse)
                    .background(tone, CircleShape),
            )
            if (!isLast) {
                Canvas(modifier = Modifier.height(26.dp).padding(vertical = 2.dp)) {
                    drawLine(
                        color = tone.copy(alpha = 0.35f),
                        start = Offset(0f, 0f),
                        end = Offset(0f, size.height),
                        strokeWidth = 3f,
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                    )
                }
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stage.id.title(),
                    color = palette.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = buildString {
                        append(stage.state.label())
                        if (timeLabel.isNotBlank()) append(" · $timeLabel")
                    },
                    color = tone,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (stage.detail.isNotBlank()) {
                Text(
                    text = stage.detail,
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AnimatedVisibility(
                visible = expanded && stage.facts.isNotEmpty(),
                enter = if (motion.isOff) fadeIn(tween(0)) else fadeIn(tween(180)) + expandVertically(tween(200)),
                exit = if (motion.isOff) fadeOut(tween(0)) else fadeOut(tween(140)) + shrinkVertically(tween(160)),
            ) {
                FlowRow(
                    modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    stage.facts.forEach { (k, v) ->
                        Text(
                            text = "$k: $v",
                            color = palette.textSecondary,
                            fontSize = 10.5.sp,
                            modifier = Modifier
                                .background(palette.hairline.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BranchCard(branch: TorFlowBranch, palette: NaturalPalette) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .background(FlowFailed.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
            .border(1.dp, FlowFailed.copy(alpha = 0.24f), RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = "${branch.title} → ${branch.retry}",
            color = FlowRunning,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = branch.reason,
            color = palette.textSecondary,
            fontSize = 11.sp,
        )
    }
}
