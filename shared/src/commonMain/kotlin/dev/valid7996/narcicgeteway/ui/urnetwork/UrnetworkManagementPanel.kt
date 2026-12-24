package dev.valid7996.narcicgeteway.ui.urnetwork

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.servers.LocalUrnetworkActions
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkUsageUi
import kotlinx.coroutines.launch

/**
 * Shared URnetwork account, daily quota, recovery seed, ad-blocker, and catalog sync panel,
 * rendered inside the URnetwork tab of EnginesScreen and UrnetworkSettingsPage.
 */
@Composable
fun UrnetworkManagementPanel(
    cardColor: Color,
    showExpandedConfig: Boolean = false,
) {
    val actions = LocalUrnetworkActions.current
    val platform = LocalPlatform.current
    val live by UrnetworkRuntime.live.collectAsStateWithLifecycle()

    if (actions == null) {
        Surface(
            color = URNETWORK_ACCENT.copy(alpha = 0.12f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = tr(
                    "URnetwork controller is not available in this build.",
                    "کنترلر URnetwork در این نسخه فعال نیست.",
                    "وحدة تحكم URnetwork غير متوفرة في هذا الإصدار.",
                    "El controlador URnetwork no está disponible en esta versión.",
                    "Контроллер URnetwork недоступен в этой сборке.",
                    "此版本不提供 URnetwork 控制器。",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = URNETWORK_ACCENT,
                modifier = Modifier.padding(12.dp),
            )
        }
        return
    }

    if (!actions.isCoreAvailable()) {
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = tr(
                    "URnetwork core is missing from this build.",
                    "هستهٔ URnetwork در این نسخهٔ برنامه موجود نیست.",
                    "نواة URnetwork غير موجودة في هذا الإصدار.",
                    "Falta el núcleo URnetwork en esta versión.",
                    "Ядро URnetwork отсутствует в этой сборке.",
                    "此版本缺少 URnetwork 核心。",
                ),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(12.dp),
            )
        }
        return
    }

    val scope = rememberCoroutineScope()
    var hasAccount by remember { mutableStateOf(actions.hasAccount()) }
    var accountName by remember { mutableStateOf(actions.accountName()) }
    var seed by remember { mutableStateOf(actions.seedPhrase()) }
    var usage by remember { mutableStateOf<UrnetworkUsageUi?>(null) }
    var blocker by remember { mutableStateOf(actions.blockerEnabled()) }
    var acceptedTerms by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var phrase by remember { mutableStateOf("") }
    var showRestore by remember { mutableStateOf(false) }
    var showSeed by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(showExpandedConfig) }

    fun refresh() {
        scope.launch {
            loading = true
            hasAccount = actions.hasAccount()
            accountName = actions.accountName()
            seed = actions.seedPhrase()
            UrnetworkRuntime.setHasAccount(hasAccount)
            usage = if (hasAccount) actions.usage() else null
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    message?.let { msg ->
        Surface(
            color = Color(0x1A10B981),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF10B981),
                modifier = Modifier.padding(10.dp),
            )
        }
    }

    errorMessage?.let { err ->
        Surface(
            color = Color(0x1AEF4444),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFEF4444),
                modifier = Modifier.padding(10.dp),
            )
        }
    }

    if (live.phase != UrnetworkRuntime.Phase.IDLE) {
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val statusText = when (live.phase) {
                    UrnetworkRuntime.Phase.STARTING -> tr("Starting core…", "در حال راه‌اندازی هسته…", "جارٍ تشغيل النواة…", "Iniciando núcleo…", "Запуск ядра…", "正在启动核心…")
                    UrnetworkRuntime.Phase.REGISTERING -> tr("Registering device…", "در حال ثبت دستگاه در حساب…", "جارٍ تسجيل الجهاز…", "Registrando dispositivo…", "Регистрация устройства…", "正在注册设备…")
                    UrnetworkRuntime.Phase.FINDING -> tr(
                        "Finding providers: ${live.evaluating} checked · ${live.added}/${live.target.coerceAtLeast(1)} connected",
                        "یافتن ارائه‌دهنده‌ها: ${live.evaluating} بررسی · ${live.added}/${live.target.coerceAtLeast(1)} وصل",
                        "البحث عن مزوّدين: ${live.evaluating} فحص · ${live.added}/${live.target.coerceAtLeast(1)} متصل",
                        "Buscando proveedores: ${live.evaluating} probados · ${live.added}/${live.target.coerceAtLeast(1)} conectados",
                        "Поиск провайдеров: ${live.evaluating} пров. · ${live.added}/${live.target.coerceAtLeast(1)} подкл.",
                        "查找节点提供方: 已测 ${live.evaluating} · 已连 ${live.added}/${live.target.coerceAtLeast(1)}",
                    )
                    UrnetworkRuntime.Phase.TESTING -> tr(
                        "Testing data path across ${live.added.coerceAtLeast(live.providers)} provider(s)…",
                        "آزمایش عبور داده از ${live.added.coerceAtLeast(live.providers)} ارائه‌دهنده…",
                        "اختبار البيانات عبر ${live.added.coerceAtLeast(live.providers)} مزوّد…",
                        "Probando datos por ${live.added.coerceAtLeast(live.providers)} proveedor(es)…",
                        "Проверка трафика через ${live.added.coerceAtLeast(live.providers)} провайдер(ов)…",
                        "正在通过 ${live.added.coerceAtLeast(live.providers)} 个提供方测试流量…",
                    )
                    UrnetworkRuntime.Phase.CONNECTED -> tr(
                        "Connected via ${maxOf(live.providers, live.added)} provider(s)",
                        "متصل از طریق ${maxOf(live.providers, live.added)} ارائه‌دهنده",
                        "متصل عبر ${maxOf(live.providers, live.added)} مزوّد",
                        "Conectado vía ${maxOf(live.providers, live.added)} proveedor(es)",
                        "Подключено через ${maxOf(live.providers, live.added)} провайдер(ов)",
                        "已通过 ${maxOf(live.providers, live.added)} 个提供方连接",
                    ) + (if (live.countries.isNotEmpty()) " (${live.countries.joinToString(", ")})" else "")
                    UrnetworkRuntime.Phase.RECOVERING -> tr("Recovering providers…", "در حال بازیابی ارائه‌دهنده‌ها…", "جارٍ استعادة المزوّدين…", "Recuperando proveedores…", "Восстановление провайдеров…", "正在恢复提供方…")
                    UrnetworkRuntime.Phase.FAILED -> live.error ?: tr("Connection failed", "اتصال برقرار نشد", "فشل الاتصال", "Conexión fallida", "Не удалось подключиться", "连接失败")
                    UrnetworkRuntime.Phase.IDLE -> ""
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = when (live.phase) {
                        UrnetworkRuntime.Phase.CONNECTED -> Color(0xFF10B981)
                        UrnetworkRuntime.Phase.FAILED -> Color(0xFFEF4444)
                        else -> URNETWORK_ACCENT
                    },
                )
                live.log.takeLast(3).forEach { ln ->
                    Text("· $ln", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    // Account & Daily Quota Card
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
                    text = if (hasAccount) {
                        tr("Active URnetwork Account", "حساب فعال URnetwork", "حساب URnetwork نشط", "Cuenta URnetwork activa", "Активный аккаунт URnetwork", "已启用 URnetwork 账户") +
                            (accountName?.let { " · $it" }.orEmpty())
                    } else {
                        tr("Create Free Account (30 GB/day)", "ساخت حساب رایگان (۳۰ گیگ روزانه)", "إنشاء حساب مجاني (30 GB يوميًا)", "Crear cuenta gratis (30 GB/día)", "Бесплатный аккаунт (30 ГБ/день)", "创建免费账户 (每日 30 GB)")
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                if (hasAccount) {
                    TextButton(enabled = !loading, onClick = { refresh() }) {
                        Text(if (loading) "..." else tr("Refresh", "به‌روزرسانی", "تحديث", "Actualizar", "Обновить", "刷新"))
                    }
                }
            }

            if (hasAccount) {
                usage?.let { u ->
                    val usedStr = formatUrnetworkBytes(u.used)
                    val totalStr = formatUrnetworkBytes(u.total)
                    val remStr = formatUrnetworkBytes(u.remaining)
                    Text(
                        text = tr(
                            "Today's usage: $usedStr / $totalStr — remaining: $remStr",
                            "مصرف امروز: $usedStr از $totalStr — باقی‌مانده: $remStr",
                            "استهلاك اليوم: $usedStr من $totalStr — المتبقي: $remStr",
                            "Uso de hoy: $usedStr de $totalStr — restante: $remStr",
                            "Сегодня: $usedStr из $totalStr — осталось: $remStr",
                            "今日用量: $usedStr / $totalStr — 剩余: $remStr",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    LinearProgressIndicator(
                        progress = { u.fraction },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                        color = URNETWORK_ACCENT,
                        trackColor = Color.Gray.copy(alpha = 0.2f),
                    )
                    if (u.pro) {
                        Text(tr("Pro plan active.", "طرح Pro فعال است.", "خطة Pro نشطة.", "Plan Pro activo.", "План Pro активен.", "Pro 方案已激活。"), style = MaterialTheme.typography.labelSmall, color = Color(0xFF10B981))
                    }
                }

                Text(
                    text = tr(
                        "Concurrent devices are limited on the free account: if the phone is connected with this account, disconnect one side. Provide is off — this device never relays for others.",
                        "دستگاه‌های هم‌زمان در حساب رایگان محدود است: اگر گوشی با این حساب وصل است، یکی از دو طرف را قطع کنید. Provide خاموش است — این دستگاه برای دیگران رله نمی‌شود.",
                        "الأجهزة المتزامنة محدودة في الحساب المجاني: إذا كان الهاتف متصلًا بهذا الحساب فافصل أحد الطرفين. Provide متوقف — هذا الجهاز لا يرحّل للآخرين.",
                        "Los dispositivos simultáneos están limitados en la cuenta gratuita: si el teléfono está conectado con esta cuenta, desconecta un lado. Provide está apagado: este dispositivo nunca retransmite para otros.",
                        "Одновременные устройства ограничены на бесплатном аккаунте: если телефон подключён с этим аккаунтом, отключите одну сторону. Provide выключен — это устройство никогда не ретранслирует для других.",
                        "免费账户的同时在线设备有限：若手机已用此账户连接，请断开一端。Provide 已关闭——本设备绝不为他人转发。",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = URNETWORK_ACCENT,
                )

                if (showSeed) {
                    Text(
                        text = seed ?: tr("Recovery phrase is not saved on this device.", "عبارت بازیابی در این دستگاه ذخیره نشده است.", "عبارة الاسترداد غير محفوظة على هذا الجهاز.", "La frase de recuperación no está guardada.", "Фраза восстановления не сохранена.", "此设备未保存恢复助记词。"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        seed?.let { s ->
                            OutlinedButton(
                                onClick = {
                                    platform.copyToClipboard(s)
                                    platform.toast(trRuntime("Recovery phrase copied", "عبارت بازیابی کپی شد", "تم نسخ عبارة الاسترداد", "Frase copiada", "Фраза скопирована", "已复制恢复助记词"))
                                },
                            ) { Text(tr("Copy phrase", "کپی عبارت", "نسخ العبارة", "Copiar frase", "Копировать", "复制助记词")) }
                        }
                        OutlinedButton(onClick = { showSeed = false }) { Text(tr("Hide", "مخفی کردن", "إخفاء", "Ocultar", "Скрыть", "隐藏")) }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showSeed = true }) { Text(tr("Recovery phrase", "عبارت بازیابی", "عبارة الاسترداد", "Frase de recuperación", "Фраза восстановления", "恢复助记词")) }
                        OutlinedButton(onClick = { showRestore = !showRestore }) {
                            Text(if (showRestore) tr("Hide restore", "بستن بازیابی", "إغلاق الاسترداد", "Cerrar", "Скрыть", "收起恢复") else tr("Switch account", "تغییر حساب", "تبديل الحساب", "Cambiar cuenta", "Сменить аккаунт", "切换账户"))
                        }
                    }
                }
            } else {
                Text(
                    text = tr(
                        "Note: the free account limits concurrent devices — using the same account on phone and desktop at once can hit the cap; disconnect one side first. Provide is off: this device never relays traffic for others.",
                        "توجه: حساب رایگان سقف دستگاه هم‌زمان دارد؛ استفاده هم‌زمان از یک حساب روی گوشی و دسکتاپ ممکن است به سقف بخورد، اول یکی را قطع کنید. Provide خاموش است: این دستگاه برای دیگران رله نمی‌شود.",
                        "ملاحظة: الحساب المجاني يحدّ الأجهزة المتزامنة — استخدام نفس الحساب على الهاتف والمكتب معًا قد يبلغ الحد؛ افصل أحد الطرفين أولًا. Provide متوقف: هذا الجهاز لا يرحّل حركة الآخرين أبدًا.",
                        "Nota: la cuenta gratuita limita los dispositivos simultáneos; usar la misma cuenta en teléfono y escritorio a la vez puede alcanzar el límite, desconecta un lado primero. Provide está apagado: este dispositivo nunca retransmite tráfico ajeno.",
                        "Примечание: бесплатный аккаунт ограничивает одновременные устройства — один аккаунт на телефоне и ПК одновременно может упереться в лимит, сначала отключите одну сторону. Provide выключен: это устройство никогда не ретранслирует чужой трафик.",
                        "注意：免费账户限制同时在线设备数——同一账户在手机和桌面同时使用可能触及上限，请先断开一端。Provide 已关闭：本设备绝不为他人转发流量。",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = URNETWORK_ACCENT,
                )
                Text(
                    text = tr(
                        "No email or password required; 30 GB free daily quota activates immediately.",
                        "ساخت حساب نیازی به ایمیل و رمز ندارد و بلافاصله ۳۰ گیگابایت سهمیه روزانه رایگان فعال می‌شود.",
                        "لا يلزم بريد أو كلمة مرور؛ تتفعل حصة 30 GB مجانية يوميًا فورًا.",
                        "No requiere correo ni contraseña; 30 GB diarios gratuitos al instante.",
                        "Без почты и пароля; 30 ГБ/день бесплатно включаются сразу.",
                        "无需邮箱和密码，创建后立即激活每日 30 GB 免费流量。",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = tr("Terms (ur.io/terms)", "قوانین (ur.io/terms)", "الشروط (ur.io/terms)", "Términos (ur.io/terms)", "Условия (ur.io/terms)", "条款 (ur.io/terms)"),
                        color = URNETWORK_ACCENT,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.clickable { platform.openUri("https://ur.io/terms") },
                    )
                    Text(
                        text = tr("Privacy (ur.io/privacy)", "حریم خصوصی (ur.io/privacy)", "الخصوصية (ur.io/privacy)", "Privacidad (ur.io/privacy)", "Приватность (ur.io/privacy)", "隐私 (ur.io/privacy)"),
                        color = URNETWORK_ACCENT,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.clickable { platform.openUri("https://ur.io/privacy") },
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !busy) { acceptedTerms = !acceptedTerms }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = acceptedTerms,
                        onCheckedChange = { if (!busy) acceptedTerms = it },
                    )
                    Text(tr("I accept Terms & Privacy Policy", "قوانین و حریم خصوصی را می‌پذیرم", "أوافق على الشروط والخصوصية", "Acepto Términos y Privacidad", "Принимаю Условия и Политику", "我同意服务条款与隐私政策"), style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = acceptedTerms && !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = URNETWORK_ACCENT),
                        onClick = {
                            busy = true
                            errorMessage = null
                            message = null
                            scope.launch {
                                val err = actions.createAccount()
                                if (err == null) {
                                    message = trRuntime("URnetwork account created and activated.", "حساب URnetwork ساخته و فعال شد.", "تم إنشاء وتفعيل حساب URnetwork.", "Cuenta URnetwork creada y activa.", "Аккаунт URnetwork создан и активен.", "URnetwork 账户已创建并激活。")
                                    refresh()
                                } else {
                                    errorMessage = err
                                }
                                busy = false
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text(tr("Create free account", "ساخت حساب رایگان", "إنشاء حساب مجاني", "Crear cuenta gratis", "Создать аккаунт", "创建免费账户")) }
                    OutlinedButton(onClick = { showRestore = !showRestore }) { Text(tr("Restore", "بازیابی", "استعادة", "Restaurar", "Восстановить", "恢复")) }
                }
            }

            if (showRestore) {
                OutlinedTextField(
                    value = phrase,
                    onValueChange = { phrase = it },
                    label = { Text(tr("Recovery phrase (Seed Phrase)", "عبارت بازیابی (Seed Phrase)", "عبارة الاسترداد (Seed Phrase)", "Frase de recuperación", "Фраза восстановления", "恢复助记词 (Seed Phrase)")) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    enabled = !busy && phrase.isNotBlank(),
                    onClick = {
                        busy = true
                        errorMessage = null
                        message = null
                        scope.launch {
                            val err = actions.restoreAccount(phrase)
                            if (err == null) {
                                message = trRuntime("URnetwork account restored successfully.", "حساب URnetwork با موفقیت بازیابی شد.", "تمت استعادة حساب URnetwork بنجاح.", "Cuenta URnetwork restaurada.", "Аккаунт URnetwork восстановлен.", "URnetwork 账户恢复成功。")
                                showRestore = false
                                phrase = ""
                                refresh()
                            } else {
                                errorMessage = err
                            }
                            busy = false
                        }
                    },
                ) { Text(tr("Sign in with phrase", "ورود با عبارت بازیابی", "الدخول بالعبارة", "Entrar con frase", "Войти по фразе", "使用助记词登录")) }
            }
            if (busy) CircularProgressIndicator(modifier = Modifier.size(22.dp))
        }
    }

    // Engine Options Card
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
                    .clickable { showOptions = !showOptions },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("URnetwork Core Settings", "تنظیمات هسته URnetwork", "إعدادات نواة URnetwork", "Ajustes de núcleo URnetwork", "Настройки ядра URnetwork", "URnetwork 核心设置"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    text = if (showOptions) tr("Close", "بستن", "إغلاق", "Cerrar", "Закрыть", "收起") else tr("Configure", "تنظیم", "ضبط", "Ajustar", "Настроить", "配置"),
                    color = URNETWORK_ACCENT,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            AnimatedVisibility(visible = showOptions) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(tr("Ad & tracker blocker", "مسدودکننده تبلیغات و ردیاب", "حظر الإعلانات والمتتبعات", "Bloqueador de anuncios y rastreadores", "Блокировка рекламы и трекеров", "广告与追踪器拦截"), style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = blocker,
                            onCheckedChange = {
                                blocker = it
                                actions.setBlocker(it)
                            },
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            message = null
                            errorMessage = null
                            scope.launch {
                                val count = actions.syncServers()
                                if (count > 0) {
                                    message = trRuntime("$count URnetwork countries updated.", "$count کشور URnetwork به‌روزرسانی شد.", "تم تحديث $count دولة URnetwork.", "$count países URnetwork actualizados.", "Обновлено стран URnetwork: $count.", "已更新 $count 个 URnetwork 国家。")
                                } else {
                                    errorMessage = trRuntime("Could not fetch countries; base list remains active.", "لیست کشورها دریافت نشد؛ فهرست پایه فعال است.", "تعذر جلب الدول؛ القائمة الأساسية نشطة.", "No se pudieron obtener países; lista base activa.", "Страны не загружены; активен базовый список.", "未能获取国家列表；基础列表仍可用。")
                                }
                                busy = false
                                refresh()
                            }
                        },
                    ) { Text(tr("Live sync countries", "همگام‌سازی زنده کشورها", "مزامنة الدول مباشرة", "Sincronizar países", "Синхр. страны", "实时同步国家列表")) }
                }
            }
        }
    }
}
