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
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.windscribe.LocalWindscribeActions
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeAccount
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeBuiltInServers
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeLoginChallenge
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime
import dev.valid7996.narcicgeteway.ui.chain.CarrierChainCard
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
    val chain by WindscribeRuntime.chain.collectAsStateWithLifecycle()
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
                text = tr(
                    "Windscribe account controller is unavailable in this mode.",
                    "کنترلر حساب Windscribe در این حالت متصل نیست.",
                    "وحدة تحكم حساب Windscribe غير متوفرة في هذا الوضع.",
                    "El controlador de cuenta Windscribe no está conectado en este modo.",
                    "Контроллер аккаунта Windscribe не подключён в этом режиме.",
                    "当前模式下 Windscribe 账户控制器不可用。",
                ),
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
                        infoBanner = trRuntime(
                            "Signed in as ${acc.username} and synced locations",
                            "ورود به حساب ${acc.username} انجام و مکان‌ها همگام‌سازی شدند",
                            "تم تسجيل الدخول إلى ${acc.username} ومزامنة المواقع",
                            "Sesión iniciada en ${acc.username} y ubicaciones sincronizadas",
                            "Вход в ${acc.username} выполнен, локации синхронизированы",
                            "已登录 ${acc.username} 并同步节点",
                        )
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
                        text = tr(
                            "Windscribe Accounts (${accounts.size})",
                            "حساب‌های Windscribe (${accounts.size})",
                            "حسابات Windscribe (${accounts.size})",
                            "Cuentas Windscribe (${accounts.size})",
                            "Аккаунты Windscribe (${accounts.size})",
                            "Windscribe 账户 (${accounts.size})",
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                scope.launch {
                                    actions.refreshActiveAccountAndServers().onSuccess { count ->
                                        infoBanner = trRuntime(
                                            "$count Windscribe location(s) ready",
                                            "$count مکان Windscribe آماده شد",
                                            "تم تجهيز $count موقع Windscribe",
                                            "$count ubicaciones Windscribe listas",
                                            "Готово локаций Windscribe: $count",
                                            "已就绪 $count 个 Windscribe 节点",
                                        )
                                    }
                                }
                            },
                        ) {
                            Text(if (busy) "..." else tr("Refresh locations", "به‌روزرسانی مکان‌ها", "تحديث المواقع", "Actualizar ubicaciones", "Обновить локации", "刷新节点"))
                        }
                        TextButton(onClick = { showAddForm = !showAddForm }) {
                            Text(if (showAddForm) tr("Close", "بستن", "إغلاق", "Cerrar", "Закрыть", "关闭") else tr("+ Account", "+ حساب", "+ حساب", "+ Cuenta", "+ Аккаунт", "+ 账户"))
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
                                            text = if (acc.premium) {
                                                tr("Pro", "حساب Pro", "حساب Pro", "Pro", "Pro", "高级版")
                                            } else {
                                                tr("Free", "حساب رایگان", "حساب مجاني", "Gratis", "Бесплатный", "免费版")
                                            },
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
                                    Text(tr("Sign out", "خروج", "خروج", "Salir", "Выйти", "退出"), color = Color(0xFFEF4444))
                                }
                            }

                            if (!acc.sessionValid) {
                                Text(
                                    text = tr(
                                        "Windscribe session expired; sign in again.",
                                        "نشست Windscribe منقضی شده؛ دوباره وارد شوید.",
                                        "انتهت جلسة Windscribe؛ أعد تسجيل الدخول.",
                                        "La sesión de Windscribe expiró; inicia sesión de nuevo.",
                                        "Сессия Windscribe истекла; войдите заново.",
                                        "Windscribe 会话已过期；请重新登录。",
                                    ),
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
                                            text = if (emailSent) {
                                                tr("Verification sent (${acc.email})", "ایمیل تأیید ارسال شد (${acc.email})", "تم إرسال التحقق (${acc.email})", "Verificación enviada (${acc.email})", "Письмо отправлено (${acc.email})", "验证邮件已发送 (${acc.email})")
                                            } else {
                                                tr("Email unverified (${acc.email})", "ایمیل تأیید نشده (${acc.email})", "البريد غير مؤكد (${acc.email})", "Correo sin verificar (${acc.email})", "Почта не подтверждена (${acc.email})", "邮箱未验证 (${acc.email})")
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFFD97706),
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(
                                            enabled = !busy && !emailSent,
                                            onClick = { scope.launch { actions.resendVerificationEmail() } },
                                        ) { Text(tr("Resend verification", "ارسال تأیید", "إعادة الإرسال", "Reenviar", "Отправить", "发送验证")) }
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
                                            label = { Text(tr("Add email (+10 GB bonus)", "افزودن ایمیل (۱۰ گیگ هدیه)", "أضف بريدًا (+10 GB مجانًا)", "Añadir correo (+10 GB gratis)", "Добавить email (+10 ГБ)", "添加邮箱 (+10 GB 奖励)")) },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                        )
                                        OutlinedButton(
                                            enabled = !busy && addEmailText.isNotBlank(),
                                            onClick = {
                                                scope.launch {
                                                    actions.addEmailAddress(addEmailText).onSuccess {
                                                        addEmailText = ""
                                                        infoBanner = trRuntime(
                                                            "Email saved and verification link sent",
                                                            "ایمیل ثبت شد و لینک تأیید ارسال گردید",
                                                            "تم حفظ البريد وإرسال رابط التأكيد",
                                                            "Correo guardado y enlace de verificación enviado",
                                                            "Email сохранён, ссылка отправлена",
                                                            "邮箱已保存，验证链接已发送",
                                                        )
                                                    }
                                                }
                                            },
                                        ) { Text(tr("Save", "ثبت", "حفظ", "Guardar", "Сохранить", "提交")) }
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
                    text = tr("Sign in to Windscribe", "ورود به حساب Windscribe", "تسجيل الدخول إلى Windscribe", "Iniciar sesión en Windscribe", "Вход в Windscribe", "登录 Windscribe 账户"),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = tr(
                        "Credentials are sent directly to Windscribe; your password is never stored and only the login session is kept.",
                        "نام کاربری و رمز مستقیم به سرور Windscribe فرستاده می‌شود؛ رمز در برنامه ذخیره نمی‌شود و فقط نشست ورود نگه داشته می‌شود.",
                        "تُرسل بيانات الاعتماد مباشرة إلى Windscribe؛ لا يتم حفظ كلمة المرور بل الجلسة فقط.",
                        "Tus credenciales se envían directo a Windscribe; la contraseña nunca se guarda.",
                        "Данные отправляются напрямую в Windscribe; пароль не сохраняется.",
                        "账号密码直接发送至 Windscribe 服务器；应用仅保留登录会话，不会保存密码。",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it; WindscribeRuntime.setError(null) },
                    label = { Text(tr("Username", "نام کاربری", "اسم المستخدم", "Usuario", "Имя пользователя", "用户名")) },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; WindscribeRuntime.setError(null) },
                    label = { Text(tr("Password", "رمز عبور", "كلمة المرور", "Contraseña", "Пароль", "密码")) },
                    singleLine = true,
                    enabled = !busy,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        TextButton(onClick = { showPassword = !showPassword }) {
                            Text(if (showPassword) tr("Hide", "مخفی", "إخفاء", "Ocultar", "Скрыть", "隐藏") else tr("Show", "نمایش", "عرض", "Mostrar", "Показать", "显示"))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = twoFa,
                    onValueChange = { twoFa = it.filter(Char::isDigit).take(8) },
                    label = { Text(tr("2FA code (if enabled)", "کد تأیید دومرحله‌ای (در صورت نیاز)", "رمز التحقق بخطوتين (إن وُجد)", "Código 2FA (opcional)", "Код 2FA (если включён)", "两步验证码 (如有)")) },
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
                                    infoBanner = trRuntime(
                                        "Signed in (${acc.username}) and WireGuard configs generated",
                                        "ورود موفق (${acc.username}) و ساخت کانفیگ‌های WireGuard انجام شد",
                                        "تم الدخول (${acc.username}) وإنشاء إعدادات WireGuard",
                                        "Sesión iniciada (${acc.username}) y configs WireGuard creadas",
                                        "Успешный вход (${acc.username}), конфиги WireGuard созданы",
                                        "登录成功 (${acc.username})，已生成 WireGuard 配置",
                                    )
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
                            Text(tr("Sign in & Sync", "ورود و همگام‌سازی", "دخول ومزامنة", "Entrar y sincronizar", "Войти и синхр.", "登录并同步"))
                        }
                    }

                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            platform.openUri(WindscribeBuiltInServers.SIGNUP_URL)
                            infoBanner = trRuntime(
                                "Windscribe signup page opened in browser.",
                                "صفحه ساخت حساب رایگان Windscribe در مرورگر باز شد.",
                                "تم فتح صفحة إنشاء حساب Windscribe المجاني في المتصفح.",
                                "Se abrió el registro gratuito de Windscribe en el navegador.",
                                "Страница регистрации Windscribe открыта в браузере.",
                                "已在浏览器中打开 Windscribe 免费注册页面。",
                            )
                        },
                    ) {
                        Text(tr("Create account", "ساخت حساب", "إنشاء حساب", "Crear cuenta", "Создать", "注册账号"))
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
                        text = tr("Protocol Tweaks (Anti-Censorship WireGuard)", "Protocol Tweaks (ضد سانسور WireGuard)", "Protocol Tweaks (مضاد لحجب WireGuard)", "Protocol Tweaks (WireGuard anti-censura)", "Protocol Tweaks (Обход для WireGuard)", "Protocol Tweaks (WireGuard 抗封锁)"),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (useTweaks && preset == WindscribePreset.IRAN_JUNK) {
                            tr(
                                "Active · J - Iran Junk Packets (Jc=4 · Jmin=40 · Jmax=70)",
                                "فعال · J - Iran Junk Packets (Jc=4 · Jmin=40 · Jmax=70)",
                                "نشط · J - Iran Junk Packets (Jc=4 · Jmin=40 · Jmax=70)",
                                "Activo · J - Iran Junk Packets (Jc=4 · Jmin=40 · Jmax=70)",
                                "Активно · J - Iran Junk Packets (Jc=4 · Jmin=40 · Jmax=70)",
                                "已启用 · J - 干扰数据包 (Jc=4 · Jmin=40 · Jmax=70)",
                            )
                        } else {
                            tr(
                                "Off (default · pure WireGuard)",
                                "غیرفعال (پیش‌فرض · WireGuard خالص)",
                                "متوقف (افتراضي · WireGuard خالص)",
                                "Desactivado (WireGuard puro)",
                                "Выключено (чистый WireGuard)",
                                "已关闭 (默认 · 纯净 WireGuard)",
                            )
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
                            label = { Text(entry.localizedLabel(), fontSize = 12.sp) },
                        )
                    }
                }
                Text(
                    text = tr(
                        "Sends a few random packets before the WireGuard handshake; turn off if connection fails.",
                        "قبل از دست‌دادن WireGuard چند بسته‌ی تصادفی می‌فرستد؛ اگر اتصال برقرار نشد خاموشش کنید.",
                        "يرسل حزمًا عشوائية قبل مصافحة WireGuard؛ أوقفه إذا تعذر الاتصال.",
                        "Envía paquetes aleatorios antes del handshake WireGuard; desactívalo si falla.",
                        "Отправляет случайные пакеты перед рукопожатием WireGuard; отключите при сбоях.",
                        "在 WireGuard 握手前发送随机填充包；若无法连接请关闭。",
                    ),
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
                    Text(
                        tr("Routing & Advanced Settings", "مسیریابی و تنظیمات پیشرفته", "التوجيه والإعدادات المتقدمة", "Enrutamiento y ajustes avanzados", "Маршрутизация и дополнительно", "路由与高级设置"),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Routing: Auto · Port $preferredWgPort",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { showAdvanced = !showAdvanced }) {
                    Text(if (showAdvanced) tr("Close", "بستن", "إغلاق", "Cerrar", "Закрыть", "收起") else tr("Configure", "تنظیم", "ضبط", "Ajustar", "Настроить", "配置"))
                }
            }

            AnimatedVisibility(visible = showAdvanced) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val wgPorts = portMap.wgPorts.ifEmpty { listOf(443, 80, 53, 1194, 65142) }
                    Text(
                        text = tr("WireGuard Port", "پورت WireGuard", "منفذ WireGuard", "Puerto WireGuard", "Порт WireGuard", "WireGuard 端口"),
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
                        label = { Text(tr("Custom API relay or proxy (optional)", "رله یا پروکسی اختصاصی API (اختیاری)", "مرحل أو وكيل API مخصص (اختياري)", "Relé o proxy API (opcional)", "Свой прокси API (необяз.)", "自定义 API 中继/代理 (可选)")) },
                        placeholder = { Text(tr("socks5://127.0.0.1:1080 or https://worker.dev", "socks5://127.0.0.1:1080 یا https://worker.dev", "socks5://127.0.0.1:1080 أو https://worker.dev", "socks5://127.0.0.1:1080 o https://worker.dev", "socks5://127.0.0.1:1080 или https://worker.dev", "socks5://127.0.0.1:1080 或 https://worker.dev")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                WindscribeRuntime.setApiRelayUrl(relayDraft)
                                infoBanner = if (relayDraft.isBlank()) {
                                    trRuntime("API relay cleared", "رله API پاک شد", "تم مسح مرحل API", "Relé API borrado", "Реле API очищено", "API 中继已清除")
                                } else {
                                    trRuntime("API relay saved", "رله API ذخیره شد", "تم حفظ مرحل API", "Relé API guardado", "Реле API сохранено", "API 中继已保存")
                                }
                            },
                        ) { Text(tr("Save API relay", "ذخیره رله API", "حفظ مرحل API", "Guardar relé API", "Сохранить реле", "保存中继")) }
                        if (repository != null) {
                            OutlinedButton(
                                enabled = !busy,
                                onClick = {
                                    scope.launch {
                                        actions.refreshActiveAccountAndServers()
                                            .onSuccess { count ->
                                                infoBanner = trRuntime(
                                                    "$count Windscribe location(s) loaded",
                                                    "$count مکان Windscribe دریافت شد",
                                                    "تم جلب $count موقع Windscribe",
                                                    "$count ubicaciones Windscribe obtenidas",
                                                    "Получено локаций Windscribe: $count",
                                                    "已获取 $count 个 Windscribe 节点",
                                                )
                                            }
                                    }
                                },
                            ) { Text(tr("Sync locations", "همگام‌سازی مکان‌ها", "مزامنة المواقع", "Sincronizar ubicaciones", "Синхронизировать", "同步节点")) }
                        }
                    }
                }
            }
        }
    }

    val chainCarriers = if (repository != null) {
        val repoProfiles by repository.profiles.collectAsStateWithLifecycle()
        repoProfiles.filter { !it.isLocked && (it.isAether || it.isNarcissus) }
    } else {
        emptyList()
    }
    // Aether or Firefox carrier chained in front of the Windscribe exit. Desktop builds keep
    // their existing direct path, so the toggle is only offered where it is wired.
    if (!platform.isComputer) {
        CarrierChainCard(
            settings = chain,
            carriers = chainCarriers,
            accent = WINDSCRIBE_ACCENT,
            cardColor = cardColor,
            exitLabel = "Windscribe",
            note = tr(
                en = "In chain mode Windscribe WireGuard runs inside the carrier; Tor and Psiphon are not used.",
                fa = "در حالت زنجیره، WireGuard وایندسکرایب داخل حامل اجرا می‌شود؛ تور و سایفون استفاده نمی‌شوند.",
                ar = "في وضع السلسلة يعمل WireGuard داخل الناقل؛ لا يُستخدم Tor أو Psiphon.",
                es = "En modo cadena, WireGuard de Windscribe va dentro del portador; no se usa Tor ni Psiphon.",
                ru = "В режиме цепочки WireGuard Windscribe работает внутри носителя; Tor и Psiphon не используются.",
                zh = "链模式下 Windscribe 的 WireGuard 在载体内部运行；不使用 Tor 或 Psiphon。",
            ),
            onChange = { next -> WindscribeRuntime.setChain(next) },
        )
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
                text = tr("Import .conf file or WireGuard link", "وارد کردن فایل .conf یا لینک WireGuard", "استيراد ملف .conf أو رابط WireGuard", "Importar archivo .conf o enlace WireGuard", "Импорт .conf или ссылки WireGuard", "导入 .conf 文件或 WireGuard 链接"),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = tr(
                    "If Windscribe auth servers are unreachable, import a .conf downloaded from the web dashboard directly.",
                    "اگر سرور احراز هویت Windscribe در دسترس نبود، فایل .conf ساخته‌شده از پنل وب را مستقیم وارد کنید.",
                    "إذا تعذر الوصول لخوادم Windscribe، استورد ملف .conf من لوحة الويب مباشرة.",
                    "Si Windscribe no responde, importa directamente el .conf generado en su web.",
                    "Если серверы входа недоступны, импортируйте .conf с веб-панели напрямую.",
                    "如果 Windscribe 登录服务器不可达，可直接导入从网页后台下载的 .conf 文件。",
                ),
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
                                .onSuccess { count ->
                                    infoBanner = trRuntime(
                                        "$count Windscribe config(s) added",
                                        "$count کانفیگ Windscribe اضافه شد",
                                        "تمت إضافة $count إعداد Windscribe",
                                        "$count config(s) Windscribe añadida(s)",
                                        "Добавлено конфигов Windscribe: $count",
                                        "已添加 $count 个 Windscribe 配置",
                                    )
                                }
                                .onFailure { err -> WindscribeRuntime.setError(err.message) }
                        }
                    },
                ) { Text(tr("Choose .conf file", "انتخاب فایل .conf", "اختيار ملف .conf", "Elegir archivo .conf", "Выбрать .conf", "选择 .conf 文件")) }

                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = { showImportDialog = true },
                ) { Text(tr("Paste text / link", "چسباندن متن / لینک", "لصق نص / رابط", "Pegar texto / enlace", "Вставить текст / ссылку", "粘贴文本/链接")) }
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text(tr("Import WireGuard Config", "وارد کردن کانفیگ WireGuard", "استيراد إعداد WireGuard", "Importar config WireGuard", "Импорт конфига WireGuard", "导入 WireGuard 配置")) },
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
                    ) { Text(tr("Paste from clipboard", "خواندن از کلیپ‌بورد", "لصق من الحافظة", "Pegar del portapapeles", "Вставить из буфера", "从剪贴板粘贴")) }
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
                                .onSuccess { count ->
                                    infoBanner = trRuntime(
                                        "$count Windscribe config(s) added",
                                        "$count کانفیگ Windscribe اضافه شد",
                                        "تمت إضافة $count إعداد Windscribe",
                                        "$count config(s) Windscribe añadida(s)",
                                        "Добавлено конфигов Windscribe: $count",
                                        "已添加 $count 个 Windscribe 配置",
                                    )
                                }
                                .onFailure { err -> WindscribeRuntime.setError(err.message) }
                        }
                    },
                ) { Text(tr("Add", "افزودن", "إضافة", "Añadir", "Добавить", "添加")) }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text(tr("Cancel", "انصراف", "إلغاء", "Cancelar", "Отмена", "取消")) }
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
                text = tr("Windscribe Security CAPTCHA", "کپچای امنیتی Windscribe", "تحقق أمان Windscribe", "CAPTCHA de seguridad Windscribe", "Капча безопасности Windscribe", "Windscribe 安全验证码"),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = WINDSCRIBE_ACCENT,
            )
            if (challenge.wrongPreviousAnswer) {
                Text(
                    text = tr(
                        "Incorrect CAPTCHA answer; solve the fresh challenge.",
                        "پاسخ کپچا درست نبود؛ کپچای تازه را حل کنید.",
                        "إجابة الكابتشا غير صحيحة؛ حل التحدي الجديد.",
                        "CAPTCHA incorrecto; resuelve el nuevo.",
                        "Неверная капча; решите новую.",
                        "验证码错误；请完成新挑战。",
                    ),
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
                label = { Text(tr("CAPTCHA answer", "پاسخ کپچا", "إجابة الكابتشا", "Respuesta del CAPTCHA", "Ответ на капчу", "验证码结果")) },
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
                ) { Text(tr("Verify & Sign in", "تأیید و ورود", "تأكيد ودخول", "Verificar y entrar", "Войти", "验证并登录")) }
                OutlinedButton(enabled = !busy, onClick = onRefresh) { Text(tr("Refresh", "تازه", "تحديث", "Nuevo", "Обновить", "刷新")) }
                TextButton(enabled = !busy, onClick = onCancel) { Text(tr("Cancel", "لغو", "إلغاء", "Cancelar", "Отмена", "取消")) }
            }
        }
    }
}
