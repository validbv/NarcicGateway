@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.valid7996.narcicgeteway.ui.narcissus

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import coil3.compose.AsyncImage
import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusAccount
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusActions
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusCoreSettingsUpdate
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusSignInState
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.platform.decodeDataUrlImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val FXA_SIGNUP_URL = "https://accounts.firefox.com/signup?context=fx_desktop_v3&service=sync&action=email"
internal val NARCISSUS_ACCENT = Color(0xFFFF7139)

@Stable
internal class NarcissusManagementState(
    val actions: NarcissusActions,
    val scope: CoroutineScope,
    initialReason: String? = null,
) {
    val corePresent: Boolean = actions.isCoreAvailable()

    var email by mutableStateOf("")
    var password by mutableStateOf("")
    var challengeInput by mutableStateOf("")
    var signInState by mutableStateOf<NarcissusSignInState?>(null)
    var pollGeneration by mutableIntStateOf(0)
    var busy by mutableStateOf(false)
    var statusError by mutableStateOf<String?>(initialReason)
    var infoBanner by mutableStateOf<String?>(null)

    var transport by mutableStateOf(NarcissusProfile.TRANSPORT_H2)
    var ipVersion by mutableStateOf("auto")
    var helloSplit by mutableStateOf("auto")
    var sharedRelayEnabled by mutableStateOf(true)
    var apiRelay by mutableStateOf("")
    var apiRelayEnabled by mutableStateOf(false)
    var apiRelayEch by mutableStateOf("on")
    var upstreamProxyEnabled by mutableStateOf(false)
    var upstreamProxy by mutableStateOf("")
    var switchThresholdText by mutableStateOf("95")

    fun refreshAll() {
        scope.launch {
            busy = true
            statusError = null
            actions.refreshAccounts()
                .onFailure { statusError = it.message }
            actions.loadCoreSettings()
                .onSuccess { cfg ->
                    transport = cfg.proxy.transport.ifBlank { NarcissusProfile.TRANSPORT_H2 }
                    ipVersion = cfg.proxy.ipVersion.ifBlank { "auto" }
                    helloSplit = cfg.network.helloSplit.ifBlank { "auto" }
                    sharedRelayEnabled = cfg.network.sharedRelayEnabled
                    apiRelay = cfg.network.apiRelay
                    apiRelayEnabled = cfg.network.apiRelayEnabled
                    apiRelayEch = cfg.network.apiRelayEch.ifBlank { "on" }
                    upstreamProxyEnabled = cfg.network.upstreamProxyEnabled
                    upstreamProxy = cfg.network.upstreamProxy
                    switchThresholdText = cfg.accounts.switchThresholdPercent.roundToInt().coerceIn(1, 100).toString()
                }
            busy = false
        }
    }

    fun saveSettings() {
        val threshold = switchThresholdText.trim().toDoubleOrNull()?.coerceIn(1.0, 100.0) ?: 95.0
        switchThresholdText = threshold.roundToInt().toString()
        scope.launch {
            busy = true
            statusError = null
            actions.saveCoreSettings(
                NarcissusCoreSettingsUpdate(
                    transport = transport,
                    ipVersion = ipVersion,
                    sharedRelayEnabled = sharedRelayEnabled,
                    apiRelay = apiRelay,
                    apiRelayEnabled = apiRelayEnabled,
                    apiRelayEch = apiRelayEch,
                    helloSplit = helloSplit,
                    upstreamProxyEnabled = upstreamProxyEnabled,
                    upstreamProxy = upstreamProxy,
                    switchThresholdPercent = threshold,
                ),
            ).onSuccess {
                infoBanner = "تنظیمات Firefox VPN (Narcissus) ذخیره و اعمال شد"
            }.onFailure {
                statusError = it.message
            }
            busy = false
        }
    }
}

@Composable
internal fun rememberNarcissusManagementState(
    actions: NarcissusActions,
    initialReason: String? = null,
    onAuthenticated: (() -> Unit)? = null,
): NarcissusManagementState {
    val scope = rememberCoroutineScope()
    val state = remember(actions) { NarcissusManagementState(actions, scope, initialReason) }

    LaunchedEffect(state) {
        actions.refreshAccounts()
        actions.loadCoreSettings().onSuccess { cfg ->
            state.transport = cfg.proxy.transport.ifBlank { NarcissusProfile.TRANSPORT_H2 }
            state.ipVersion = cfg.proxy.ipVersion.ifBlank { "auto" }
            state.helloSplit = cfg.network.helloSplit.ifBlank { "auto" }
            state.sharedRelayEnabled = cfg.network.sharedRelayEnabled
            state.apiRelay = cfg.network.apiRelay
            state.apiRelayEnabled = cfg.network.apiRelayEnabled
            state.apiRelayEch = cfg.network.apiRelayEch.ifBlank { "on" }
            state.upstreamProxyEnabled = cfg.network.upstreamProxyEnabled
            state.upstreamProxy = cfg.network.upstreamProxy
            state.switchThresholdText = cfg.accounts.switchThresholdPercent.roundToInt().coerceIn(1, 100).toString()
        }
    }

    LaunchedEffect(state) {
        NarcissusRuntime.browserSignInResult.collect { started ->
            state.signInState = started
            state.statusError = null
            state.challengeInput = ""
            state.pollGeneration++
        }
    }

    val currentSignIn = state.signInState
    LaunchedEffect(currentSignIn?.step, currentSignIn?.captcha) {
        state.challengeInput = ""
    }

    LaunchedEffect(currentSignIn?.id, currentSignIn?.step, state.pollGeneration) {
        val activeId = currentSignIn?.id?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (currentSignIn.isTerminal || currentSignIn.needsInput) return@LaunchedEffect
        while (isActive) {
            delay(900)
            val polled = actions.pollSignIn(activeId).getOrNull() ?: continue
            state.signInState = polled
            if (polled.step == NarcissusSignInState.STEP_DONE) {
                actions.refreshAccounts()
                state.infoBanner = "پروفایل و احراز هویت حساب Firefox با موفقیت انجام شد!"
                onAuthenticated?.invoke()
                break
            }
            if (polled.isTerminal || polled.needsInput) break
        }
    }

    DisposableEffect(state) {
        onDispose {
            val active = state.signInState
            if (active != null && !active.isTerminal) {
                scope.launch { actions.cancelSignIn(active.id) }
            }
        }
    }

    return state
}

@Composable
internal fun NarcissusStatusBanners(
    state: NarcissusManagementState,
    showIntroBanner: Boolean = true,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    if (!state.corePresent) {
        NarcissusBannerBox(
            text = "فایل هسته Narcissus در این نسخه هنوز بیلد/بارگذاری نشده است. پس از اجرای بیلد native روی گیت‌هاب این بخش فعال می‌شود.",
            color = MaterialTheme.colorScheme.error,
        )
    }

    if (showIntroBanner) {
        NarcissusBannerBox(
            text = "برای اتصال و تست پینگ واقعی سرورهای Firefox VPN باید حداقل یک پروفایل حساب Firefox فعال داشته باشید (هر حساب ۵۰ گیگابایت سهمیه رایگان ماهانه دارد).",
            color = if (isDark) Color(0xFF60A5FA) else Color(0xFF1D4ED8),
        )
    }

    state.statusError?.takeIf { it.isNotBlank() }?.let { err ->
        NarcissusBannerBox(text = err, color = MaterialTheme.colorScheme.error)
    }

    state.infoBanner?.takeIf { it.isNotBlank() }?.let { ok ->
        NarcissusBannerBox(text = ok, color = Color(0xFF10B981))
    }
}

@Composable
internal fun NarcissusAccountsAndSignInSection(
    state: NarcissusManagementState,
    accounts: List<NarcissusAccount>,
    cardColor: Color,
    showRefreshHeader: Boolean = false,
) {
    val platform = LocalPlatform.current
    val actions = state.actions
    val scope = state.scope

    if (accounts.isNotEmpty() || showRefreshHeader) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "پروفایل‌های حساب Firefox (${accounts.size})",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            if (showRefreshHeader) {
                TextButton(
                    enabled = !state.busy && state.corePresent,
                    onClick = { state.refreshAll() },
                ) {
                    Text("بروزرسانی لیست", fontSize = 12.sp)
                }
            }
        }
    }

    if (accounts.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            accounts.forEach { acc ->
                NarcissusAccountItemCard(
                    account = acc,
                    cardColor = cardColor,
                    accent = NARCISSUS_ACCENT,
                    busy = state.busy,
                    showEnableToggle = showRefreshHeader,
                    onActivate = {
                        scope.launch {
                            state.busy = true
                            state.statusError = null
                            actions.activateAccount(acc.id).onFailure { state.statusError = it.message }
                            state.busy = false
                        }
                    },
                    onToggleEnabled = { enabled ->
                        scope.launch {
                            state.busy = true
                            state.statusError = null
                            actions.setAccountEnabled(acc.id, enabled).onFailure { state.statusError = it.message }
                            state.busy = false
                        }
                    },
                    onRefresh = {
                        scope.launch {
                            state.busy = true
                            state.statusError = null
                            actions.refreshAccountUsage(acc.id).onFailure { state.statusError = it.message }
                            state.busy = false
                        }
                    },
                    onReauth = {
                        if (acc.hasPassword) {
                            scope.launch {
                                state.busy = true
                                state.statusError = null
                                actions.reauthAccount(acc.id)
                                    .onSuccess { state.signInState = it }
                                    .onFailure { state.statusError = it.message }
                                state.busy = false
                            }
                        } else if (actions.supportsEmbeddedBrowserSignIn) {
                            NarcissusRuntime.openBrowserSignIn()
                        } else {
                            state.email = acc.email
                            state.statusError = "رمز عبور حساب ذخیره نشده است؛ رمز را وارد و دوباره احراز هویت کنید."
                        }
                    },
                    onRemove = {
                        scope.launch {
                            state.busy = true
                            state.statusError = null
                            actions.removeAccount(acc.id).onFailure { state.statusError = it.message }
                            state.busy = false
                        }
                    },
                )
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
    } else if (showRefreshHeader) {
        NarcissusBannerBox(
            text = "هنوز هیچ پروفایل حساب Firefox ثبت نشده است. از بخش زیر وارد شوید یا یک حساب رایگان بسازید.",
            color = NARCISSUS_ACCENT,
        )
    }

    val challenge = state.signInState
    if (challenge != null && !challenge.isTerminal) {
        NarcissusSignInChallengeCard(
            state = challenge,
            challengeInput = state.challengeInput,
            onChallengeInputChange = { state.challengeInput = it },
            busy = state.busy,
            cardColor = cardColor,
            onSubmit = {
                scope.launch {
                    state.busy = true
                    state.statusError = null
                    actions.submitSignInInput(challenge.id, state.challengeInput)
                        .onSuccess { next ->
                            val unchanged = next.step == challenge.step &&
                                next.captcha == challenge.captcha &&
                                next.error == challenge.error
                            state.signInState = if (unchanged && !next.isTerminal) {
                                next.copy(
                                    step = NarcissusSignInState.STEP_WORKING,
                                    message = "در حال بررسی...",
                                )
                            } else {
                                next
                            }
                            state.challengeInput = ""
                            state.pollGeneration++
                        }
                        .onFailure { state.statusError = it.message }
                    state.busy = false
                }
            },
            onCancel = {
                scope.launch {
                    actions.cancelSignIn(challenge.id)
                    state.signInState = null
                    state.challengeInput = ""
                }
            },
        )
    } else {
        if (challenge?.step == NarcissusSignInState.STEP_FAILED && (challenge.error.isNotBlank() || challenge.errorCode.isNotBlank())) {
            NarcissusBannerBox(text = localizeNarcissusSignInError(challenge), color = MaterialTheme.colorScheme.error)
        }

        Text(
            text = "ورود یا ساخت پروفایل جدید Firefox",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )

        OutlinedTextField(
            value = state.email,
            onValueChange = { state.email = it },
            label = { Text("ایمیل حساب Firefox") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = state.password,
            onValueChange = { state.password = it },
            label = { Text("رمز عبور") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            enabled = !state.busy && state.email.isNotBlank() && state.password.isNotBlank() && state.corePresent,
            onClick = {
                scope.launch {
                    state.busy = true
                    state.statusError = null
                    actions.startEmailSignIn(state.email, state.password)
                        .onSuccess { state.signInState = it }
                        .onFailure { state.statusError = it.message }
                    state.busy = false
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = NARCISSUS_ACCENT),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("احراز هویت و ذخیره پروفایل", maxLines = 1)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (actions.supportsEmbeddedBrowserSignIn) {
                OutlinedButton(
                    enabled = !state.busy && state.corePresent,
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
}

@Composable
internal fun NarcissusCoreSettingsSection(
    state: NarcissusManagementState,
    cardColor: Color,
    includeAdvanced: Boolean,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(cardColor)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "پروتکل انتقال (Transport)",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
        val transportOptions = if (includeAdvanced) {
            listOf(
                NarcissusProfile.TRANSPORT_H2 to "HTTP/2",
                NarcissusProfile.TRANSPORT_H3 to "HTTP/3 QUIC",
                NarcissusProfile.TRANSPORT_H1 to "HTTP/1.1",
            )
        } else {
            listOf(
                NarcissusProfile.TRANSPORT_H2 to "HTTP/2",
                NarcissusProfile.TRANSPORT_H3 to "HTTP/3 QUIC",
            )
        }
        OptionChipRow(
            options = transportOptions,
            selected = state.transport,
            onSelect = { state.transport = it },
        )

        if (includeAdvanced) {
            Text(
                text = "نسخه IP اتصال به Mozilla (IP Version)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            OptionChipRow(
                options = listOf(
                    "auto" to "خودکار",
                    "dual" to "دوتایی",
                    "ipv6_first" to "اولویت IPv6",
                    "ipv4" to "فقط IPv4",
                    "ipv6" to "فقط IPv6",
                ),
                selected = state.ipVersion,
                onSelect = { state.ipVersion = it },
            )

            Text(
                text = "تکه‌تکه‌سازی TLS ClientHello (Hello Split)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            OptionChipRow(
                options = listOf(
                    "auto" to "خودکار",
                    "off" to "خاموش",
                    "sni" to "SNI",
                    "first-byte" to "اولین بایت",
                    "record" to "رکورد",
                ),
                selected = state.helloSplit,
                onSelect = { state.helloSplit = it },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Relay اشتراکی بازیابی Guardian", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                if (includeAdvanced) {
                    Text(
                        "در زمان فیلترینگ از Relay جایگزین برای صدور پاس اتصال استفاده می‌کند",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Switch(checked = state.sharedRelayEnabled, onCheckedChange = { state.sharedRelayEnabled = it })
        }

        OutlinedTextField(
            value = state.apiRelay,
            onValueChange = {
                state.apiRelay = it
                state.apiRelayEnabled = it.isNotBlank()
            },
            label = { Text("آدرس Relay شخصی (اختیاری)") },
            placeholder = { Text("https://my-worker.workers.dev") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        if (includeAdvanced) {
            Text(
                text = "رمزنگاری نام Relay (ECH)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            OptionChipRow(
                options = listOf(
                    "on" to "روشن (پیشنهادی)",
                    "require" to "اجباری",
                    "off" to "خاموش",
                ),
                selected = state.apiRelayEch,
                onSelect = { state.apiRelayEch = it },
            )

            OutlinedTextField(
                value = state.switchThresholdText,
                onValueChange = { input ->
                    state.switchThresholdText = input.filter { it.isDigit() }.take(3)
                },
                label = { Text("آستانه تعویض خودکار حساب (درصد ۱ تا ۱۰۰)") },
                placeholder = { Text("95") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("پروکسی بالادست اختصاصی (Upstream Proxy)", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    Text(
                        "ارسال ترافیک Narcissus از طریق یک پراکسی محلی یا خارجی دیگر",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.upstreamProxyEnabled,
                    onCheckedChange = { state.upstreamProxyEnabled = it },
                )
            }

            if (state.upstreamProxyEnabled || state.upstreamProxy.isNotBlank()) {
                OutlinedTextField(
                    value = state.upstreamProxy,
                    onValueChange = { state.upstreamProxy = it },
                    label = { Text("آدرس Upstream Proxy") },
                    placeholder = { Text("socks5://127.0.0.1:10808") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        OutlinedButton(
            enabled = !state.busy && state.corePresent,
            onClick = { state.saveSettings() },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (includeAdvanced) "ذخیره تنظیمات Firefox / Narcissus" else "ذخیره تنظیمات شبکه")
        }
    }
}

@Composable
private fun OptionChipRow(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (id, label) ->
            val isSelected = selected.equals(id, ignoreCase = true)
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSelected) NARCISSUS_ACCENT.copy(alpha = 0.2f) else Color.Transparent)
                    .border(
                        1.dp,
                        if (isSelected) NARCISSUS_ACCENT else Color.Gray.copy(alpha = 0.35f),
                        RoundedCornerShape(8.dp),
                    )
                    .clickable { onSelect(id) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) NARCISSUS_ACCENT else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
internal fun NarcissusBannerBox(text: String, color: Color) {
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
private fun NarcissusAccountItemCard(
    account: NarcissusAccount,
    cardColor: Color,
    accent: Color,
    busy: Boolean,
    showEnableToggle: Boolean,
    onActivate: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onReauth: () -> Unit,
    onRemove: () -> Unit,
) {
    val statusColor = when {
        !account.enabled -> MaterialTheme.colorScheme.onSurfaceVariant
        account.status == NarcissusAccount.STATUS_READY -> Color(0xFF10B981)
        account.status == NarcissusAccount.STATUS_REAUTH_REQUIRED -> MaterialTheme.colorScheme.error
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
                    !account.enabled -> "غیرفعال"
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

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!account.active && account.isReady) {
                TextButton(enabled = !busy, onClick = onActivate) { Text("انتخاب", fontSize = 11.sp) }
            }
            if (showEnableToggle) {
                TextButton(enabled = !busy, onClick = { onToggleEnabled(!account.enabled) }) {
                    Text(if (account.enabled) "توقف در چرخش" else "فعال در چرخش", fontSize = 11.sp)
                }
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
private fun NarcissusSignInChallengeCard(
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
                    text = localizeNarcissusSignInError(state),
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

internal fun localizeNarcissusSignInError(state: NarcissusSignInState): String {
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
