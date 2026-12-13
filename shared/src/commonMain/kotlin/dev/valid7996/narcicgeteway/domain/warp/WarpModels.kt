package dev.valid7996.narcicgeteway.domain.warp

import androidx.compose.runtime.compositionLocalOf
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.config.WarpProfile
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.tor.TorExitCountry
import kotlinx.serialization.Serializable

@Serializable
data class WarpIdentityStatus(
    val present: Boolean = false,
    val enrolled: Boolean = false,
    val deviceId: String = "",
    val ipv4: String = "",
    val ipv6: String = "",
    val endpoint: String = "",
    val organization: String = "",
    val masqueCertificate: Boolean = false,
    val issuedAtEpochSec: Long = 0L,
    val peerPublicPrefix: String = "",
)

@Serializable
data class WarpLastConnect(
    val protocol: String = "",
    val transport: String = "",
    val ip: String = "",
    val peer: String = "",
    val exitIp: String = "",
    val throughPsiphon: Boolean = false,
) {
    fun describe(): String {
        if (protocol.isBlank()) return ""
        val name = when (protocol) {
            WarpProfile.PROTO_WIREGUARD, "wg" -> "WireGuard"
            WarpProfile.PROTO_GOOL -> "WARP-in-WARP"
            WarpProfile.PROTO_MASQUE -> "MASQUE"
            else -> protocol
        }
        val transportLabel = when (transport) {
            "h2" -> "HTTP/2"
            "h3" -> "HTTP/3"
            WarpProfile.TRANSPORT_H3_EXPERIMENTAL -> "HTTP/3 Exp"
            WarpProfile.TRANSPORT_H3_OVER_H2 -> WarpProfile.H3_NEW_METHOD_LABEL
            else -> ""
        }
        val host = peer.substringBefore('%').substringBefore(']')
        val ipLabel = when {
            ip == "v6" || peer.startsWith("[") || host.count { it == ':' } > 1 -> "IPv6"
            ip == "v4" || host.count { it == '.' } == 3 -> "IPv4"
            else -> ""
        }
        val head = listOf(name, transportLabel, ipLabel, peer).filter { it.isNotBlank() }.joinToString(" · ")
        val suffix = if (throughPsiphon) "Psiphon" else "WARP"
        return if (head.isBlank()) suffix else "$head · $suffix"
    }
}

@Serializable
data class WarpLearnedPath(
    val globalOuter: String? = null,
    val masqueLastPeer: String? = null,
    val wowLastPeer: String? = null,
    val masqueCachedGateways: List<String> = emptyList(),
    val cleanH2Peers: List<String> = emptyList(),
) {
    val isEmpty: Boolean
        get() = globalOuter.isNullOrBlank() &&
            masqueLastPeer.isNullOrBlank() &&
            wowLastPeer.isNullOrBlank() &&
            masqueCachedGateways.isEmpty() &&
            cleanH2Peers.isEmpty()

    fun summary(): String {
        val outer = globalOuter?.let(WarpProfile::outerLabel)
        val peer = masqueLastPeer ?: wowLastPeer ?: cleanH2Peers.firstOrNull()
        return listOfNotNull(outer, peer).joinToString(" · ")
    }
}

object WarpBuiltInServers {
    const val SUBSCRIPTION_ID = "default-warp"
    const val SUBSCRIPTION_NAME = "Cloudflare WARP"
    const val AUTO_PROFILE_ID = "warp-auto"

    val CHAIN_COUNTRIES: List<Pair<String, String>> = listOf(
        "DE" to "Germany",
        "NL" to "Netherlands",
        "US" to "United States",
        "GB" to "United Kingdom",
        "FR" to "France",
        "CA" to "Canada",
        "SE" to "Sweden",
        "SG" to "Singapore",
        "JP" to "Japan",
        "AU" to "Australia",
        "AT" to "Austria",
        "CH" to "Switzerland",
        "FI" to "Finland",
        "NO" to "Norway",
        "IT" to "Italy",
        "ES" to "Spain",
        "PL" to "Poland",
        "IE" to "Ireland",
    )

    fun profileIdFor(countryCode: String?): String {
        val iso = WarpProfile.normalizeCountryCode(countryCode)
        return if (iso.isEmpty()) AUTO_PROFILE_ID else "warp-psiphon-${iso.lowercase()}"
    }

    fun countryDisplayName(code: String): String {
        val iso = WarpProfile.normalizeCountryCode(code)
        if (iso.isEmpty()) return trRuntime("Automatic", "خودکار", "تلقائي", "Automático", "Авто", "自动")
        return TorExitCountry.displayName(iso).ifBlank {
            CHAIN_COUNTRIES.firstOrNull { it.first == iso }?.second ?: iso
        }
    }

    fun toDirectProfile(
        settings: WarpProfile = WarpRuntime.settings.value,
        addedAt: Long,
        subscriptionId: String = SUBSCRIPTION_ID,
    ): VpnProfile {
        val clean = settings.validated().copy(exitMode = WarpProfile.EXIT_WARP, exitCountryCode = "")
        return VpnProfile(
            id = AUTO_PROFILE_ID,
            name = trRuntime(
                "Cloudflare WARP · Direct",
                "Cloudflare WARP · مستقیم",
                "Cloudflare WARP · مباشر",
                "Cloudflare WARP · Directo",
                "Cloudflare WARP · Напрямую",
                "Cloudflare WARP · 直连",
            ),
            protocol = "WARP",
            address = "engage.cloudflareclient.com",
            port = 443,
            transportLabel = clean.recipeShortLabel(),
            source = ProfileSource.Warp(clean),
            addedAt = addedAt,
            subscriptionId = subscriptionId,
            countryCode = null,
        )
    }

    fun toChainProfile(
        countryCode: String,
        settings: WarpProfile = WarpRuntime.settings.value,
        addedAt: Long,
        subscriptionId: String = SUBSCRIPTION_ID,
    ): VpnProfile {
        val iso = WarpProfile.normalizeCountryCode(countryCode)
        if (iso.isEmpty()) return toDirectProfile(settings, addedAt, subscriptionId)
        val clean = settings.validated().copy(exitMode = WarpProfile.EXIT_CHAIN, exitCountryCode = iso)
        val label = countryDisplayName(iso)
        return VpnProfile(
            id = profileIdFor(iso),
            name = "$label · WARP + Psiphon",
            protocol = "WARP",
            address = "engage.cloudflareclient.com",
            port = 443,
            transportLabel = "${clean.recipeShortLabel()} · Psiphon",
            source = ProfileSource.Warp(clean),
            addedAt = addedAt,
            subscriptionId = subscriptionId,
            countryCode = iso.lowercase(),
        )
    }

    fun defaultProfiles(
        addedAt: Long,
        subscriptionId: String = SUBSCRIPTION_ID,
        settings: WarpProfile = WarpRuntime.settings.value,
    ): List<VpnProfile> = buildList {
        add(toDirectProfile(settings, addedAt, subscriptionId))
        CHAIN_COUNTRIES.forEach { (iso, _) ->
            add(toChainProfile(iso, settings, addedAt, subscriptionId))
        }
    }
}

interface WarpActions {
    fun isBinaryAvailable(): Boolean

    suspend fun refreshState()

    suspend fun prepareIdentity(renewCert: Boolean = false): Result<WarpIdentityStatus>

    suspend fun forgetIdentity(): Result<Unit>

    suspend fun forgetPathMemory(): Result<Int>

    fun updateSettings(transform: (WarpProfile) -> WarpProfile)
}

val LocalWarpActions = compositionLocalOf<WarpActions?> { null }
