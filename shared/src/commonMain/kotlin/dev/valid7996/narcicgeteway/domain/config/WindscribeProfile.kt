package dev.valid7996.narcicgeteway.domain.config

import kotlinx.serialization.Serializable

/**
 * Transport protocols supported by the Windscribe engine using Narcic's built-in
 * Xray (WireGuard / AmneziaWG) and sing-box (OpenVPN TCP/UDP) cores across Android and Desktop.
 */
@Serializable
enum class WindscribeProtocol(val wireCode: String, val displayLabel: String) {
    AUTO("auto", "Auto (WG → TCP → UDP)"),
    WIREGUARD("wg", "WireGuard"),
    AMNEZIA_WG("awg", "AmneziaWG"),
    OPENVPN_TCP("tcp", "OpenVPN TCP"),
    OPENVPN_UDP("udp", "OpenVPN UDP"),
}

/**
 * Windscribe VPN location/node profile stored inside Narcic's profile repository
 * and rendered inside the Windscribe section of the Engines tab.
 */
@Serializable
data class WindscribeProfile(
    val serverId: String,
    val dcId: String = "",
    val locationId: String = "",
    val countryCode: String,
    val cityName: String,
    val nick: String = "",
    val hostname: String = "",
    val ip: String = "",
    val ip2: String = "",
    val ip3: String = "",
    val wgPublicKey: String = "",
    val ovpnX509: String = "",
    val load: Int? = null,
    val weight: Int = 0,
    val wgPort: Int = DEFAULT_WG_PORT,
    val ovpnTcpPort: Int = DEFAULT_OVPN_PORT,
    val ovpnUdpPort: Int = DEFAULT_OVPN_PORT,
    val premiumOnly: Boolean = false,
    val protocolOverride: WindscribeProtocol? = null,
) {
    fun primaryEndpointIp(protocol: WindscribeProtocol): String = when (protocol) {
        WindscribeProtocol.WIREGUARD, WindscribeProtocol.AMNEZIA_WG -> ip3.ifBlank { ip2 }.ifBlank { ip }
        WindscribeProtocol.OPENVPN_TCP, WindscribeProtocol.OPENVPN_UDP -> ip2.ifBlank { ip }.ifBlank { ip3 }
        WindscribeProtocol.AUTO -> ip3.ifBlank { ip2 }.ifBlank { ip }
    }.trim()

    fun resolvedProtocol(globalProtocol: WindscribeProtocol): WindscribeProtocol {
        val candidate = protocolOverride ?: globalProtocol
        return when (candidate) {
            WindscribeProtocol.AUTO -> {
                if (canRunWireGuard()) WindscribeProtocol.WIREGUARD else WindscribeProtocol.OPENVPN_TCP
            }
            WindscribeProtocol.WIREGUARD -> if (canRunWireGuard()) candidate else WindscribeProtocol.OPENVPN_TCP
            WindscribeProtocol.AMNEZIA_WG -> if (canRunWireGuard()) candidate else WindscribeProtocol.OPENVPN_TCP
            WindscribeProtocol.OPENVPN_TCP, WindscribeProtocol.OPENVPN_UDP -> candidate
        }
    }

    fun canRunWireGuard(): Boolean = ip3.isNotBlank() && wgPublicKey.isNotBlank()

    fun canRunOpenVpn(): Boolean = (ip2.isNotBlank() || ip.isNotBlank()) && ovpnX509.isNotBlank()

    companion object {
        const val DEFAULT_WG_PORT = 443
        const val DEFAULT_OVPN_PORT = 443
    }
}
