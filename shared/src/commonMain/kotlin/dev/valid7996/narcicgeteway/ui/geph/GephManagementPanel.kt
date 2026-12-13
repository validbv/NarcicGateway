package dev.valid7996.narcicgeteway.ui.geph

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers
import dev.valid7996.narcicgeteway.domain.geph.GephLevel
import dev.valid7996.narcicgeteway.domain.geph.GephRuntime
import dev.valid7996.narcicgeteway.domain.geph.LocalGephActions
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

val GEPH_ACCENT = Color(0xFF6366F1)

@Composable
fun GephManagementPanel(
    cardColor: Color,
    repository: ConfigRepository,
    showAdvancedExpanded: Boolean = false,
) {
    val actions = LocalGephActions.current
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()

    val hasAccount by GephRuntime.hasAccount.collectAsStateWithLifecycle()
    val info by GephRuntime.accountInfo.collectAsStateWithLifecycle()
    val exits by GephRuntime.exits.collectAsStateWithLifecycle()
    val allowDirect by GephRuntime.allowDirect.collectAsStateWithLifecycle()
    val busy by GephRuntime.busy.collectAsStateWithLifecycle()
    val regProgress by GephRuntime.registrationProgress.collectAsStateWithLifecycle()
    val statusDetail by GephRuntime.statusDetail.collectAsStateWithLifecycle()

    val binaryAvailable = remember(actions) { actions?.isBinaryAvailable() == true }
    var secretInput by rememberSaveable { mutableStateOf("") }
    var legacyUser by rememberSaveable { mutableStateOf("") }
    var legacyPass by rememberSaveable { mutableStateOf("") }
    var showLegacy by rememberSaveable { mutableStateOf(false) }
    var showSecret by remember { mutableStateOf(false) }
    var optionsExpanded by rememberSaveable { mutableStateOf(showAdvancedExpanded) }
    var message by remember { mutableStateOf<String?>(null) }

    val secretPreview = remember(hasAccount, actions) {
        if (hasAccount) actions?.currentSecret() else null
    }
    val level = info?.level() ?: GephLevel.FREE

    LaunchedEffect(binaryAvailable, actions) {
        if (!binaryAvailable || actions == null) return@LaunchedEffect
        scope.launch(Dispatchers.IO) {
            if (exits.isEmpty()) actions.syncExits()
            if (hasAccount) actions.refreshAccountInfo()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!binaryAvailable) {
            Surface(
                color = Color(0xFFF59E0B).copy(alpha = 0.14f),
                border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.45f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = tr(
                        "Geph binary is not included in this local build; it is automatically enabled in full GitHub CI builds (Android & Desktop).",
                        "موتور Geph در این بیلد محلی موجود نیست؛ در بیلد کامل گیتهاب (اندروید و دسکتاپ) به‌صورت خودکار فعال است.",
                        "محرك Geph غير متوفر في هذا البناء المحلي؛ يتفعل تلقائيًا في بناء GitHub الكامل.",
                        "El motor Geph no está en esta compilación local; se incluye en la build completa de GitHub.",
                        "Движок Geph отсутствует в локальной сборке; он включён в полной сборке GitHub.",
                        "此本地构建不含 Geph 引擎；完整 GitHub CI 构建（Android 与桌面端）会自动包含。",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        // Account & quota card
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (hasAccount) {
                            tr("Active Geph Account", "حساب فعال Geph", "حساب Geph نشط", "Cuenta Geph activa", "Активный аккаунт Geph", "已启用 Geph 账户")
                        } else {
                            tr("Free Account (No Email)", "حساب رایگان بدون ایمیل", "حساب مجاني بلا بريد", "Cuenta gratuita sin correo", "Бесплатный аккаунт без email", "免邮箱免费账户")
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    if (hasAccount) {
                        Surface(
                            color = if (level == GephLevel.PLUS) Color(0xFFF59E0B).copy(alpha = 0.18f) else GEPH_ACCENT.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = if (level == GephLevel.PLUS) "Geph Plus" else tr("Free", "رایگان", "مجاني", "Gratis", "Бесплатно", "免费版"),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (level == GephLevel.PLUS) Color(0xFFD97706) else GEPH_ACCENT,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                if (!hasAccount) {
                    Text(
                        text = tr(
                            "No email or password needed; tap \"Create free account\" (or connect once) to generate a private account code on your device.",
                            "بدون نیاز به ایمیل یا رمز؛ با زدن «ساخت حساب رایگان» (یا هنگام اولین اتصال) یک کد حساب اختصاصی روی دستگاه ساخته می‌شود.",
                            "لا حاجة لبريد أو كلمة مرور؛ اضغط «إنشاء حساب مجاني» لإنشاء رمز حساب خاص على جهازك.",
                            "Sin correo ni contraseña; toca «Crear cuenta gratis» para generar un código privado.",
                            "Без почты и пароля; нажмите «Создать бесплатный аккаунт» для генерации кода.",
                            "无需邮箱或密码；点击“创建免费账户”（或首次连接时）将在本地生成专属账户代码。",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            if (actions == null || busy) return@Button
                            message = trRuntime(
                                "Creating free Geph account... (first time only, ~1 minute)",
                                "در حال ساخت حساب رایگان Geph... (فقط بار اول، حدود یک دقیقه)",
                                "جارٍ إنشاء حساب Geph مجاني... (للمرة الأولى، نحو دقيقة)",
                                "Creando cuenta gratuita de Geph... (solo la primera vez, ~1 min)",
                                "Создание аккаунта Geph... (только первый раз, ~1 мин)",
                                "正在创建免费 Geph 账户... (仅首次，约 1 分钟)",
                            )
                            scope.launch {
                                val res = actions.registerFreeAccount()
                                message = res.fold(
                                    onSuccess = {
                                        trRuntime(
                                            "Free Geph account created successfully.",
                                            "حساب رایگان Geph با موفقیت ساخته شد.",
                                            "تم إنشاء حساب Geph المجاني بنجاح.",
                                            "Cuenta gratuita de Geph creada con éxito.",
                                            "Бесплатный аккаунт Geph успешно создан.",
                                            "免费 Geph 账户创建成功。",
                                        )
                                    },
                                    onFailure = {
                                        trRuntime(
                                            "Registration failed: ${it.message.orEmpty().take(120)}",
                                            "ساخت حساب ناموفق بود: ${it.message.orEmpty().take(120)}",
                                            "فشل إنشاء الحساب: ${it.message.orEmpty().take(120)}",
                                            "Error al crear cuenta: ${it.message.orEmpty().take(120)}",
                                            "Ошибка регистрации: ${it.message.orEmpty().take(120)}",
                                            "创建账户失败: ${it.message.orEmpty().take(120)}",
                                        )
                                    },
                                )
                            }
                        },
                        enabled = binaryAvailable && !busy && actions != null,
                        colors = ButtonDefaults.buttonColors(containerColor = GEPH_ACCENT, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (busy && regProgress != null) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                tr("Creating... ${regProgress}%", "در حال ساخت... ${regProgress}%", "جارٍ الإنشاء... ${regProgress}%", "Creando... ${regProgress}%", "Создание... ${regProgress}%", "创建中... ${regProgress}%"),
                                fontWeight = FontWeight.SemiBold,
                            )
                        } else {
                            Text(
                                tr("Create free account", "ساخت حساب رایگان", "إنشاء حساب مجاني", "Crear cuenta gratis", "Создать бесплатный аккаунт", "创建免费账户"),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    if (regProgress != null) {
                        LinearProgressIndicator(
                            progress = { (regProgress ?: 0) / 100f },
                            color = GEPH_ACCENT,
                            trackColor = GEPH_ACCENT.copy(alpha = 0.16f),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    HorizontalDivider()

                    Text(
                        text = tr(
                            "Or sign in with Geph account code (16–40 digits):",
                            "یا ورود با کد حساب Geph (۱۶ تا ۴۰ رقم):",
                            "أو سجّل الدخول برمز حساب Geph (16–40 رقمًا):",
                            "O inicia sesión con código Geph (16–40 dígitos):",
                            "Или войдите по коду аккаунта Geph (16–40 цифр):",
                            "或使用 Geph 账户代码登录 (16–40 位数字):",
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = secretInput,
                            onValueChange = { secretInput = it.take(64) },
                            placeholder = { Text("1234 5678 9012 3456 ...") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                if (actions == null || busy) return@Button
                                message = null
                                scope.launch {
                                    actions.signInWithSecret(secretInput)
                                        .onSuccess {
                                            secretInput = ""
                                            message = trRuntime("Signed in to Geph.", "وارد حساب Geph شدید.", "تم تسجيل الدخول إلى Geph.", "Sesión iniciada en Geph.", "Вход в Geph выполнен.", "已登录 Geph。")
                                        }
                                        .onFailure { err ->
                                            message = err.message ?: trRuntime("Sign in failed", "ورود ناموفق بود", "فشل تسجيل الدخول", "Error al iniciar sesión", "Ошибка входа", "登录失败")
                                        }
                                }
                            },
                            enabled = binaryAvailable && !busy && GephBuiltInServers.normalizeSecret(secretInput) != null,
                            colors = ButtonDefaults.buttonColors(containerColor = GEPH_ACCENT, contentColor = Color.White),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(tr("Sign in with code", "ورود با کد", "دخول بالرمز", "Entrar con código", "Войти по коду", "代码登录"))
                        }
                        TextButton(onClick = { showLegacy = !showLegacy }) {
                            Text(if (showLegacy) tr("Hide Geph 4", "بستن Geph 4", "إغلاق Geph 4", "Cerrar Geph 4", "Скрыть Geph 4", "收起 Geph 4") else tr("Geph 4 account", "حساب Geph 4", "حساب Geph 4", "Cuenta Geph 4", "Аккаунт Geph 4", "Geph 4 账户"))
                        }
                    }

                    if (showLegacy) {
                        val userLabel = tr("Username", "نام کاربری", "اسم المستخدم", "Usuario", "Логин", "用户名")
                        val passLabel = tr("Password", "رمز عبور", "كلمة المرور", "Contraseña", "Пароль", "密码")
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = legacyUser,
                                    onValueChange = { legacyUser = it },
                                    label = { Text(userLabel) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = legacyPass,
                                    onValueChange = { legacyPass = it },
                                    label = { Text(passLabel) },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                if (actions == null || busy) return@OutlinedButton
                                message = null
                                scope.launch {
                                    actions.signInLegacy(legacyUser, legacyPass)
                                        .onSuccess {
                                            legacyPass = ""
                                            message = trRuntime("Signed in to Geph.", "وارد حساب Geph شدید.", "تم تسجيل الدخول إلى Geph.", "Sesión iniciada en Geph.", "Вход в Geph выполнен.", "已登录 Geph。")
                                        }
                                        .onFailure { err ->
                                            message = err.message ?: trRuntime("Sign in failed", "ورود ناموفق بود", "فشل تسجيل الدخول", "Error al iniciar sesión", "Ошибка входа", "登录失败")
                                        }
                                }
                            },
                            enabled = binaryAvailable && !busy && legacyUser.isNotBlank() && legacyPass.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(tr("Sign in with Geph 4 username", "ورود با نام کاربری Geph 4", "الدخول باسم مستخدم Geph 4", "Entrar con usuario Geph 4", "Войти с логином Geph 4", "使用 Geph 4 用户名登录"))
                        }
                    }
                } else {
                    val uid = info?.userId?.takeIf { it > 0L }
                    val quota = info?.usageSummaryText()
                    val uidStr = if (uid != null) tr("ID $uid", "شناسه $uid", "المعرّف $uid", "ID $uid", "ID $uid", "ID $uid") else null
                    val quotaStr = if (quota != null) tr("Usage: $quota", "مصرف: $quota", "الاستهلاك: $quota", "Uso: $quota", "Расход: $quota", "用量: $quota") else null
                    val freeStr = if (quota == null && level == GephLevel.FREE) tr("Free tier · basic countries", "حساب رایگان · کشورهای پایه", "خطة مجانية · الدول الأساسية", "Plan gratis · países básicos", "Бесплатный · базовые страны", "免费版 · 基础国家") else null
                    val subtitle = listOfNotNull(uidStr, quotaStr, freeStr).joinToString(" · ")
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    info?.let { i ->
                        val limit = i.bwLimitMb
                        val used = i.bwUsedMb
                        if (limit != null && limit > 0 && used != null) {
                            val ratio = (used.toFloat() / limit.toFloat()).coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { ratio },
                                color = if (ratio > 0.9f) Color(0xFFEF4444) else GEPH_ACCENT,
                                trackColor = GEPH_ACCENT.copy(alpha = 0.16f),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    if (!secretPreview.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tr("Account code", "کد حساب", "رمز الحساب", "Código de cuenta", "Код аккаунта", "账户代码"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = GEPH_ACCENT,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        Text(
                                            text = if (showSecret) GephBuiltInServers.formatSecret(secretPreview) else "•••• •••• •••• ••••",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(onClick = { showSecret = !showSecret }) {
                                        Text(if (showSecret) tr("Hide", "پنهان", "إخفاء", "Ocultar", "Скрыть", "隐藏") else tr("Show", "نمایش", "عرض", "Mostrar", "Показать", "显示"), fontSize = 12.sp)
                                    }
                                    TextButton(
                                        onClick = {
                                            platform.copyToClipboard(secretPreview)
                                            platform.toast(trRuntime("Geph account code copied", "کد حساب Geph کپی شد", "تم نسخ رمز حساب Geph", "Código de Geph copiado", "Код Geph скопирован", "已复制 Geph 账户代码"))
                                        },
                                    ) {
                                        Text(tr("Copy", "کپی", "نسخ", "Copiar", "Копир.", "复制"), fontSize = 12.sp, color = GEPH_ACCENT)
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (actions == null || busy) return@OutlinedButton
                                scope.launch {
                                    actions.refreshAccountInfo()
                                        .onSuccess { message = trRuntime("Account status updated", "وضعیت حساب به‌روزرسانی شد", "تم تحديث حالة الحساب", "Estado de cuenta actualizado", "Статус аккаунта обновлён", "账户状态已更新") }
                                        .onFailure { err -> message = err.message ?: trRuntime("Failed to check account", "خطا در بررسی حساب", "تعذر فحص الحساب", "Error al verificar cuenta", "Ошибка проверки аккаунта", "查询账户失败") }
                                }
                            },
                            enabled = binaryAvailable && !busy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(tr("Check account", "بررسی حساب", "فحص الحساب", "Comprobar cuenta", "Проверить аккаунт", "检查账户"))
                        }
                        OutlinedButton(
                            onClick = {
                                if (actions == null || busy) return@OutlinedButton
                                scope.launch {
                                    actions.logoutAccount()
                                    message = trRuntime("Geph account removed from this device", "حساب Geph از این دستگاه حذف شد", "تم حذف حساب Geph من هذا الجهاز", "Cuenta Geph eliminada de este dispositivo", "Аккаунт Geph удалён с устройства", "已从此设备移除 Geph 账户")
                                }
                            },
                            enabled = !busy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFEF4444)),
                        ) {
                            Text(tr("Sign out", "حذف حساب", "حذف الحساب", "Cerrar sesión", "Удалить аккаунт", "移除账户"))
                        }
                    }
                }
            }
        }

        // Connection tuning card (`allowDirect`)
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { optionsExpanded = !optionsExpanded },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = tr("Geph5 Connection Settings", "تنظیمات اتصال Geph5", "إعدادات اتصال Geph5", "Ajustes de conexión Geph5", "Настройки подключения Geph5", "Geph5 连接设置"),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (optionsExpanded) {
                            tr("Close", "بستن", "إغلاق", "Cerrar", "Закрыть", "收起")
                        } else if (allowDirect) {
                            tr("Direct on", "اتصال مستقیم روشن", "الاتصال المباشر مفعل", "Directo activo", "Прямой вкл", "直连已开启")
                        } else {
                            tr("Bridges only", "فقط پل‌ها", "الجسور فقط", "Solo puentes", "Только мосты", "仅用网桥")
                        },
                        color = GEPH_ACCENT,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (optionsExpanded) {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                tr("Direct server connect (faster)", "اتصال مستقیم به سرور (سریع‌تر)", "الاتصال المباشر بالخادم (أسرع)", "Conexión directa al servidor (más rápida)", "Прямое подключение (быстрее)", "直连服务器 (更快)"),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                            )
                            Text(
                                tr(
                                    "Tried alongside bridges to pick the fastest path; bridges take over automatically if blocked.",
                                    "هم‌زمان با پل‌ها امتحان می‌شود و سریع‌ترین مسیر انتخاب می‌گردد. در صورت مسدودیت، پل‌ها به‌صورت خودکار جایگزین می‌شوند.",
                                    "يُجرّب مع الجسور لاختيار المسار الأسرع؛ وتحل الجسور محله تلقائيًا عند الحجب.",
                                    "Se prueba junto con los puentes; los puentes toman el relevo si hay bloqueo.",
                                    "Пробуется вместе с мостами; при блокировке мосты подхватывают автоматически.",
                                    "与网桥同时尝试以选择最快路径；若被封锁则自动切换至网桥。",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = allowDirect,
                            onCheckedChange = { checked -> GephRuntime.setAllowDirect(checked) },
                        )
                    }
                }
            }
        }

        val bannerText = statusDetail ?: message
        if (!bannerText.isNullOrBlank()) {
            Surface(
                color = GEPH_ACCENT.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, GEPH_ACCENT.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = bannerText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
    }
}
