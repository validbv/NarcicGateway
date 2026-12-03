package dev.valid7996.narcicgeteway.domain.windscribe

import dev.valid7996.narcicgeteway.domain.config.WindscribeProtocol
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
        if (max <= 0L) return "مصرف: ${formatGb(used)} · حجم نامحدود"
        val left = (max - used).coerceAtLeast(0L)
        return "${formatGb(used)} از ${formatGb(max)} مصرف شده · ${formatGb(left)} مانده"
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
    const val UNREACHABLE_FA =
        "به سرور Windscribe وصل نشد (همه‌ی مسیرها، از جمله دامنه‌های پشتیبان، بسته بودند). " +
            "اینترنت را بررسی کنید یا با یک موتور دیگر وصل شوید و دوباره امتحان کنید؛ وارد کردن فایل .conf همچنان کار می‌کند."

    fun errorFa(code: Int, message: String): String = when (code) {
        1340 -> "این حساب تأیید دومرحله‌ای دارد؛ کد ۶ رقمی را وارد کنید."
        1341 -> "کد تأیید دومرحله‌ای درست نیست."
        708 -> "پاسخ کپچا درست نبود؛ کپچای تازه را حل کنید."
        707 -> "Windscribe موقتاً درخواست‌ها را محدود کرده؛ چند دقیقه بعد دوباره امتحان کنید."
        703 -> "تلاش ناموفق زیاد بود؛ کمی صبر کنید و دوباره وارد شوید."
        701 -> "نشست Windscribe منقضی شده؛ دوباره وارد شوید."
        502 -> "نام کاربری یا رمز عبور معتبر نیست (طول یا قالب)."
        1700 -> "حساب Windscribe منقضی یا مسدود شده است."
        1313 -> "سقف کلیدهای WireGuard حساب پر شده است."
        1310, 1311, 1312 -> "Windscribe نتوانست کانفیگ WireGuard بسازد؛ دوباره امتحان کنید."
        else -> when {
            message.contains("credentials", true) || message.contains("password", true) ->
                "نام کاربری یا رمز عبور اشتباه است."
            message.isBlank() -> "خطای Windscribe (کد $code)"
            else -> "خطای Windscribe: ${message.take(140)}"
        }
    }

    fun localized(error: WindscribeError): String = when (error) {
        WindscribeError.NETWORK -> UNREACHABLE_FA
        WindscribeError.AUTH -> "نام کاربری، رمز عبور یا کد ورود اشتباه است"
        WindscribeError.SESSION_EXPIRED -> "نشست Windscribe منقضی شده؛ دوباره وارد شوید."
        WindscribeError.TWO_FA -> "این حساب تأیید دومرحله‌ای دارد؛ کد ۶ رقمی را وارد کنید."
        WindscribeError.CAPTCHA -> "پاسخ کپچا درست نبود؛ کپچای تازه را حل کنید."
        WindscribeError.ACCOUNT_UNAVAILABLE -> "حجم ماهانه‌ی Windscribe تمام شده یا حساب غیرفعال است."
        WindscribeError.QUOTA -> "حجم ماهانه‌ی Windscribe تمام شده یا حساب غیرفعال است."
        WindscribeError.STORAGE -> "خطا در ذخیره اطلاعات حساب"
        WindscribeError.PROTOCOL -> "سرور یا پروتکل انتخابی برای این نود در دسترس نیست"
        WindscribeError.CONFIG -> "تنظیمات یا کلیدهای Windscribe نامعتبر است"
    }
}
