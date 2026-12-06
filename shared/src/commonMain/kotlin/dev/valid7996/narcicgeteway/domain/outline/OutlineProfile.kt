package dev.valid7996.narcicgeteway.domain.outline

import kotlinx.serialization.Serializable

/**
 * Per-server Outline (Shadowsocks / Shadowmere) profile payload persisted inside
 * [dev.valid7996.narcicgeteway.domain.config.ProfileSource.Outline].
 */
@Serializable
data class OutlineProfile(
    val uri: String,
    val name: String,
    val host: String,
    val port: Int,
    val method: String = "chacha20-ietf-poly1305",
    val countryCode: String? = null,
    val sourceId: String = OutlineSources.SHADOWMERE,
    val prefix: Boolean = false,
    val ssconf: String? = null,
    val seenAt: Long = 0L,
    val checkedAt: Long = 0L,
    val uptime: Int? = null,
    val viaCf: Boolean = false,
    val fails: Int = 0,
    val userAdded: Boolean = false,
) {
    val isShadowmere: Boolean get() = sourceId == OutlineSources.SHADOWMERE
}

@Serializable
enum class OutlineCarrierMode(val id: String, val labelFa: String) {
    AUTO("auto", "خودکار (مستقیم سپس WARP)"),
    DIRECT_ONLY("direct", "فقط مستقیم"),
    ALWAYS_WARP("warp", "عبور از داخل WARP"),
    ;

    companion object {
        fun fromId(raw: String?): OutlineCarrierMode =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: AUTO
    }
}

@Serializable
data class OutlineWarpCarrierConfig(
    val protocol: String,
    val address: String,
    val port: Int,
    val publicKey: String,
    val privateKey: String,
    val ipv4Address: String = "172.16.0.2/32",
    val ipv6Address: String? = null,
    val reservedHex: String? = null,
    val mtu: Int = 1280,
    val registeredAt: Long = 0L,
)

@Serializable
data class OutlineSourceStat(
    val lastOkAt: Long = 0L,
    val lastTryAt: Long = 0L,
    val serverCount: Int = 0,
    val etag: String? = null,
)

@Serializable
data class OutlineSettings(
    val carrierMode: OutlineCarrierMode = OutlineCarrierMode.AUTO,
    val disabledSources: Set<String> = emptySet(),
    val favorites: Set<String> = emptySet(),
    val warnedPublicNotice: Boolean = false,
    val tombstones: Map<String, Long> = emptyMap(),
    val sourceStats: Map<String, OutlineSourceStat> = emptyMap(),
    val lastRefreshAt: Long = 0L,
    val cachedCarrier: OutlineWarpCarrierConfig? = null,
)
