package dev.valid7996.narcicgeteway.ui.windscribe

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.config.WindscribePreset
import dev.valid7996.narcicgeteway.domain.windscribe.LocalWindscribeActions
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeAccount
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeBuiltInServers
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeLoginChallenge
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import kotlinx.coroutines.launch

val WINDSCRIBE_ACCENT = Color(0xFF0284C7)

/**
 * Windscribe management panel ported from Blackdey (`WindscribePage`):
 * - Native auth (username, password, 2FA, inline ASCII CAPTCHA)
 * - Monthly quota & remaining GB readout with auto-refresh on panel open
 * - Anti-censorship Protocol Tweaks (`J - Iran Junk Packets`, default OFF) + Server Routing: Auto
 * - Manual `.conf` / `wireguard://` file or paste import fallback
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WindscribeManagementPanel(
    cardColor: Color,
    repository: ConfigRepository? = null,
    showConnectionOptionsExpanded: Boolean = false,
    onAuthenticated: (WindscribeAccount) -> Unit = {},
) {
    val actions = LocalWindscribeActions.current
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()
    val accounts by WindscribeRuntime.accounts.collectAsStateWithLifecycle()
    val activeId by WindscribeRuntime.activeAccountId.collectAsStateWithLifecycle()
    val useTweaks by WindscribeRuntime.useProtocolTweaks.collectAsStateWithLifecycle()
    val preset by WindscribeRuntime.preset.collectAsStateWithLifecycle()
    val preferredWgPort by WindscribeRuntime.preferredWgPort.collectAsStateWithLifecycle()
    val portMap by WindscribeRuntime.portMap.collectAsStateWithLifecycle()
    val storedRelay by WindscribeRuntime.apiRelayUrl.collectAsStateWithLifecycle()
    val busy by WindscribeRuntime.busy.collectAsStateWithLifecycle()
    val runtimeError by WindscribeRuntime.error.collectAsStateWithLifecycle()
    val challenge by WindscribeRuntime.challenge.collectAsStateWithLifecycle()
    val emailSent by WindscribeRuntime.emailSent.collectAsStateWithLifecycle()

    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var twoFa by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var captchaAnswer by remember { mutableStateOf("") }
    var showAddForm by remember { mutableStateOf(accounts.isEmpty()) }
    var showAdvanced by remember { mutableStateOf(showConnectionOptionsExpanded) }
    var relayDraft by remember(storedRelay) { mutableStateOf(storedRelay) }
    var addEmailText by remember { mutableStateOf("") }
    var infoBanner by remember { mutableStateOf<String?>(null) }
    var showImportDialog by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }

    // Refresh quota silently when opening panel (matches Blackdey WindscribePage LaunchedEffect)
    LaunchedEffect(activeId, actions) {
        if (actions != null && accounts.any { it.sessionValid && it.sessionAuthHash.isNotBlank() }) {
            runCatching { actions.refreshSessionOnly() }
        }
    }

    if (actions == null) {
        Surface(
            color = WINDSCRIBE_ACCENT.copy(alpha = 0.12f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "کنترلر حساب Windscribe در این حالت متصل نیست.",
                style = MaterialTheme.typography.bodySmall,
                color = WINDSCRIBE_ACCENT,
                modifier = Modifier.padding(12.dp),
            )
        }
        return
    }

    infoBanner?.let { banner ->
        Surface(
            color = Color(0xFF10B981).copy(alpha = 0.14f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = banner,
                color = Color(0xFF10B981),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(10.dp),
            )
        }
    }

    runtimeError?.let { err ->
        Surface(
            color = Color(0xFFEF4444).copy(alpha = 0.12f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = err,
                color = Color(0xFFEF4444),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(10.dp),
            )
        }
    }

    challenge?.let { activeChallenge ->
        WindscribeCaptchaCard(
            challenge = activeChallenge,
            answer = captchaAnswer,
            busy = busy,
            onAnswerChange = { captchaAnswer = it },
            onSubmit = {
                scope.launch {
                    actions.submitCaptcha(captchaAnswer).onSuccess { acc ->
                        captchaAnswer = ""
                        username = ""
                        password = ""
                        twoFa = ""
                        showAddForm = false
                        infoBanner = "ورود به حساب ${acc.username} انجام و مکان‌ها همگام‌سازی شدند"
                        onAuthenticated(acc)
                    }
                }
            },
            onRefresh = {
                scope.launch {
                    captchaAnswer = ""
                    actions.refreshCaptcha()
                }
            },
            onCancel = {
                captchaAnswer = ""
                actions.cancelChallenge()
            },
        )
    }

    // Signed-in accounts + quota card
    if (accounts.isNotEmpty()) {
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "حساب‌های Windscribe (${accounts.size})",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                scope.launch {
                                    actions.refreshActiveAccountAndServers().onSuccess { count ->
                                        infoBanner = "$count مکان Windscribe آماده شد"
                                    }
                                }
                            },
                        ) {
                            Text(if (busy) "..." else "به‌روزرسانی مکان‌ها")
                        }
                        TextButton(onClick = { showAddForm = !showAddForm }) {
                            Text(if (showAddForm) "بستن" else "+ حساب")
                        }
                    }
                }

                accounts.forEach { acc ->
                    val isSelected = acc.id == activeId
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) WINDSCRIBE_ACCENT.copy(alpha = 0.12f) else Color.Transparent,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isSelected) WINDSCRIBE_ACCENT.copy(alpha = 0.5f) else Color.Gray.copy(alpha = 0.22f),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                scope.launch { actions.switchAccount(acc.id) }
                            },
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    !acc.sessionValid -> Color(0xFFEF4444)
                                                    isSelected -> Color(0xFF10B981)
                                                    else -> Color.Gray
                                                },
                                            ),
                                    )
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        Text(
                                            text = acc.username.ifBlank { acc.id },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = if (acc.premium) Color(0xFFF59E0B).copy(alpha = 0.18f) else WINDSCRIBE_ACCENT.copy(alpha = 0.14f),
                                    ) {
                                        Text(
                                            text = if (acc.premium) "حساب Pro" else "حساب رایگان",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (acc.premium) Color(0xFFD97706) else WINDSCRIBE_ACCENT,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                TextButton(
                                    enabled = !busy,
                                    onClick = { scope.launch { actions.logoutAccount(acc.id) } },
                                ) {
                                    Text("خروج", color = Color(0xFFEF4444))
                                }
                            }

                            if (!acc.sessionValid) {
                                Text(
                                    text = "نشست Windscribe منقضی شده؛ دوباره وارد شوید.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFEF4444),
                                )
                            } else {
                                Text(
                                    text = acc.usageSummaryText(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (acc.isUnlimited) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurface,
                                )
                                val maxQuota = acc.quotaBytes
                                val usedQuota = acc.usedBytes
                                if (maxQuota != null && maxQuota > 0L && usedQuota != null) {
                                    val ratio = (usedQuota.toFloat() / maxQuota.toFloat()).coerceIn(0f, 1f)
                                    LinearProgressIndicator(
                                        progress = { ratio },
                                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                                        color = if (ratio > 0.9f) Color(0xFFEF4444) else WINDSCRIBE_ACCENT,
                                        trackColor = Color.Gray.copy(alpha = 0.2f),
                                    )
                                }
                            }

                            if (isSelected && acc.sessionValid && !acc.verified) {
                                if (!acc.email.isNullOrBlank()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = if (emailSent) "ایمیل تأیید ارسال شد (${acc.email})" else "ایمیل تأیید نشده (${acc.email})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFFD97706),
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(
                                            enabled = !busy && !emailSent,
                                            onClick = { scope.launch { actions.resendVerificationEmail() } },
                                        ) { Text("ارسال تأیید") }
                                    }
                                } else if (!acc.premium) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        OutlinedTextField(
                                            value = addEmailText,
                                            onValueChange = { addEmailText = it },
                                            label = { Text("افزودن ایمیل (۱۰ گیگ هدیه)") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                        )
                                        OutlinedButton(
                                            enabled = !busy && addEmailText.isNotBlank(),
                                            onClick = {
                                                scope.launch {
                                                    actions.addEmailAddress(addEmailText).onSuccess {
                                                        addEmailText = ""
                                                        infoBanner = "ایمیل ثبت شد و لینک تأیید ارسال گردید"
                                                    }
                                                }
                                            },
                                        ) { Text("ثبت") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Native sign-in form
    AnimatedVisibility(visible = showAddForm || accounts.isEmpty()) {
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "ورود به حساب Windscribe",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "نام کاربری و رمز مستقیم به سرور Windscribe فرستاده می‌شود؛ رمز در برنامه ذخیره نمی‌شود و فقط نشست ورود نگه داشته می‌شود.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it; WindscribeRuntime.setError(null) },
                    label = { Text("نام کاربری") },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; WindscribeRuntime.setError(null) },
                    label = { Text("رمز عبور") },
                    singleLine = true,
                    enabled = !busy,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        TextButton(onClick = { showPassword = !showPassword }) {
                            Text(if (showPassword) "مخفی" else "نمایش")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = twoFa,
                    onValueChange = { twoFa = it.filter(Char::isDigit).take(8) },
                    label = { Text("کد تأیید دومرحله‌ای (در صورت نیاز)") },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        enabled = !busy && username.isNotBlank() && password.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = WINDSCRIBE_ACCENT),
                        onClick = {
                            scope.launch {
                                actions.login(username, password, twoFa).onSuccess { acc ->
                                    username = ""
                                    password = ""
                                    twoFa = ""
                                    showAddForm = false
                                    infoBanner = "ورود موفق (${acc.username}) و ساخت کانفیگ‌های WireGuard انجام شد"
                                    onAuthenticated(acc)
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = Color.White,
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Text("ورود و همگام‌سازی")
                        }
                    }

                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            platform.openUri(WindscribeBuiltInServers.SIGNUP_URL)
                            infoBanner = "صفحه ساخت حساب رایگان Windscribe در مرورگر باز شد."
                        },
                    ) {
                        Text("ساخت حساب")
                    }
                }
            }
        }
    }

    // Anti-censorship & Protocol Tweaks Card (mirrors Blackdey WsSettings + Routing Auto)
    Surface(
        color = cardColor,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Protocol Tweaks (ضد سانسور WireGuard)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (useTweaks && preset == WindscribePreset.IRAN_JUNK) {
                            "فعال · J - Iran Junk Packets (Jc=4 · Jmin=40 · Jmax=70)"
                        } else {
                            "غیرفعال (پیش‌فرض · WireGuard خالص)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = useTweaks,
                    onCheckedChange = {
                        WindscribeRuntime.setProtocolTweaks(it)
                        actions.refreshProtocolLabels()
                    },
                )
            }

            if (useTweaks) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    WindscribePreset.entries.forEach { entry ->
                        FilterChip(
                            selected = preset == entry,
                            onClick = {
                                WindscribeRuntime.setPreset(entry)
                                actions.refreshProtocolLabels()
                            },
                            label = { Text(entry.displayLabel, fontSize = 12.sp) },
                        )
                    }
                }
                Text(
                    text = "قبل از دست‌دادن WireGuard چند بسته‌ی تصادفی می‌فرستد؛ اگر اتصال برقرار نشد خاموشش کنید.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("مسیریابی و تنظیمات پیشرفته", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Routing: Auto · Port $preferredWgPort",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { showAdvanced = !showAdvanced }) {
                    Text(if (showAdvanced) "بستن" else "تنظیم")
                }
            }

            AnimatedVisibility(visible = showAdvanced) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val wgPorts = portMap.wgPorts.ifEmpty { listOf(443, 80, 53, 1194, 65142) }
                    Text(
                        text = "پورت WireGuard",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        wgPorts.forEach { port ->
                            FilterChip(
                                selected = preferredWgPort == port,
                                onClick = {
                                    WindscribeRuntime.setPreferredWgPort(port)
                                    actions.refreshProtocolLabels()
                                },
                                label = { Text(port.toString(), fontSize = 12.sp) },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = relayDraft,
                        onValueChange = { relayDraft = it },
                        label = { Text("رله یا پروکسی اختصاصی API (اختیاری)") },
                        placeholder = { Text("socks5://127.0.0.1:1080 یا https://worker.dev") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                WindscribeRuntime.setApiRelayUrl(relayDraft)
                                infoBanner = if (relayDraft.isBlank()) "رله API پاک شد" else "رله API ذخیره شد"
                            },
                        ) { Text("ذخیره رله API") }
                        if (repository != null) {
                            OutlinedButton(
                                enabled = !busy,
                                onClick = {
                                    scope.launch {
                                        actions.refreshActiveAccountAndServers()
                                            .onSuccess { count -> infoBanner = "$count مکان Windscribe دریافت شد" }
                                    }
                                },
                            ) { Text("همگام‌سازی مکان‌ها") }
                        }
                    }
                }
            }
        }
    }

    // Fallback manual .conf / wireguard:// import card (matches Blackdey WindscribePage)
    Surface(
        color = cardColor,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "وارد کردن فایل .conf یا لینک WireGuard",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "اگر سرور احراز هویت Windscribe در دسترس نبود، فایل .conf ساخته‌شده از پنل وب را مستقیم وارد کنید.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        scope.launch {
                            val picked = platform.pickFileBytes() ?: return@launch
                            val text = picked.bytes.decodeToString()
                            val cleanHint = picked.name.substringAfterLast('/')
                                .removeSuffix(".conf")
                                .removePrefix("Windscribe-")
                                .replace('-', ' ')
                                .trim()
                                .takeIf { it.isNotBlank() }
                            actions.importWireGuardConf(text, cleanHint)
                                .onSuccess { count -> infoBanner = "$count کانفیگ Windscribe اضافه شد" }
                                .onFailure { err -> WindscribeRuntime.setError(err.message) }
                        }
                    },
                ) { Text("انتخاب فایل .conf") }

                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = { showImportDialog = true },
                ) { Text("چسباندن متن / لینک") }
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("وارد کردن کانفیگ WireGuard") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = importText,
                            onValueChange = { importText = it },
                            label = { Text("[Interface] / wireguard://...") },
                            minLines = 4,
                            maxLines = 8,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    TextButton(
                        onClick = {
                            platform.readClipboard()?.let { clip -> importText = clip }
                        },
                    ) { Text("خواندن از کلیپ‌بورد") }
                }
            },
            confirmButton = {
                Button(
                    enabled = importText.isNotBlank(),
                    onClick = {
                        val payload = importText
                        showImportDialog = false
                        importText = ""
                        scope.launch {
                            actions.importWireGuardConf(payload)
                                .onSuccess { count -> infoBanner = "$count کانفیگ Windscribe اضافه شد" }
                                .onFailure { err -> WindscribeRuntime.setError(err.message) }
                        }
                    },
                ) { Text("افزودن") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("انصراف") }
            },
        )
    }
}

@Composable
private fun WindscribeCaptchaCard(
    challenge: WindscribeLoginChallenge,
    answer: String,
    busy: Boolean,
    onAnswerChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onRefresh: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.5.dp, WINDSCRIBE_ACCENT),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "کپچای امنیتی Windscribe",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = WINDSCRIBE_ACCENT,
            )
            if (challenge.wrongPreviousAnswer) {
                Text(
                    text = "پاسخ کپچا درست نبود؛ کپچای تازه را حل کنید.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFEF4444),
                )
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF0D1117))
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp),
                ) {
                    Text(
                        text = challenge.asciiArt,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 8.sp,
                        lineHeight = 9.sp,
                        color = Color(0xFF58D68D),
                    )
                }
            }
            OutlinedTextField(
                value = answer,
                onValueChange = { onAnswerChange(it.take(16)) },
                label = { Text("پاسخ کپچا") },
                singleLine = true,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    enabled = !busy && answer.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = WINDSCRIBE_ACCENT),
                    onClick = onSubmit,
                    modifier = Modifier.weight(1f),
                ) { Text("تأیید و ورود") }
                OutlinedButton(enabled = !busy, onClick = onRefresh) { Text("تازه") }
                TextButton(enabled = !busy, onClick = onCancel) { Text("لغو") }
            }
        }
    }
}
