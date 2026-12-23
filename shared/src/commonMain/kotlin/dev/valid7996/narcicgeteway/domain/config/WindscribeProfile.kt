package dev.valid7996.narcicgeteway.domain.config

import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import kotlinx.serialization.Serializable

/**
 * Windscribe transport protocols. Uses Narcic's Xray userspace WireGuard outbound by default
 * (matching Blackdey's WgXrayConfig engine) with optional Iran junk packets.
 */
@Serializable
enum class WindscribeProtocol(val wireCode: String, val displayLabel: String) {
    AUTO("auto", "Auto (WireGuard)"),
    WIREGUARD("wg", "WireGuard"),
    AMNEZIA_WG("awg", "WireGuard + Iran Junk"),
    OPENVPN_TCP("tcp", "WireGuard (443)"),
    OPENVPN_UDP("udp", "WireGuard (UDP)"),
}

/**
 * Anti-censorship handshake presets for Windscribe WireGuard (`Protocol Tweaks`).
 */
@Serializable
enum class WindscribePreset(val id: String, val displayLabel: String) {
    IRAN_JUNK("iran_junk", "J - Iran Junk Packets"),
    NONE("none", "None"),
    ;

    fun localizedLabel(): String = when (this) {
        IRAN_JUNK -> "J - Iran Junk Packets"
        NONE -> trRuntime("None", "بدون", "بدون", "Ninguno", "Нет", "无")
    }
}

/**
 * Windscribe VPN datacenter or imported `.conf` profile stored inside Narcic's profile repository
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
    val ovpnTcpPort: Int = DEFAULT_WG_PORT,
    val ovpnUdpPort: Int = DEFAULT_WG_PORT,
    val premiumOnly: Boolean = false,
    val protocolOverride: WindscribeProtocol? = null,
    val inlinePrivateKey: String = "",
    val inlineAddresses: String = "",
    val inlinePresharedKey: String = "",
    val inlineAllowedIps: String = "",
    val inlineDns: String = "",
    val inlineMtu: Int = DEFAULT_WG_MTU,
    val inlineReserved: String = "",
    val inlineKeepAlive: Int = 0,
    val isManualImport: Boolean = false,
) {
    fun primaryEndpointIp(protocol: WindscribeProtocol = WindscribeProtocol.WIREGUARD): String =
        ip3.ifBlank { hostname }.ifBlank { ip2 }.ifBlank { ip }.trim()

    fun resolvedProtocol(globalProtocol: WindscribeProtocol): WindscribeProtocol =
        protocolOverride ?: globalProtocol

    fun canRunWireGuard(): Boolean =
        wgPublicKey.isNotBlank() && (ip3.isNotBlank() || hostname.isNotBlank() || ip2.isNotBlank() || ip.isNotBlank())

    fun hasInlineWireGuard(): Boolean =
        inlinePrivateKey.isNotBlank() &&
            inlineAddresses.isNotBlank() &&
            wgPublicKey.isNotBlank() &&
            primaryEndpointIp().isNotBlank()

    fun resolvedWgPort(): Int = wgPort.takeIf { it in 1..65535 } ?: DEFAULT_WG_PORT

    companion object {
        const val DEFAULT_WG_PORT = 443
        const val DEFAULT_OVPN_PORT = 443
        const val DEFAULT_WG_MTU = 1280
    }
}
