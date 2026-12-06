package dev.valid7996.narcicgeteway.ui.format

import dev.valid7996.narcicgeteway.domain.config.VpnProfile

/**
 * Clean, readable protocol/transport subtitle shared across Connect and Servers cards,
 * replacing cramped all-caps technical strings (e.g. `OPENVPN · TUNNELBEAR:7011`)
 * with balanced display labels such as `TunnelBear · OpenVPN` or `VLESS · Reality`.
 */
fun formatProfileProtocol(profile: VpnProfile): String {
    if (profile.isTunnelBear) return "TunnelBear · OpenVPN"
    if (profile.isUrnetwork) return "URnetwork · WireGuard"
    if (profile.isWindscribe) {
        return profile.transportLabel.trim().ifBlank { "Windscribe · WireGuard" }
    }
    if (profile.isGeph) {
        return profile.transportLabel.trim().ifBlank { "Geph5" }
    }
    if (profile.isWarp) {
        return profile.transportLabel.trim().ifBlank { "Cloudflare WARP" }
    }
    if (profile.isNarcissus) {
        return profile.transportLabel.trim().ifBlank { "Firefox · HTTP/3" }
    }
    if (profile.isArgo) {
        return profile.transportLabel.trim().ifBlank { "Argo VPN · TLS" }
    }

    val rawProto = profile.protocol.trim()
    val prettyProto = when (rawProto.uppercase()) {
        "HYSTERIA", "HYSTERIA2" -> "Hysteria2"
        "SHADOWSOCKS" -> "Shadowsocks"
        "WIREGUARD" -> "WireGuard"
        "AMNEZIAWG" -> "AmneziaWG"
        "OPENVPN" -> "OpenVPN"
        "OPENCONNECT" -> "OpenConnect"
        "IKEV2" -> "IKEv2"
        "PSIPHON" -> "Psiphon"
        "TOR" -> "Tor"
        "MHRV", "MHRV-RELAY" -> "MHRV"
        "MASQUE" -> "MASQUE"
        "SING-BOX" -> "sing-box"
        else -> rawProto.uppercase().ifBlank { "VLESS" }
    }

    val label = profile.transportLabel.trim()
    if (label.isBlank()) return prettyProto

    val parts = label
        .split("·", "/")
        .map { it.trim() }
        .filter { it.isNotBlank() && !it.equals(rawProto, ignoreCase = true) && !it.equals("none", ignoreCase = true) }

    if (parts.isEmpty()) return prettyProto

    val securityPart = parts.firstOrNull {
        it.equals("REALITY", ignoreCase = true) ||
            it.equals("TLS", ignoreCase = true) ||
            it.equals("WARP", ignoreCase = true) ||
            it.equals("OBFS", ignoreCase = true)
    }?.let { token ->
        when {
            token.equals("REALITY", ignoreCase = true) -> "Reality"
            token.equals("TLS", ignoreCase = true) -> "TLS"
            token.equals("WARP", ignoreCase = true) -> "WARP"
            token.equals("OBFS", ignoreCase = true) -> "obfs"
            else -> token
        }
    }

    if (securityPart != null) return "$prettyProto · $securityPart"

    val primarySub = parts.firstOrNull { !it.equals("sing-box", ignoreCase = true) } ?: parts.first()
    val formattedSub = when (primarySub.uppercase()) {
        "WS" -> "WebSocket"
        "GRPC" -> "gRPC"
        "XHTTP" -> "XHTTP"
        "HTTPUPGRADE" -> "HTTPUpgrade"
        "TCP" -> "TCP"
        else -> primarySub
    }
    return if (formattedSub.equals(prettyProto, ignoreCase = true)) {
        prettyProto
    } else {
        "$prettyProto · $formattedSub"
    }
}
