package dev.valid7996.narcicgeteway.ui.tgproxy

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.domain.cloud.CloudAccount
import dev.valid7996.narcicgeteway.domain.cloud.CloudRuntime
import dev.valid7996.narcicgeteway.domain.tgproxy.TgLink
import dev.valid7996.narcicgeteway.domain.tgproxy.TgMethod
import dev.valid7996.narcicgeteway.domain.tgproxy.TgOp
import dev.valid7996.narcicgeteway.domain.tgproxy.TgOrphan
import dev.valid7996.narcicgeteway.domain.tgproxy.TgProgress
import dev.valid7996.narcicgeteway.domain.tgproxy.TgProxyRuntime
import dev.valid7996.narcicgeteway.domain.tgproxy.TgService
import dev.valid7996.narcicgeteway.domain.tgproxy.TgState
import dev.valid7996.narcicgeteway.domain.tgproxy.TgStep
import dev.valid7996.narcicgeteway.domain.tgproxy.TgZone
import dev.valid7996.narcicgeteway.ui.engines.tactilePressClick
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.MotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val TG_BLUE = Color(0xFF007AFF)
private val CF_ORANGE = Color(0xFFF38020)
private val TG_GREEN = Color(0xFF10B981)
private val TG_RED = Color(0xFFEF4444)

/**
 * Interactive Cloudflare Workers/Pages Telegram WEB Proxy Builder (`tg://webproxy`) with:
 * - Cloudflare API Token / Global API Key account manager (`CloudRuntime`)
 * - 1-tap Worker & Pages deployment + resumable PARTIAL recovery
 * - Real 5-step end-to-end Telegram DC2 WebSocket verification
 * - Custom Domain attaching/detaching on Cloudflare DNS zones
 * - Real Clean Cloudflare IP discovery per created proxy
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TgProxyBuilderPanel() {
    val platform = LocalPlatform.current
    val palette = rememberNaturalPalette()
    val motion = LocalMotionPolicy.current
    val scope = rememberCoroutineScope()

    val accounts by CloudRuntime.accounts.collectAsState()
    val selectedAccountId by CloudRuntime.selectedId.collectAsState()
    val services by TgProxyRuntime.services.collectAsState()
    val progress by TgProxyRuntime.progress.collectAsState()
    val notice by TgProxyRuntime.notice.collectAsState()
    val orphans by TgProxyRuntime.orphans.collectAsState()
    val zones by TgProxyRuntime.zones.collectAsState()
    val warnedTerms by TgProxyRuntime.warnedTerms.collectAsState()

    val activeAccount = remember(accounts, selectedAccountId) {
        accounts.firstOrNull { it.id == selectedAccountId } ?: accounts.firstOrNull()
    }

    var showAddAccount by rememberSaveable { mutableStateOf(accounts.isEmpty()) }
    var cfEmail by rememberSaveable { mutableStateOf("") }
    var cfToken by rememberSaveable { mutableStateOf("") }
    var cfLabel by rememberSaveable { mutableStateOf("") }
    var verifyingAccount by remember { mutableStateOf(false) }

    var pendingWarnMethod by remember { mutableStateOf<TgMethod?>(null) }
    var deleteTarget by remember { mutableStateOf<TgService?>(null) }
    var domainTarget by remember { mutableStateOf<TgService?>(null) }
    var domainLabel by rememberSaveable { mutableStateOf("tg") }
    var selectedZone by remember { mutableStateOf<TgZone?>(null) }

    var cleanIpServiceId by remember { mutableStateOf<String?>(null) }
    var cleanIpResults by remember { mutableStateOf<Map<String, List<Pair<String, Long>>>>(emptyMap()) }
    var scanningCleanIp by remember { mutableStateOf(false) }

    LaunchedEffect(notice) {
        val n = notice ?: return@LaunchedEffect
        platform.toast(noticeTextFa(n.code, n.arg))
        TgProxyRuntime.consumeNotice()
    }

    val enterScaleFade = remember(motion) {
        if (motion.isOff) fadeIn(snap())
        else scaleIn(
            initialScale = 0.95f,
            animationSpec = tween(durationMillis = motion.fastDurationMs, easing = MotionPolicy.EaseOutExpo),
        ) + fadeIn(tween(durationMillis = motion.fastDurationMs, easing = MotionPolicy.EaseOutExpo))
    }
    val exitScaleFade = remember(motion) {
        if (motion.isOff) fadeOut(snap())
        else scaleOut(
            targetScale = 0.95f,
            animationSpec = tween(durationMillis = 140, easing = MotionPolicy.EaseOutExpo),
        ) + fadeOut(tween(durationMillis = 140, easing = MotionPolicy.EaseOutExpo))
    }

    val busy = progress != null

    fun triggerBuild(method: TgMethod) {
        val acct = activeAccount ?: run {
            showAddAccount = true
            platform.toast("ابتدا یک حساب Cloudflare اضافه کنید")
            return
        }
        if (!warnedTerms) {
            pendingWarnMethod = method
        } else {
            val started = TgProxyRuntime.createAction?.invoke(method, acct.id) == true
            if (!started) platform.toast("عملیات دیگری در حال اجرا است")
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Cloudflare Account Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = palette.cardSurface,
            border = BorderStroke(1.dp, palette.hairline),
            modifier = Modifier.fillMaxWidth(),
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
                            text = "حساب Cloudflare متصل",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                        )
                        Text(
                            text = activeAccount?.let { "${it.name} · ${it.authScheme.uppercase()}" }
                                ?: "برای ساخت Workers/Pages یک توکن یا کلید Global وارد کنید",
                            fontSize = 12.sp,
                            color = palette.textSecondary,
                        )
                    }
                    TextButton(
                        onClick = { showAddAccount = !showAddAccount },
                    ) {
                        Text(
                            text = if (showAddAccount) "بستن" else "+ افزودن حساب",
                            color = CF_ORANGE,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp,
                        )
                    }
                }

                if (accounts.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        accounts.forEach { acc ->
                            val selected = acc.id == activeAccount?.id
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) CF_ORANGE.copy(alpha = 0.16f) else palette.cardSecondary)
                                    .border(
                                        1.dp,
                                        if (selected) CF_ORANGE else palette.hairline,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .tactilePressClick(
                                        motion = motion,
                                        pressedScale = 0.96f,
                                        hapticOnClick = true,
                                        onClick = { CloudRuntime.selectAccount(acc.id) },
                                    )
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = acc.name,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) CF_ORANGE else palette.textPrimary,
                                )
                                Text(
                                    text = "✕",
                                    fontSize = 11.sp,
                                    color = palette.textTertiary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .tactilePressClick(motion = motion, onClick = { CloudRuntime.removeAccount(acc.id) })
                                        .padding(horizontal = 3.dp),
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = showAddAccount || accounts.isEmpty(),
                    enter = if (motion.isOff) fadeIn(snap()) else fadeIn(tween(180)) + expandVertically(tween(220, easing = MotionPolicy.EaseOutExpo)),
                    exit = if (motion.isOff) fadeOut(snap()) else fadeOut(tween(140)) + shrinkVertically(tween(180)),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = cfToken,
                            onValueChange = { cfToken = it },
                            label = { Text("API Token یا Global API Key", fontSize = 12.sp) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = cfEmail,
                            onValueChange = { cfEmail = it },
                            label = { Text("ایمیل Cloudflare (فقط برای Global API Key)", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = cfLabel,
                            onValueChange = { cfLabel = it },
                            label = { Text("نام دلخواه (اختیاری)", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            enabled = !verifyingAccount && cfToken.isNotBlank(),
                            onClick = {
                                verifyingAccount = true
                                scope.launch(Dispatchers.IO) {
                                    try {
                                        val action = CloudRuntime.verifyAndSaveAction
                                        val res = action?.invoke(cfToken, cfEmail, cfLabel)
                                            ?: Result.failure(IllegalStateException("ماژول Cloudflare آماده نیست"))
                                        withContext(Dispatchers.Main) {
                                            res.onSuccess { saved ->
                                                cfToken = ""
                                                cfEmail = ""
                                                cfLabel = ""
                                                showAddAccount = false
                                                platform.toast("حساب ${saved.name} با موفقیت متصل شد")
                                            }.onFailure { err ->
                                                platform.toast(err.message ?: "خطا در بررسی حساب Cloudflare")
                                            }
                                        }
                                    } finally {
                                        verifyingAccount = false
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CF_ORANGE, contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (verifyingAccount) {
                                CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (verifyingAccount) "در حال بررسی توکن…" else "تایید و ذخیره حساب", fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        // 2. Build Proxy Actions (Workers vs Pages)
        if (activeAccount != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.cardSurface,
                border = BorderStroke(1.dp, palette.hairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "ساخت پروکسی جدید تلگرام (WEB Proxy)",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = "پروکسی رسمی WEB Proxy تلگرام (نسخه ۱۲.۱۰ به بالا) روی اکانت شخصی کلادفلر شما با تست واقعی دیتاسنتر تلگرام.",
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                        lineHeight = 18.sp,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            enabled = !busy,
                            onClick = { triggerBuild(TgMethod.WORKERS) },
                            colors = ButtonDefaults.buttonColors(containerColor = CF_ORANGE, contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("ساخت با Workers", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            enabled = !busy,
                            onClick = { triggerBuild(TgMethod.PAGES) },
                            colors = ButtonDefaults.buttonColors(containerColor = TG_BLUE, contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("ساخت با Pages", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            if (TgProxyRuntime.scanAction?.invoke(activeAccount.id) != true) {
                                platform.toast("عملیات دیگری در حال اجرا است")
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("اسکن پروکسی‌های قدیمی (tgp-*) در این حساب", fontSize = 12.sp)
                    }
                }
            }
        }

        // Live progress card
        AnimatedVisibility(
            visible = progress != null,
            enter = enterScaleFade,
            exit = exitScaleFade,
        ) {
            progress?.let { p ->
                ProgressBannerCard(
                    progress = p,
                    paletteTextPrimary = palette.textPrimary,
                    paletteTextSecondary = palette.textSecondary,
                    cardSurface = palette.cardSecondary,
                    onCancel = { TgProxyRuntime.cancelAction?.invoke() },
                )
            }
        }

        // Orphaned resources
        if (orphans.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.cardSurface,
                border = BorderStroke(1.dp, palette.hairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "منابع باقی‌مانده در کلادفلر (${orphans.size})",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                    )
                    orphans.forEach { orphan ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${orphan.resource} (${orphan.method.titleFa})",
                                fontSize = 12.sp,
                                color = palette.textSecondary,
                            )
                            TextButton(
                                enabled = !busy,
                                onClick = { TgProxyRuntime.deleteOrphanAction?.invoke(orphan) },
                            ) {
                                Text("پاک‌سازی", color = TG_RED, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // Built Proxies List
        services.forEach { s ->
            val host = s.shownHost
            val link = host.takeIf { it.isNotBlank() }?.let { TgLink.appLink(it, s.secret) }
            val webLink = host.takeIf { it.isNotBlank() }?.let { TgLink.webLink(it, s.secret) }
            val cleanIps = cleanIpResults[s.id].orEmpty()

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.cardSurface,
                border = BorderStroke(1.dp, palette.hairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = host.ifBlank { s.resource },
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textPrimary,
                            )
                            Text(
                                text = "${s.method.titleFa} · ${stateDescriptionFa(s)}",
                                fontSize = 11.5.sp,
                                color = stateColor(s.state),
                            )
                        }
                        s.probe?.let { pr ->
                            if (pr.latencyMs > 0) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = TG_GREEN.copy(alpha = 0.14f),
                                ) {
                                    Text(
                                        text = "${pr.latencyMs} ms",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = TG_GREEN,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (link != null && s.state == TgState.READY) {
                            Button(
                                onClick = { platform.openUri(link) },
                                colors = ButtonDefaults.buttonColors(containerColor = TG_BLUE, contentColor = Color.White),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1.3f),
                            ) {
                                Text("اتصال در تلگرام", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            Button(
                                enabled = !busy,
                                onClick = { TgProxyRuntime.resumeAction?.invoke(s.id) },
                                colors = ButtonDefaults.buttonColors(containerColor = CF_ORANGE, contentColor = Color.White),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1.3f),
                            ) {
                                Text("ادامه / بررسی ساخت", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        if (link != null) {
                            OutlinedButton(
                                onClick = {
                                    platform.copyToClipboard(webLink ?: link)
                                    platform.toast("لینک WEB Proxy تلگرام کپی شد")
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("کپی لینک", fontSize = 12.sp)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TextButton(
                            enabled = !busy,
                            onClick = { TgProxyRuntime.checkAction?.invoke(s.id) },
                        ) {
                            Text("تست مجدد", fontSize = 11.5.sp, color = TG_BLUE)
                        }
                        if (s.state == TgState.READY && host.isNotBlank()) {
                            TextButton(
                                enabled = !scanningCleanIp,
                                onClick = {
                                    cleanIpServiceId = s.id
                                    scanningCleanIp = true
                                    scope.launch(Dispatchers.IO) {
                                        try {
                                            val picks = TgProxyRuntime.pickCleanIpAction?.invoke(host, s.secret).orEmpty()
                                            withContext(Dispatchers.Main) {
                                                cleanIpResults = cleanIpResults + (s.id to picks)
                                                if (picks.isEmpty()) {
                                                    platform.toast("آی‌پی تمیز پاسخگو پیدا نشد")
                                                }
                                            }
                                        } finally {
                                            scanningCleanIp = false
                                        }
                                    }
                                },
                            ) {
                                Text(
                                    if (scanningCleanIp && cleanIpServiceId == s.id) "اسکن آی‌پی…" else "آی‌پی تمیز",
                                    fontSize = 11.5.sp,
                                    color = TG_GREEN,
                                )
                            }
                            TextButton(
                                enabled = !busy,
                                onClick = {
                                    domainTarget = s
                                    selectedZone = null
                                    TgProxyRuntime.loadZonesAction?.invoke(s.id)
                                },
                            ) {
                                Text(
                                    if (s.domain != null) "دامنه: ${s.domain.host}" else "دامنه اختصاصی",
                                    fontSize = 11.5.sp,
                                    color = palette.textSecondary,
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            enabled = !busy,
                            onClick = { deleteTarget = s },
                        ) {
                            Text("حذف", fontSize = 11.5.sp, color = TG_RED)
                        }
                    }

                    if (cleanIps.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.cardSecondary)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "آی‌پی‌های تمیز تاییدشده روی این شبکه:",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TG_GREEN,
                            )
                            cleanIps.forEach { (ip, ms) ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .tactilePressClick(
                                            motion = motion,
                                            hapticOnClick = true,
                                            onClick = {
                                                platform.copyToClipboard(ip)
                                                platform.toast("$ip کپی شد")
                                            },
                                        )
                                        .padding(vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(ip, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = palette.textPrimary)
                                    Text("${ms} ms", fontSize = 11.5.sp, color = TG_GREEN, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingWarnMethod?.let { method ->
        AlertDialog(
            onDismissRequest = { pendingWarnMethod = null },
            title = { Text("قبل از ساخت پروکسی روی کلادفلر", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "قوانین Cloudflare اجرای سرویس‌های پروکسی را محدود می‌کند و ممکن است حساب رایگان را محدود کند؛ مسئولیت با خود کاربر است. حداکثر ${3} پروکسی در هر روش ساخته می‌شود.",
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        TgProxyRuntime.markTermsWarned()
                        val acct = activeAccount
                        pendingWarnMethod = null
                        if (acct != null) {
                            TgProxyRuntime.createAction?.invoke(method, acct.id)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CF_ORANGE),
                ) {
                    Text("ادامه")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingWarnMethod = null }) { Text("انصراف") }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("حذف پروکسی از Cloudflare؟", fontWeight = FontWeight.Bold) },
            text = {
                Text("منبع «${target.resource}» از حساب کلادفلر حذف می‌شود و لینک تلگرام آن از کار می‌افتد.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        val id = target.id
                        deleteTarget = null
                        if (target.state == TgState.LOST) {
                            TgProxyRuntime.forgetService(id)
                        } else {
                            TgProxyRuntime.deleteAction?.invoke(id)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TG_RED),
                ) {
                    Text("حذف")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("انصراف") }
            },
        )
    }

    domainTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { domainTarget = null },
            title = { Text("اتصال دامنه اختصاصی کلادفلر", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (target.domain != null) {
                        Text(
                            text = "دامنه فعلی: ${target.domain.host} (${if (target.domain.ready) "فعال" else "در انتظار تایید"})",
                            fontSize = 12.5.sp,
                            color = palette.textPrimary,
                        )
                        OutlinedButton(
                            enabled = !busy,
                            onClick = {
                                val id = target.id
                                domainTarget = null
                                TgProxyRuntime.detachDomainAction?.invoke(id)
                            },
                        ) {
                            Text("جداکردن دامنه", color = TG_RED)
                        }
                    } else if (zones.isEmpty()) {
                        Text(
                            text = "دامنه (Zone) فعالی در این حساب کلادفلر یافت نشد یا در حال بارگذاری است.",
                            fontSize = 12.5.sp,
                            color = palette.textSecondary,
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            zones.forEach { z ->
                                val picked = selectedZone?.id == z.id
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (picked) TG_BLUE.copy(alpha = 0.16f) else palette.cardSecondary)
                                        .border(1.dp, if (picked) TG_BLUE else palette.hairline, RoundedCornerShape(8.dp))
                                        .tactilePressClick(motion = motion, onClick = { selectedZone = z })
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                ) {
                                    Text(z.name, fontSize = 12.sp, color = palette.textPrimary)
                                }
                            }
                        }
                        OutlinedTextField(
                            value = domainLabel,
                            onValueChange = { domainLabel = it },
                            label = { Text("زیردامنه (مثلاً tg)", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                val z = selectedZone
                if (target.domain == null && z != null) {
                    Button(
                        enabled = !busy && domainLabel.isNotBlank(),
                        onClick = {
                            val id = target.id
                            val lbl = domainLabel
                            domainTarget = null
                            TgProxyRuntime.attachDomainAction?.invoke(id, z, lbl)
                        },
                    ) {
                        Text("اتصال دامنه")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { domainTarget = null }) { Text("بستن") }
            },
        )
    }
}

@Composable
private fun ProgressBannerCard(
    progress: TgProgress,
    paletteTextPrimary: Color,
    paletteTextSecondary: Color,
    cardSurface: Color,
    onCancel: () -> Unit,
) {
    val fraction = when (progress.step) {
        TgStep.ACCOUNT -> 0.25f
        TgStep.BUILD -> 0.55f
        TgStep.ACTIVATE -> 0.78f
        TgStep.TEST -> 0.92f
        TgStep.CLEANUP -> 0.65f
    }
    val stepText = when (progress.step) {
        TgStep.ACCOUNT -> "بررسی حساب کلادفلر…"
        TgStep.BUILD -> "آپلود اسکریپت روی Cloudflare…"
        TgStep.ACTIVATE -> "فعال‌سازی مسیر و انتظار استقرار…"
        TgStep.TEST -> "آزمایش واقعی اتصال با دیتاسنتر تلگرام…"
        TgStep.CLEANUP -> "پاک‌سازی منابع…"
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cardSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stepText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = paletteTextPrimary)
                TextButton(onClick = onCancel) {
                    Text("لغو", color = TG_RED, fontSize = 12.sp)
                }
            }
            LinearProgressIndicator(
                progress = { fraction },
                color = CF_ORANGE,
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
            )
            if (progress.op == TgOp.DOMAIN) {
                Text("اتصال دامنه و تست گواهی TLS…", fontSize = 11.5.sp, color = paletteTextSecondary)
            }
        }
    }
}

private fun stateColor(state: TgState): Color = when (state) {
    TgState.READY -> TG_GREEN
    TgState.BUILDING, TgState.PARTIAL -> CF_ORANGE
    TgState.ACTION, TgState.FAILED, TgState.LOST -> TG_RED
}

private fun stateDescriptionFa(s: TgService): String = when (s.state) {
    TgState.READY -> buildString {
        append("آماده")
        when (s.probe?.direct) {
            true -> append(" · مستقیم و VPN باز")
            false -> append(" · نیازمند آی‌پی تمیز یا VPN (گام ${s.probe.step ?: "پروب"})")
            null -> Unit
        }
    }
    TgState.BUILDING -> "در حال ساخت…"
    TgState.PARTIAL -> "ناقص (${s.reason ?: "قابل ادامه"})"
    TgState.ACTION -> when (s.reason) {
        "no_subdomain" -> "ساب‌دامین workers.dev در حساب فعال نیست"
        "rate_limited" -> "محدودیت موقت کلادفلر (کمی بعد امتحان کنید)"
        "account_full" -> "ظرفیت منابع رایگان پر است"
        else -> s.reason ?: "نیاز به اقدام"
    }
    TgState.FAILED -> "ناموفق (${s.reason ?: "خطا"})"
    TgState.LOST -> "حساب یا منبع یافت نشد (${s.reason ?: "از دست رفته"})"
}

private fun noticeTextFa(code: String, arg: Long): String = when (code) {
    "no_account" -> "ابتدا حساب کلادفلر معتبر را اضافه کنید"
    "limit" -> "حداکثر $arg پروکسی در هر روش مجاز است"
    "deleted" -> "پروکسی با موفقیت از کلادفلر حذف شد"
    "cannot_delete" -> "برای حذف از کلادفلر باید حساب متصل باشد"
    "delete_failed" -> "حذف ناموفق (HTTP $arg)"
    "rate_limited" -> "کلادفلر موقتاً محدود کرده است (کمی بعد تلاش کنید)"
    "no_permission" -> "توکن دسترسی کافی برای Workers/Pages/Domain ندارد"
    "auth" -> "توکن یا کلید کلادفلر نامعتبر یا منقضی است"
    "network" -> "خطای ارتباط با API کلادفلر"
    "scanned" -> if (arg > 0) "$arg منبع قدیمی یافت شد" else "منبع رهاشده‌ای یافت نشد"
    "domain_ok" -> "دامنه اختصاصی با موفقیت متصل و تایید شد"
    "domain_pending" -> "دامنه ثبت شد ولی هنوز پاسخ نداد؛ چند لحظه بعد تست مجدد بزنید"
    "domain_removed" -> "دامنه اختصاصی جدا شد"
    "domain_taken" -> "روی این زیردامنه رکورد DNS دیگری وجود دارد"
    "domain_permission" -> "توکن دسترسی DNS / Custom Domain ندارد"
    "bad_label" -> "نام زیردامنه معتبر نیست"
    "zone_pending" -> "نام‌سرورهای این دامنه هنوز روی کلادفلر فعال نشده است"
    else -> "عملیات تکمیل نشد"
}
