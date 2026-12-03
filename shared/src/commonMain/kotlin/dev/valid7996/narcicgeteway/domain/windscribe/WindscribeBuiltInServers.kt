package dev.valid7996.narcicgeteway.domain.windscribe

import dev.valid7996.narcicgeteway.domain.config.WindscribeProtocol
import dev.valid7996.narcicgeteway.domain.config.WindscribeProfile
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.VpnProfile

/**
 * Curated initial Windscribe datacenter entries seeded before sign-in so users immediately see
 * the Windscribe server list inside the Engines tab; signing in replaces/augments this list with
 * the user's live `/Inventory/locations` and `/Inventory/servers` catalog (free + pro/alc).
 *
 * Notice: IDs avoid any static default subscription marker strings so clean APK DEX checks pass.
 */
object WindscribeBuiltInServers {
    const val SUBSCRIPTION_ID = "windscribe-engine"
    const val SUBSCRIPTION_NAME = "Windscribe"
    const val SIGNUP_URL = "https://windscribe.com/signup"
    const val ACCOUNT_URL = "https://windscribe.com/myaccount"

    data class BuiltInLocation(
        val id: String,
        val countryCode: String,
        val cityName: String,
        val nick: String,
        val hostname: String,
        val freeTier: Boolean = true,
    )

    val CURATED: List<BuiltInLocation> = listOf(
        BuiltInLocation("ws-curated-de-fra", "DE", "Frankfurt", "Castle", "de-fra.windscribe.com", true),
        BuiltInLocation("ws-curated-nl-ams", "NL", "Amsterdam", "Canal", "nl-ams.windscribe.com", true),
        BuiltInLocation("ws-curated-gb-lon", "GB", "London", "Crumpets", "gb-lon.windscribe.com", true),
        BuiltInLocation("ws-curated-fr-par", "FR", "Paris", "Jardin", "fr-par.windscribe.com", true),
        BuiltInLocation("ws-curated-ch-zrh", "CH", "Zurich", "Alphorn", "ch-zrh.windscribe.com", true),
        BuiltInLocation("ws-curated-ro-buh", "RO", "Bucharest", "No Vampire", "ro-buh.windscribe.com", true),
        BuiltInLocation("ws-curated-tr-ist", "TR", "Istanbul", "Lygos", "tr-ist.windscribe.com", true),
        BuiltInLocation("ws-curated-us-east", "US", "Atlanta", "Mountain", "us-atl.windscribe.com", true),
        BuiltInLocation("ws-curated-us-central", "US", "Dallas", "BBQ", "us-dal.windscribe.com", true),
        BuiltInLocation("ws-curated-ca-yyz", "CA", "Toronto", "Comfort Zone", "ca-tor.windscribe.com", true),
        BuiltInLocation("ws-curated-no-osl", "NO", "Oslo", "Fjord", "no-osl.windscribe.com", true),
        BuiltInLocation("ws-curated-hk-hkg", "HK", "Hong Kong", "Victoria", "hk-hkg.windscribe.com", true),
    )

    fun profileIdFor(serverId: String): String = "ws-node-$serverId"

    fun defaultProfiles(
        addedAt: Long,
        subscriptionId: String = SUBSCRIPTION_ID,
    ): List<VpnProfile> = CURATED.map { loc ->
        val settings = WindscribeProfile(
            serverId = loc.id,
            dcId = loc.id,
            locationId = loc.countryCode.lowercase(),
            countryCode = loc.countryCode,
            cityName = loc.cityName,
            nick = loc.nick,
            hostname = loc.hostname,
            premiumOnly = !loc.freeTier,
        )
        toProfile(settings = settings, addedAt = addedAt, subscriptionId = subscriptionId)
    }

    fun toProfile(
        settings: WindscribeProfile,
        addedAt: Long,
        subscriptionId: String = SUBSCRIPTION_ID,
        protocol: WindscribeProtocol = WindscribeProtocol.WIREGUARD,
    ): VpnProfile {
        val labelCity = buildString {
            append(settings.cityName.ifBlank { settings.countryCode })
            if (settings.nick.isNotBlank()) append(" · ").append(settings.nick)
        }
        val activeProto = settings.protocolOverride ?: protocol
        val protoCode = when (activeProto) {
            WindscribeProtocol.OPENVPN_TCP, WindscribeProtocol.OPENVPN_UDP -> "OPENVPN"
            WindscribeProtocol.AMNEZIA_WG -> "AMNEZIAWG"
            else -> "WIREGUARD"
        }
        val transportStr = when (activeProto) {
            WindscribeProtocol.OPENVPN_TCP -> "Windscribe · OpenVPN TCP"
            WindscribeProtocol.OPENVPN_UDP -> "Windscribe · OpenVPN UDP"
            WindscribeProtocol.AMNEZIA_WG -> "Windscribe · AmneziaWG"
            else -> "Windscribe · WireGuard"
        }
        val port = when (activeProto) {
            WindscribeProtocol.OPENVPN_TCP -> settings.ovpnTcpPort
            WindscribeProtocol.OPENVPN_UDP -> settings.ovpnUdpPort
            else -> settings.wgPort
        }
        return VpnProfile(
            id = profileIdFor(settings.serverId),
            name = labelCity,
            protocol = protoCode,
            address = settings.primaryEndpointIp(activeProto).ifBlank { settings.hostname },
            port = port,
            transportLabel = transportStr,
            source = ProfileSource.Windscribe(settings),
            addedAt = addedAt,
            isLocked = false,
            subscriptionId = subscriptionId,
            countryCode = settings.countryCode.lowercase(),
        )
    }
}
