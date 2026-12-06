package dev.valid7996.narcicgeteway.domain.proton

import kotlinx.serialization.Serializable

@Serializable
enum class ProtonTransportMode(val id: String, val labelFa: String) {
    AUTO("auto", "خودکار (Stealth TLS + UDP + IPv6)"),
    STEALTH_TLS("stealth", "فقط Stealth (TLS 443)"),
    UDP_WIREGUARD("udp", "فقط WireGuard مستقیم (UDP)"),
    ;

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

@Serializable
data class ProtonSettings(
    val transportMode: ProtonTransportMode = ProtonTransportMode.AUTO,
    val accountKey: ProtonAccountKey? = null,
    val ipv6ByIpv4: Map<String, String> = emptyMap(),
    val signedInLabel: String? = null,
    val lastSyncedAt: Long = 0L,
)
