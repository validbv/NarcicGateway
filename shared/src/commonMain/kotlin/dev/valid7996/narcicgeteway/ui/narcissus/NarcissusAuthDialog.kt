package dev.valid7996.narcicgeteway.ui.narcissus

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusAccount
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusActions
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusSignInState
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.platform.decodeDataUrlImageBitmap
import dev.valid7996.narcicgeteway.ui.servers.LocalNarcissusActions
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val FXA_SIGNUP_URL = "https://accounts.firefox.com/signup?context=fx_desktop_v3&service=sync&action=email"

@Composable
fun NarcissusAuthDialogHost(
    onAuthCompleteAndConnect: () -> Unit,
) {
    val actions = LocalNarcissusActions.current ?: return
    var activePrompt by remember { mutableStateOf<NarcissusRuntime.AuthPromptRequest?>(null) }

    LaunchedEffect(Unit) {
        NarcissusRuntime.authPrompts.collect { req ->
            activePrompt = req
        }
    }

    val prompt = activePrompt ?: return
    NarcissusAuthDialog(
        prompt = prompt,
        actions = actions,
        onDismiss = { activePrompt = null },
        onAuthenticatedReady = {
            val shouldConnect = prompt.autoConnectAfterAuth
            activePrompt = null
            if (shouldConnect) onAuthCompleteAndConnect()
        },
    )
}

@Composable
private fun NarcissusAuthDialog(
    prompt: NarcissusRuntime.AuthPromptRequest,
    actions: NarcissusActions,
    onDismiss: () -> Unit,
    onAuthenticatedReady: () -> Unit,
) {
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val accounts by NarcissusRuntime.accounts.collectAsStateWithLifecycle()

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var challengeInput by remember { mutableStateOf("") }
    var signInState by remember { mutableStateOf<NarcissusSignInState?>(null) }
    var pollGeneration by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var statusError by remember { mutableStateOf<String?>(prompt.reason) }
    var infoBanner by remember { mutableStateOf<String?>(null) }

    var showRelaySection by remember { mutableStateOf(false) }
    var apiRelay by remember { mutableStateOf("") }
    var apiRelayEnabled by remember { mutableStateOf(false) }
    var sharedRelayEnabled by remember { mutableStateOf(true) }
    var transport by remember { mutableStateOf(NarcissusProfile.TRANSPORT_H2) }

    LaunchedEffect(actions) {
        actions.refreshAccounts()
        actions.loadNetworkSettings().onSuccess { net ->
            apiRelay = net.apiRelay
            apiRelayEnabled = net.apiRelayEnabled
            sharedRelayEnabled = net.sharedRelayEnabled
        }
    }

    LaunchedEffect(actions) {
        NarcissusRuntime.browserSignInResult.collect { started ->
            signInState = started
            statusError = null
            challengeInput = ""
            pollGeneration++
        }
    }

    val currentSignIn = signInState
    LaunchedEffect(currentSignIn?.step, currentSignIn?.captcha) {
        challengeInput = ""
    }

    LaunchedEffect(currentSignIn?.id, currentSignIn?.step, pollGeneration) {
        val activeId = currentSignIn?.id?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (currentSignIn.isTerminal || currentSignIn.needsInput) return@LaunchedEffect
        while (isActive) {
            delay(900)
            val polled = actions.pollSignIn(activeId).getOrNull() ?: continue
            signInState = polled
            if (polled.step == NarcissusSignInState.STEP_DONE) {
                actions.refreshAccounts()
                infoBanner = "پروفایل و احراز هویت حساب Firefox با موفقیت انجام شد!"
                if (prompt.autoConnectAfterAuth) {
                    delay(450)
                    onAuthenticatedReady()
                }
                break
            }
            if (polled.isTerminal || polled.needsInput) break
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val active = signInState
            if (active != null && !active.isTerminal) {
                scope.launch { actions.cancelSignIn(active.id) }
            }
        }
    }

    val corePresent = remember(actions) { actions.isCoreAvailable() }
    val surfaceColor = if (isDark) Color(0xFF151822) else Color(0xFFFDFDFE)
    val cardColor = if (isDark) Color(0xFF1E2231) else Color(0xFFF2F4F8)
    val accent = Color(0xFFFF7139)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(18.dp),
        containerColor = surfaceColor,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "ساخت پروفایل و احراز هویت Firefox VPN",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = prompt.serverName,
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!corePresent) {
                    BannerBox(
                        text = "فایل هسته Narcissus در این نسخه هنوز بیلد/بارگذاری نشده است. پس از اجرای بیلد native روی گیت‌هاب این بخش فعال می‌شود.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                BannerBox(
                    text = "برای اتصال به سرورهای آماده Firefox VPN باید ابتدا یک پروفایل حساب Firefox بسازید و احراز هویت کنید (هر حساب ۵۰ گیگابایت سهمیه رایگان ماهانه دارد).",
                    color = if (isDark) Color(0xFF60A5FA) else Color(0xFF1D4ED8),
                )

                statusError?.takeIf { it.isNotBlank() }?.let { err ->
                    BannerBox(text = err, color = MaterialTheme.colorScheme.error)
                }

                infoBanner?.takeIf { it.isNotBlank() }?.let { ok ->
                    BannerBox(text = ok, color = Color(0xFF10B981))
                }

                if (accounts.isNotEmpty()) {
                    Text(
                        text = "حساب‌های متصل (${accounts.size})",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        accounts.forEach { acc ->
                            AccountItemCard(
                                account = acc,
                                cardColor = cardColor,
                                accent = accent,
                                busy = busy,
                                onActivate = {
                                    scope.launch {
                                        busy = true
                                        actions.activateAccount(acc.id).onFailure { statusError = it.message }
                                        busy = false
                                    }
                                },
                                onRefresh = {
                                    scope.launch {
                                        busy = true
                                        actions.refreshAccountUsage(acc.id).onFailure { statusError = it.message }
                                        busy = false
                                    }
                                },
                                onReauth = {
                                    if (acc.hasPassword) {
                                        scope.launch {
                                            busy = true
                                            statusError = null
                                            actions.reauthAccount(acc.id)
                                                .onSuccess { signInState = it }
                                                .onFailure { statusError = it.message }
                                            busy = false
                                        }
                                    } else if (actions.supportsEmbeddedBrowserSignIn) {
                                        NarcissusRuntime.openBrowserSignIn()
                                    } else {
                                        email = acc.email
                                        statusError = "رمز عبور حساب ذخیره نشده است؛ رمز را وارد و دوباره احراز هویت کنید."
                                    }
                                },
                                onRemove = {
                                    scope.launch {
                                        busy = true
                                        actions.removeAccount(acc.id).onFailure { statusError = it.message }
                                        busy = false
                                    }
                                },
                            )
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                }

                val challenge = signInState
                if (challenge != null && !challenge.isTerminal) {
                    SignInChallengeCard(
                        state = challenge,
                        challengeInput = challengeInput,
                        onChallengeInputChange = { challengeInput = it },
                        busy = busy,
                        cardColor = cardColor,
                        onSubmit = {
                            scope.launch {
                                busy = true
                                statusError = null
                                actions.submitSignInInput(challenge.id, challengeInput)
                                    .onSuccess { next ->
                                        val unchanged = next.step == challenge.step &&
                                            next.captcha == challenge.captcha &&
                                            next.error == challenge.error
                                        signInState = if (unchanged && !next.isTerminal) {
                                            next.copy(
                                                step = NarcissusSignInState.STEP_WORKING,
                                                message = "در حال بررسی...",
                                            )
                                        } else {
                                            next
                                        }
                                        challengeInput = ""
                                        pollGeneration++
                                    }
                                    .onFailure { statusError = it.message }
                                busy = false
                            }
                        },
                        onCancel = {
                            scope.launch {
                                actions.cancelSignIn(challenge.id)
                                signInState = null
                                challengeInput = ""
                            }
                        },
                    )
                } else {
                    if (challenge?.step == NarcissusSignInState.STEP_FAILED && (challenge.error.isNotBlank() || challenge.errorCode.isNotBlank())) {
                        BannerBox(text = localizeSignInError(challenge), color = MaterialTheme.colorScheme.error)
                    }

                    Text(
                        text = "ورود یا ساخت پروفایل جدید Firefox",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )

                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("ایمیل حساب Firefox") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("رمز عبور") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            enabled = !busy && email.isNotBlank() && password.isNotBlank() && corePresent,
                            onClick = {
                                scope.launch {
                                    busy = true
                                    statusError = null
                                    actions.startEmailSignIn(email, password)
                                        .onSuccess { signInState = it }
                                        .onFailure { statusError = it.message }
                                    busy = false
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = accent),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("احراز هویت و ذخیره پروفایل", maxLines = 1)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (actions.supportsEmbeddedBrowserSignIn) {
                            OutlinedButton(
                                enabled = !busy && corePresent,
                                onClick = { NarcissusRuntime.openBrowserSignIn() },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("ورود با مرورگر درون‌برنامه", fontSize = 12.sp, maxLines = 1)
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                if (actions.supportsEmbeddedBrowserSignIn) {
                                    NarcissusRuntime.openBrowserSignIn()
                                } else {
                                    platform.openUri(FXA_SIGNUP_URL)
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("ساخت حساب رایگان", fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }

                // Network / Relay / Transport controls
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(cardColor)
                        .clickable { showRelaySection = !showRelaySection }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (showRelaySection) "بستن تنظیمات Relay و پروتکل" else "تنظیمات عبور از محدودیت (Relay / HTTP3)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(if (showRelaySection) "▲" else "▼", fontSize = 12.sp)
                }

                if (showRelaySection) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(cardColor)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                NarcissusProfile.TRANSPORT_H2 to "HTTP/2",
                                NarcissusProfile.TRANSPORT_H3 to "HTTP/3 QUIC",
                            ).forEach { (id, label) ->
                                val selected = transport == id
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (selected) accent.copy(alpha = 0.2f) else Color.Transparent)
                                        .border(
                                            1.dp,
                                            if (selected) accent else Color.Gray.copy(alpha = 0.35f),
                                            RoundedCornerShape(8.dp),
                                        )
                                        .clickable { transport = id }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Relay اشتراکی بازیابی Guardian", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = sharedRelayEnabled, onCheckedChange = { sharedRelayEnabled = it })
                        }

                        OutlinedTextField(
                            value = apiRelay,
                            onValueChange = {
                                apiRelay = it
                                apiRelayEnabled = it.isNotBlank()
                            },
                            label = { Text("آدرس Relay شخصی (اختیاری)") },
                            placeholder = { Text("https://my-worker.workers.dev") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        OutlinedButton(
                            enabled = !busy && corePresent,
                            onClick = {
                                scope.launch {
                                    busy = true
                                    actions.saveNetworkSettings(apiRelay, apiRelayEnabled, sharedRelayEnabled, transport)
                                        .onSuccess { infoBanner = "تنظیمات شبکه Narcissus ذخیره شد" }
                                        .onFailure { statusError = it.message }
                                    busy = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("ذخیره تنظیمات شبکه")
                        }
                    }
                }
            }
        },
        confirmButton = {
            val hasReady = accounts.any { it.isReady }
            if (hasReady) {
                Button(
                    onClick = onAuthenticatedReady,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                ) {
                    Text(if (prompt.autoConnectAfterAuth) "اتصال به سرور" else "تایید")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("بستن")
            }
        },
    )
}

@Composable
private fun BannerBox(text: String, color: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .padding(10.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun AccountItemCard(
    account: NarcissusAccount,
    cardColor: Color,
    accent: Color,
    busy: Boolean,
    onActivate: () -> Unit,
    onRefresh: () -> Unit,
    onReauth: () -> Unit,
    onRemove: () -> Unit,
) {
    val statusColor = when (account.status) {
        NarcissusAccount.STATUS_READY -> Color(0xFF10B981)
        NarcissusAccount.STATUS_REAUTH_REQUIRED -> MaterialTheme.colorScheme.error
        else -> Color(0xFFF59E0B)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(cardColor)
            .border(
                1.dp,
                if (account.active) accent.copy(alpha = 0.6f) else Color.Gray.copy(alpha = 0.2f),
                RoundedCornerShape(12.dp),
            )
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = account.email.ifBlank { account.name.ifBlank { account.id } },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = when {
                    account.active -> "فعال"
                    account.status == NarcissusAccount.STATUS_READY -> "آماده"
                    account.status == NarcissusAccount.STATUS_REAUTH_REQUIRED -> "نیاز به ورود"
                    account.status == NarcissusAccount.STATUS_RESERVED -> "سهمیه پر"
                    else -> "نامشخص"
                },
                style = MaterialTheme.typography.labelSmall,
                color = statusColor,
                fontWeight = FontWeight.Bold,
            )
        }

        val usage = account.usage
        if (usage != null && !usage.unlimited && usage.limitBytes > 0) {
            val usedGiB = (usage.usedBytes.toDouble() / (1024.0 * 1024.0 * 1024.0) * 10).roundToInt() / 10.0
            val limitGiB = (usage.limitBytes.toDouble() / (1024.0 * 1024.0 * 1024.0) * 10).roundToInt() / 10.0
            val fraction = (account.usedPercent / 100.0).toFloat().coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)),
                color = if (fraction > 0.9f) MaterialTheme.colorScheme.error else accent,
            )
            Text(
                text = "$usedGiB از $limitGiB گیگابایت مصرف شده",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (!account.active && account.isReady) {
                TextButton(enabled = !busy, onClick = onActivate) { Text("انتخاب", fontSize = 11.sp) }
            }
            if (account.status == NarcissusAccount.STATUS_REAUTH_REQUIRED) {
                TextButton(enabled = !busy, onClick = onReauth) { Text("ورود مجدد", fontSize = 11.sp) }
            }
            TextButton(enabled = !busy, onClick = onRefresh) { Text("بروزرسانی", fontSize = 11.sp) }
            TextButton(enabled = !busy, onClick = onRemove) {
                Text("حذف", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun SignInChallengeCard(
    state: NarcissusSignInState,
    challengeInput: String,
    onChallengeInputChange: (String) -> Unit,
    busy: Boolean,
    cardColor: Color,
    onSubmit: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(cardColor)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!state.needsInput) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(
                    text = state.message.ifBlank { "در حال ارتباط با حساب Firefox..." },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            TextButton(onClick = onCancel) { Text("لغو") }
        } else {
            val label = when (state.step) {
                NarcissusSignInState.STEP_EMAIL_CODE -> "کد تایید ارسال‌شده به ایمیل"
                NarcissusSignInState.STEP_TOTP -> "کد دو مرحله‌ای (Authenticator)"
                NarcissusSignInState.STEP_UNBLOCK_CODE -> "کد رفع مسدودیت ارسال‌شده به ایمیل"
                NarcissusSignInState.STEP_CAPTCHA -> "حروف داخل کادر امنیتی (CAPTCHA)"
                else -> "کد تایید"
            }
            val promptText = when (state.step) {
                NarcissusSignInState.STEP_CAPTCHA -> "تایید امنیتی (CAPTCHA): حروف یا اعداد تصویر زیر را وارد کنید."
                else -> state.message.ifBlank { label }
            }
            Text(promptText, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            if (state.error.isNotBlank() || state.errorCode.isNotBlank()) {
                Text(
                    text = localizeSignInError(state),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (state.step == NarcissusSignInState.STEP_CAPTCHA || state.captcha.isNotBlank()) {
                val captchaBitmap = remember(state.captcha) {
                    if (state.captcha.isNotBlank()) decodeDataUrlImageBitmap(state.captcha) else null
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 104.dp, max = 188.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White)
                        .border(1.5.dp, Color(0xFFCBD5E1), RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        captchaBitmap != null -> {
                            Image(
                                bitmap = captchaBitmap,
                                contentDescription = "تصویر امنیتی CAPTCHA",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 84.dp, max = 168.dp),
                            )
                        }
                        state.captcha.isNotBlank() -> {
                            AsyncImage(
                                model = state.captcha,
                                contentDescription = "تصویر امنیتی CAPTCHA",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 84.dp, max = 168.dp),
                            )
                        }
                        else -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text(
                                    text = "در حال دریافت تصویر امنیتی...",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFF475569),
                                )
                            }
                        }
                    }
                }
            }
            OutlinedTextField(
                value = challengeInput,
                onValueChange = onChallengeInputChange,
                label = { Text(label) },
                placeholder = if (state.step == NarcissusSignInState.STEP_CAPTCHA) {
                    { Text("حروف تصویر را وارد کنید") }
                } else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = { if (!busy && challengeInput.isNotBlank()) onSubmit() },
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !busy && challengeInput.isNotBlank(),
                    onClick = onSubmit,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("ارسال")
                }
                OutlinedButton(enabled = !busy, onClick = onCancel) {
                    Text("لغو")
                }
            }
        }
    }
}

private fun localizeSignInError(state: NarcissusSignInState): String {
    val base = when (state.errorCode) {
        "no_account" -> "حساب Firefox با این ایمیل ثبت نشده است. ابتدا با دکمه «ساخت حساب رایگان» ثبت‌نام را کامل کنید و سپس اینجا وارد شوید."
        "wrong_password" -> "رمز عبور حساب Firefox اشتباه است."
        "no_password" -> "این حساب با Google یا Apple ساخته شده و رمز ندارد؛ از مرورگر برای ورود استفاده کنید."
        "too_many_attempts" -> "تعداد تلاش‌ها زیاد بوده است؛ چند دقیقه بعد دوباره امتحان کنید."
        "unblock_code_rejected" -> "کد رفع مسدودیت معتبر نبود؛ ایمیل جدید را بررسی کنید."
        "wrong_code" -> "کد تایید ایمیل اشتباه یا منقضی است."
        "wrong_totp" -> "کد دو مرحله‌ای اشتباه است."
        "too_many_codes" -> "تعداد دفعات ورود کد اشتباه زیاد بود؛ دوباره احراز هویت را شروع کنید."
        "timed_out" -> "زمان وارد کردن کد یا کپچا به پایان رسید؛ دوباره امتحان کنید."
        "network" -> "ارتباط با سرورهای Mozilla برقرار نشد؛ تنظیمات Relay یا اینترنت را بررسی کنید."
        "blocked", "token_blocked" -> "محدودیت امنیتی Fastly مانع احراز هویت مستقیم شد؛ شبکه/IP را تغییر دهید یا با مرورگر وارد شوید."
        else -> ""
    }
    val detail = state.error.trim()
    return when {
        base.isNotEmpty() && detail.isNotEmpty() -> "$base\n($detail)"
        base.isNotEmpty() -> base
        else -> detail
    }
}
