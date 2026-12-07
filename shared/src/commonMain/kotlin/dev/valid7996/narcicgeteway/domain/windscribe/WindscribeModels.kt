package dev.valid7996.narcicgeteway.domain.windscribe

import dev.valid7996.narcicgeteway.domain.config.WindscribeProtocol
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import kotlinx.serialization.Serializable

enum class WindscribeError {
    NETWORK,
    AUTH,
    SESSION_EXPIRED,
    TWO_FA,
    CAPTCHA,
    ACCOUNT_UNAVAILABLE,
    QUOTA,
    STORAGE,
    PROTOCOL,
    CONFIG,
}

class WindscribeException(
    val error: WindscribeError,
    override val message: String,
) : Exception(message)

@Serializable
data class WindscribeAccount(
    val id: String,
    val username: String,
    val sessionAuthHash: String,
    val wgPrivateKey: String = "",
    val locHash: String = "",
    val workingRoute: String = "",
    val email: String? = null,
    val verified: Boolean = false,
    val premium: Boolean = false,
    val status: Int = 1,
    val quotaBytes: Long? = null,
    val usedBytes: Long? = null,
    val lastReset: String? = null,
    val alc: List<String> = emptyList(),
    val checkedAt: Long = 0L,
    val sessionValid: Boolean = true,
) {
    val remainingBytes: Long?
        get() = if (quotaBytes != null && quotaBytes > 0L && usedBytes != null) {
            (quotaBytes - usedBytes).coerceAtLeast(0L)
        } else {
            null
        }

    val isUnlimited: Boolean
        get() = premium && (quotaBytes == null || quotaBytes <= 0L)

    fun usageSummaryText(): String {
        val used = (usedBytes ?: 0L).coerceAtLeast(0L)
        val max = quotaBytes ?: if (premium) -1L else 0L
        if (max <= 0L) {
            return trRuntime(
                "Used: ${formatGb(used)} · Unlimited",
                "مصرف: ${formatGb(used)} · حجم نامحدود",
                "الاستهلاك: ${formatGb(used)} · غير محدود",
                "Uso: ${formatGb(used)} · Ilimitado",
                "Использовано: ${formatGb(used)} · Безлимит",
                "已用: ${formatGb(used)} · 无限流量",
            )
        }
        val left = (max - used).coerceAtLeast(0L)
        return trRuntime(
            "${formatGb(used)} / ${formatGb(max)} used · ${formatGb(left)} left",
            "${formatGb(used)} از ${formatGb(max)} مصرف شده · ${formatGb(left)} مانده",
            "تم استهلاك ${formatGb(used)} من ${formatGb(max)} · متبقي ${formatGb(left)}",
            "${formatGb(used)} de ${formatGb(max)} usado · queda ${formatGb(left)}",
            "Использовано ${formatGb(used)} из ${formatGb(max)} · осталось ${formatGb(left)}",
            "已用 ${formatGb(used)} / ${formatGb(max)} · 剩余 ${formatGb(left)}",
        )
    }

    companion object {
        private const val BYTES_PER_GB = 1_073_741_824.0

        private fun formatGb(bytes: Long): String {
            val gb = bytes / BYTES_PER_GB
            return if (gb >= 10.0 || gb == kotlin.math.floor(gb)) {
                "${gb.toLong()} GB"
            } else {
                val tenths = kotlin.math.round(gb * 10.0) / 10.0
                val whole = tenths.toLong()
                val frac = kotlin.math.round((tenths - whole) * 10.0).toInt()
                if (frac == 0) "$whole GB" else "$whole.$frac GB"
            }
        }
    }
}

@Serializable
data class WindscribeWireGuardCredentials(
    val privateKey: String,
    val publicKey: String,
    val presharedKey: String,
    val hashedCidr: List<String>,
    val allowedIps: List<String> = listOf("0.0.0.0/0"),
    val registeredAt: Long = 0L,
)

@Serializable
data class WindscribeOvpnCredentials(
    val username: String,
    val password: String,
    val template: String,
    val fetchedAt: Long = 0L,
)

@Serializable
data class WindscribePortMap(
    val wgPorts: List<Int> = listOf(443, 80, 53, 1194, 65142),
    val ovpnTcpPorts: List<Int> = listOf(443, 1194, 80, 54783),
    val ovpnUdpPorts: List<Int> = listOf(443, 1194, 80, 54783),
) {
    fun preferredPort(protocol: WindscribeProtocol, customWgPort: Int? = null): Int =
        customWgPort?.takeIf { it in 1..65535 }
            ?: if (443 in wgPorts) 443 else wgPorts.firstOrNull() ?: 443
}

data class WindscribeLoginChallenge(
    val asciiArt: String,
    val token: String,
    val wrongPreviousAnswer: Boolean = false,
)

/**
 * UI-facing contract exposed via [LocalWindscribeActions] for Windscribe login (username/password/2FA/ASCII CAPTCHA),
 * quota refresh, `assets/serverlist/mob-v2` sync, `.conf` import fallback, and real tunnel ping tests.
 */
interface WindscribeActions {
    suspend fun login(username: String, password: String, twoFa: String = ""): Result<WindscribeAccount>
    suspend fun submitCaptcha(answer: String): Result<WindscribeAccount>
    suspend fun refreshCaptcha(): Result<WindscribeLoginChallenge?>
    fun cancelChallenge()

    suspend fun refreshSessionOnly(): Result<WindscribeAccount?>
    suspend fun refreshActiveAccountAndServers(): Result<Int>
    suspend fun syncPublicFreeServers(): Result<Int>
    suspend fun switchAccount(accountId: String): Result<Unit>
    suspend fun logoutAccount(accountId: String): Result<Unit>
    suspend fun resendVerificationEmail(): Result<Unit>
    suspend fun addEmailAddress(email: String): Result<Unit>

    suspend fun importWireGuardConf(text: String, nameHint: String? = null): Result<Int>
    suspend fun pingServer(profileId: String): Result<Int>
    suspend fun pingAllServers(onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): Result<Map<String, Int>>
    fun refreshProtocolLabels()
}

internal object WindscribeErrorMessages {
    val UNREACHABLE_FA: String
        get() = trRuntime(
            "Could not reach Windscribe servers (all routes including backups were blocked). Check internet or connect via another engine; importing a .conf still works.",
            "به سرور Windscribe وصل نشد (همه‌ی مسیرها، از جمله دامنه‌های پشتیبان، بسته بودند). اینترنت را بررسی کنید یا با یک موتور دیگر وصل شوید و دوباره امتحان کنید؛ وارد کردن فایل .conf همچنان کار می‌کند.",
            "تعذر الوصول إلى خوادم Windscribe (جميع المسارات محجوبة). تحقق من الإنترنت أو اتصل بمحرك آخر، أو استورد ملف .conf.",
            "No se pudo conectar a Windscribe (todas las rutas bloqueadas). Comprueba tu red o usa otro motor; importar un .conf sigue funcionando.",
            "Не удалось подключиться к серверам Windscribe (все маршруты заблокированы). Попробуйте другой движок или импортируйте .conf.",
            "无法连接 Windscribe 服务器（所有线路均被阻断）。请检查网络或使用其他引擎；导入 .conf 仍可用。",
        )

    fun errorFa(code: Int, message: String): String = when (code) {
        1340 -> trRuntime(
            "This account has two-factor auth; enter the 6-digit code.",
            "این حساب تأیید دومرحله‌ای دارد؛ کد ۶ رقمی را وارد کنید.",
            "هذا الحساب محمي بالتحقق بخطوتين؛ أدخل الرمز المكوّن من 6 أرقام.",
            "Esta cuenta tiene 2FA; introduce el código de 6 dígitos.",
            "Включена двухфакторная защита; введите 6-значный код.",
            "此账户已启用两步验证；请输入 6 位验证码。",
        )
        1341 -> trRuntime(
            "Invalid two-factor code.",
            "کد تأیید دومرحله‌ای درست نیست.",
            "رمز التحقق بخطوتين غير صحيح.",
            "Código 2FA incorrecto.",
            "Неверный код двухфакторной защиты.",
            "两步验证码不正确。",
        )
        708 -> trRuntime(
            "Incorrect CAPTCHA answer; solve the fresh challenge.",
            "پاسخ کپچا درست نبود؛ کپچای تازه را حل کنید.",
            "إجابة الكابتشا غير صحيحة؛ حل التحدي الجديد.",
            "CAPTCHA incorrecto; resuelve el nuevo.",
            "Неверная капча; решите новую.",
            "验证码错误；请重新输入。",
        )
        707 -> trRuntime(
            "Windscribe temporarily rate-limited requests; try again in a few minutes.",
            "Windscribe موقتاً درخواست‌ها را محدود کرده؛ چند دقیقه بعد دوباره امتحان کنید.",
            "قيّد Windscribe الطلبات مؤقتًا؛ حاول مجددًا بعد دقائق.",
            "Windscribe limitó las solicitudes temporalmente; intenta en unos minutos.",
            "Windscribe временно ограничил запросы; повторите через пару минут.",
            "Windscribe 暂时限制了请求；请几分钟后重试。",
        )
        703 -> trRuntime(
            "Too many failed attempts; wait a moment and sign in again.",
            "تلاش ناموفق زیاد بود؛ کمی صبر کنید و دوباره وارد شوید.",
            "محاولات فاشلة كثيرة؛ انتظر قليلاً ثم أعد تسجيل الدخول.",
            "Demasiados intentos fallidos; espera e intenta de nuevo.",
            "Слишком много неудачных попыток; подождите и войдите снова.",
            "失败次数过多；请稍后再试。",
        )
        701 -> trRuntime(
            "Windscribe session expired; sign in again.",
            "نشست Windscribe منقضی شده؛ دوباره وارد شوید.",
            "انتهت جلسة Windscribe؛ أعد تسجيل الدخول.",
            "La sesión de Windscribe expiró; inicia sesión de nuevo.",
            "Сессия Windscribe истекла; войдите заново.",
            "Windscribe 会话已过期；请重新登录。",
        )
        502 -> trRuntime(
            "Invalid username or password format.",
            "نام کاربری یا رمز عبور معتبر نیست (طول یا قالب).",
            "اسم المستخدم أو كلمة المرور غير صالحة.",
            "Usuario o contraseña no válidos.",
            "Неверный формат логина или пароля.",
            "用户名或密码格式无效。",
        )
        1700 -> trRuntime(
            "Windscribe account is expired or disabled.",
            "حساب Windscribe منقضی یا مسدود شده است.",
            "حساب Windscribe منتهي الصلاحية أو معطّل.",
            "La cuenta de Windscribe está caducada o bloqueada.",
            "Аккаунт Windscribe истёк или заблокирован.",
            "Windscribe 账户已过期或被禁用。",
        )
        1313 -> trRuntime(
            "Account WireGuard key limit reached.",
            "سقف کلیدهای WireGuard حساب پر شده است.",
            "تم بلوغ حد مفاتيح WireGuard للحساب.",
            "Se alcanzó el límite de claves WireGuard de la cuenta.",
            "Достигнут лимит ключей WireGuard для аккаунта.",
            "该账户的 WireGuard 密钥数量已达上限。",
        )
        1310, 1311, 1312 -> trRuntime(
            "Windscribe failed to generate a WireGuard config; please retry.",
            "Windscribe نتوانست کانفیگ WireGuard بسازد؛ دوباره امتحان کنید.",
            "تعذر على Windscribe إنشاء إعداد WireGuard؛ حاول مجددًا.",
            "Windscribe no pudo crear la config WireGuard; reintenta.",
            "Windscribe не смог создать конфиг WireGuard; попробуйте снова.",
            "Windscribe 无法生成 WireGuard 配置；请重试。",
        )
        else -> when {
            message.contains("credentials", true) || message.contains("password", true) -> trRuntime(
                "Wrong username or password.",
                "نام کاربری یا رمز عبور اشتباه است.",
                "اسم المستخدم أو كلمة المرور خاطئ.",
                "Usuario o contraseña incorrectos.",
                "Неверный логин или пароль.",
                "用户名或密码错误。",
            )
            message.isBlank() -> trRuntime(
                "Windscribe error (code $code)",
                "خطای Windscribe (کد $code)",
                "خطأ Windscribe (رمز $code)",
                "Error de Windscribe (código $code)",
                "Ошибка Windscribe (код $code)",
                "Windscribe 错误 (代码 $code)",
            )
            else -> trRuntime(
                "Windscribe error: ${message.take(140)}",
                "خطای Windscribe: ${message.take(140)}",
                "خطأ Windscribe: ${message.take(140)}",
                "Error de Windscribe: ${message.take(140)}",
                "Ошибка Windscribe: ${message.take(140)}",
                "Windscribe 错误: ${message.take(140)}",
            )
        }
    }

    fun localized(error: WindscribeError): String = when (error) {
        WindscribeError.NETWORK -> UNREACHABLE_FA
        WindscribeError.AUTH -> trRuntime(
            "Wrong username, password, or login code",
            "نام کاربری، رمز عبور یا کد ورود اشتباه است",
            "اسم المستخدم أو كلمة المرور أو الرمز غير صحيح",
            "Usuario, contraseña o código incorrectos",
            "Неверный логин, пароль или код входа",
            "用户名、密码或验证码错误",
        )
        WindscribeError.SESSION_EXPIRED -> trRuntime(
            "Windscribe session expired; sign in again.",
            "نشست Windscribe منقضی شده؛ دوباره وارد شوید.",
            "انتهت جلسة Windscribe؛ أعد تسجيل الدخول.",
            "La sesión de Windscribe expiró; inicia sesión de nuevo.",
            "Сессия Windscribe истекла; войдите заново.",
            "Windscribe 会话已过期；请重新登录。",
        )
        WindscribeError.TWO_FA -> errorFa(1340, "")
        WindscribeError.CAPTCHA -> errorFa(708, "")
        WindscribeError.ACCOUNT_UNAVAILABLE, WindscribeError.QUOTA -> trRuntime(
            "Monthly Windscribe quota exhausted or account disabled.",
            "حجم ماهانه‌ی Windscribe تمام شده یا حساب غیرفعال است.",
            "نفدت حصة Windscribe الشهرية أو الحساب معطّل.",
            "Cuota mensual de Windscribe agotada o cuenta inactiva.",
            "Месячная квота Windscribe исчерпана или аккаунт отключён.",
            "Windscribe 月流量已用尽或账户已停用。",
        )
        WindscribeError.STORAGE -> trRuntime(
            "Failed to save account data",
            "خطا در ذخیره اطلاعات حساب",
            "خطأ في حفظ بيانات الحساب",
            "Error al guardar los datos de la cuenta",
            "Ошибка сохранения данных аккаунта",
            "保存账户信息失败",
        )
        WindscribeError.PROTOCOL -> trRuntime(
            "Selected server or protocol is unavailable for this node",
            "سرور یا پروتکل انتخابی برای این نود در دسترس نیست",
            "الخادم أو البروتوكول المحدد غير متاح لهذه العقدة",
            "El servidor o protocolo seleccionado no está disponible",
            "Выбранный сервер или протокол недоступен для узла",
            "此节点暂不支持所选服务器或协议",
        )
        WindscribeError.CONFIG -> trRuntime(
            "Invalid Windscribe settings or keys",
            "تنظیمات یا کلیدهای Windscribe نامعتبر است",
            "إعدادات أو مفاتيح Windscribe غير صالحة",
            "Ajustes o claves de Windscribe no válidos",
            "Неверные настройки или ключи Windscribe",
            "Windscribe 配置或密钥无效",
        )
    }
}
