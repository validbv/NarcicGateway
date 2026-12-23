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
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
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
                infoBanner = trRuntime(
                    "Firefox VPN (Narcissus) settings saved and applied",
                    "تنظیمات Firefox VPN (Narcissus) ذخیره و اعمال شد",
                    "تم حفظ وتطبيق إعدادات Firefox VPN (Narcissus)",
                    "Ajustes de Firefox VPN (Narcissus) guardados",
                    "Настройки Firefox VPN (Narcissus) сохранены",
                    "Firefox VPN (Narcissus) 设置已保存并生效",
                )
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
                state.infoBanner = trRuntime(
                    "Firefox account profile authenticated successfully!",
                    "پروفایل و احراز هویت حساب Firefox با موفقیت انجام شد!",
                    "تمت مصادقة حساب Firefox بنجاح!",
                    "¡Cuenta de Firefox autenticada con éxito!",
                    "Аккаунт Firefox успешно авторизован!",
                    "Firefox 账户验证成功！",
                )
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
            text = tr(
                "Narcissus core binary is not included in this build yet. Enable it via the native GitHub build.",
                "فایل هسته Narcissus در این نسخه هنوز بیلد/بارگذاری نشده است. پس از اجرای بیلد native روی گیت‌هاب این بخش فعال می‌شود.",
                "ملف نواة Narcissus غير مدمج في هذا الإصدار بعد.",
                "El binario de Narcissus aún no está en esta compilación.",
                "Бинарник Narcissus пока не включён в эту сборку.",
                "此版本尚未包含 Narcissus 核心二进制文件。",
            ),
            color = MaterialTheme.colorScheme.error,
        )
    }

    if (showIntroBanner) {
        NarcissusBannerBox(
            text = tr(
                "To connect and measure real latency on Firefox VPN servers, keep at least one active Firefox account profile (50 GB free monthly quota each).",
                "برای اتصال و تست پینگ واقعی سرورهای Firefox VPN باید حداقل یک پروفایل حساب Firefox فعال داشته باشید (هر حساب ۵۰ گیگابایت سهمیه رایگان ماهانه دارد).",
                "للاتصال واختبار البينغ الفعلي لخوادم Firefox VPN تحتاج إلى ملف حساب Firefox نشط واحد على الأقل (50 GB شهريًا مجانًا).",
                "Para conectar y medir latencia real en Firefox VPN necesitas al menos una cuenta activa (50 GB/mes gratis).",
                "Для подключения и реального пинга Firefox VPN нужен хотя бы один активный профиль Firefox (50 ГБ/мес бесплатно).",
                "连接与真实测速 Firefox VPN 服务器至少需要一个激活的 Firefox 账户（每个账户每月 50 GB 免费流量）。",
            ),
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
                text = tr(
                    "Firefox Account Profiles (${accounts.size})",
                    "پروفایل‌های حساب Firefox (${accounts.size})",
                    "ملفات حساب Firefox (${accounts.size})",
                    "Perfiles de cuenta Firefox (${accounts.size})",
                    "Профили Firefox (${accounts.size})",
                    "Firefox 账户配置 (${accounts.size})",
                ),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            if (showRefreshHeader) {
                TextButton(
                    enabled = !state.busy && state.corePresent,
                    onClick = { state.refreshAll() },
                ) {
                    Text(tr("Refresh", "بروزرسانی لیست", "تحديث القائمة", "Actualizar", "Обновить", "刷新列表"), fontSize = 12.sp)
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
                            state.statusError = trRuntime(
                                "Account password is not saved; re-enter password to authenticate.",
                                "رمز عبور حساب ذخیره نشده است؛ رمز را وارد و دوباره احراز هویت کنید.",
                                "كلمة المرور غير محفوظة؛ أدخل كلمة المرور وأعد المصادقة.",
                                "La contraseña no está guardada; ingrésala y autentícate.",
                                "Пароль не сохранён; введите его для повторного входа.",
                                "未保存密码；请输入密码重新验证。",
                            )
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
            text = tr(
                "No Firefox account profile added yet. Sign in below or create a free account.",
                "هنوز هیچ پروفایل حساب Firefox ثبت نشده است. از بخش زیر وارد شوید یا یک حساب رایگان بسازید.",
                "لم تتم إضافة أي ملف حساب Firefox بعد. سجّل الدخول أدناه أو أنشئ حسابًا مجانيًا.",
                "Aún no hay cuentas de Firefox. Inicia sesión abajo o crea una gratis.",
                "Профилей Firefox пока нет. Войдите ниже или создайте бесплатный аккаунт.",
                "尚未添加 Firefox 账户。请在下方登录或创建免费账户。",
            ),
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
                                    message = trRuntime("Checking...", "در حال بررسی...", "جارٍ التحقق...", "Comprobando...", "Проверка...", "正在检查..."),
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
            text = tr("Sign in or Create Firefox Profile", "ورود یا ساخت پروفایل جدید Firefox", "تسجيل الدخول أو إنشاء ملف Firefox جديد", "Entrar o crear perfil Firefox", "Вход или новый профиль Firefox", "登录或新建 Firefox 配置"),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )

        OutlinedTextField(
            value = state.email,
            onValueChange = { state.email = it },
            label = { Text(tr("Firefox account email", "ایمیل حساب Firefox", "بريد حساب Firefox", "Correo de cuenta Firefox", "Email аккаунта Firefox", "Firefox 账户邮箱")) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = state.password,
            onValueChange = { state.password = it },
            label = { Text(tr("Password", "رمز عبور", "كلمة المرور", "Contraseña", "Пароль", "密码")) },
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
            Text(tr("Authenticate & Save Profile", "احراز هویت و ذخیره پروفایل", "المصادقة وحفظ الملف", "Autenticar y guardar perfil", "Войти и сохранить профиль", "验证并保存配置"), maxLines = 1)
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
                    Text(tr("In-app browser sign in", "ورود با مرورگر درون‌برنامه", "الدخول عبر متصفح التطبيق", "Entrar con navegador integrado", "Войти через браузер", "应用内浏览器登录"), fontSize = 12.sp, maxLines = 1)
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
                Text(tr("Create free account", "ساخت حساب رایگان", "إنشاء حساب مجاني", "Crear cuenta gratis", "Создать аккаунт", "创建免费账户"), fontSize = 12.sp, maxLines = 1)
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
            text = tr("Transport Protocol", "پروتکل انتقال (Transport)", "بروتوكول النقل (Transport)", "Protocolo de transporte", "Транспортный протокол", "传输协议"),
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
                text = tr("Mozilla IP Version", "نسخه IP اتصال به Mozilla (IP Version)", "إصدار IP للاتصال بـ Mozilla", "Versión IP para Mozilla", "Версия IP для Mozilla", "Mozilla 连接 IP 版本"),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            OptionChipRow(
                options = listOf(
                    "auto" to tr("Auto", "خودکار", "تلقائي", "Auto", "Авто", "自动"),
                    "dual" to tr("Dual", "دوتایی", "مزدوج", "Dual", "Двойной", "双栈"),
                    "ipv6_first" to tr("IPv6 first", "اولویت IPv6", "أولوية IPv6", "IPv6 primero", "Сначала IPv6", "IPv6 优先"),
                    "ipv4" to tr("IPv4 only", "فقط IPv4", "IPv4 فقط", "Solo IPv4", "Только IPv4", "仅 IPv4"),
                    "ipv6" to tr("IPv6 only", "فقط IPv6", "IPv6 فقط", "Solo IPv6", "Только IPv6", "仅 IPv6"),
                ),
                selected = state.ipVersion,
                onSelect = { state.ipVersion = it },
            )

            Text(
                text = tr("TLS ClientHello Split", "تکه‌تکه‌سازی TLS ClientHello (Hello Split)", "تجزئة TLS ClientHello (Hello Split)", "División TLS ClientHello", "Фрагментация TLS ClientHello", "TLS ClientHello 分片"),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            OptionChipRow(
                options = listOf(
                    "auto" to tr("Auto", "خودکار", "تلقائي", "Auto", "Авто", "自动"),
                    "off" to tr("Off", "خاموش", "إيقاف", "Apagado", "Выкл", "关闭"),
                    "sni" to "SNI",
                    "first-byte" to tr("First byte", "اولین بایت", "البايت الأول", "Primer byte", "Первый байт", "首字节"),
                    "record" to tr("Record", "رکورد", "سجل", "Registro", "Запись", "记录层"),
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
                Text(
                    tr("Shared Guardian Recovery Relay", "Relay اشتراکی بازیابی Guardian", "مرحل استرداد Guardian المشترك", "Relé compartido de Guardian", "Общий релей Guardian", "Guardian 共享恢复中继"),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
                if (includeAdvanced) {
                    Text(
                        tr(
                            "Uses a backup relay to issue connection passes when filtered",
                            "در زمان فیلترینگ از Relay جایگزین برای صدور پاس اتصال استفاده می‌کند",
                            "يستخدم مرحلاً بديلاً لإصدار تصاريح الاتصال عند الحجب",
                            "Usa un relé alternativo para emitir pases al haber bloqueo",
                            "Использует резервный релей при блокировках",
                            "被封锁时通过备用中继获取连接凭据",
                        ),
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
            label = { Text(tr("Custom Relay URL (optional)", "آدرس Relay شخصی (اختیاری)", "عنوان Relay مخصص (اختياري)", "URL de relé propio (opcional)", "Свой URL релея (необяз.)", "自定义中继地址 (可选)")) },
            placeholder = { Text("https://my-worker.workers.dev") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        if (includeAdvanced) {
            Text(
                text = tr("Relay Name Encryption (ECH)", "رمزنگاری نام Relay (ECH)", "تشفير اسم Relay (ECH)", "Cifrado de nombre Relay (ECH)", "Шифрование имени релея (ECH)", "中继名称加密 (ECH)"),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            OptionChipRow(
                options = listOf(
                    "on" to tr("On (Recommended)", "روشن (پیشنهادی)", "تشغيل (موصى به)", "Activado (Rec.)", "Вкл (Рекоменд.)", "开启 (推荐)"),
                    "require" to tr("Required", "اجباری", "إلزامي", "Obligatorio", "Обязательно", "强制"),
                    "off" to tr("Off", "خاموش", "إيقاف", "Apagado", "Выкл", "关闭"),
                ),
                selected = state.apiRelayEch,
                onSelect = { state.apiRelayEch = it },
            )

            OutlinedTextField(
                value = state.switchThresholdText,
                onValueChange = { input ->
                    state.switchThresholdText = input.filter { it.isDigit() }.take(3)
                },
                label = { Text(tr("Auto-rotate account threshold (1–100%)", "آستانه تعویض خودکار حساب (درصد ۱ تا ۱۰۰)", "حد تبديل الحساب تلقائيًا (1 إلى 100%)", "Umbral de rotación automática (1–100%)", "Порог смены аккаунта (1–100%)", "自动轮换账户阈值 (1–100%)")) },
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
                    Text(
                        tr("Custom Upstream Proxy", "پروکسی بالادست اختصاصی (Upstream Proxy)", "وكيل علوي مخصص (Upstream Proxy)", "Proxy saliente personalizado", "Свой исходящий прокси (Upstream)", "自定义前置代理 (Upstream)"),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        tr(
                            "Routes Narcissus traffic through another local or remote proxy",
                            "ارسال ترافیک Narcissus از طریق یک پراکسی محلی یا خارجی دیگر",
                            "يمرر حركة Narcissus عبر وكيل محلي أو خارجي آخر",
                            "Enruta tráfico de Narcissus por otro proxy local o externo",
                            "Направляет трафик Narcissus через другой локальный или внешний прокси",
                            "通过其他本地或远程代理转发 Narcissus 流量",
                        ),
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
                    label = { Text(tr("Upstream Proxy URL", "آدرس Upstream Proxy", "عنوان Upstream Proxy", "URL de Upstream Proxy", "Адрес Upstream Proxy", "前置代理地址")) },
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
            Text(
                if (includeAdvanced) {
                    tr("Save Firefox / Narcissus Settings", "ذخیره تنظیمات Firefox / Narcissus", "حفظ إعدادات Firefox / Narcissus", "Guardar ajustes Firefox / Narcissus", "Сохранить настройки Firefox / Narcissus", "保存 Firefox / Narcissus 设置")
                } else {
                    tr("Save Network Settings", "ذخیره تنظیمات شبکه", "حفظ إعدادات الشبكة", "Guardar ajustes de red", "Сохранить сетевые настройки", "保存网络设置")
                },
            )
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
                    !account.enabled -> tr("Disabled", "غیرفعال", "معطّل", "Desactivado", "Отключён", "已禁用")
                    account.active -> tr("Active", "فعال", "نشط", "Activo", "Активен", "使用中")
                    account.status == NarcissusAccount.STATUS_READY -> tr("Ready", "آماده", "جاهز", "Listo", "Готов", "就绪")
                    account.status == NarcissusAccount.STATUS_REAUTH_REQUIRED -> tr("Needs sign-in", "نیاز به ورود", "يحتاج تسجيل دخول", "Requiere inicio", "Нужен вход", "需要登录")
                    account.status == NarcissusAccount.STATUS_RESERVED -> tr("Quota full", "سهمیه پر", "نفدت الحصة", "Cuota llena", "Лимит исчерпан", "流量已满")
                    else -> tr("Unknown", "نامشخص", "غير معروف", "Desconocido", "Неизвестно", "未知")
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
                text = tr(
                    "$usedGiB / $limitGiB GB used",
                    "$usedGiB از $limitGiB گیگابایت مصرف شده",
                    "تم استهلاك $usedGiB من $limitGiB GB",
                    "$usedGiB de $limitGiB GB usados",
                    "Использовано $usedGiB из $limitGiB ГБ",
                    "已用 $usedGiB / $limitGiB GB",
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!account.active && account.isReady) {
                TextButton(enabled = !busy, onClick = onActivate) { Text(tr("Select", "انتخاب", "اختيار", "Elegir", "Выбрать", "选择"), fontSize = 11.sp) }
            }
            if (showEnableToggle) {
                TextButton(enabled = !busy, onClick = { onToggleEnabled(!account.enabled) }) {
                    Text(
                        if (account.enabled) tr("Pause rotation", "توقف در چرخش", "إيقاف التناوب", "Pausar rotación", "Пауза ротации", "暂停轮换")
                        else tr("Enable rotation", "فعال در چرخش", "تفعيل التناوب", "Activar rotación", "Включить в ротацию", "启用轮换"),
                        fontSize = 11.sp,
                    )
                }
            }
            if (account.status == NarcissusAccount.STATUS_REAUTH_REQUIRED) {
                TextButton(enabled = !busy, onClick = onReauth) { Text(tr("Re-sign in", "ورود مجدد", "إعادة الدخول", "Reingresar", "Войти снова", "重新登录"), fontSize = 11.sp) }
            }
            TextButton(enabled = !busy, onClick = onRefresh) { Text(tr("Refresh", "بروزرسانی", "تحديث", "Actualizar", "Обновить", "刷新"), fontSize = 11.sp) }
            TextButton(enabled = !busy, onClick = onRemove) {
                Text(tr("Remove", "حذف", "حذف", "Eliminar", "Удалить", "删除"), fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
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
                    text = state.message.ifBlank {
                        tr(
                            "Connecting to Firefox account...",
                            "در حال ارتباط با حساب Firefox...",
                            "جارٍ الاتصال بحساب Firefox...",
                            "Conectando con la cuenta de Firefox...",
                            "Подключение к аккаунту Firefox...",
                            "正在连接 Firefox 账户...",
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            TextButton(onClick = onCancel) { Text(tr("Cancel", "لغو", "إلغاء", "Cancelar", "Отмена", "取消")) }
        } else {
            val label = when (state.step) {
                NarcissusSignInState.STEP_EMAIL_CODE -> tr("Email verification code", "کد تایید ارسال‌شده به ایمیل", "رمز التحقق المرسل للبريد", "Código de verificación por correo", "Код подтверждения из email", "邮箱验证码")
                NarcissusSignInState.STEP_TOTP -> tr("2FA authenticator code", "کد دو مرحله‌ای (Authenticator)", "رمز المصادقة الثنائية", "Código 2FA", "Код 2FA", "两步验证码")
                NarcissusSignInState.STEP_UNBLOCK_CODE -> tr("Email unblock code", "کد رفع مسدودیت ارسال‌شده به ایمیل", "رمز فك الحظر عبر البريد", "Código de desbloqueo por correo", "Код разблокировки из email", "邮箱解锁码")
                NarcissusSignInState.STEP_CAPTCHA -> tr("CAPTCHA text", "حروف داخل کادر امنیتی (CAPTCHA)", "أحرف التحقق (CAPTCHA)", "Texto del CAPTCHA", "Текст CAPTCHA", "图形验证码")
                else -> tr("Verification code", "کد تایید", "رمز التحقق", "Código de verificación", "Код подтверждения", "验证码")
            }
            val promptText = when (state.step) {
                NarcissusSignInState.STEP_CAPTCHA -> tr(
                    "Security check (CAPTCHA): enter the characters shown below.",
                    "تایید امنیتی (CAPTCHA): حروف یا اعداد تصویر زیر را وارد کنید.",
                    "تحقق أمني (CAPTCHA): أدخل الأحرف أو الأرقام الظاهرة أدناه.",
                    "Verificación (CAPTCHA): introduce los caracteres de la imagen.",
                    "Проверка (CAPTCHA): введите символы с изображения ниже.",
                    "安全验证 (CAPTCHA)：请输入下方图片中的字符。",
                )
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
                val captchaContentDesc = tr("CAPTCHA image", "تصویر امنیتی CAPTCHA", "صورة التحقق CAPTCHA", "Imagen CAPTCHA", "Изображение CAPTCHA", "CAPTCHA 图片")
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
                                contentDescription = captchaContentDesc,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 84.dp, max = 168.dp),
                            )
                        }
                        state.captcha.isNotBlank() -> {
                            AsyncImage(
                                model = state.captcha,
                                contentDescription = captchaContentDesc,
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
                                    text = tr("Loading CAPTCHA image...", "در حال دریافت تصویر امنیتی...", "جارٍ تحميل صورة التحقق...", "Cargando imagen CAPTCHA...", "Загрузка CAPTCHA...", "正在加载验证码图片..."),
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
                    { Text(tr("Enter image characters", "حروف تصویر را وارد کنید", "أدخل أحرف الصورة", "Introduce las letras", "Введите символы", "输入图片字符")) }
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
                    Text(tr("Submit", "ارسال", "إرسال", "Enviar", "Отправить", "提交"))
                }
                OutlinedButton(enabled = !busy, onClick = onCancel) {
                    Text(tr("Cancel", "لغو", "إلغاء", "Cancelar", "Отмена", "取消"))
                }
            }
        }
    }
}

internal fun localizeNarcissusSignInError(state: NarcissusSignInState): String {
    val base = when (state.errorCode) {
        "no_account" -> trRuntime(
            "No Firefox account exists for this email. Complete signup with \"Create free account\" first, then sign in here.",
            "حساب Firefox با این ایمیل ثبت نشده است. ابتدا با دکمه «ساخت حساب رایگان» ثبت‌نام را کامل کنید و سپس اینجا وارد شوید.",
            "لا يوجد حساب Firefox لهذا البريد. أكمل التسجيل أولاً عبر «إنشاء حساب مجاني» ثم سجّل الدخول هنا.",
            "No hay cuenta Firefox con este correo. Completa el registro gratis primero.",
            "Аккаунт Firefox с этим email не найден. Сначала зарегистрируйтесь.",
            "未找到此邮箱的 Firefox 账户。请先点击“创建免费账户”完成注册后再登录。",
        )
        "wrong_password" -> trRuntime(
            "Incorrect Firefox account password.",
            "رمز عبور حساب Firefox اشتباه است.",
            "كلمة مرور حساب Firefox غير صحيحة.",
            "Contraseña de cuenta Firefox incorrecta.",
            "Неверный пароль аккаунта Firefox.",
            "Firefox 账户密码错误。",
        )
        "no_password" -> trRuntime(
            "This account was created with Google or Apple and has no password; use the in-app browser to sign in.",
            "این حساب با Google یا Apple ساخته شده و رمز ندارد؛ از مرورگر برای ورود استفاده کنید.",
            "تم إنشاء هذا الحساب عبر Google أو Apple ولا يملك كلمة مرور؛ استخدم المتصفح للدخول.",
            "Esta cuenta usa Google o Apple sin contraseña; inicia sesión con el navegador.",
            "Аккаунт создан через Google или Apple без пароля; войдите через браузер.",
            "此账户使用 Google 或 Apple 注册，无密码；请通过浏览器登录。",
        )
        "too_many_attempts" -> trRuntime(
            "Too many attempts; try again in a few minutes.",
            "تعداد تلاش‌ها زیاد بوده است؛ چند دقیقه بعد دوباره امتحان کنید.",
            "محاولات كثيرة جدًا؛ حاول بعد بضع دقائق.",
            "Demasiados intentos; vuelve a probar en unos minutos.",
            "Слишком много попыток; повторите через пару минут.",
            "尝试次数过多；请几分钟后再试。",
        )
        "unblock_code_rejected" -> trRuntime(
            "Unblock code was rejected; check your inbox for a fresh email.",
            "کد رفع مسدودیت معتبر نبود؛ ایمیل جدید را بررسی کنید.",
            "رمز فك الحظر غير صالح؛ تحقق من البريد الجديد.",
            "Código de desbloqueo rechazado; revisa tu nuevo correo.",
            "Код разблокировки отклонён; проверьте новое письмо.",
            "解锁码无效；请查收新邮件。",
        )
        "wrong_code" -> trRuntime(
            "Verification code is wrong or expired.",
            "کد تایید ایمیل اشتباه یا منقضی است.",
            "رمز التحقق غير صحيح أو منتهي الصلاحية.",
            "El código de verificación es incorrecto o expiró.",
            "Код подтверждения неверен или истёк.",
            "邮箱验证码错误或已过期。",
        )
        "wrong_totp" -> trRuntime(
            "Incorrect 2FA code.",
            "کد دو مرحله‌ای اشتباه است.",
            "رمز التحقق بخطوتين غير صحيح.",
            "Código 2FA incorrecto.",
            "Неверный код 2FA.",
            "两步验证码错误。",
        )
        "too_many_codes" -> trRuntime(
            "Too many wrong verification codes; restart sign-in.",
            "تعداد دفعات ورود کد اشتباه زیاد بود؛ دوباره احراز هویت را شروع کنید.",
            "تم إدخال رموز خاطئة كثيرة؛ أعد بدء تسجيل الدخول.",
            "Demasiados códigos erróneos; reinicia el inicio de sesión.",
            "Слишком много неверных кодов; начните вход заново.",
            "错误验证码次数过多；请重新开始登录。",
        )
        "timed_out" -> trRuntime(
            "Verification challenge timed out; please retry.",
            "زمان وارد کردن کد یا کپچا به پایان رسید؛ دوباره امتحان کنید.",
            "انتهت مهلة التحقق؛ حاول مجددًا.",
            "Tiempo de espera agotado; vuelve a intentarlo.",
            "Время ввода кода истекло; повторите попытку.",
            "验证超时；请重试。",
        )
        "network" -> trRuntime(
            "Could not reach Mozilla servers; check your Relay settings or internet.",
            "ارتباط با سرورهای Mozilla برقرار نشد؛ تنظیمات Relay یا اینترنت را بررسی کنید.",
            "تعذر الاتصال بخوادم Mozilla؛ تحقق من إعدادات Relay أو الإنترنت.",
            "Sin conexión con Mozilla; revisa tus ajustes de relé o red.",
            "Нет связи с серверами Mozilla; проверьте релей или интернет.",
            "无法连接 Mozilla 服务器；请检查中继设置或网络。",
        )
        "blocked", "token_blocked" -> trRuntime(
            "Fastly security check blocked direct sign-in; switch network/IP or sign in via the browser.",
            "محدودیت امنیتی Fastly مانع احراز هویت مستقیم شد؛ شبکه/IP را تغییر دهید یا با مرورگر وارد شوید.",
            "منع حظر Fastly الدخول المباشر؛ غيّر الشبكة أو استخدم المتصفح.",
            "El bloqueo de Fastly impidió el acceso directo; cambia de red o usa el navegador.",
            "Защита Fastly заблокировала прямой вход; смените сеть или войдите через браузер.",
            "Fastly 安全限制阻止了直接登录；请切换网络/IP 或使用浏览器登录。",
        )
        else -> ""
    }
    val detail = state.error.trim()
    return when {
        base.isNotEmpty() && detail.isNotEmpty() -> "$base\n($detail)"
        base.isNotEmpty() -> base
        else -> detail
    }
}
