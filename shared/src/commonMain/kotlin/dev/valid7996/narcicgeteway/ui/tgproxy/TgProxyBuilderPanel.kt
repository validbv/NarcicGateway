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
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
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
        platform.toast(noticeText(n.code, n.arg))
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
            platform.toast(
                trRuntime(
                    en = "Add a Cloudflare account first",
                    fa = "ابتدا یک حساب Cloudflare اضافه کنید",
                    ar = "أضف حساب Cloudflare أولًا",
                    es = "Añade primero una cuenta de Cloudflare",
                    ru = "Сначала добавьте аккаунт Cloudflare",
                    zh = "请先添加 Cloudflare 账号",
                ),
            )
            return
        }
        if (!warnedTerms) {
            pendingWarnMethod = method
        } else {
            val started = TgProxyRuntime.createAction?.invoke(method, acct.id) == true
            if (!started) {
                platform.toast(
                    trRuntime(
                        en = "Another operation is already running",
                        fa = "عملیات دیگری در حال اجرا است",
                        ar = "توجد عملية أخرى قيد التنفيذ",
                        es = "Ya hay otra operación en curso",
                        ru = "Другая операция уже выполняется",
                        zh = "已有另一项操作正在进行",
                    ),
                )
            }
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
                            text = tr(
                                en = "Connected Cloudflare Account",
                                fa = "حساب Cloudflare متصل",
                                ar = "حساب Cloudflare المتصل",
                                es = "Cuenta de Cloudflare conectada",
                                ru = "Подключённый аккаунт Cloudflare",
                                zh = "已连接的 Cloudflare 账号",
                            ),
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                        )
                        Text(
                            text = activeAccount?.let { "${it.name} · ${it.authScheme.uppercase()}" }
                                ?: tr(
                                    en = "Enter an API token or Global Key to deploy Workers/Pages",
                                    fa = "برای ساخت Workers/Pages یک توکن یا کلید Global وارد کنید",
                                    ar = "أدخل رمز API أو Global Key لإنشاء Workers/Pages",
                                    es = "Ingresa un token API o Global Key para desplegar Workers/Pages",
                                    ru = "Введите API-токен или Global Key для развёртывания Workers/Pages",
                                    zh = "输入 API Token 或 Global Key 以部署 Workers/Pages",
                                ),
                            fontSize = 12.sp,
                            color = palette.textSecondary,
                        )
                    }
                    TextButton(
                        onClick = { showAddAccount = !showAddAccount },
                    ) {
                        Text(
                            text = if (showAddAccount) {
                                tr(en = "Close", fa = "بستن", ar = "إغلاق", es = "Cerrar", ru = "Закрыть", zh = "关闭")
                            } else {
                                tr(
                                    en = "+ Add Account",
                                    fa = "+ افزودن حساب",
                                    ar = "+ إضافة حساب",
                                    es = "+ Añadir cuenta",
                                    ru = "+ Добавить аккаунт",
                                    zh = "+ 添加账号",
                                )
                            },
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
                            label = {
                                Text(
                                    tr(
                                        en = "API Token or Global API Key",
                                        fa = "API Token یا Global API Key",
                                        ar = "رمز API أو Global API Key",
                                        es = "API Token o Global API Key",
                                        ru = "API Token или Global API Key",
                                        zh = "API Token 或 Global API Key",
                                    ),
                                    fontSize = 12.sp,
                                )
                            },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = cfEmail,
                            onValueChange = { cfEmail = it },
                            label = {
                                Text(
                                    tr(
                                        en = "Cloudflare Email (Global API Key only)",
                                        fa = "ایمیل Cloudflare (فقط برای Global API Key)",
                                        ar = "بريد Cloudflare (لـ Global API Key فقط)",
                                        es = "Correo de Cloudflare (solo para Global API Key)",
                                        ru = "Email Cloudflare (только для Global API Key)",
                                        zh = "Cloudflare 邮箱（仅用于 Global API Key）",
                                    ),
                                    fontSize = 12.sp,
                                )
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = cfLabel,
                            onValueChange = { cfLabel = it },
                            label = {
                                Text(
                                    tr(
                                        en = "Custom Name (optional)",
                                        fa = "نام دلخواه (اختیاری)",
                                        ar = "اسم مخصص (اختياري)",
                                        es = "Nombre personalizado (opcional)",
                                        ru = "Название (необязательно)",
                                        zh = "自定义名称（可选）",
                                    ),
                                    fontSize = 12.sp,
                                )
                            },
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
                                            ?: Result.failure(
                                                IllegalStateException(
                                                    trRuntime(
                                                        en = "Cloudflare module is not ready",
                                                        fa = "ماژول Cloudflare آماده نیست",
                                                        ar = "وحدة Cloudflare غير جاهزة",
                                                        es = "El módulo de Cloudflare no está listo",
                                                        ru = "Модуль Cloudflare не готов",
                                                        zh = "Cloudflare 模块尚未就绪",
                                                    ),
                                                ),
                                            )
                                        withContext(Dispatchers.Main) {
                                            res.onSuccess { saved ->
                                                cfToken = ""
                                                cfEmail = ""
                                                cfLabel = ""
                                                showAddAccount = false
                                                platform.toast(
                                                    trRuntime(
                                                        en = "Connected account ${saved.name}",
                                                        fa = "حساب ${saved.name} با موفقیت متصل شد",
                                                        ar = "تم توصيل الحساب ${saved.name} بنجاح",
                                                        es = "Cuenta ${saved.name} conectada correctamente",
                                                        ru = "Аккаунт ${saved.name} успешно подключён",
                                                        zh = "已成功连接账号 ${saved.name}",
                                                    ),
                                                )
                                            }.onFailure { err ->
                                                platform.toast(
                                                    err.message ?: trRuntime(
                                                        en = "Failed to verify Cloudflare account",
                                                        fa = "خطا در بررسی حساب Cloudflare",
                                                        ar = "فشل التحقق من حساب Cloudflare",
                                                        es = "Error al verificar la cuenta de Cloudflare",
                                                        ru = "Ошибка проверки аккаунта Cloudflare",
                                                        zh = "验证 Cloudflare 账号失败",
                                                    ),
                                                )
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
                            Text(
                                if (verifyingAccount) {
                                    tr(en = "Verifying token…", fa = "در حال بررسی توکن…", ar = "جارٍ التحقق من الرمز…", es = "Verificando token…", ru = "Проверка токена…", zh = "正在验证 Token…")
                                } else {
                                    tr(en = "Verify & Save Account", fa = "تایید و ذخیره حساب", ar = "تحقق واحفظ الحساب", es = "Verificar y guardar cuenta", ru = "Проверить и сохранить", zh = "验证并保存账号")
                                },
                                fontSize = 13.sp,
                            )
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
                        text = tr(
                            en = "Deploy New Telegram WEB Proxy",
                            fa = "ساخت پروکسی جدید تلگرام (WEB Proxy)",
                            ar = "إنشاء بروكسي تيليجرام جديد (WEB Proxy)",
                            es = "Crear nuevo proxy Telegram (WEB Proxy)",
                            ru = "Создать новый Telegram WEB Proxy",
                            zh = "部署新的 Telegram WEB Proxy",
                        ),
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = tr(
                            en = "Official Telegram WEB Proxy (v12.10+) deployed on your personal Cloudflare account with live Telegram datacenter testing.",
                            fa = "پروکسی رسمی WEB Proxy تلگرام (نسخه ۱۲.۱۰ به بالا) روی اکانت شخصی کلادفلر شما با تست واقعی دیتاسنتر تلگرام.",
                            ar = "بروكسي Telegram WEB الرسمي (الإصدار 12.10+) على حسابك الشخصي في Cloudflare مع اختبار فعلي لمراكز بيانات تيليجرام.",
                            es = "Proxy WEB oficial de Telegram (v12.10+) en tu cuenta personal de Cloudflare con prueba real de centro de datos.",
                            ru = "Официальный Telegram WEB Proxy (v12.10+) на вашем аккаунте Cloudflare с реальной проверкой дата-центра Telegram.",
                            zh = "基于您个人 Cloudflare 账号的官方 Telegram WEB Proxy（v12.10+），带真实 Telegram 机房连通性测试。",
                        ),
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
                            Text(
                                tr(
                                    en = "Build with Workers",
                                    fa = "ساخت با Workers",
                                    ar = "إنشاء بـ Workers",
                                    es = "Crear con Workers",
                                    ru = "Создать через Workers",
                                    zh = "用 Workers 部署",
                                ),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Button(
                            enabled = !busy,
                            onClick = { triggerBuild(TgMethod.PAGES) },
                            colors = ButtonDefaults.buttonColors(containerColor = TG_BLUE, contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                tr(
                                    en = "Build with Pages",
                                    fa = "ساخت با Pages",
                                    ar = "إنشاء بـ Pages",
                                    es = "Crear con Pages",
                                    ru = "Создать через Pages",
                                    zh = "用 Pages 部署",
                                ),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            if (TgProxyRuntime.scanAction?.invoke(activeAccount.id) != true) {
                                platform.toast(
                                    trRuntime(
                                        en = "Another operation is already running",
                                        fa = "عملیات دیگری در حال اجرا است",
                                        ar = "توجد عملية أخرى قيد التنفيذ",
                                        es = "Ya hay otra operación en curso",
                                        ru = "Другая операция уже выполняется",
                                        zh = "已有另一项操作正在进行",
                                    ),
                                )
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            tr(
                                en = "Scan legacy proxies (tgp-*) on this account",
                                fa = "اسکن پروکسی‌های قدیمی (tgp-*) در این حساب",
                                ar = "فحص البروكسيات القديمة (tgp-*) في هذا الحساب",
                                es = "Escanear proxies antiguos (tgp-*) en esta cuenta",
                                ru = "Сканировать старые прокси (tgp-*) в этом аккаунте",
                                zh = "扫描此账号上的旧代理（tgp-*）",
                            ),
                            fontSize = 12.sp,
                        )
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
                        text = tr(
                            en = "Leftover Cloudflare Resources (${orphans.size})",
                            fa = "منابع باقی‌مانده در کلادفلر (${orphans.size})",
                            ar = "موارد متبقية في Cloudflare (${orphans.size})",
                            es = "Recursos residuales en Cloudflare (${orphans.size})",
                            ru = "Оставшиеся ресурсы в Cloudflare (${orphans.size})",
                            zh = "Cloudflare 残留资源（${orphans.size}）",
                        ),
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
                                Text(
                                    tr(en = "Clean up", fa = "پاک‌سازی", ar = "تنظيف", es = "Limpiar", ru = "Очистить", zh = "清理"),
                                    color = TG_RED,
                                    fontSize = 12.sp,
                                )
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
                                text = "${s.method.titleFa} · ${stateDescription(s)}",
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
                                Text(
                                    tr(
                                        en = "Connect in Telegram",
                                        fa = "اتصال در تلگرام",
                                        ar = "اتصال في تيليجرام",
                                        es = "Conectar en Telegram",
                                        ru = "Подключить в Telegram",
                                        zh = "在 Telegram 中连接",
                                    ),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        } else {
                            Button(
                                enabled = !busy,
                                onClick = { TgProxyRuntime.resumeAction?.invoke(s.id) },
                                colors = ButtonDefaults.buttonColors(containerColor = CF_ORANGE, contentColor = Color.White),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1.3f),
                            ) {
                                Text(
                                    tr(
                                        en = "Resume / Verify",
                                        fa = "ادامه / بررسی ساخت",
                                        ar = "متابعة / تحقق",
                                        es = "Reanudar / Verificar",
                                        ru = "Продолжить / Проверить",
                                        zh = "继续 / 验证部署",
                                    ),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }

                        if (link != null) {
                            OutlinedButton(
                                onClick = {
                                    platform.copyToClipboard(webLink ?: link)
                                    platform.toast(
                                        trRuntime(
                                            en = "Telegram WEB Proxy link copied",
                                            fa = "لینک WEB Proxy تلگرام کپی شد",
                                            ar = "تم نسخ رابط Telegram WEB Proxy",
                                            es = "Enlace Telegram WEB Proxy copiado",
                                            ru = "Ссылка Telegram WEB Proxy скопирована",
                                            zh = "已复制 Telegram WEB Proxy 链接",
                                        ),
                                    )
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    tr(en = "Copy link", fa = "کپی لینک", ar = "نسخ الرابط", es = "Copiar enlace", ru = "Копировать", zh = "复制链接"),
                                    fontSize = 12.sp,
                                )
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
                            Text(
                                tr(en = "Re-test", fa = "تست مجدد", ar = "إعادة اختبار", es = "Reprobar", ru = "Повторить тест", zh = "重新测试"),
                                fontSize = 11.5.sp,
                                color = TG_BLUE,
                            )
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
                                                    platform.toast(
                                                        trRuntime(
                                                            en = "No responsive clean IP found",
                                                            fa = "آی‌پی تمیز پاسخگو پیدا نشد",
                                                            ar = "لم يتم العثور على IP نظيف مستجيب",
                                                            es = "No se encontró ninguna IP limpia disponible",
                                                            ru = "Не найдено рабочих чистых IP",
                                                            zh = "未找到可用的优选 IP",
                                                        ),
                                                    )
                                                }
                                            }
                                        } finally {
                                            scanningCleanIp = false
                                        }
                                    }
                                },
                            ) {
                                Text(
                                    if (scanningCleanIp && cleanIpServiceId == s.id) {
                                        tr(en = "Scanning IP…", fa = "اسکن آی‌پی…", ar = "فحص IP…", es = "Escaneando IP…", ru = "Поиск IP…", zh = "正在扫描 IP…")
                                    } else {
                                        tr(en = "Clean IP", fa = "آی‌پی تمیز", ar = "IP نظيف", es = "IP limpia", ru = "Чистый IP", zh = "优选 IP")
                                    },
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
                                    if (s.domain != null) {
                                        tr(
                                            en = "Domain: ${s.domain.host}",
                                            fa = "دامنه: ${s.domain.host}",
                                            ar = "النطاق: ${s.domain.host}",
                                            es = "Dominio: ${s.domain.host}",
                                            ru = "Домен: ${s.domain.host}",
                                            zh = "域名：${s.domain.host}",
                                        )
                                    } else {
                                        tr(
                                            en = "Custom domain",
                                            fa = "دامنه اختصاصی",
                                            ar = "نطاق مخصص",
                                            es = "Dominio propio",
                                            ru = "Свой домен",
                                            zh = "自定义域名",
                                        )
                                    },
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
                            Text(
                                tr(en = "Delete", fa = "حذف", ar = "حذف", es = "Eliminar", ru = "Удалить", zh = "删除"),
                                fontSize = 11.5.sp,
                                color = TG_RED,
                            )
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
                                text = tr(
                                    en = "Verified Clean IPs on this network:",
                                    fa = "آی‌پی‌های تمیز تاییدشده روی این شبکه:",
                                    ar = "عناوين IP النظيفة المُتحقق منها على هذه الشبكة:",
                                    es = "IPs limpias verificadas en esta red:",
                                    ru = "Проверенные чистые IP в этой сети:",
                                    zh = "当前网络已验证的优选 IP：",
                                ),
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
                                                platform.toast(
                                                    trRuntime(
                                                        en = "Copied $ip",
                                                        fa = "$ip کپی شد",
                                                        ar = "تم نسخ $ip",
                                                        es = "$ip copiada",
                                                        ru = "Скопировано: $ip",
                                                        zh = "已复制 $ip",
                                                    ),
                                                )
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
            title = {
                Text(
                    tr(
                        en = "Before Deploying on Cloudflare",
                        fa = "قبل از ساخت پروکسی روی کلادفلر",
                        ar = "قبل إنشاء البروكسي على Cloudflare",
                        es = "Antes de desplegar en Cloudflare",
                        ru = "Перед созданием прокси на Cloudflare",
                        zh = "在 Cloudflare 部署代理之前",
                    ),
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    tr(
                        en = "Cloudflare terms restrict running proxy services and may limit free accounts; you proceed at your own responsibility. Maximum 3 proxies per method.",
                        fa = "قوانین Cloudflare اجرای سرویس‌های پروکسی را محدود می‌کند و ممکن است حساب رایگان را محدود کند؛ مسئولیت با خود کاربر است. حداکثر 3 پروکسی در هر روش ساخته می‌شود.",
                        ar = "تقيد شروط Cloudflare تشغيل خدمات البروكسي وقد تحد من الحسابات المجانية؛ الاستخدام على مسؤوليتك. الحد الأقصى 3 بروكسيات لكل طريقة.",
                        es = "Las condiciones de Cloudflare restringen los proxies y pueden limitar cuentas gratuitas; procedes bajo tu responsabilidad. Máximo 3 proxies por método.",
                        ru = "Правила Cloudflare ограничивают прокси-сервисы и могут ограничить бесплатный аккаунт; вы действуете на свой риск. Максимум 3 прокси на каждый метод.",
                        zh = "Cloudflare 条款限制运行代理服务并可能限制免费账号；请自行承担风险。每种方式最多创建 3 个代理。",
                    ),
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
                    Text(tr(en = "Continue", fa = "ادامه", ar = "متابعة", es = "Continuar", ru = "Продолжить", zh = "继续"))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingWarnMethod = null }) {
                    Text(tr(en = "Cancel", fa = "انصراف", ar = "إلغاء", es = "Cancelar", ru = "Отмена", zh = "取消"))
                }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = {
                Text(
                    tr(
                        en = "Delete Proxy from Cloudflare?",
                        fa = "حذف پروکسی از Cloudflare؟",
                        ar = "حذف البروكسي من Cloudflare؟",
                        es = "¿Eliminar proxy de Cloudflare?",
                        ru = "Удалить прокси из Cloudflare?",
                        zh = "从 Cloudflare 删除此代理？",
                    ),
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    tr(
                        en = "Resource \"${target.resource}\" will be deleted from your Cloudflare account and its Telegram link will stop working.",
                        fa = "منبع «${target.resource}» از حساب کلادفلر حذف می‌شود و لینک تلگرام آن از کار می‌افتد.",
                        ar = "سيُحذف المورد «${target.resource}» من حساب Cloudflare وسيتوقف رابط تيليجرام الخاص به.",
                        es = "El recurso «${target.resource}» se eliminará de tu cuenta Cloudflare y su enlace de Telegram dejará de funcionar.",
                        ru = "Ресурс «${target.resource}» будет удалён из аккаунта Cloudflare, а ссылка Telegram перестанет работать.",
                        zh = "资源“${target.resource}”将从 Cloudflare 账号中删除，其 Telegram 链接也将失效。",
                    ),
                )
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
                    Text(tr(en = "Delete", fa = "حذف", ar = "حذف", es = "Eliminar", ru = "Удалить", zh = "删除"))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(tr(en = "Cancel", fa = "انصراف", ar = "إلغاء", es = "Cancelar", ru = "Отмена", zh = "取消"))
                }
            },
        )
    }

    domainTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { domainTarget = null },
            title = {
                Text(
                    tr(
                        en = "Attach Custom Cloudflare Domain",
                        fa = "اتصال دامنه اختصاصی کلادفلر",
                        ar = "ربط نطاق Cloudflare مخصص",
                        es = "Conectar dominio propio de Cloudflare",
                        ru = "Привязать свой домен Cloudflare",
                        zh = "绑定 Cloudflare 自定义域名",
                    ),
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (target.domain != null) {
                        val domainStatus = if (target.domain.ready) {
                            tr(en = "active", fa = "فعال", ar = "نشط", es = "activo", ru = "активен", zh = "已生效")
                        } else {
                            tr(en = "pending", fa = "در انتظار تایید", ar = "قيد التحقق", es = "pendiente", ru = "ожидание", zh = "等待验证")
                        }
                        Text(
                            text = tr(
                                en = "Current domain: ${target.domain.host} ($domainStatus)",
                                fa = "دامنه فعلی: ${target.domain.host} ($domainStatus)",
                                ar = "النطاق الحالي: ${target.domain.host} ($domainStatus)",
                                es = "Dominio actual: ${target.domain.host} ($domainStatus)",
                                ru = "Текущий домен: ${target.domain.host} ($domainStatus)",
                                zh = "当前域名：${target.domain.host}（$domainStatus）",
                            ),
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
                            Text(
                                tr(
                                    en = "Detach domain",
                                    fa = "جداکردن دامنه",
                                    ar = "فصل النطاق",
                                    es = "Desvincular dominio",
                                    ru = "Отвязать домен",
                                    zh = "解绑域名",
                                ),
                                color = TG_RED,
                            )
                        }
                    } else if (zones.isEmpty()) {
                        Text(
                            text = tr(
                                en = "No active DNS zone found in this Cloudflare account or still loading.",
                                fa = "دامنه (Zone) فعالی در این حساب کلادفلر یافت نشد یا در حال بارگذاری است.",
                                ar = "لم يتم العثور على نطاق (Zone) نشط في حساب Cloudflare أو لا يزال قيد التحميل.",
                                es = "No se encontró ninguna zona DNS activa en esta cuenta o aún está cargando.",
                                ru = "Активная DNS-зона не найдена в этом аккаунте или ещё загружается.",
                                zh = "此 Cloudflare 账号下未找到有效域名区域或仍在加载中。",
                            ),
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
                            label = {
                                Text(
                                    tr(
                                        en = "Subdomain (e.g. tg)",
                                        fa = "زیردامنه (مثلاً tg)",
                                        ar = "النطاق الفرعي (مثل tg)",
                                        es = "Subdominio (ej. tg)",
                                        ru = "Поддомен (напр. tg)",
                                        zh = "子域名（如 tg）",
                                    ),
                                    fontSize = 12.sp,
                                )
                            },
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
                        Text(
                            tr(
                                en = "Attach domain",
                                fa = "اتصال دامنه",
                                ar = "ربط النطاق",
                                es = "Conectar dominio",
                                ru = "Привязать домен",
                                zh = "绑定域名",
                            ),
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { domainTarget = null }) {
                    Text(tr(en = "Close", fa = "بستن", ar = "إغلاق", es = "Cerrar", ru = "Закрыть", zh = "关闭"))
                }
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
        TgStep.ACCOUNT -> tr(
            en = "Checking Cloudflare account…",
            fa = "بررسی حساب کلادفلر…",
            ar = "جارٍ التحقق من حساب Cloudflare…",
            es = "Verificando cuenta de Cloudflare…",
            ru = "Проверка аккаунта Cloudflare…",
            zh = "正在检查 Cloudflare 账号…",
        )
        TgStep.BUILD -> tr(
            en = "Uploading script to Cloudflare…",
            fa = "آپلود اسکریپت روی Cloudflare…",
            ar = "جارٍ رفع السكربت على Cloudflare…",
            es = "Subiendo script a Cloudflare…",
            ru = "Загрузка скрипта в Cloudflare…",
            zh = "正在上传脚本至 Cloudflare…",
        )
        TgStep.ACTIVATE -> tr(
            en = "Activating route & waiting for deployment…",
            fa = "فعال‌سازی مسیر و انتظار استقرار…",
            ar = "تفعيل المسار وانتظار النشر…",
            es = "Activando ruta y esperando despliegue…",
            ru = "Активация маршрута и ожидание развёртывания…",
            zh = "正在激活路由并等待部署…",
        )
        TgStep.TEST -> tr(
            en = "Testing live Telegram datacenter connection…",
            fa = "آزمایش واقعی اتصال با دیتاسنتر تلگرام…",
            ar = "اختبار الاتصال الفعلي مع مركز بيانات تيليجرام…",
            es = "Probando conexión real al centro de datos de Telegram…",
            ru = "Проверка подключения к дата-центру Telegram…",
            zh = "正在实测连接 Telegram 机房…",
        )
        TgStep.CLEANUP -> tr(
            en = "Cleaning up resources…",
            fa = "پاک‌سازی منابع…",
            ar = "تنظيف الموارد…",
            es = "Limpiando recursos…",
            ru = "Очистка ресурсов…",
            zh = "正在清理资源…",
        )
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
                    Text(
                        tr(en = "Cancel", fa = "لغو", ar = "إلغاء", es = "Cancelar", ru = "Отмена", zh = "取消"),
                        color = TG_RED,
                        fontSize = 12.sp,
                    )
                }
            }
            LinearProgressIndicator(
                progress = { fraction },
                color = CF_ORANGE,
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
            )
            if (progress.op == TgOp.DOMAIN) {
                Text(
                    tr(
                        en = "Attaching domain & verifying TLS certificate…",
                        fa = "اتصال دامنه و تست گواهی TLS…",
                        ar = "ربط النطاق واختبار شهادة TLS…",
                        es = "Conectando dominio y probando certificado TLS…",
                        ru = "Привязка домена и проверка TLS-сертификата…",
                        zh = "正在绑定域名并测试 TLS 证书…",
                    ),
                    fontSize = 11.5.sp,
                    color = paletteTextSecondary,
                )
            }
        }
    }
}

private fun stateColor(state: TgState): Color = when (state) {
    TgState.READY -> TG_GREEN
    TgState.BUILDING, TgState.PARTIAL -> CF_ORANGE
    TgState.ACTION, TgState.FAILED, TgState.LOST -> TG_RED
}

@Composable
private fun stateDescription(s: TgService): String = when (s.state) {
    TgState.READY -> {
        val readyLabel = tr(en = "Ready", fa = "آماده", ar = "جاهز", es = "Listo", ru = "Готов", zh = "就绪")
        when (s.probe?.direct) {
            true -> readyLabel + tr(
                en = " · direct & VPN open",
                fa = " · مستقیم و VPN باز",
                ar = " · مباشر وعبر VPN",
                es = " · directo y VPN abierto",
                ru = " · прямой и через VPN",
                zh = " · 直连与 VPN 均可用",
            )
            false -> {
                val step = s.probe.step ?: tr(en = "probe", fa = "پروب", ar = "فحص", es = "sondeo", ru = "тест", zh = "探测")
                readyLabel + tr(
                    en = " · requires clean IP or VPN (step $step)",
                    fa = " · نیازمند آی‌پی تمیز یا VPN (گام $step)",
                    ar = " · يتطلب IP نظيفًا أو VPN (خطوة $step)",
                    es = " · requiere IP limpia o VPN (paso $step)",
                    ru = " · нужен чистый IP или VPN (шаг $step)",
                    zh = " · 需要优选 IP 或 VPN（步骤 $step）",
                )
            }
            null -> readyLabel
        }
    }
    TgState.BUILDING -> tr(en = "Building…", fa = "در حال ساخت…", ar = "قيد الإنشاء…", es = "Creando…", ru = "Создание…", zh = "正在部署…")
    TgState.PARTIAL -> {
        val tail = s.reason ?: tr(en = "resumable", fa = "قابل ادامه", ar = "قابل للاستئناف", es = "reanudable", ru = "можно продолжить", zh = "可恢复")
        tr(
            en = "Incomplete ($tail)",
            fa = "ناقص ($tail)",
            ar = "غير مكتمل ($tail)",
            es = "Incompleto ($tail)",
            ru = "Не завершено ($tail)",
            zh = "未完成（$tail）",
        )
    }
    TgState.ACTION -> when (s.reason) {
        "no_subdomain" -> tr(
            en = "workers.dev subdomain is not enabled on account",
            fa = "ساب‌دامین workers.dev در حساب فعال نیست",
            ar = "النطاق الفرعي workers.dev غير مفعّل في الحساب",
            es = "El subdominio workers.dev no está habilitado en la cuenta",
            ru = "Поддомен workers.dev не активирован в аккаунте",
            zh = "此账号尚未启用 workers.dev 子域名",
        )
        "rate_limited" -> tr(
            en = "Cloudflare rate limit reached (try again shortly)",
            fa = "محدودیت موقت کلادفلر (کمی بعد امتحان کنید)",
            ar = "تم الوصول إلى حد Cloudflare المؤقت (حاول بعد قليل)",
            es = "Límite temporal de Cloudflare (reintenta en breve)",
            ru = "Временное ограничение Cloudflare (попробуйте позже)",
            zh = "Cloudflare 速率限制（请稍后再试）",
        )
        "account_full" -> tr(
            en = "Free resource quota is full",
            fa = "ظرفیت منابع رایگان پر است",
            ar = "تم استنفاد حصة الموارد المجانية",
            es = "Cuota de recursos gratuitos llena",
            ru = "Лимит бесплатных ресурсов исчерпан",
            zh = "免费资源配额已满",
        )
        else -> s.reason ?: tr(
            en = "Action required",
            fa = "نیاز به اقدام",
            ar = "يلزم إجراء",
            es = "Requiere acción",
            ru = "Требуется действие",
            zh = "需要处理",
        )
    }
    TgState.FAILED -> {
        val reason = s.reason ?: tr(en = "error", fa = "خطا", ar = "خطأ", es = "error", ru = "ошибка", zh = "错误")
        tr(
            en = "Failed ($reason)",
            fa = "ناموفق ($reason)",
            ar = "فشل ($reason)",
            es = "Falló ($reason)",
            ru = "Ошибка ($reason)",
            zh = "失败（$reason）",
        )
    }
    TgState.LOST -> {
        val reason = s.reason ?: tr(en = "missing", fa = "از دست رفته", ar = "مفقود", es = "perdido", ru = "утерян", zh = "丢失")
        tr(
            en = "Account or resource not found ($reason)",
            fa = "حساب یا منبع یافت نشد ($reason)",
            ar = "لم يتم العثور على الحساب أو المورد ($reason)",
            es = "Cuenta o recurso no encontrado ($reason)",
            ru = "Аккаунт или ресурс не найден ($reason)",
            zh = "未找到账号或资源（$reason）",
        )
    }
}

private fun noticeText(code: String, arg: Long): String = when (code) {
    "no_account" -> trRuntime(
        en = "Add a valid Cloudflare account first",
        fa = "ابتدا حساب کلادفلر معتبر را اضافه کنید",
        ar = "أضف حساب Cloudflare صالحًا أولًا",
        es = "Añade primero una cuenta válida de Cloudflare",
        ru = "Сначала добавьте действительный аккаунт Cloudflare",
        zh = "请先添加有效的 Cloudflare 账号",
    )
    "limit" -> trRuntime(
        en = "Maximum $arg proxies allowed per method",
        fa = "حداکثر $arg پروکسی در هر روش مجاز است",
        ar = "يُسمح بحد أقصى $arg بروكسيات لكل طريقة",
        es = "Máximo $arg proxies permitidos por método",
        ru = "Максимум $arg прокси для каждого метода",
        zh = "每种方式最多允许 $arg 个代理",
    )
    "deleted" -> trRuntime(
        en = "Proxy deleted from Cloudflare",
        fa = "پروکسی با موفقیت از کلادفلر حذف شد",
        ar = "تم حذف البروكسي من Cloudflare",
        es = "Proxy eliminado de Cloudflare",
        ru = "Прокси удалён из Cloudflare",
        zh = "已从 Cloudflare 删除代理",
    )
    "cannot_delete" -> trRuntime(
        en = "Connect the account to delete from Cloudflare",
        fa = "برای حذف از کلادفلر باید حساب متصل باشد",
        ar = "يجب اتصال الحساب للحذف من Cloudflare",
        es = "Conecta la cuenta para eliminar desde Cloudflare",
        ru = "Для удаления из Cloudflare аккаунт должен быть подключён",
        zh = "需要连接账号才能从 Cloudflare 删除",
    )
    "delete_failed" -> trRuntime(
        en = "Delete failed (HTTP $arg)",
        fa = "حذف ناموفق (HTTP $arg)",
        ar = "فشل الحذف (HTTP $arg)",
        es = "Error al eliminar (HTTP $arg)",
        ru = "Не удалось удалить (HTTP $arg)",
        zh = "删除失败（HTTP $arg）",
    )
    "rate_limited" -> trRuntime(
        en = "Cloudflare rate limited temporarily (try again later)",
        fa = "کلادفلر موقتاً محدود کرده است (کمی بعد تلاش کنید)",
        ar = "قيّد Cloudflare الطلبات مؤقتًا (أعد المحاولة لاحقًا)",
        es = "Cloudflare limitó las peticiones temporalmente",
        ru = "Cloudflare временно ограничил запросы (попробуйте позже)",
        zh = "Cloudflare 临时限流（请稍后再试）",
    )
    "no_permission" -> trRuntime(
        en = "Token lacks permissions for Workers/Pages/Domain",
        fa = "توکن دسترسی کافی برای Workers/Pages/Domain ندارد",
        ar = "الرمز يفتقر لصلاحيات Workers/Pages/Domain",
        es = "El token no tiene permisos suficientes para Workers/Pages/Dominios",
        ru = "У токена недостаточно прав для Workers/Pages/Domain",
        zh = "Token 缺少 Workers/Pages/Domain 权限",
    )
    "auth" -> trRuntime(
        en = "Cloudflare token or key is invalid or expired",
        fa = "توکن یا کلید کلادفلر نامعتبر یا منقضی است",
        ar = "رمز أو مفتاح Cloudflare غير صالح أو منتهي الصلاحية",
        es = "Token o clave de Cloudflare inválido o caducado",
        ru = "Токен или ключ Cloudflare недействителен или истёк",
        zh = "Cloudflare Token 或密钥无效或已过期",
    )
    "network" -> trRuntime(
        en = "Cloudflare API connection error",
        fa = "خطای ارتباط با API کلادفلر",
        ar = "خطأ في الاتصال بواجهة Cloudflare API",
        es = "Error de conexión con la API de Cloudflare",
        ru = "Ошибка связи с API Cloudflare",
        zh = "Cloudflare API 连接错误",
    )
    "scanned" -> if (arg > 0) {
        trRuntime(
            en = "Found $arg legacy resource(s)",
            fa = "$arg منبع قدیمی یافت شد",
            ar = "تم العثور على $arg موارد قديمة",
            es = "Se encontraron $arg recursos antiguos",
            ru = "Найдено старых ресурсов: $arg",
            zh = "发现 $arg 个旧资源",
        )
    } else {
        trRuntime(
            en = "No orphaned resources found",
            fa = "منبع رهاشده‌ای یافت نشد",
            ar = "لم يتم العثور على موارد مهجورة",
            es = "No se encontraron recursos huérfanos",
            ru = "Осиротевшие ресурсы не найдены",
            zh = "未发现残留资源",
        )
    }
    "domain_ok" -> trRuntime(
        en = "Custom domain attached and verified",
        fa = "دامنه اختصاصی با موفقیت متصل و تایید شد",
        ar = "تم ربط النطاق المخصص والتحقق منه بنجاح",
        es = "Dominio propio conectado y verificado",
        ru = "Свой домен привязан и подтверждён",
        zh = "自定义域名已绑定并验证通过",
    )
    "domain_pending" -> trRuntime(
        en = "Domain registered but not responding yet; re-test shortly",
        fa = "دامنه ثبت شد ولی هنوز پاسخ نداد؛ چند لحظه بعد تست مجدد بزنید",
        ar = "تم تسجيل النطاق لكنه لم يستجب بعد؛ أعد الاختبار قريبًا",
        es = "Dominio registrado, sin respuesta aún; prueba en unos momentos",
        ru = "Домен зарегистрирован, но ещё не отвечает; проверьте чуть позже",
        zh = "域名已注册但尚未响应，请稍后重新测试",
    )
    "domain_removed" -> trRuntime(
        en = "Custom domain detached",
        fa = "دامنه اختصاصی جدا شد",
        ar = "تم فصل النطاق المخصص",
        es = "Dominio propio desvinculado",
        ru = "Свой домен отвязан",
        zh = "自定义域名已解绑",
    )
    "domain_taken" -> trRuntime(
        en = "Another DNS record already exists on this subdomain",
        fa = "روی این زیردامنه رکورد DNS دیگری وجود دارد",
        ar = "يوجد سجل DNS آخر على هذا النطاق الفرعي",
        es = "Ya existe otro registro DNS en este subdominio",
        ru = "На этом поддомене уже существует другая DNS-запись",
        zh = "此子域名上已存在其他 DNS 记录",
    )
    "domain_permission" -> trRuntime(
        en = "Token lacks DNS / Custom Domain permissions",
        fa = "توکن دسترسی DNS / Custom Domain ندارد",
        ar = "الرمز يفتقر لصلاحية DNS / النطاق المخصص",
        es = "El token no tiene permisos de DNS / Dominio propio",
        ru = "У токена нет прав на DNS / Custom Domain",
        zh = "Token 缺少 DNS / 自定义域名权限",
    )
    "bad_label" -> trRuntime(
        en = "Invalid subdomain name",
        fa = "نام زیردامنه معتبر نیست",
        ar = "اسم النطاق الفرعي غير صالح",
        es = "Nombre de subdominio no válido",
        ru = "Недопустимое имя поддомена",
        zh = "子域名名称无效",
    )
    "zone_pending" -> trRuntime(
        en = "Domain nameservers are not active on Cloudflare yet",
        fa = "نام‌سرورهای این دامنه هنوز روی کلادفلر فعال نشده است",
        ar = "خوادم الأسماء لهذا النطاق غير مفعلة على Cloudflare بعد",
        es = "Los servidores DNS de este dominio aún no están activos en Cloudflare",
        ru = "Серверы имён домена ещё не активны в Cloudflare",
        zh = "此域名的域名服务器尚未在 Cloudflare 生效",
    )
    else -> trRuntime(
        en = "Operation did not complete",
        fa = "عملیات تکمیل نشد",
        ar = "لم تكتمل العملية",
        es = "La operación no se completó",
        ru = "Операция не завершена",
        zh = "操作未完成",
    )
}
