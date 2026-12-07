package dev.valid7996.narcicgeteway.domain.narcissus

import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class NarcissusEngineState(
    val phase: String = PHASE_OFF,
    val message: String = "",
    val code: String = "",
    val address: String = "",
    val since: String? = null,
    @SerialName("retry_at") val retryAt: String? = null,
) {
    companion object {
        const val PHASE_STARTING = "starting"
        const val PHASE_RUNNING = "running"
        const val PHASE_WAITING = "waiting"
        const val PHASE_ERROR = "error"
        const val PHASE_OFF = "off"

        const val CODE_NO_ACCOUNTS = "no_accounts"
        const val CODE_NO_USABLE_ACCOUNT = "no_usable_account"
        const val CODE_PROXY_PORT_IN_USE = "proxy_port_in_use"
        const val CODE_START_FAILED = "start_failed"
        const val CODE_WAITING_FOR_NETWORK = "waiting_for_network"
    }
}

@Serializable
data class NarcissusProxyView(
    val listen: String = "",
    val upstream: String = "",
    @SerialName("country_code") val countryCode: String = "",
    @SerialName("country_name") val countryName: String = "",
    @SerialName("city_name") val cityName: String = "",
    val transport: String = "",
    @SerialName("sleeping_since") val sleepingSince: String? = null,
    @SerialName("wake_error") val wakeError: String = "",
    @SerialName("wake_error_code") val wakeErrorCode: String = "",
)

@Serializable
data class NarcissusTrafficView(
    val up: Long = 0,
    val down: Long = 0,
    @SerialName("direct_up") val directUp: Long = 0,
    @SerialName("direct_down") val directDown: Long = 0,
    @SerialName("up_rate") val upRate: Long = 0,
    @SerialName("down_rate") val downRate: Long = 0,
)

@Serializable
data class NarcissusAccountUsage(
    val unlimited: Boolean = false,
    @SerialName("limit_bytes") val limitBytes: Long = 0,
    @SerialName("remaining_bytes") val remainingBytes: Long = 0,
    @SerialName("reset_at") val resetAt: String? = null,
    @SerialName("checked_at") val checkedAt: String? = null,
) {
    val usedBytes: Long get() = if (unlimited) 0L else (limitBytes - remainingBytes).coerceAtLeast(0L)
}

@Serializable
data class NarcissusAccount(
    val id: String = "",
    val name: String = "",
    val email: String = "",
    val position: Int = 0,
    val enabled: Boolean = true,
    val active: Boolean = false,
    val status: String = "",
    val reason: String = "",
    @SerialName("reason_code") val reasonCode: String = "",
    @SerialName("reason_detail") val reasonDetail: String = "",
    @SerialName("retry_at") val retryAt: String? = null,
    val usage: NarcissusAccountUsage? = null,
    @SerialName("used_percent") val usedPercent: Double = 0.0,
    @SerialName("has_password") val hasPassword: Boolean = false,
    @SerialName("device_registered") val deviceRegistered: Boolean = false,
) {
    val isReady: Boolean get() = enabled && status == STATUS_READY

    companion object {
        const val STATUS_READY = "ready"
        const val STATUS_RESERVED = "reserved"
        const val STATUS_REAUTH_REQUIRED = "reauth_required"
        const val STATUS_UNAVAILABLE = "unavailable"
    }
}

@Serializable
data class NarcissusAccountsResponse(
    val accounts: List<NarcissusAccount> = emptyList(),
    @SerialName("switch_threshold_percent") val switchThresholdPercent: Double = 95.0,
)

@Serializable
data class NarcissusExitView(
    val ipv4: String = "",
    val ipv6: String = "",
    @SerialName("country_code") val countryCode: String = "",
    @SerialName("country_name") val countryName: String = "",
    val city: String = "",
    @SerialName("latency_ms") val latencyMs: Long = 0,
)

@Serializable
data class NarcissusConnectionTestResult(
    val ok: Boolean = false,
    val error: String = "",
    @SerialName("error_code") val errorCode: String = "",
    val target: String = "",
    @SerialName("http_status") val httpStatus: Int = 0,
    @SerialName("tunnel_ms") val tunnelMs: Long = 0,
    @SerialName("tls_ms") val tlsMs: Long = 0,
    @SerialName("response_ms") val responseMs: Long = 0,
    @SerialName("first_byte_ms") val firstByteMs: Long = 0,
    @SerialName("total_ms") val totalMs: Long = 0,
    @SerialName("exit_ipv4") val exitIpv4: String = "",
    @SerialName("exit_ipv6") val exitIpv6: String = "",
    @SerialName("exit_country") val exitCountry: String = "",
    @SerialName("exit_city") val exitCity: String = "",
    @SerialName("exit_network") val exitNetwork: String = "",
    @SerialName("exit_error") val exitError: String = "",
) {
    // Narcissus itself shows response_ms (TLS done -> first byte, already settled by the core) as its delay;
    // first_byte_ms also counts tunnel + TLS setup, so it is only the fallback.
    val effectiveDelayMs: Long
        get() = if (!ok) {
            -1L
        } else {
            (responseMs.takeIf { it > 0L } ?: firstByteMs.takeIf { it > 0L } ?: totalMs).coerceAtLeast(1L)
        }
}

@Serializable
data class NarcissusStatusView(
    val state: NarcissusEngineState = NarcissusEngineState(),
    val proxy: NarcissusProxyView? = null,
    val selection: String = "",
    @SerialName("selection_name") val selectionName: String = "",
    @SerialName("active_account") val activeAccount: NarcissusAccount? = null,
    val accounts: Map<String, Int> = emptyMap(),
    @SerialName("switch_threshold_percent") val switchThresholdPercent: Double = 95.0,
    val exit: NarcissusExitView? = null,
    @SerialName("last_test") val lastTest: NarcissusConnectionTestResult? = null,
    @SerialName("connect_pending") val connectPending: Boolean = false,
    @SerialName("connect_failure") val connectFailure: String = "",
    val traffic: NarcissusTrafficView? = null,
) {
    sealed interface StartupReadiness {
        data object Ready : StartupReadiness
        data object Pending : StartupReadiness
        data class NeedsAuth(val reason: String) : StartupReadiness
        data class Failed(val message: String) : StartupReadiness
    }

    /**
     * Evaluates whether a `POST /api/power {on:true}` connect transition has actually established
     * an upstream Mozilla session (not merely opened an asleep local SOCKS listener).
     */
    fun evaluateStartup(socksPortReachable: Boolean): StartupReadiness {
        if (state.code == NarcissusEngineState.CODE_NO_ACCOUNTS ||
            state.code == NarcissusEngineState.CODE_NO_USABLE_ACCOUNT
        ) {
            return StartupReadiness.NeedsAuth(state.message)
        }
        if (state.phase == NarcissusEngineState.PHASE_ERROR) {
            return StartupReadiness.Failed(state.message.ifBlank { "Firefox VPN core error" })
        }
        val wakeErr = proxy?.wakeError?.trim().orEmpty()
        if (connectFailure.isNotBlank()) {
            val detail = wakeErr.ifBlank { describeConnectFailure(connectFailure) }
            return StartupReadiness.Failed(detail)
        }
        if (!connectPending && wakeErr.isNotBlank()) {
            return StartupReadiness.Failed(wakeErr)
        }
        val awake = proxy != null && proxy.sleepingSince.isNullOrBlank()
        if (state.phase == NarcissusEngineState.PHASE_RUNNING &&
            socksPortReachable &&
            !connectPending &&
            awake &&
            wakeErr.isEmpty()
        ) {
            return StartupReadiness.Ready
        }
        return StartupReadiness.Pending
    }

    companion object {
        fun describeConnectFailure(code: String): String = when (code.trim().lowercase()) {
            "no_network" -> trRuntime(
                "Internet connection is unavailable",
                "اتصال اینترنت در دسترس نیست",
                "الاتصال بالإنترنت غير متاح",
                "No hay conexión a Internet",
                "Нет подключения к интернету",
                "网络不可用",
            )
            "no_account" -> trRuntime(
                "No active Firefox VPN account found",
                "حساب فعال Firefox VPN یافت نشد",
                "لم يتم العثور على حساب Firefox VPN نشط",
                "No se encontró cuenta activa de Firefox VPN",
                "Активный аккаунт Firefox VPN не найден",
                "未找到已激活的 Firefox VPN 账户",
            )
            "location_refused" -> trRuntime(
                "Selected location was refused by the server",
                "لوکیشن انتخاب‌شده توسط سرور رد شد",
                "رفض الخادم الموقع المحدد",
                "El servidor rechazó la ubicación elegida",
                "Сервер отклонил выбранную локацию",
                "服务器拒绝了所选地区",
            )
            "blocked" -> trRuntime(
                "Access to Firefox VPN servers is blocked or restricted",
                "دسترسی به سرورهای Firefox VPN مسدود یا محدود شده است",
                "الوصول إلى خوادم Firefox VPN محجوب أو مقيد",
                "El acceso a los servidores Firefox VPN está bloqueado",
                "Доступ к серверам Firefox VPN заблокирован или ограничен",
                "访问 Firefox VPN 服务器受阻或受限",
            )
            else -> trRuntime(
                "Could not connect to Firefox VPN ($code)",
                "اتصال به Firefox VPN برقرار نشد ($code)",
                "تعذر الاتصال بـ Firefox VPN ($code)",
                "No se pudo conectar a Firefox VPN ($code)",
                "Не удалось подключиться к Firefox VPN ($code)",
                "无法连接 Firefox VPN ($code)",
            )
        }
    }
}

@Serializable
data class NarcissusSignInState(
    val id: String = "",
    val email: String = "",
    val step: String = "",
    val message: String = "",
    val error: String = "",
    @SerialName("error_code") val errorCode: String = "",
    @SerialName("password_accepted") val passwordAccepted: Boolean = false,
    val captcha: String = "",
    @SerialName("account_id") val accountId: String = "",
) {
    val needsInput: Boolean
        get() = step == STEP_EMAIL_CODE ||
            step == STEP_TOTP ||
            step == STEP_UNBLOCK_CODE ||
            step == STEP_CAPTCHA

    val isTerminal: Boolean
        get() = step == STEP_DONE || step == STEP_FAILED || step == STEP_CANCELLED

    companion object {
        const val STEP_WORKING = "working"
        const val STEP_EMAIL_CODE = "need_email_code"
        const val STEP_TOTP = "need_totp"
        const val STEP_UNBLOCK_CODE = "need_unblock_code"
        const val STEP_CAPTCHA = "need_captcha"
        const val STEP_EMAIL_LINK = "need_email_link"
        const val STEP_DONE = "done"
        const val STEP_FAILED = "failed"
        const val STEP_CANCELLED = "cancelled"
    }
}

@Serializable
data class NarcissusNetworkConfig(
    @SerialName("api_relay") val apiRelay: String = "",
    @SerialName("api_relay_enabled") val apiRelayEnabled: Boolean = false,
    @SerialName("shared_relay_enabled") val sharedRelayEnabled: Boolean = true,
    @SerialName("api_relay_ech") val apiRelayEch: String = "on",
    @SerialName("api_relay_ech_config") val apiRelayEchConfig: String = "",
    @SerialName("guardian_endpoint") val guardianEndpoint: String = "",
    @SerialName("hello_split") val helloSplit: String = "off",
    @SerialName("upstream_proxy_enabled") val upstreamProxyEnabled: Boolean = false,
    @SerialName("upstream_proxy") val upstreamProxy: String = "",
)

@Serializable
data class NarcissusProxyConfig(
    val listen: String = "127.0.0.1:10920",
    val username: String = "",
    val password: String = "",
    val country: String = "",
    val server: String = "",
    val transport: String = "h2",
    @SerialName("ip_version") val ipVersion: String = "auto",
    @SerialName("upstream_connections") val upstreamConnections: Int = 0,
    @SerialName("max_connections") val maxConnections: Int = 0,
)

@Serializable
data class NarcissusAccountsConfig(
    @SerialName("switch_threshold_percent") val switchThresholdPercent: Double = 95.0,
)

@Serializable
data class NarcissusDashboardConfig(
    val enabled: Boolean = true,
    val listen: String = "127.0.0.1:10921",
)

@Serializable
data class NarcissusSystemProxyConfig(
    val mode: String = "clear",
)

@Serializable
data class NarcissusRoutingConfig(
    val enabled: Boolean = false,
)

@Serializable
data class NarcissusCoreConfig(
    val version: Int = 2,
    val proxy: NarcissusProxyConfig = NarcissusProxyConfig(),
    val accounts: NarcissusAccountsConfig = NarcissusAccountsConfig(),
    val dashboard: NarcissusDashboardConfig = NarcissusDashboardConfig(),
    val network: NarcissusNetworkConfig = NarcissusNetworkConfig(),
    @SerialName("system_proxy") val systemProxy: NarcissusSystemProxyConfig = NarcissusSystemProxyConfig(),
    val routing: NarcissusRoutingConfig = NarcissusRoutingConfig(),
)

data class NarcissusCoreSettingsUpdate(
    val transport: String = "h2",
    val ipVersion: String = "auto",
    val sharedRelayEnabled: Boolean = true,
    val apiRelay: String = "",
    val apiRelayEnabled: Boolean = false,
    val apiRelayEch: String = "on",
    val helloSplit: String = "auto",
    val upstreamProxyEnabled: Boolean = false,
    val upstreamProxy: String = "",
    val switchThresholdPercent: Double = 95.0,
)

@Serializable
data class NarcissusSettingsEnvelope(
    val config: NarcissusCoreConfig = NarcissusCoreConfig(),
)

@Serializable
data class NarcissusLocationPingItem(
    val code: String = "",
    val name: String = "",
    val city: String = "",
    val server: String = "",
    val recommended: Boolean = false,
    @kotlinx.serialization.SerialName("ping_ms")
    val pingMs: Long = 0L,
    val error: String = "",
    val cached: Boolean = false,
) {
    val isReachable: Boolean
        get() = error.isBlank() && pingMs > 0L
}

@Serializable
data class NarcissusLocationsPingResponse(
    val locations: List<NarcissusLocationPingItem> = emptyList(),
    // The core sends an RFC 3339 time string ("2026-11-27T10:15:00Z"), not a number. Decoding it as Long threw,
    // so every location ping failed and the real test showed nothing. Kept as a raw element so both forms parse.
    @kotlinx.serialization.SerialName("pinged_at")
    val pingedAt: kotlinx.serialization.json.JsonElement? = null,
    val target: String = "",
)
