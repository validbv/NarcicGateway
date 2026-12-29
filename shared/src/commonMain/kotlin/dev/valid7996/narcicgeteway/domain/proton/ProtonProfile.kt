package dev.valid7996.narcicgeteway.domain.proton

import dev.valid7996.narcicgeteway.domain.config.CarrierChainSettings
import kotlinx.serialization.Serializable

@Serializable
enum class ProtonTransportMode(val id: String) {
    AUTO("auto"),
    STEALTH_TLS("stealth"),
    UDP_WIREGUARD("udp"),
    ;

    val labelFa: String
        get() = when (this) {
            AUTO -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Auto (Stealth TLS + UDP + IPv6)",
                fa = "خودکار (Stealth TLS + UDP + IPv6)",
                ar = "تلقائي (Stealth TLS + UDP + IPv6)",
                es = "Automático (Stealth TLS + UDP + IPv6)",
                ru = "Авто (Stealth TLS + UDP + IPv6)",
                zh = "自动 (Stealth TLS + UDP + IPv6)",
            )
            STEALTH_TLS -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Stealth Only (TLS 443)",
                fa = "فقط Stealth (TLS 443)",
                ar = "Stealth فقط (TLS 443)",
                es = "Solo Stealth (TLS 443)",
                ru = "Только Stealth (TLS 443)",
                zh = "仅 Stealth (TLS 443)",
            )
            UDP_WIREGUARD -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Direct WireGuard Only (UDP)",
                fa = "فقط WireGuard مستقیم (UDP)",
                ar = "WireGuard مباشر فقط (UDP)",
                es = "Solo WireGuard directo (UDP)",
                ru = "Только прямой WireGuard (UDP)",
                zh = "仅直连 WireGuard (UDP)",
            )
        }

    companion object {
        fun fromId(raw: String?): ProtonTransportMode =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: AUTO
    }
}

@Serializable
data class ProtonProfile(
    val logicalName: String,
    val countryCode: String = "",
    val entryIp: String,
    val entryIpv6: String? = null,
    val wgPublicKey: String,
    val privateKey: String,
    val localAddress: String = "10.2.0.2/32",
    val dns: String = "10.2.0.1",
    val wgPort: Int = 51820,
    val label: String = "",
    val score: Double = 0.0,
    val load: Int = 0,
    val transportMode: ProtonTransportMode = ProtonTransportMode.AUTO,
    val preferredVia: String? = null,
) {
    val hasValidKeys: Boolean
        get() = entryIp.isNotBlank() && wgPublicKey.isNotBlank() && privateKey.isNotBlank()
}

@Serializable
data class ProtonAccountKey(
    val privateKey: String,
    val expiresAt: Long = 0L,
    val registeredAt: Long = 0L,
    val uid: String = "",
)

/**
 * Credentialless ("Continue as guest") Proton session. Tokens live only in the
 * existing Proton KV store (same store as the account WireGuard key) and are
 * never logged. [expiresAt] is epoch seconds for the access token.
 */
@Serializable
data class ProtonGuestSession(
    val uid: String,
    val accessToken: String,
    val refreshToken: String,
    val userId: String = "",
    val expiresAt: Long = 0L,
)

@Serializable
data class ProtonSettings(
    val transportMode: ProtonTransportMode = ProtonTransportMode.AUTO,
    val accountKey: ProtonAccountKey? = null,
    val ipv6ByIpv4: Map<String, String> = emptyMap(),
    val signedInLabel: String? = null,
    /** True when the synced servers belong to a credentialless guest session (Tier 0 only). */
    val guestMode: Boolean = false,
    val guestSession: ProtonGuestSession? = null,
    val lastSyncedAt: Long = 0L,
    /** Cloudflare WARP carrier chained in front of this Proton exit. */
    val chain: CarrierChainSettings = CarrierChainSettings(),
)
