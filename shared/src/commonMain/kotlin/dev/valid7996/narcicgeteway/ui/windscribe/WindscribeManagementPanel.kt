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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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
import dev.valid7996.narcicgeteway.domain.config.WindscribeProtocol
import dev.valid7996.narcicgeteway.domain.windscribe.LocalWindscribeActions
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeAccount
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeBuiltInServers
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeLoginChallenge
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime
import dev.valid7996.narcicgeteway.ui.format.formatBytes
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import kotlinx.coroutines.launch

val WINDSCRIBE_ACCENT = Color(0xFF0284C7)

/**
 * Shared Windscribe account authentication, quota display, CAPTCHA challenge, and engine config
 * panel used inside both [WindscribeAuthDialogHost] and the Windscribe section of EnginesScreen.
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
    val protocol by WindscribeRuntime.protocol.collectAsStateWithLifecycle()
    val useAwg by WindscribeRuntime.useAwgObfuscation.collectAsStateWithLifecycle()
    val splitTcp by WindscribeRuntime.useSplitTcp.collectAsStateWithLifecycle()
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
    var showOptions by remember { mutableStateOf(showConnectionOptionsExpanded) }
    var relayDraft by remember(storedRelay) { mutableStateOf(storedRelay) }
    var addEmailText by remember { mutableStateOf("") }
    var infoBanner by remember { mutableStateOf<String?>(null) }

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

    // Interactive ASCII CAPTCHA Challenge (when Windscribe requires verification)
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
                        infoBanner = "ورود به حساب ${acc.username} انجام و سرورها همگام‌سازی شد"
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

    // Accounts list & Quota Card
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
                                        infoBanner = "وضعیت حساب و $count سرور Windscribe به‌روزرسانی شد"
                                    }
                                }
                            },
                        ) {
                            Text(if (busy) "..." else "به‌روزرسانی")
                        }
                        TextButton(onClick = { showAddForm = !showAddForm }) {
                            Text(if (showAddForm) "بستن" else "+ حساب جدید")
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
                                    Text(
                                        text = acc.username.ifBlank { acc.id },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Surface(
                                        shape = CircleShape,
                                        color = if (acc.premium) Color(0xFFF59E0B).copy(alpha = 0.18f) else WINDSCRIBE_ACCENT.copy(alpha = 0.14f),
                                    ) {
                                        Text(
                                            text = if (acc.premium) "PRO" else "رایگان",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (acc.premium) Color(0xFFD97706) else WINDSCRIBE_ACCENT,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        scope.launch { actions.logoutAccount(acc.id) }
                                    },
                                ) {
                                    Text("خروج", color = Color(0xFFEF4444))
                                }
                            }

                            if (!acc.sessionValid) {
                                Text(
                                    text = "نشست منقضی شده — لطفاً دوباره وارد شوید",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFEF4444),
                                )
                            } else if (acc.quotaBytes != null && acc.usedBytes != null && !acc.premium) {
                                val total = acc.quotaBytes.coerceAtLeast(1L)
                                val ratio = (acc.usedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                val remain = acc.remainingBytes ?: 0L
                                Text(
                                    text = "مصرف ماهانه: ${formatBytes(acc.usedBytes)} از ${formatBytes(acc.quotaBytes)} — باقی‌مانده: ${formatBytes(remain)}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                LinearProgressIndicator(
                                    progress = { ratio },
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                                    color = if (ratio > 0.9f) Color(0xFFEF4444) else WINDSCRIBE_ACCENT,
                                    trackColor = Color.Gray.copy(alpha = 0.2f),
                                )
                            } else if (acc.premium) {
                                Text(
                                    text = "ترافیک نامحدود فعال",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF10B981),
                                )
                            }

                            if (isSelected && acc.sessionValid && !acc.verified) {
                                if (!acc.email.isNullOrBlank()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = if (emailSent) "ایمیل تأیید ارسال شد (${acc.email})" else "ایمیل هنوز تأیید نشده (${acc.email})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFFD97706),
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(
                                            enabled = !busy && !emailSent,
                                            onClick = { scope.launch { actions.resendVerificationEmail() } },
                                        ) {
                                            Text("ارسال تأیید")
                                        }
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        OutlinedTextField(
                                            value = addEmailText,
                                            onValueChange = { addEmailText = it },
                                            label = { Text("افزودن ایمیل (۱۰ گیگابایت هدیه)") },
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

    // Login Form Card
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
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it; WindscribeRuntime.setError(null) },
                    label = { Text("نام کاربری Windscribe") },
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
                    onValueChange = { twoFa = it },
                    label = { Text("کد دو مرحله‌ای (اختیاری)") },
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
                                    infoBanner = "ورود موفق (${acc.username}) و دریافت لیست سرورها انجام شد!"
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
                            infoBanner = "صفحه ساخت حساب Windscribe در مرورگر باز شد. پس از ساخت اکانت و دریافت Username، اینجا وارد شوید."
                        },
                    ) {
                        Text("ساخت حساب")
                    }
                }
            }
        }
    }

    // Engine Protocol & Anti-Censorship Configuration Card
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
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showOptions = !showOptions },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "پروتکل و تنظیمات ضد سانسور Windscribe",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "پروتکل فعلی: ${protocol.displayLabel} · پورت WG $preferredWgPort",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = if (showOptions) "بستن" else "تنظیم",
                    color = WINDSCRIBE_ACCENT,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            AnimatedVisibility(visible = showOptions) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider()
                    Text(
                        text = "انتخاب پروتکل",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        WindscribeProtocol.entries.forEach { entry ->
                            FilterChip(
                                selected = protocol == entry,
                                onClick = {
                                    WindscribeRuntime.setProtocol(entry)
                                    actions.refreshProtocolLabels()
                                },
                                label = { Text(entry.displayLabel, fontSize = 12.sp) },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("حالت AmneziaWG (دور زدن DPI وی‌گارد)", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "افزودن بسته‌های تصادفی برای عبور WireGuard در اینترنت ایران",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = useAwg,
                            onCheckedChange = { WindscribeRuntime.setUseAwgObfuscation(it) },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("رله خردکننده OpenVPN TCP Split", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "تکه‌تکه کردن دست‌دادن اولیه در حالت OpenVPN TCP",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = splitTcp,
                            onCheckedChange = { WindscribeRuntime.setUseSplitTcp(it) },
                        )
                    }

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
                                onClick = { WindscribeRuntime.setPreferredWgPort(port) },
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
                                        if (WindscribeRuntime.hasUsableAccount()) {
                                            actions.refreshActiveAccountAndServers().onSuccess { count ->
                                                infoBanner = "$count سرور Windscribe دریافت شد"
                                            }
                                        } else {
                                            val added = repository.ensureBuiltInWindscribeServers()
                                            infoBanner = "لیست پایه Windscribe همگام‌سازی شد ($added)"
                                        }
                                    }
                                },
                            ) { Text("همگام‌سازی سرورها") }
                        }
                    }
                }
            }
        }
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
                text = "تأیید امنیتی Windscribe (CAPTCHA)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = WINDSCRIBE_ACCENT,
            )
            if (challenge.wrongPreviousAnswer) {
                Text(
                    text = "پاسخ قبلی صحیح نبود؛ کاراکترهای جدید را وارد کنید.",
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
                        fontSize = 10.sp,
                        lineHeight = 11.sp,
                        color = Color(0xFF58D68D),
                    )
                }
            }
            OutlinedTextField(
                value = answer,
                onValueChange = onAnswerChange,
                label = { Text("متن داخل تصویر بالا") },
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
