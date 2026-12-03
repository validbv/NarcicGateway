package dev.valid7996.narcicgeteway.domain.windscribe

import dev.valid7996.narcicgeteway.domain.config.WindscribeProtocol
import dev.valid7996.narcicgeteway.domain.config.WindscribeProfile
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
        get() = if (quotaBytes != null && usedBytes != null) (quotaBytes - usedBytes).coerceAtLeast(0L) else null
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
    fun preferredPort(protocol: WindscribeProtocol, customWgPort: Int? = null): Int = when (protocol) {
        WindscribeProtocol.WIREGUARD, WindscribeProtocol.AMNEZIA_WG -> {
            customWgPort?.takeIf { it in 1..65535 }
                ?: if (443 in wgPorts) 443 else wgPorts.firstOrNull() ?: 443
        }
        WindscribeProtocol.OPENVPN_TCP -> if (443 in ovpnTcpPorts) 443 else ovpnTcpPorts.firstOrNull() ?: 443
        WindscribeProtocol.OPENVPN_UDP -> if (443 in ovpnUdpPorts) 443 else ovpnUdpPorts.firstOrNull() ?: 443
        WindscribeProtocol.AUTO -> preferredPort(WindscribeProtocol.WIREGUARD, customWgPort)
    }
}

data class WindscribeLoginChallenge(
    val asciiArt: String,
    val token: String,
    val wrongPreviousAnswer: Boolean = false,
)

/**
 * UI-facing contract exposed via [LocalWindscribeActions] for Windscribe login (username/password/2FA/ASCII CAPTCHA),
 * account/quota refresh, live server list sync, ping tests, and server selection inside EnginesScreen & Home dialog.
 */
interface WindscribeActions {
    suspend fun login(username: String, password: String, twoFa: String = ""): Result<WindscribeAccount>
    suspend fun submitCaptcha(answer: String): Result<WindscribeAccount>
    suspend fun refreshCaptcha(): Result<WindscribeLoginChallenge?>
    fun cancelChallenge()

    suspend fun refreshActiveAccountAndServers(): Result<Int>
    suspend fun switchAccount(accountId: String): Result<Unit>
    suspend fun logoutAccount(accountId: String): Result<Unit>
    suspend fun resendVerificationEmail(): Result<Unit>
    suspend fun addEmailAddress(email: String): Result<Unit>

    suspend fun pingServer(profileId: String): Result<Int>
    suspend fun pingAllServers(onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): Result<Map<String, Int>>
    fun refreshProtocolLabels()
}

internal object WindscribeErrorMessages {
    fun localized(error: WindscribeError): String = when (error) {
        WindscribeError.NETWORK -> "ارتباط با سرورهای Windscribe برقرار نشد (فیلترینگ یا اینترنت را بررسی کنید و یا رله API را تنظیم کنید)"
        WindscribeError.AUTH -> "نام کاربری، رمز عبور یا کد ورود اشتباه است"
        WindscribeError.SESSION_EXPIRED -> "نشست حساب Windscribe منقضی شده است؛ دوباره وارد شوید"
        WindscribeError.TWO_FA -> "برای این حساب کد احراز هویت دو مرحله‌ای (2FA) لازم است"
        WindscribeError.CAPTCHA -> "پاسخ کپچای تصویری نادرست یا منقضی است؛ دوباره تلاش کنید"
        WindscribeError.ACCOUNT_UNAVAILABLE -> "حساب Windscribe مسدود یا غیرفعال است"
        WindscribeError.QUOTA -> "سهمیه رایگان ماهانه حساب Windscribe به پایان رسیده است"
        WindscribeError.STORAGE -> "خطا در ذخیره اطلاعات حساب"
        WindscribeError.PROTOCOL -> "سرور یا پروتکل انتخابی برای این نود در دسترس نیست"
        WindscribeError.CONFIG -> "تنظیمات یا کلیدهای Windscribe نامعتبر است"
    }
}
