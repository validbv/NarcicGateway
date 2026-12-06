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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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

private fun TorFlowState.label(rtl: Boolean): String = when (this) {
    TorFlowState.DONE -> if (rtl) "انجام شد" else "done"
    TorFlowState.RUNNING -> if (rtl) "در حال اجرا" else "running"
    TorFlowState.FAILED -> if (rtl) "ناموفق" else "failed"
    TorFlowState.SKIPPED -> if (rtl) "رد شد" else "skipped"
    TorFlowState.PENDING -> if (rtl) "در انتظار" else "waiting"
}

private fun TorFlowStageId.title(rtl: Boolean): String = when (this) {
    TorFlowStageId.ARCH -> if (rtl) "بررسی معماری" else "Architecture"
    TorFlowStageId.POOL -> if (rtl) "مخزن پل‌ها" else "Bridge pool"
    TorFlowStageId.SCAN -> if (rtl) "پیش‌اسکن HTTP 101" else "WebTunnel HTTP 101 probe"
    TorFlowStageId.BATCH -> if (rtl) "دسته پل" else "Bridge batch"
    TorFlowStageId.FRAGMENT -> if (rtl) "پروکسی فرگمنت ClientHello" else "ClientHello fragment"
    TorFlowStageId.PT -> if (rtl) "اجرای WebTunnel" else "WebTunnel PT launch"
    TorFlowStageId.HANDSHAKE -> if (rtl) "دست‌دهی TLS" else "TLS handshake"
    TorFlowStageId.DIRECTORY -> if (rtl) "کانسنسوس دایرکتوری" else "Directory / consensus"
    TorFlowStageId.BOOTSTRAP -> if (rtl) "بوت‌استرپ Tor" else "Bootstrap"
    TorFlowStageId.CIRCUITS -> if (rtl) "ساخت مدارها" else "Circuits"
    TorFlowStageId.TUN -> if (rtl) "مسیر تونل" else "Tunnel bridge"
    TorFlowStageId.THROUGHPUT -> if (rtl) "تست سرعت" else "Throughput test"
    TorFlowStageId.WATCHDOG -> if (rtl) "نگهبان مدار" else "Watchdog"
}

@Composable
internal fun TorLiveFlowButton(
    accent: Color,
    palette: NaturalPalette,
    onClick: () -> Unit,
) {
    val snap by TorLiveFlow.snapshot.collectAsStateWithLifecycle()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val anyRunning = snap.stages.values.any { it.state == TorFlowState.RUNNING }
    val doneCount = snap.stages.values.count { it.state == TorFlowState.DONE }
    val statusText = when {
        anyRunning -> if (rtl) "در حال اجرا · ${snap.percent}%" else "Running · ${snap.percent}%"
        snap.bridge.isNotBlank() -> "${snap.bridge} · $doneCount/${snap.stages.size}"
        else -> if (rtl) "مسیر زندهٔ اتصال WebTunnel" else "Live Tor / WebTunnel graph"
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
                    text = if (rtl) "مسیر زنده (Live Flow)" else "Live Flow",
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
                text = if (rtl) "نمایش" else "Open",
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
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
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
                            text = if (rtl) "مسیر زنده WebTunnel و Tor" else "Tor + WebTunnel Live Flow",
                            color = palette.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        val meta = buildString {
                            append(if (rtl) "مرحله " else "Bootstrap ")
                            append("${snap.percent}%")
                            if (snap.bridge.isNotBlank()) append(" · ${snap.bridge}")
                        }
                        Text(meta, color = accent, fontSize = 12.sp)
                    }
                    TextButton(onClick = onDismissRequest) {
                        Text(if (rtl) "بستن" else "Close")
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
                            rtl = rtl,
                            palette = palette,
                        )
                    }
                    if (snap.branches.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = if (rtl) "مسیرهای جایگزین و تلاش مجدد" else "Fallback Branches",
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
    rtl: Boolean,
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
                    text = stage.id.title(rtl),
                    color = palette.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = buildString {
                        append(stage.state.label(rtl))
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
