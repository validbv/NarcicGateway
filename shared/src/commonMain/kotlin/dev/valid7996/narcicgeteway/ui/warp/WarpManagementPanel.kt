package dev.valid7996.narcicgeteway.ui.warp

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.domain.config.WarpProfile
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.warp.LocalWarpActions
import dev.valid7996.narcicgeteway.domain.warp.WarpActions
import dev.valid7996.narcicgeteway.domain.warp.WarpRuntime
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import kotlinx.coroutines.launch

val WARP_ACCENT = Color(0xFFF38020)

private data class WarpChoice(val id: String, val title: String, val hint: String)

private fun firewallChoices(): List<WarpChoice> = listOf(
    WarpChoice(
        WarpProfile.FIREWALL_AUTO,
        trRuntime("Auto", "خودکار", "تلقائي", "Auto", "Авто", "自动"),
        trRuntime("Detects carrier and network filtering automatically.", "فیلتر شبکه و اپراتور خودکار تشخیص داده می‌شود.", "يكتشف قيود الشبكة والمشغل تلقائيًا.", "Detecta automáticamente el operador y el bloqueo.", "Автоматически определяет оператора и фильтрацию.", "自动识别运营商与网络封锁策略。"),
    ),
    WarpChoice(
        WarpProfile.FIREWALL_IRANCELL,
        trRuntime("Irancell", "ایرانسل", "إيرانسل", "Irancell", "Irancell", "Irancell"),
        trRuntime("Routes and order tuned for Irancell.", "مسیرها و ترتیب مناسب شبکه ایرانسل.", "مسارات وترتيب مخصص لشبكة إيرانسل.", "Rutas y orden optimizados para Irancell.", "Маршруты и порядок для сети Irancell.", "针对 Irancell 网络优化的线路和顺序。"),
    ),
    WarpChoice(
        WarpProfile.FIREWALL_MCI,
        trRuntime("MCI (Hamrah-e Aval)", "همراه اول", "همراه أول (MCI)", "MCI", "MCI", "MCI (Hamrah-e Aval)"),
        trRuntime("Tuned for MCI firewall (MASQUE HTTP/2).", "تنظیم‌شده برای فایروال همراه اول (MASQUE HTTP/2).", "مضبوط لجدار حماية MCI (MASQUE HTTP/2).", "Ajustado para firewall MCI (MASQUE HTTP/2).", "Настроено для фаервола MCI (MASQUE HTTP/2).", "针对 MCI 防火墙调优 (MASQUE HTTP/2)。"),
    ),
)

private fun recipeChoices(): List<WarpChoice> = listOf(
    WarpChoice(
        WarpProfile.RECIPE_MASQUE_H2,
        "MASQUE · HTTP/2",
        trRuntime("Stable default; encapsulates traffic inside TLS/HTTP2.", "پیش‌فرض پایدار؛ ترافیک داخل TLS/HTTP2 پنهان می‌شود.", "افتراضي مستقر؛ يخفي الحركة داخل TLS/HTTP2.", "Predeterminado estable; encapsula tráfico en TLS/HTTP2.", "Стабильно по умолчанию; трафик скрыт в TLS/HTTP2.", "稳定默认；将流量封装在 TLS/HTTP2 中。"),
    ),
    WarpChoice(
        WarpProfile.RECIPE_MASQUE_H3,
        "MASQUE · HTTP/3",
        trRuntime("Fast QUIC connection over IPv4.", "اتصال سریع QUIC روی IPv4.", "اتصال QUIC سريع عبر IPv4.", "Conexión QUIC rápida sobre IPv4.", "Быстрое соединение QUIC по IPv4.", "通过 IPv4 的快速 QUIC 连接。"),
    ),
    WarpChoice(
        WarpProfile.RECIPE_MASQUE_H3_OVER_H2,
        WarpProfile.H3_NEW_METHOD_LABEL,
        trRuntime("New HTTP/3 encapsulated inside an HTTP/2 carrier.", "روش جدید کپسوله‌سازی HTTP/3 روی حامل HTTP/2.", "طريقة تغليف HTTP/3 جديدة داخل ناقل HTTP/2.", "Nuevo método HTTP/3 encapsulado sobre HTTP/2.", "Новый HTTP/3 поверх носителя HTTP/2.", "在 HTTP/2 载体中封装 HTTP/3 的新方式。"),
    ),
    WarpChoice(
        WarpProfile.RECIPE_MASQUE_H3_EXPERIMENTAL,
        trRuntime("MASQUE · HTTP/3 (Experimental)", "MASQUE · HTTP/3 (آزمایشی)", "MASQUE · HTTP/3 (تجريبي)", "MASQUE · HTTP/3 (Exp.)", "MASQUE · HTTP/3 (Эксп.)", "MASQUE · HTTP/3 (实验性)"),
        trRuntime("Verifies live QUIC tunnel traffic before handoff.", "تأیید واقعی ترافیک تونل روی QUIC پیش از تحویل.", "يتحقق من حركة نفق QUIC الفعلية قبل التسليم.", "Verifica tráfico real QUIC antes de entregar.", "Проверяет реальный трафик QUIC перед запуском.", "交接前实测验证 QUIC 隧道流量。"),
    ),
    WarpChoice(
        WarpProfile.RECIPE_MASQUE_H2_SPLIT,
        trRuntime("MASQUE · HTTP/2 (Split Hello)", "MASQUE · HTTP/2 (تکه‌کردن Hello)", "MASQUE · HTTP/2 (تجزئة Hello)", "MASQUE · HTTP/2 (Dividir Hello)", "MASQUE · HTTP/2 (Фрагм. Hello)", "MASQUE · HTTP/2 (分片 Hello)"),
        trRuntime("Anti-censorship ClientHello fragmentation on TCP/TLS.", "تکه‌تکه‌کردن ClientHello روی TCP/TLS ضد فیلتر.", "تجزئة ClientHello المضادة للحجب على TCP/TLS.", "Fragmentación ClientHello en TCP/TLS anti-bloqueo.", "Фрагментация ClientHello по TCP/TLS для обхода.", "在 TCP/TLS 上分片 ClientHello 绕过封锁。"),
    ),
    WarpChoice(
        WarpProfile.RECIPE_MASQUE_H2_SAVED,
        trRuntime("MASQUE · HTTP/2 (Saved IPs)", "MASQUE · HTTP/2 (آی‌پی‌های ذخیره‌شده)", "MASQUE · HTTP/2 (عناوين محفوظة)", "MASQUE · HTTP/2 (IPs guardadas)", "MASQUE · HTTP/2 (Сохран. IP)", "MASQUE · HTTP/2 (已存 IP)"),
        trRuntime("Reuses previously verified clean IPs without rescanning.", "استفاده از آی‌پی‌های تمیز قبلی بدون اسکن مجدد.", "إعادة استخدام العناوين النظيفة المحفوظة دون إعادة الفحص.", "Reutiliza IPs limpias previas sin volver a escanear.", "Использует ранее найденные чистые IP без скана.", "无需重新扫描，直接复用此前优选的 IP。"),
    ),
    WarpChoice(
        WarpProfile.RECIPE_WOW_ANY,
        "WARP-in-WARP",
        trRuntime("Double nested WARP tunnel on IPv4 & IPv6 for strict networks.", "دو تونل تو در توی WARP روی IPv4 و IPv6 برای خطوط سخت.", "نفق WARP مزدوج على IPv4 و IPv6 للشبكات الصعبة.", "Doble túnel WARP en IPv4 e IPv6 para redes estrictas.", "Двойной туннель WARP на IPv4 и IPv6 для жёстких сетей.", "在 IPv4/IPv6 上建立双重 WARP 嵌套隧道以应对严格封锁。"),
    ),
    WarpChoice(
        WarpProfile.RECIPE_WOW_V6,
        "WARP-in-WARP · IPv6",
        trRuntime("Nested WARP tunnel over IPv6 only.", "WARP داخل WARP فقط روی IPv6.", "نفق WARP مزدوج عبر IPv6 فقط.", "WARP en WARP solo por IPv6.", "Двойной WARP только по IPv6.", "仅在 IPv6 上运行 WARP 嵌套隧道。"),
    ),
    WarpChoice(
        WarpProfile.RECIPE_WARP_ANY,
        trRuntime("WireGuard (Classic)", "WireGuard (کلاسیک)", "WireGuard (كلاسيكي)", "WireGuard (Clásico)", "WireGuard (Классика)", "WireGuard (经典)"),
        trRuntime("Standard WireGuard over IPv4 & IPv6.", "WireGuard استاندارد روی IPv4 و IPv6.", "WireGuard القياسي عبر IPv4 و IPv6.", "WireGuard estándar sobre IPv4 e IPv6.", "Стандартный WireGuard по IPv4 и IPv6.", "IPv4 与 IPv6 上的标准 WireGuard。"),
    ),
    WarpChoice(
        WarpProfile.RECIPE_WARP_V6,
        "WireGuard · IPv6",
        trRuntime("WireGuard over IPv6 only.", "WireGuard فقط روی IPv6.", "WireGuard عبر IPv6 فقط.", "WireGuard solo IPv6.", "WireGuard только IPv6.", "仅 IPv6 WireGuard。"),
    ),
    WarpChoice(
        WarpProfile.RECIPE_AUTO,
        trRuntime("Auto (Smart)", "خودکار (هوشمند)", "تلقائي (ذكي)", "Auto (Inteligente)", "Авто (умный)", "自动 (智能)"),
        trRuntime("Picks the best method for the current network.", "انتخاب بهترین روش متناسب با شبکه فعلی.", "يختار أفضل طريقة تناسب الشبكة الحالية.", "Elige el mejor método según la red actual.", "Подбирает лучший способ под текущую сеть.", "根据当前网络自动挑选最佳方式。"),
    ),
)

private fun scanChoices(): List<WarpChoice> = listOf(
    WarpChoice(WarpProfile.SCAN_TURBO, trRuntime("Turbo", "سریع", "سريع", "Rápido", "Быстро", "极速"), trRuntime("Short scan for faster connect.", "اسکن کوتاه و اتصال سریع‌تر.", "فحص سريع لاتصال أسرع.", "Escaneo corto para conectar antes.", "Короткое сканирование для быстрого входа.", "短时扫描，更快连接。")),
    WarpChoice(WarpProfile.SCAN_BALANCED, trRuntime("Balanced", "متعادل", "متوازن", "Equilibrado", "Сбалансир.", "均衡"), trRuntime("Balances connect speed and clean-IP coverage.", "تعادل بین سرعت اتصال و پوشش آی‌پی‌های تمیز.", "توازن بين السرعة وتغطية العناوين النظيفة.", "Equilibrio entre velocidad y cobertura.", "Баланс скорости и покрытия чистых IP.", "兼顾连接速度与优选 IP 覆盖。")),
    WarpChoice(WarpProfile.SCAN_THOROUGH, trRuntime("Thorough", "دقیق", "دقيق", "Exhaustivo", "Тщательно", "精细"), trRuntime("Checks more IPs; slightly longer connect time.", "بررسی آی‌پی‌های بیشتر؛ زمان اتصال کمی بیشتر.", "يفحص عناوين أكثر؛ وقت اتصال أطول قليلاً.", "Comprueba más IPs; tarda un poco más.", "Проверяет больше IP; подключение чуть дольше.", "探测更多 IP，连接耗时略长。")),
    WarpChoice(WarpProfile.SCAN_IRONCLAD, trRuntime("Ironclad (Verified)", "تضمین‌شده (Ironclad)", "مضمون (Ironclad)", "Blindado (Ironclad)", "Проверенный (Ironclad)", "稳固验证 (Ironclad)"), trRuntime("Full tunnel & live HTTP probe on each candidate.", "تست کامل تونل و HTTP واقعی روی هر کاندیدا.", "اختبار نفق كامل وفحص HTTP فعلي لكل مرشح.", "Prueba completa de túnel y HTTP por candidato.", "Полный тест туннеля и HTTP для каждого узла.", "对每个候选节点进行完整隧道与真实 HTTP 探测。")),
)

private fun keyFetchChoices(): List<WarpChoice> = listOf(
    WarpChoice(WarpProfile.KEY_AUTO, trRuntime("Auto", "خودکار", "تلقائي", "Auto", "Авто", "自动"), trRuntime("Tries OOB, then relay, ECH, and ClientHello split.", "تلاش OOB و در صورت نیاز رله، ECH و تکه‌کردن ClientHello.", "يجرب OOB ثم الترحيل و ECH وتجزئة ClientHello.", "Prueba OOB y luego relé, ECH y división ClientHello.", "Пробует OOB, затем реле, ECH и фрагментацию.", "依次尝试 OOB、中继、ECH 和 ClientHello 分片。")),
    WarpChoice(WarpProfile.KEY_OOB, trRuntime("OOB only", "فقط OOB", "OOB فقط", "Solo OOB", "Только OOB", "仅 OOB"), trRuntime("Sends TCP urgent byte to register past filters.", "ارسال بایت اضطراری TCP برای ثبت بدون دخالت فیلتر.", "إرسال بايت TCP عاجل للتسجيل متجاوزًا الحجب.", "Envía byte urgente TCP para registrar sin bloqueo.", "Отправляет срочный байт TCP в обход фильтров.", "发送 TCP 紧急字节绕过干扰注册。")),
    WarpChoice(WarpProfile.KEY_ECH, "ECH", trRuntime("Registers key via Cloudflare Encrypted Client Hello.", "ثبت کلید از طریق Encrypted Client Hello روی لبه کلودفلر.", "يسجل المفتاح عبر Encrypted Client Hello على حافة Cloudflare.", "Registra la clave mediante Encrypted Client Hello.", "Регистрирует ключ через Encrypted Client Hello.", "通过 Cloudflare 加密 Client Hello 注册密钥。")),
    WarpChoice(WarpProfile.KEY_FRAGMENT, trRuntime("Split ClientHello", "تکه‌کردن ClientHello", "تجزئة ClientHello", "Dividir ClientHello", "Фрагм. ClientHello", "分片 ClientHello"), trRuntime("Fragments TLS while enrolling the WARP key.", "تکه‌تکه‌کردن TLS هنگام ثبت کلید WARP.", "تجزئة TLS أثناء تسجيل مفتاح WARP.", "Fragmenta TLS al registrar la clave WARP.", "Фрагментирует TLS при получении ключа WARP.", "注册 WARP 密钥时对 TLS 进行分片。")),
    WarpChoice(WarpProfile.KEY_EXTERNAL, trRuntime("Current network", "شبکه فعلی", "الشبكة الحالية", "Red actual", "Текущая сеть", "当前网络"), trRuntime("Direct API request without TLS manipulation.", "اتصال مستقیم به API بدون دستکاری TLS.", "اتصال مباشر بالواجهة دون تعديل TLS.", "Conexión directa a la API sin modificar TLS.", "Прямой запрос к API без изменения TLS.", "不修改 TLS 直接请求 API。")),
)

private fun h2ObfsChoices(): List<WarpChoice> = listOf(
    WarpChoice(WarpProfile.H2_OBFS_UNCHANGED, trRuntime("Unchanged", "بدون تغییر", "دون تغيير", "Sin cambios", "Без изменений", "保持默认"), trRuntime("Uses default obfuscation profile.", "استفاده از پروفایل مبهم‌سازی اصلی.", "يستخدم ملف التمويه الافتراضي.", "Usa el perfil de ofuscación original.", "Использует исходный профиль обфускации.", "使用原始混淆配置。")),
    WarpChoice("light", trRuntime("Light", "سبک", "خفيف", "Ligero", "Лёгкая", "轻量"), trRuntime("Lower overhead over HTTP/2.", "سربار کمتر روی HTTP/2.", "عبء أقل على HTTP/2.", "Menor sobrecarga en HTTP/2.", "Меньше накладных расходов на HTTP/2.", "降低 HTTP/2 额外开销。")),
    WarpChoice("off", trRuntime("Off", "خاموش", "إيقاف", "Apagado", "Выкл", "关闭"), trRuntime("Maximum speed and lowest CPU usage.", "حداکثر سرعت و کمترین مصرف CPU.", "أقصى سرعة وأقل استهلاك للمعالج.", "Máxima velocidad y menor uso de CPU.", "Максимум скорости и минимум нагрузки на ЦП.", "最高速度与最低 CPU 占用。")),
)

private fun h2FragChoices(): List<WarpChoice> = listOf(
    WarpChoice(WarpProfile.H2_FRAG_AUTO, trRuntime("Auto", "خودکار", "تلقائي", "Auto", "Авто", "自动"), trRuntime("Follows the active connection recipe.", "بر اساس روش اتصال انتخاب‌شده.", "حسب طريقة الاتصال المحددة.", "Según la receta de conexión elegida.", "По выбранному способу подключения.", "跟随所选连接方案。")),
    WarpChoice(WarpProfile.H2_FRAG_ON, trRuntime("On", "روشن", "تشغيل", "Activado", "Вкл", "开启"), trRuntime("Always fragments ClientHello over HTTP/2.", "همیشه ClientHello روی HTTP/2 تکه می‌شود.", "يجزئ ClientHello دائمًا عبر HTTP/2.", "Siempre fragmenta ClientHello en HTTP/2.", "Всегда фрагментирует ClientHello в HTTP/2.", "始终对 HTTP/2 的 ClientHello 分片。")),
    WarpChoice(WarpProfile.H2_FRAG_OFF, trRuntime("Off", "خاموش", "إيقاف", "Desactivado", "Выкл", "关闭"), trRuntime("No ClientHello fragmentation (fastest).", "بدون تکه‌کردن ClientHello (سریع‌ترین حالت).", "بدون تجزئة ClientHello (الأسرع).", "Sin fragmentación ClientHello (más rápido).", "Без фрагментации (самый быстрый).", "不分片 ClientHello（最快）。")),
)

private fun h2FpChoices(): List<WarpChoice> = listOf(
    WarpChoice(WarpProfile.H2_FP_DEFAULT, trRuntime("Default", "پیش‌فرض", "افتراضي", "Predet.", "По умолч.", "默认"), trRuntime("Standard core fingerprint.", "اثر انگشت استاندارد هسته.", "البصمة القياسية للنواة.", "Huella estándar del núcleo.", "Стандартный отпечаток ядра.", "核心默认指纹。")),
    WarpChoice("chrome", "Chrome", trRuntime("Matches Chrome browser.", "مشابه مرورگر کروم.", "مطابق لمتصفح Chrome.", "Similar al navegador Chrome.", "Как браузер Chrome.", "模拟 Chrome 浏览器。")),
    WarpChoice("firefox", "Firefox", trRuntime("Matches Firefox browser.", "مشابه مرورگر فایرفاکس.", "مطابق لمتصفح Firefox.", "Similar al navegador Firefox.", "Как браузер Firefox.", "模拟 Firefox 浏览器。")),
    WarpChoice("safari", "Safari / iPhone", trRuntime("Matches Safari on iPhone.", "مشابه سافاری و آیفون.", "مطابق لـ Safari و iPhone.", "Similar a Safari / iPhone.", "Как Safari / iPhone.", "模拟 Safari / iPhone。")),
    WarpChoice("android", "Android", trRuntime("Matches Android client.", "مشابه اپلیکیشن اندروید.", "مطابق لتطبيق أندرويد.", "Similar a app Android.", "Как приложение Android.", "模拟 Android 应用。")),
    WarpChoice("random", trRuntime("Random", "تصادفی", "عشوائي", "Aleatorio", "Случайный", "随机"), trRuntime("Rotates fingerprint on each connect.", "تغییر تصادفی در هر اتصال.", "يتغير عشوائيًا عند كل اتصال.", "Cambia al azar en cada conexión.", "Меняется случайно при каждом подключении.", "每次连接随机更换指纹。")),
)

private fun ipChoices(): List<WarpChoice> = listOf(
    WarpChoice(WarpProfile.MASQUE_IP_AUTO, trRuntime("Auto", "خودکار", "تلقائي", "Auto", "Авто", "自动"), trRuntime("Selects IPv4/IPv6 based on connection recipe.", "انتخاب خودکار IPv4/IPv6 طبق روش اتصال.", "اختيار تلقائي لـ IPv4/IPv6 حسب الطريقة.", "Elige IPv4/IPv6 según el método.", "Автовыбор IPv4/IPv6 по способу.", "根据连接方式自动选择 IPv4/IPv6。")),
    WarpChoice("v4", trRuntime("IPv4 only", "فقط IPv4", "IPv4 فقط", "Solo IPv4", "Только IPv4", "仅 IPv4"), trRuntime("Restricts endpoints to IPv4.", "محدود به آدرس‌های IPv4.", "يقتصر على عناوين IPv4.", "Restringido a direcciones IPv4.", "Только адреса IPv4.", "仅限 IPv4 地址。")),
    WarpChoice("v6", trRuntime("IPv6 only", "فقط IPv6", "IPv6 فقط", "Solo IPv6", "Только IPv6", "仅 IPv6"), trRuntime("For networks with IPv6 support.", "در شبکه‌های دارای IPv6.", "للشبكات التي تدعم IPv6.", "Para redes con soporte IPv6.", "Для сетей с поддержкой IPv6.", "适用于支持 IPv6 的网络。")),
    WarpChoice("both", trRuntime("Dual (IPv4 + IPv6)", "هر دو (Dual)", "كلاهما (Dual)", "Ambos (Dual)", "Оба (Dual)", "双栈 (Dual)"), trRuntime("Tries both IPv4 and IPv6.", "تلاش روی IPv4 و IPv6.", "يجرب IPv4 و IPv6 معًا.", "Intenta IPv4 e IPv6.", "Пробует IPv4 и IPv6.", "同时尝试 IPv4 与 IPv6。")),
)

@Composable
fun WarpManagementPanel(
    cardColor: Color,
    showAdvancedExpanded: Boolean = false,
) {
    val actions = LocalWarpActions.current
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()

    val firewallChoices = firewallChoices()
    val recipeChoices = recipeChoices()
    val scanChoices = scanChoices()
    val keyFetchChoices = keyFetchChoices()
    val h2ObfsChoices = h2ObfsChoices()
    val h2FragChoices = h2FragChoices()
    val h2FpChoices = h2FpChoices()
    val ipChoices = ipChoices()

    val coreAvailable by WarpRuntime.coreAvailable.collectAsStateWithLifecycle()
    val settings by WarpRuntime.settings.collectAsStateWithLifecycle()
    val identity by WarpRuntime.identity.collectAsStateWithLifecycle()
    val lastConnect by WarpRuntime.lastConnect.collectAsStateWithLifecycle()
    val learnedPath by WarpRuntime.learnedPath.collectAsStateWithLifecycle()
    val statusDetail by WarpRuntime.statusDetail.collectAsStateWithLifecycle()
    val busy by WarpRuntime.busy.collectAsStateWithLifecycle()

    var advancedExpanded by rememberSaveable { mutableStateOf(showAdvancedExpanded) }
    var activePickerTitle by remember { mutableStateOf<String?>(null) }
    var activePickerChoices by remember { mutableStateOf<List<WarpChoice>>(emptyList()) }
    var activePickerSelected by remember { mutableStateOf("") }
    var activePickerOnSelect by remember { mutableStateOf<(String) -> Unit>({}) }

    LaunchedEffect(Unit) {
        actions?.refreshState()
    }

    fun update(block: (WarpProfile) -> WarpProfile) {
        if (actions != null) actions.updateSettings(block)
        else WarpRuntime.updateSettings(block)
    }

    fun openPicker(
        title: String,
        choices: List<WarpChoice>,
        selectedId: String,
        onSelect: (String) -> Unit,
    ) {
        activePickerTitle = title
        activePickerChoices = choices
        activePickerSelected = selectedId
        activePickerOnSelect = onSelect
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!coreAvailable) {
            Surface(
                color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = tr(
                        "The updated Cloudflare WARP core is not bundled in this build yet. Once built via the native workflow or placed on disk, it connects directly.",
                        "هسته به‌روز Cloudflare WARP هنوز در این بیلد جای‌گذاری نشده است. پس از اجرای Workflow بیلد بومی یا قراردادن هسته، مستقیم متصل می‌شود.",
                        "نواة Cloudflare WARP المحدّثة غير مدمجة في هذا الإصدار بعد. بعد بنائها أو وضعها ستتصل مباشرة.",
                        "El núcleo actualizado de Cloudflare WARP aún no está incluido. Tras compilarlo con el workflow nativo, conectará directamente.",
                        "Обновлённое ядро Cloudflare WARP ещё не включено в эту сборку.",
                        "此版本暂未包含新版 Cloudflare WARP 核心，构建或放入后即可直接连接。",
                    ),
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        // Status & Last Connect Card
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, WARP_ACCENT.copy(alpha = 0.30f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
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
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(if (identity.enrolled) Color(0xFF10B981) else WARP_ACCENT),
                        )
                        Text(
                            text = tr("Cloudflare WARP (Updated Core)", "Cloudflare WARP (هسته به‌روز)", "Cloudflare WARP (النواة المحدّثة)", "Cloudflare WARP (Núcleo nuevo)", "Cloudflare WARP (Новое ядро)", "Cloudflare WARP (新版核心)"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = WARP_ACCENT.copy(alpha = 0.16f),
                    ) {
                        Text(
                            text = settings.recipeShortLabel(),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = WARP_ACCENT,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                val lastDesc = lastConnect.describe()
                Text(
                    text = when {
                        !statusDetail.isNullOrBlank() -> statusDetail.orEmpty()
                        lastDesc.isNotBlank() -> tr("Last connected: $lastDesc", "آخرین اتصال موفق: $lastDesc", "آخر اتصال ناجح: $lastDesc", "Última conexión: $lastDesc", "Последнее подключение: $lastDesc", "上次成功连接: $lastDesc")
                        identity.enrolled -> tr(
                            "WARP identity ready; pick a server or direct mode to connect.",
                            "هویت WARP آماده است؛ برای اتصال یک سرور یا حالت مستقیم را انتخاب کنید.",
                            "هوية WARP جاهزة؛ اختر خادمًا أو الوضع المباشر للاتصال.",
                            "Identidad WARP lista; elige un servidor o modo directo.",
                            "Профиль WARP готов; выберите сервер или прямой режим.",
                            "WARP 身份已就绪；请选择服务器或直连模式。",
                        )
                        else -> tr(
                            "Supports MASQUE HTTP/2, H3 over H2, WARP-in-WARP, and Psiphon over WARP",
                            "پشتیبانی از MASQUE HTTP/2، HTTP/3 جدید، WARP-in-WARP و Psiphon روی WARP",
                            "يدعم MASQUE HTTP/2 و HTTP/3 الجديد و WARP-in-WARP و Psiphon عبر WARP",
                            "Soporta MASQUE HTTP/2, HTTP/3 nuevo, WARP-in-WARP y Psiphon",
                            "Поддерживает MASQUE HTTP/2, H3/H2, WARP-in-WARP и Psiphon",
                            "支持 MASQUE HTTP/2、新版 HTTP/3、WARP-in-WARP 与 Psiphon 链路",
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (settings.usesCleanH2 && learnedPath.cleanH2Peers.isNotEmpty()) {
                    Text(
                        text = tr(
                            "Clean HTTP/2 IPs: ${learnedPath.cleanH2Peers.take(3).joinToString(", ")}",
                            "آی‌پی‌های تمیز HTTP/2: ${learnedPath.cleanH2Peers.take(3).joinToString(", ")}",
                            "عناوين HTTP/2 النظيفة: ${learnedPath.cleanH2Peers.take(3).joinToString(", ")}",
                            "IPs limpias HTTP/2: ${learnedPath.cleanH2Peers.take(3).joinToString(", ")}",
                            "Чистые IP HTTP/2: ${learnedPath.cleanH2Peers.take(3).joinToString(", ")}",
                            "HTTP/2 优选 IP: ${learnedPath.cleanH2Peers.take(3).joinToString(", ")}",
                        ),
                        fontSize = 11.sp,
                        color = Color(0xFF10B981),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Main Connection Options Card
        val autoText = tr("Auto", "خودکار", "تلقائي", "Auto", "Авто", "自动")
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val fwTitle = tr("Carrier firewall", "فایروال اپراتور", "جدار حماية المشغل", "Firewall del operador", "Фаервол оператора", "运营商策略")
                WarpPickerRow(
                    title = fwTitle,
                    value = firewallChoices.firstOrNull { it.id == settings.firewallProfile }?.title ?: autoText,
                    onClick = {
                        openPicker(fwTitle, firewallChoices, settings.firewallProfile) { id ->
                            update { it.copy(firewallProfile = id) }
                        }
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                val methodPickerTitle = tr("Cloudflare WARP Connection Method", "روش اتصال Cloudflare WARP", "طريقة اتصال Cloudflare WARP", "Método de conexión WARP", "Способ подключения WARP", "Cloudflare WARP 连接方式")
                WarpPickerRow(
                    title = tr("Connection method", "روش اتصال", "طريقة الاتصال", "Método de conexión", "Способ подключения", "连接方式"),
                    value = recipeChoices.firstOrNull { it.id == settings.linkRecipe }?.title ?: settings.recipeShortLabel(),
                    onClick = {
                        openPicker(methodPickerTitle, recipeChoices, settings.linkRecipe) { id ->
                            update { it.copy(linkRecipe = id) }
                        }
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                val scanTitle = tr("IP scan mode", "حالت جستجوی آی‌پی", "وضع فحص العناوين", "Modo de escaneo IP", "Режим поиска IP", "IP 扫描模式")
                WarpPickerRow(
                    title = scanTitle,
                    value = scanChoices.firstOrNull { it.id == settings.scanMode }?.title ?: scanChoices[1].title,
                    onClick = {
                        openPicker(scanTitle, scanChoices, settings.scanMode) { id ->
                            update { it.copy(scanMode = id) }
                        }
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                WarpSwitchRow(
                    title = tr("Optimized mode", "حالت بهینه", "الوضع المحسّن", "Modo optimizado", "Экономный режим", "优化模式"),
                    subtitle = tr("Lighter probes and lower battery usage", "بررسی‌های سبک‌تر و مصرف باتری کمتر", "فحوصات أخف واستهلاك بطارية أقل", "Sondas ligeras y menor batería", "Лёгкие проверки и меньше расход батареи", "更轻量的探测与更低电量消耗"),
                    checked = settings.optimizedMode,
                    onCheckedChange = { checked -> update { it.copy(optimizedMode = checked) } },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                WarpSwitchRow(
                    title = tr("HTTP/3 tuning", "بهینه‌سازی HTTP/3", "تحسين HTTP/3", "Ajuste HTTP/3", "Оптимизация HTTP/3", "HTTP/3 调优"),
                    subtitle = tr("Paced QUIC packet timing (tuned for Irancell)", "زمان‌بندی منظم‌تر بسته‌ها (مناسب ایرانسل)", "توقيت حزم QUIC أكثر انتظامًا", "Temporización QUIC regularizada", "Сглаженная отправка пакетов QUIC", "更平稳的 QUIC 发包时序"),
                    checked = settings.quicTuned,
                    onCheckedChange = { checked -> update { it.copy(quicTuned = checked) } },
                )
            }
        }

        // Collapsible Advanced Settings Card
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
                        .clickable { advancedExpanded = !advancedExpanded },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tr("Advanced HTTP/2 & Fingerprint", "تنظیمات پیشرفته HTTP/2 و فینگرپرینت", "إعدادات HTTP/2 والبصمة المتقدمة", "HTTP/2 avanzado y huella", "Расширенный HTTP/2 и отпечаток", "高级 HTTP/2 与指纹设置"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = tr("Obfuscation, Fragment, TLS fingerprint, IP version", "مبهم‌سازی، Fragment، اثر انگشت TLS، نسخه IP", "التمويه والتجزئة وبصمة TLS وإصدار IP", "Ofuscación, fragmento, TLS, versión IP", "Обфускация, фрагмент, TLS-отпечаток, IP", "混淆、分片、TLS 指纹与 IP 版本"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = if (advancedExpanded) tr("Close", "بستن", "إغلاق", "Cerrar", "Закрыть", "收起") else tr("Configure", "تنظیم", "ضبط", "Ajustar", "Настроить", "配置"),
                        color = WARP_ACCENT,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (advancedExpanded) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    val obfsTitle = tr("HTTP/2 obfuscation", "مبهم‌سازی HTTP/2", "تمويه HTTP/2", "Ofuscación HTTP/2", "Обфускация HTTP/2", "HTTP/2 混淆")
                    WarpPickerRow(
                        title = obfsTitle,
                        value = h2ObfsChoices.firstOrNull { it.id == settings.h2Obfuscation }?.title ?: h2ObfsChoices.first().title,
                        onClick = {
                            openPicker(obfsTitle, h2ObfsChoices, settings.h2Obfuscation) { id ->
                                update { it.copy(h2Obfuscation = id) }
                            }
                        },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    val fragDialogTitle = tr("Split ClientHello (H2)", "تکه‌کردن ClientHello (H2)", "تجزئة ClientHello (H2)", "Dividir ClientHello (H2)", "Фрагментация ClientHello (H2)", "分片 ClientHello (H2)")
                    WarpPickerRow(
                        title = "H2 Fragment",
                        value = h2FragChoices.firstOrNull { it.id == settings.h2FragmentMode }?.title ?: autoText,
                        onClick = {
                            openPicker(fragDialogTitle, h2FragChoices, settings.h2FragmentMode) { id ->
                                update { it.copy(h2FragmentMode = id) }
                            }
                        },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    val fpTitle = tr("TLS fingerprint", "فینگرپرینت اتصال TLS", "بصمة اتصال TLS", "Huella TLS", "Отпечаток TLS", "TLS 指纹")
                    WarpPickerRow(
                        title = fpTitle,
                        value = h2FpChoices.firstOrNull { it.id == settings.h2Fingerprint }?.title ?: h2FpChoices.first().title,
                        onClick = {
                            openPicker(fpTitle, h2FpChoices, settings.h2Fingerprint) { id ->
                                update { it.copy(h2Fingerprint = id) }
                            }
                        },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    val ipTitle = tr("IP version", "نسخه آدرس IP", "إصدار عنوان IP", "Versión de IP", "Версия IP", "IP 版本")
                    WarpPickerRow(
                        title = ipTitle,
                        value = ipChoices.firstOrNull { it.id == settings.masqueIpVersion }?.title ?: autoText,
                        onClick = {
                            openPicker(ipTitle, ipChoices, settings.masqueIpVersion) { id ->
                                update { it.copy(masqueIpVersion = id) }
                            }
                        },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    val sniTitle = tr("MASQUE SNI", "نام SNI برای MASQUE", "اسم SNI لـ MASQUE", "SNI de MASQUE", "SNI для MASQUE", "MASQUE 的 SNI")
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = settings.masqueSni,
                            onValueChange = { raw ->
                                update { it.copy(masqueSni = raw) }
                            },
                            label = { Text(sniTitle) },
                            placeholder = {
                                Text(WarpProfile.MASQUE_SNI_SUGGESTIONS.first())
                            },
                            singleLine = false,
                            minLines = 2,
                            maxLines = 5,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = tr(
                                "One host per line (or comma-separated). The core tries each name until one completes the MASQUE tunnel.",
                                "هر دامنه در یک خط (یا با کاما جدا شده). هسته هر نام را امتحان می‌کند تا یکی تونل MASQUE را کامل کند.",
                                "مضيف واحد في كل سطر (أو مفصول بفواصل). يجرب النواة كل اسم حتى يكتمل نفق MASQUE.",
                                "Un host por línea (o separados por comas). El núcleo prueba cada nombre hasta completar el túnel MASQUE.",
                                "По одному хосту в строке (или через запятую). Ядро пробует каждое имя, пока туннель MASQUE не поднимется.",
                                "每行一个主机（或用逗号分隔）。核心会逐个尝试，直到 MASQUE 隧道建立。",
                            ),
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OutlinedButton(
                                onClick = { update { it.copy(masqueSni = WarpProfile.DEFAULT_MASQUE_SNI) } },
                            ) {
                                Text(tr("All", "همه", "الكل", "Todos", "Все", "全部"), fontSize = 12.sp)
                            }
                            WarpProfile.MASQUE_SNI_SUGGESTIONS.forEach { suggestion ->
                                OutlinedButton(onClick = { update { it.copy(masqueSni = suggestion) } }) {
                                    Text(suggestion, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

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
                    text = tr("WARP Key & Path Memory", "کلید WARP و حافظه مسیر", "مفتاح WARP وذاكرة المسار", "Clave WARP y memoria de ruta", "Ключ WARP и память маршрута", "WARP 密钥与路径记忆"),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                val keyFetchTitle = tr("Key fetch method", "روش دریافت کلید", "طريقة جلب المفتاح", "Método de clave", "Способ получения ключа", "密钥获取方式")
                WarpPickerRow(
                    title = keyFetchTitle,
                    value = keyFetchChoices.firstOrNull { it.id == settings.keyFetch }?.title ?: autoText,
                    onClick = {
                        openPicker(keyFetchTitle, keyFetchChoices, settings.keyFetch) { id ->
                            update { it.copy(keyFetch = id) }
                        }
                    },
                )
                val devicePrefix = tr("Device ID: ", "شناسه دستگاه: ", "معرّف الجهاز: ", "ID dispositivo: ", "ID устройства: ", "设备 ID: ")
                val masqueActiveSuffix = tr(" · MASQUE cert active", " · گواهی MASQUE فعال", " · شهادة MASQUE نشطة", " · cert MASQUE activo", " · сертификат MASQUE активен", " · MASQUE 证书已激活")
                Text(
                    text = if (identity.enrolled) {
                        buildString {
                            append("$devicePrefix${identity.deviceId.take(10)}…")
                            if (identity.ipv4.isNotBlank()) append(" · ${identity.ipv4}")
                            if (identity.masqueCertificate) append(masqueActiveSuffix)
                        }
                    } else {
                        tr(
                            "No WARP key enrolled yet (auto-created on first connect or below)",
                            "هنوز کلید WARP ثبت نشده است (در اولین اتصال یا با دکمه زیر ساخته می‌شود)",
                            "لم يُسجّل مفتاح WARP بعد (يُنشأ عند أول اتصال أو أدناه)",
                            "Aún no hay clave WARP (se crea al conectar o abajo)",
                            "Ключ WARP ещё не создан (создастся при подключении или ниже)",
                            "尚未注册 WARP 密钥（首次连接或点击下方按钮将自动生成）",
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            val act = actions ?: return@Button
                            scope.launch {
                                act.prepareIdentity(renewCert = identity.enrolled)
                                    .onSuccess {
                                        platform.toast(
                                            trRuntime(
                                                "WARP key & certificate ready",
                                                "کلید و گواهی WARP آماده شد",
                                                "مفتاح وشهادة WARP جاهزان",
                                                "Clave y certificado WARP listos",
                                                "Ключ и сертификат WARP готовы",
                                                "WARP 密钥与证书已就绪",
                                            ),
                                        )
                                    }
                                    .onFailure { err ->
                                        platform.toast(
                                            err.message ?: trRuntime(
                                                "Failed to fetch WARP key",
                                                "خطا در دریافت کلید",
                                                "تعذر جلب المفتاح",
                                                "Error al obtener clave",
                                                "Ошибка получения ключа",
                                                "获取密钥失败",
                                            ),
                                        )
                                    }
                            }
                        },
                        enabled = !busy && actions != null && coreAvailable,
                        colors = ButtonDefaults.buttonColors(containerColor = WARP_ACCENT),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White,
                            )
                        } else {
                            Text(
                                text = if (identity.enrolled) {
                                    tr("Renew WARP cert", "تمدید گواهی WARP", "تجديد شهادة WARP", "Renovar cert WARP", "Обновить серт. WARP", "续期 WARP 证书")
                                } else {
                                    tr("Fetch WARP key", "دریافت کلید WARP", "جلب مفتاح WARP", "Obtener clave WARP", "Получить ключ WARP", "获取 WARP 密钥")
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            val act = actions ?: return@OutlinedButton
                            scope.launch {
                                act.forgetPathMemory().onSuccess { count ->
                                    platform.toast(
                                        if (count > 0) {
                                            trRuntime("Saved paths cleared", "مسیرهای ذخیره‌شده پاک شدند", "تم مسح المسارات المحفوظة", "Rutas guardadas borradas", "Сохранённые маршруты очищены", "已清除保存的路径")
                                        } else {
                                            trRuntime("No saved paths", "مسیر ذخیره‌شده‌ای وجود نداشت", "لا توجد مسارات محفوظة", "Sin rutas guardadas", "Сохранённых маршрутов нет", "暂无已保存的路径")
                                        },
                                    )
                                }
                            }
                        },
                        enabled = !busy && actions != null && !learnedPath.isEmpty,
                    ) {
                        Text(tr("Clear paths", "پاک‌سازی مسیرها", "مسح المسارات", "Limpiar rutas", "Очистить пути", "清除路径"), maxLines = 1)
                    }
                }
                if (identity.present && actions != null) {
                    TextButton(
                        onClick = {
                            scope.launch {
                                actions.forgetIdentity().onSuccess {
                                    platform.toast(trRuntime("Current WARP key removed", "کلید WARP فعلی حذف شد", "تم حذف مفتاح WARP الحالي", "Clave WARP actual eliminada", "Текущий ключ WARP удалён", "当前 WARP 密钥已删除"))
                                }
                            }
                        },
                        enabled = !busy,
                    ) {
                        Text(
                            tr(
                                "Delete current key and re-enroll",
                                "حذف کلید فعلی و ساخت مجدد",
                                "حذف المفتاح الحالي وإعادة الإنشاء",
                                "Eliminar clave y volver a crear",
                                "Удалить ключ и создать заново",
                                "删除当前密钥并重新生成",
                            ),
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }

    activePickerTitle?.let { dialogTitle ->
        AlertDialog(
            onDismissRequest = { activePickerTitle = null },
            title = { Text(dialogTitle, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    activePickerChoices.forEach { choice ->
                        val selected = choice.id == activePickerSelected
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) WARP_ACCENT.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) WARP_ACCENT else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    activePickerOnSelect(choice.id)
                                    activePickerTitle = null
                                },
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = choice.title,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (selected) WARP_ACCENT else MaterialTheme.colorScheme.onSurface,
                                    fontSize = 13.5.sp,
                                )
                                if (choice.hint.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = choice.hint,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { activePickerTitle = null }) {
                    Text(tr("Close", "بستن", "إغلاق", "Cerrar", "Закрыть", "关闭"))
                }
            },
        )
    }
}

@Composable
private fun WarpPickerRow(
    title: String,
    value: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        Surface(
            shape = CircleShape,
            color = WARP_ACCENT.copy(alpha = 0.14f),
        ) {
            Text(
                text = value,
                color = WARP_ACCENT,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun WarpSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
