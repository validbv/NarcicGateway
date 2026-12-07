package dev.valid7996.narcicgeteway.ui.tunnelbear

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearAccount
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearRuntime
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import kotlinx.coroutines.launch

val TUNNELBEAR_ACCENT = Color(0xFFEA7E20)

@Composable
fun TunnelBearAuthDialogHost(
    repository: ConfigRepository? = null,
    onAuthCompleteAndConnect: () -> Unit,
) {
    var activePrompt by remember { mutableStateOf<TunnelBearRuntime.AuthPromptRequest?>(null) }

    LaunchedEffect(Unit) {
        TunnelBearRuntime.authPrompts.collect { req ->
            activePrompt = req
        }
    }

    val prompt = activePrompt ?: return
    TunnelBearAuthDialog(
        prompt = prompt,
        repository = repository,
        onDismiss = { activePrompt = null },
        onReady = {
            val shouldConnect = prompt.autoConnectAfterAuth
            activePrompt = null
            if (shouldConnect) onAuthCompleteAndConnect()
        },
    )
}

@Composable
private fun TunnelBearAuthDialog(
    prompt: TunnelBearRuntime.AuthPromptRequest,
    repository: ConfigRepository? = null,
    onDismiss: () -> Unit,
    onReady: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val accounts by TunnelBearRuntime.accounts.collectAsStateWithLifecycle()
    val surfaceColor = if (isDark) Color(0xFF151822) else Color(0xFFFDFDFE)
    val cardColor = if (isDark) Color(0xFF1E2231) else Color(0xFFF2F4F8)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(18.dp),
        containerColor = surfaceColor,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = tr(
                        en = "TunnelBear Account & Auth Profile",
                        fa = "ساخت پروفایل و احراز هویت TunnelBear",
                        ar = "ملف حساب ومصادقة TunnelBear",
                        es = "Perfil de cuenta y autenticación de TunnelBear",
                        ru = "Профиль аккаунта и авторизация TunnelBear",
                        zh = "TunnelBear 账号配置与认证",
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = prompt.serverName,
                    style = MaterialTheme.typography.labelMedium,
                    color = TUNNELBEAR_ACCENT,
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
                prompt.reason?.takeIf { it.isNotBlank() }?.let { reason ->
                    Surface(
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = reason,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                TunnelBearManagementContent(
                    cardColor = cardColor,
                    repository = repository,
                    showConnectionOptionsExpanded = false,
                    onSaved = {
                        if (prompt.autoConnectAfterAuth) {
                            onReady()
                        }
                    },
                )
            }
        },
        confirmButton = {
            if (accounts.isNotEmpty()) {
                Button(
                    onClick = onReady,
                    colors = ButtonDefaults.buttonColors(containerColor = TUNNELBEAR_ACCENT, contentColor = Color.White),
                ) {
                    Text(
                        if (prompt.autoConnectAfterAuth) {
                            tr(en = "Connect", fa = "اتصال", ar = "اتصال", es = "Conectar", ru = "Подключить", zh = "连接")
                        } else {
                            tr(en = "Close", fa = "بستن", ar = "إغلاق", es = "Cerrar", ru = "Закрыть", zh = "关闭")
                        },
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr(en = "Cancel", fa = "انصراف", ar = "إلغاء", es = "Cancelar", ru = "Отмена", zh = "取消"))
            }
        },
    )
}

@Composable
fun TunnelBearManagementContent(
    cardColor: Color,
    repository: ConfigRepository? = null,
    showConnectionOptionsExpanded: Boolean = false,
    onSaved: (TunnelBearAccount) -> Unit = {},
) {
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()
    val accounts by TunnelBearRuntime.accounts.collectAsStateWithLifecycle()
    val activeId by TunnelBearRuntime.activeAccountId.collectAsStateWithLifecycle()
    val splitTcp by TunnelBearRuntime.useSplitTcp.collectAsStateWithLifecycle()

    var editingId by remember { mutableStateOf<String?>(null) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var infoBanner by remember { mutableStateOf<String?>(null) }
    var guideExpanded by remember { mutableStateOf(accounts.isEmpty()) }
    var connectionOptionsExpanded by remember { mutableStateOf(showConnectionOptionsExpanded) }
    var ovpnCredPrompt by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(Unit) {
        TunnelBearRuntime.capturedSignUp.collect { (capturedUser, capturedPass) ->
            if (capturedUser.isNotBlank()) username = capturedUser
            if (capturedPass.isNotEmpty()) password = capturedPass
            errorText = null
            infoBanner = trRuntime(
                en = "Email and password filled from sign-up page. Once your email is verified, tap \"Verify & Save Profile\".",
                fa = "ایمیل و رمز از صفحه ثبت‌نام وارد فرم شد. اگر ایمیل را تأیید کرده‌اید، دکمه «احراز هویت و ذخیره پروفایل» را بزنید.",
                ar = "تم ملء البريد وكلمة المرور من صفحة التسجيل. بعد تأكيد بريدك، اضغط «التحقق وحفظ الملف الشخصي».",
                es = "Correo y contraseña rellenados desde el registro. Tras verificar tu correo, pulsa «Verificar y guardar perfil».",
                ru = "Email и пароль заполнены со страницы регистрации. После подтверждения почты нажмите «Проверить и сохранить профиль».",
                zh = "已从注册页填入邮箱和密码。验证邮箱后，请点击“验证并保存配置”。",
            )
        }
    }

    val totalBuiltIn = TunnelBearBuiltInServers.LOCATIONS.size
    Surface(
        color = TUNNELBEAR_ACCENT.copy(alpha = 0.12f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, TUNNELBEAR_ACCENT.copy(alpha = 0.35f)),
    ) {
        Text(
            text = tr(
                en = "To connect the $totalBuiltIn TunnelBear configs, at least one active TunnelBear account profile is required. The saved account applies across all TunnelBear servers on mobile and desktop.",
                fa = "برای اینکه $totalBuiltIn کانفیگ TunnelBear از طریق احراز هویت متصل شوند، باید حداقل یک پروفایل حساب فعال TunnelBear داشته باشید. حساب ذخیره‌شده به‌صورت مشترک روی تمام سرورهای TunnelBear در موبایل و دسکتاپ اعمال می‌شود.",
                ar = "للاتصال بإعدادات TunnelBear البالغ عددها $totalBuiltIn، يلزم وجود ملف حساب TunnelBear نشط واحد على الأقل. يُطبَّق الحساب المحفوظ على جميع خوادم TunnelBear في الهاتف وسطح المكتب.",
                es = "Para conectar las $totalBuiltIn configuraciones de TunnelBear mediante autenticación, necesitas al menos un perfil de cuenta activo. La cuenta guardada se aplica a todos los servidores de TunnelBear en móvil y escritorio.",
                ru = "Для подключения $totalBuiltIn конфигураций TunnelBear требуется хотя бы один активный профиль аккаунта. Сохранённый аккаунт применяется ко всем серверам TunnelBear на телефоне и ПК.",
                zh = "要通过认证连接这 $totalBuiltIn 个 TunnelBear 配置，至少需要一个有效的 TunnelBear 账号配置。保存的账号将同步应用于移动端和桌面端的所有 TunnelBear 服务器。",
            ),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(12.dp),
        )
    }

    infoBanner?.let { banner ->
        Surface(
            color = Color(0xFF10B981).copy(alpha = 0.14f),
            shape = RoundedCornerShape(10.dp),
        ) {
            Text(
                text = banner,
                color = Color(0xFF10B981),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(10.dp),
            )
        }
    }

    if (accounts.isNotEmpty()) {
        TunnelBearAccountsCard(
            cardColor = cardColor,
            accounts = accounts,
            activeId = activeId,
            onSelect = { TunnelBearRuntime.selectAccount(it.id) },
            onEdit = { acc ->
                editingId = acc.id
                username = acc.username
                password = acc.password
                errorText = null
            },
            onRemove = { acc ->
                if (editingId == acc.id) {
                    editingId = null
                    username = ""
                    password = ""
                }
                TunnelBearRuntime.removeAccount(acc.id)
            },
        )
        HorizontalDivider(Modifier.padding(vertical = 2.dp))
    } else {
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = tr(
                    en = "No TunnelBear account profile saved yet. Sign in below or create a free account to enable TunnelBear configs.",
                    fa = "هنوز پروفایل حساب TunnelBear ثبت نشده است. از بخش زیر وارد شوید یا یک حساب رایگان بسازید تا کانفیگ‌های TunnelBear فعال شوند.",
                    ar = "لم يتم تسجيل أي ملف حساب TunnelBear بعد. سجّل الدخول أدناه أو أنشئ حسابًا مجانيًا لتفعيل إعدادات TunnelBear.",
                    es = "Aún no hay ningún perfil de cuenta de TunnelBear. Inicia sesión abajo o crea una cuenta gratis para activar las configuraciones.",
                    ru = "Профиль аккаунта TunnelBear ещё не добавлен. Войдите ниже или создайте бесплатный аккаунт для активации конфигураций TunnelBear.",
                    zh = "尚未添加 TunnelBear 账号配置。请在下方登录或注册免费账号以启用 TunnelBear 配置。",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = TUNNELBEAR_ACCENT,
                modifier = Modifier.padding(12.dp),
            )
        }
    }

    TunnelBearAccountFormCard(
        cardColor = cardColor,
        editing = editingId != null,
        hasAccounts = accounts.isNotEmpty(),
        username = username,
        password = password,
        errorText = errorText,
        onUsernameChange = { username = it; errorText = null },
        onPasswordChange = { password = it; errorText = null },
        onCreateAccount = {
            if (!platform.isComputer) {
                TunnelBearRuntime.openBrowserSignUp()
            } else {
                platform.openUri(TunnelBearBuiltInServers.SIGNUP_URL)
                infoBanner = trRuntime(
                    en = "TunnelBear sign-up opened in your browser. After signing up and verifying your email, enter and save your credentials here.",
                    fa = "صفحه ثبت‌نام TunnelBear در مرورگر باز شد. پس از ثبت‌نام و تأیید ایمیل، ایمیل و رمز را اینجا وارد و ذخیره کنید.",
                    ar = "تم فتح صفحة تسجيل TunnelBear في المتصفح. بعد التسجيل وتأكيد البريد، أدخل بياناتك واحفظها هنا.",
                    es = "Se abrió el registro de TunnelBear en el navegador. Tras registrarte y verificar tu correo, introduce y guarda tus datos aquí.",
                    ru = "Страница регистрации TunnelBear открыта в браузере. После регистрации и подтверждения почты введите и сохраните данные здесь.",
                    zh = "已在浏览器中打开 TunnelBear 注册页面。注册并验证邮箱后，请在此输入并保存凭证。",
                )
            }
        },
        onOpenAccount = { platform.openUri(TunnelBearBuiltInServers.ACCOUNT_URL) },
        onCancelEdit = {
            editingId = null
            username = ""
            password = ""
            errorText = null
        },
        onSave = {
            runCatching {
                val saved = TunnelBearRuntime.saveAccount(
                    username = username,
                    password = password,
                    editId = editingId,
                )
                editingId = null
                username = ""
                password = ""
                errorText = null
                infoBanner = trRuntime(
                    en = "TunnelBear account profile saved and activated!",
                    fa = "پروفایل حساب TunnelBear ذخیره و فعال شد!",
                    ar = "تم حفظ ملف حساب TunnelBear وتفعيله!",
                    es = "¡Perfil de cuenta TunnelBear guardado y activado!",
                    ru = "Профиль аккаунта TunnelBear сохранён и активирован!",
                    zh = "TunnelBear 账号配置已保存并启用！",
                )
                platform.toast(
                    trRuntime(
                        en = "TunnelBear profile saved and activated",
                        fa = "پروفایل TunnelBear ذخیره و فعال شد",
                        ar = "تم حفظ ملف TunnelBear وتفعيله",
                        es = "Perfil TunnelBear guardado y activado",
                        ru = "Профиль TunnelBear сохранён и активирован",
                        zh = "TunnelBear 配置已保存并启用",
                    ),
                )
                onSaved(saved)
            }.onFailure {
                errorText = trRuntime(
                    en = "Enter a valid email/username and password",
                    fa = "ایمیل یا نام کاربری و رمز عبور معتبر وارد کنید",
                    ar = "أدخل بريدًا أو اسم مستخدم وكلمة مرور صالحة",
                    es = "Ingresa un correo/usuario y contraseña válidos",
                    ru = "Введите корректный email/логин и пароль",
                    zh = "请输入有效的邮箱/用户名和密码",
                )
            }
        },
    )

    TunnelBearGuideCard(
        cardColor = cardColor,
        expanded = guideExpanded,
        onToggle = { guideExpanded = !guideExpanded },
    )

    TunnelBearConnectionOptionsSection(
        cardColor = cardColor,
        expanded = connectionOptionsExpanded,
        onToggleExpanded = { connectionOptionsExpanded = !connectionOptionsExpanded },
        splitTcp = splitTcp,
        repository = repository,
        onToggleSplitTcp = { enabled ->
            TunnelBearRuntime.setUseSplitTcp(enabled)
            repository?.syncBuiltInTunnelBearServers()
        },
        onSyncBuiltIn = {
            val count = repository?.syncBuiltInTunnelBearServers() ?: 0
            platform.toast(
                trRuntime(
                    en = "Synced $count TunnelBear servers",
                    fa = "کانفیگ‌های TunnelBear همگام‌سازی شد ($count)",
                    ar = "تمت مزامنة $count خادم TunnelBear",
                    es = "Se sincronizaron $count servidores de TunnelBear",
                    ru = "Синхронизировано серверов TunnelBear: $count",
                    zh = "已同步 $count 个 TunnelBear 服务器",
                ),
            )
        },
        onImportOvpn = {
            val repo = repository ?: return@TunnelBearConnectionOptionsSection
            scope.launch {
                val picked = platform.pickFileBytes() ?: return@launch
                val text = picked.bytes.decodeToString()
                if (text.isBlank()) {
                    platform.toast(
                        trRuntime(
                            en = "Selected file is empty or invalid",
                            fa = "فایل انتخاب‌شده خالی یا نامعتبر است",
                            ar = "الملف المحدد فارغ أو غير صالح",
                            es = "El archivo seleccionado está vacío o no es válido",
                            ru = "Выбранный файл пуст или некорректен",
                            zh = "所选文件为空或无效",
                        ),
                    )
                    return@launch
                }
                when (val outcome = tryImportOvpnOrTunnelBearFile(repo, picked.name, text)) {
                    is OvpnFileImportOutcome.Imported -> {
                        val suffix = if (outcome.needsTunnelBearAuth) {
                            trRuntime(
                                en = " — now save your account profile",
                                fa = " — اکنون پروفایل حساب را ذخیره کنید",
                                ar = " — احفظ الآن ملف الحساب",
                                es = " — ahora guarda el perfil de cuenta",
                                ru = " — теперь сохраните профиль аккаунта",
                                zh = " — 现在请保存账号配置",
                            )
                        } else {
                            ""
                        }
                        platform.toast(
                            trRuntime(
                                en = "Added config ${outcome.profile.name}$suffix",
                                fa = "کانفیگ ${outcome.profile.name} اضافه شد$suffix",
                                ar = "تمت إضافة الإعداد ${outcome.profile.name}$suffix",
                                es = "Configuración ${outcome.profile.name} añadida$suffix",
                                ru = "Добавлена конфигурация ${outcome.profile.name}$suffix",
                                zh = "已添加配置 ${outcome.profile.name}$suffix",
                            ),
                        )
                    }
                    is OvpnFileImportOutcome.PromptCredentials -> {
                        ovpnCredPrompt = outcome.text to outcome.name
                    }
                    is OvpnFileImportOutcome.InspectFailed -> {
                        platform.toast(
                            outcome.error.message ?: trRuntime(
                                en = "Unsupported .ovpn file structure",
                                fa = "ساختار فایل .ovpn پشتیبانی نمی‌شود",
                                ar = "بنية ملف .ovpn غير مدعومة",
                                es = "Estructura de archivo .ovpn no compatible",
                                ru = "Неподдерживаемая структура файла .ovpn",
                                zh = "不支持的 .ovpn 文件结构",
                            ),
                        )
                    }
                    is OvpnFileImportOutcome.AddFailed -> {
                        platform.toast(
                            outcome.error.message ?: trRuntime(
                                en = "Failed to add config",
                                fa = "افزودن کانفیگ ناموفق بود",
                                ar = "فشلت إضافة الإعداد",
                                es = "No se pudo añadir la configuración",
                                ru = "Не удалось добавить конфигурацию",
                                zh = "添加配置失败",
                            ),
                        )
                    }
                    OvpnFileImportOutcome.NotOvpn -> {
                        repo.importText(text)
                            .onSuccess { count ->
                                platform.toast(
                                    trRuntime(
                                        en = "Added $count configs",
                                        fa = "$count کانفیگ اضافه شد",
                                        ar = "تمت إضافة $count إعدادات",
                                        es = "Se añadieron $count configuraciones",
                                        ru = "Добавлено конфигураций: $count",
                                        zh = "已添加 $count 个配置",
                                    ),
                                )
                            }
                            .onFailure {
                                platform.toast(
                                    it.message ?: trRuntime(
                                        en = "Invalid file format",
                                        fa = "فرمت فایل معتبر نیست",
                                        ar = "تنسيق الملف غير صالح",
                                        es = "Formato de archivo no válido",
                                        ru = "Некорректный формат файла",
                                        zh = "文件格式无效",
                                    ),
                                )
                            }
                    }
                }
            }
        },
    )

    ovpnCredPrompt?.let { (text, name) ->
        OvpnInlineCredentialDialog(
            profileName = name,
            onDismiss = { ovpnCredPrompt = null },
            onConfirm = { user, pass ->
                val repo = repository
                ovpnCredPrompt = null
                if (repo != null) {
                    repo.addOvpn(text, name = name, username = user, password = pass)
                        .onSuccess {
                            platform.toast(
                                trRuntime(
                                    en = "Added config ${it.name}",
                                    fa = "کانفیگ ${it.name} اضافه شد",
                                    ar = "تمت إضافة الإعداد ${it.name}",
                                    es = "Configuración ${it.name} añadida",
                                    ru = "Добавлена конфигурация ${it.name}",
                                    zh = "已添加配置 ${it.name}",
                                ),
                            )
                        }
                        .onFailure {
                            platform.toast(
                                it.message ?: trRuntime(
                                    en = "Failed to add config",
                                    fa = "افزودن کانفیگ ناموفق بود",
                                    ar = "فشلت إضافة الإعداد",
                                    es = "No se pudo añadir la configuración",
                                    ru = "Не удалось добавить конфигурацию",
                                    zh = "添加配置失败",
                                ),
                            )
                        }
                }
            },
        )
    }
}

@Composable
private fun TunnelBearAccountsCard(
    cardColor: Color,
    accounts: List<TunnelBearAccount>,
    activeId: String?,
    onSelect: (TunnelBearAccount) -> Unit,
    onEdit: (TunnelBearAccount) -> Unit,
    onRemove: (TunnelBearAccount) -> Unit,
) {
    Surface(
        color = cardColor,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = tr(
                    en = "TunnelBear Account Profiles (${accounts.size})",
                    fa = "پروفایل‌های حساب TunnelBear (${accounts.size})",
                    ar = "ملفات حساب TunnelBear (${accounts.size})",
                    es = "Perfiles de cuenta TunnelBear (${accounts.size})",
                    ru = "Профили аккаунтов TunnelBear (${accounts.size})",
                    zh = "TunnelBear 账号配置（${accounts.size}）",
                ),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            accounts.forEach { acc ->
                val selected = acc.id == activeId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (selected) TUNNELBEAR_ACCENT.copy(alpha = 0.18f)
                            else MaterialTheme.colorScheme.surface.copy(alpha = 0.45f),
                        )
                        .clickable { onSelect(acc) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = acc.username,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        )
                        Text(
                            text = if (selected) {
                                tr(en = "Active profile", fa = "پروفایل فعال", ar = "الملف النشط", es = "Perfil activo", ru = "Активный профиль", zh = "当前配置")
                            } else {
                                tr(en = "Tap to activate", fa = "برای فعال‌سازی لمس کنید", ar = "انقر للتفعيل", es = "Toca para activar", ru = "Нажмите для активации", zh = "点击启用")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) TUNNELBEAR_ACCENT else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { onEdit(acc) }) {
                            Text(
                                tr(en = "Edit", fa = "ویرایش", ar = "تعديل", es = "Editar", ru = "Изменить", zh = "编辑"),
                                fontSize = 11.sp,
                            )
                        }
                        IconButton(onClick = { onRemove(acc) }) {
                            Text("✕", fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TunnelBearAccountFormCard(
    cardColor: Color,
    editing: Boolean,
    hasAccounts: Boolean,
    username: String,
    password: String,
    errorText: String?,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onCreateAccount: () -> Unit,
    onOpenAccount: () -> Unit,
    onCancelEdit: () -> Unit,
    onSave: () -> Unit,
) {
    var showPassword by remember { mutableStateOf(false) }

    Surface(
        color = cardColor,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = when {
                    editing -> tr(
                        en = "Edit TunnelBear Account Profile",
                        fa = "ویرایش پروفایل حساب TunnelBear",
                        ar = "تعديل ملف حساب TunnelBear",
                        es = "Editar perfil de cuenta TunnelBear",
                        ru = "Изменить профиль TunnelBear",
                        zh = "编辑 TunnelBear 账号配置",
                    )
                    hasAccounts -> tr(
                        en = "Add New TunnelBear Profile",
                        fa = "افزودن پروفایل جدید TunnelBear",
                        ar = "إضافة ملف TunnelBear جديد",
                        es = "Añadir nuevo perfil de TunnelBear",
                        ru = "Добавить новый профиль TunnelBear",
                        zh = "添加新的 TunnelBear 配置",
                    )
                    else -> tr(
                        en = "Sign In or Add TunnelBear Profile",
                        fa = "ورود یا ساخت پروفایل جدید TunnelBear",
                        ar = "تسجيل الدخول أو إنشاء ملف TunnelBear",
                        es = "Iniciar sesión o crear perfil TunnelBear",
                        ru = "Вход или создание профиля TunnelBear",
                        zh = "登录或创建 TunnelBear 配置",
                    )
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            OutlinedTextField(
                value = username,
                onValueChange = onUsernameChange,
                label = {
                    Text(
                        tr(
                            en = "TunnelBear email or username",
                            fa = "ایمیل یا نام کاربری حساب TunnelBear",
                            ar = "بريد TunnelBear أو اسم المستخدم",
                            es = "Correo o usuario de TunnelBear",
                            ru = "Email или логин TunnelBear",
                            zh = "TunnelBear 邮箱或用户名",
                        ),
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = onPasswordChange,
                label = {
                    Text(tr(en = "Password", fa = "رمز عبور", ar = "كلمة المرور", es = "Contraseña", ru = "Пароль", zh = "密码"))
                },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    TextButton(onClick = { showPassword = !showPassword }) {
                        Text(
                            if (showPassword) {
                                tr(en = "Hide", fa = "مخفی", ar = "إخفاء", es = "Ocultar", ru = "Скрыть", zh = "隐藏")
                            } else {
                                tr(en = "Show", fa = "نمایش", ar = "عرض", es = "Mostrar", ru = "Показать", zh = "显示")
                            },
                            fontSize = 11.sp,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            errorText?.let { err ->
                Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (editing) {
                    OutlinedButton(
                        onClick = onCancelEdit,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(tr(en = "Cancel edit", fa = "لغو ویرایش", ar = "إلغاء التعديل", es = "Cancelar edición", ru = "Отмена", zh = "取消编辑"))
                    }
                }
                Button(
                    onClick = onSave,
                    enabled = username.isNotBlank() && password.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = TUNNELBEAR_ACCENT, contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        if (editing) {
                            tr(en = "Update profile", fa = "به‌روزرسانی پروفایل", ar = "تحديث الملف", es = "Actualizar perfil", ru = "Обновить профиль", zh = "更新配置")
                        } else {
                            tr(en = "Verify & save profile", fa = "احراز هویت و ذخیره پروفایل", ar = "التحقق وحفظ الملف الشخصي", es = "Verificar y guardar perfil", ru = "Проверить и сохранить", zh = "验证并保存配置")
                        },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onCreateAccount,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        tr(en = "Create free account", fa = "ساخت حساب رایگان", ar = "إنشاء حساب مجاني", es = "Crear cuenta gratis", ru = "Создать аккаунт", zh = "注册免费账号"),
                        fontSize = 12.sp,
                        maxLines = 1,
                    )
                }
                OutlinedButton(
                    onClick = onOpenAccount,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        tr(en = "My account on web", fa = "حساب من در سایت", ar = "حسابي على الموقع", es = "Mi cuenta web", ru = "Мой аккаунт", zh = "网页我的账号"),
                        fontSize = 12.sp,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}

@Composable
private fun TunnelBearGuideCard(
    cardColor: Color,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Surface(
        color = cardColor,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = tr(
                        en = "Account & activation guide",
                        fa = "راهنمای ساخت حساب و فعال‌سازی کانفیگ‌ها",
                        ar = "دليل إنشاء الحساب وتفعيل الإعدادات",
                        es = "Guía de cuenta y activación",
                        ru = "Инструкция по созданию аккаунта",
                        zh = "账号创建与激活指南",
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (expanded) "▲" else "▼",
                    style = MaterialTheme.typography.labelMedium,
                    color = TUNNELBEAR_ACCENT,
                )
            }
            AnimatedVisibility(visible = expanded) {
                val guideCount = TunnelBearBuiltInServers.LOCATIONS.size
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = tr(
                            en = "1. If TunnelBear does not open, connect to an active config first.",
                            fa = "۱. در صورت باز نشدن سایت TunnelBear، ابتدا یک کانفیگ فعال را متصل کنید.",
                            ar = "1. إذا لم يفتح موقع TunnelBear، اتصل بإعداد نشط أولًا.",
                            es = "1. Si el sitio de TunnelBear no abre, conéctate primero a un servidor activo.",
                            ru = "1. Если сайт TunnelBear не открывается, сначала подключитесь к рабочему серверу.",
                            zh = "1. 如果无法打开 TunnelBear 网站，请先连接一个可用节点。",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = tr(
                            en = "2. Tap \"Create free account\" (opens in-app on mobile), sign up with a real email, and open the verification link.",
                            fa = "۲. روی «ساخت حساب رایگان» بزنید (در موبایل مستقیماً داخل برنامه باز می‌شود)، با ایمیل واقعی ثبت‌نام کنید و لینک تأیید ایمیل را باز کنید.",
                            ar = "2. اضغط «إنشاء حساب مجاني» (يفتح داخل التطبيق على الهاتف)، سجّل ببريد حقيقي وافتح رابط التحقق.",
                            es = "2. Pulsa «Crear cuenta gratis» (se abre en la app en móvil), regístrate con un correo real y abre el enlace de verificación.",
                            ru = "2. Нажмите «Создать аккаунт» (на телефоне откроется внутри приложения), укажите реальный email и перейдите по ссылке из письма.",
                            zh = "2. 点击“注册免费账号”（移动端会在应用内直接打开），使用真实邮箱注册并点击邮件中的验证链接。",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = tr(
                            en = "3. Save that email and password above to authenticate all $guideCount TunnelBear configs.",
                            fa = "۳. همان ایمیل و رمز را در بخش بالا ذخیره کنید تا احراز هویت روی همه $guideCount کانفیگ TunnelBear انجام شود.",
                            ar = "3. احفظ نفس البريد وكلمة المرور أعلاه لتفعيل المصادقة على جميع إعدادات TunnelBear ($guideCount).",
                            es = "3. Guarda ese correo y contraseña arriba para autenticar las $guideCount configuraciones de TunnelBear.",
                            ru = "3. Сохраните этот email и пароль выше для авторизации во всех $guideCount конфигурациях TunnelBear.",
                            zh = "3. 在上方保存该邮箱和密码，即可为全部 $guideCount 个 TunnelBear 配置启用认证。",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun TunnelBearConnectionOptionsSection(
    cardColor: Color,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    splitTcp: Boolean,
    repository: ConfigRepository?,
    onToggleSplitTcp: (Boolean) -> Unit,
    onSyncBuiltIn: () -> Unit,
    onImportOvpn: () -> Unit,
) {
    val profiles = repository?.profiles?.collectAsStateWithLifecycle()?.value
    val tbCount = profiles?.count { it.isTunnelBear } ?: TunnelBearBuiltInServers.LOCATIONS.size

    Surface(
        color = cardColor,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpanded),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (expanded) {
                        tr(
                            en = "Hide connection settings (TCP 7011 / servers)",
                            fa = "بستن تنظیمات اتصال (TCP 7011 / سرورها)",
                            ar = "إخفاء إعدادات الاتصال (TCP 7011 / الخوادم)",
                            es = "Ocultar ajustes de conexión (TCP 7011 / servidores)",
                            ru = "Скрыть настройки подключения (TCP 7011 / серверы)",
                            zh = "收起连接设置（TCP 7011 / 服务器）",
                        )
                    } else {
                        tr(
                            en = "TunnelBear connection settings (TCP 7011 / servers)",
                            fa = "تنظیمات اتصال TunnelBear (TCP 7011 / سرورها)",
                            ar = "إعدادات اتصال TunnelBear (TCP 7011 / الخوادم)",
                            es = "Ajustes de conexión TunnelBear (TCP 7011 / servidores)",
                            ru = "Настройки подключения TunnelBear (TCP 7011 / серверы)",
                            zh = "TunnelBear 连接设置（TCP 7011 / 服务器）",
                        )
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = if (expanded) "▲" else "▼",
                    style = MaterialTheme.typography.labelMedium,
                    color = TUNNELBEAR_ACCENT,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = tr(
                                    en = "Anti-censorship TCP 7011 mode (Split Relay)",
                                    fa = "حالت ضدفیلتر TCP 7011 (Split Relay)",
                                    ar = "وضع تجاوز الحجب TCP 7011 (Split Relay)",
                                    es = "Modo anticensura TCP 7011 (Split Relay)",
                                    ru = "Режим обхода TCP 7011 (Split Relay)",
                                    zh = "抗封锁 TCP 7011 模式（Split Relay）",
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (splitTcp) {
                                    tr(
                                        en = "TLS handshake splitting over TCP 7011 + healthy IP selection (recommended for Iran)",
                                        fa = "تکه‌تکه‌سازی دست‌تکان TLS روی TCP 7011 + انتخاب IP سالم (مناسب ایران)",
                                        ar = "تجزئة مصافحة TLS عبر TCP 7011 + اختيار IP سليم",
                                        es = "Fragmentación TLS sobre TCP 7011 + selección de IP saludable",
                                        ru = "Фрагментация TLS поверх TCP 7011 + подбор рабочего IP",
                                        zh = "基于 TCP 7011 的 TLS 握手分片 + 优选可用 IP",
                                    )
                                } else {
                                    tr(
                                        en = "Direct UDP 443 connection (for unrestricted networks)",
                                        fa = "اتصال مستقیم UDP 443 (مناسب خارج از کشور)",
                                        ar = "اتصال UDP 443 مباشر (للشبكات المفتوحة)",
                                        es = "Conexión directa UDP 443 (redes sin restricciones)",
                                        ru = "Прямое подключение UDP 443 (без ограничений)",
                                        zh = "直连 UDP 443（适用于无限制网络）",
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = splitTcp,
                            onCheckedChange = onToggleSplitTcp,
                        )
                    }

                    if (repository != null) {
                        Text(
                            text = tr(
                                en = "Available TunnelBear configs: $tbCount servers",
                                fa = "کانفیگ‌های TunnelBear موجود: $tbCount سرور",
                                ar = "إعدادات TunnelBear المتوفرة: $tbCount خادمًا",
                                es = "Configuraciones TunnelBear disponibles: $tbCount servidores",
                                ru = "Доступные конфигурации TunnelBear: $tbCount",
                                zh = "可用 TunnelBear 配置：$tbCount 个服务器",
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = onSyncBuiltIn,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                val builtInSize = TunnelBearBuiltInServers.LOCATIONS.size
                                Text(
                                    tr(
                                        en = "Rebuild $builtInSize servers",
                                        fa = "بازسازی $builtInSize سرور",
                                        ar = "إعادة بناء $builtInSize خادمًا",
                                        es = "Reconstruir $builtInSize servidores",
                                        ru = "Обновить $builtInSize серверов",
                                        zh = "重建 $builtInSize 个服务器",
                                    ),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                )
                            }
                            OutlinedButton(
                                onClick = onImportOvpn,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    tr(
                                        en = "Import .ovpn file",
                                        fa = "افزودن فایل .ovpn",
                                        ar = "إضافة ملف .ovpn",
                                        es = "Importar archivo .ovpn",
                                        ru = "Импорт файла .ovpn",
                                        zh = "导入 .ovpn 文件",
                                    ),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OvpnInlineCredentialDialog(
    profileName: String,
    onDismiss: () -> Unit,
    onConfirm: (username: String?, password: String?) -> Unit,
) {
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(16.dp),
        title = {
            Text(
                tr(
                    en = "OpenVPN Username & Password",
                    fa = "نام کاربری و رمز OpenVPN",
                    ar = "اسم مستخدم وكلمة مرور OpenVPN",
                    es = "Usuario y contraseña de OpenVPN",
                    ru = "Логин и пароль OpenVPN",
                    zh = "OpenVPN 用户名与密码",
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = tr(
                        en = "Config $profileName requires a username and password:",
                        fa = "کانفیگ $profileName نیاز به نام کاربری و رمز دارد:",
                        ar = "يتطلب الإعداد $profileName اسم مستخدم وكلمة مرور:",
                        es = "La configuración $profileName requiere usuario y contraseña:",
                        ru = "Конфигурация $profileName требует логин и пароль:",
                        zh = "配置 $profileName 需要用户名和密码：",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = {
                        Text(tr(en = "Username", fa = "نام کاربری", ar = "اسم المستخدم", es = "Usuario", ru = "Логин", zh = "用户名"))
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = {
                        Text(tr(en = "Password", fa = "رمز عبور", ar = "كلمة المرور", es = "Contraseña", ru = "Пароль", zh = "密码"))
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(user.trim().ifBlank { null }, pass.ifEmpty { null }) },
            ) {
                Text(tr(en = "Add", fa = "افزودن", ar = "إضافة", es = "Añadir", ru = "Добавить", zh = "添加"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr(en = "Cancel", fa = "انصراف", ar = "إلغاء", es = "Cancelar", ru = "Отмена", zh = "取消"))
            }
        },
    )
}
