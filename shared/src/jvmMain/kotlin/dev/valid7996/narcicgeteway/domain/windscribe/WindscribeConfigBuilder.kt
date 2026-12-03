package dev.valid7996.narcicgeteway.domain.windscribe

import dev.valid7996.narcicgeteway.domain.config.AwgConfig
import dev.valid7996.narcicgeteway.domain.config.OvpnConfig
import dev.valid7996.narcicgeteway.domain.config.Protocol
import dev.valid7996.narcicgeteway.domain.config.ServerConfig
import dev.valid7996.narcicgeteway.domain.config.WindscribeProfile
import dev.valid7996.narcicgeteway.domain.config.WindscribeProtocol
import dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder

/**
 * Builds canonical Narcic Xray configs for Windscribe sessions (WireGuard, AmneziaWG-obfuscated
 * WireGuard, and sing-box OpenVPN TCP/UDP wrapped in Xray outbounds) across Android & Desktop.
 */
object WindscribeConfigBuilder {
    fun buildWireGuardXrayJson(
        profile: WindscribeProfile,
        wgCreds: WindscribeWireGuardCredentials,
        options: XrayJsonBuilder.BuildOptions,
        useAmneziaObfuscation: Boolean,
        portOverride: Int? = null,
        forSpeedtest: Boolean = false,
    ): String {
        val endpointIp = profile.ip3.ifBlank { profile.ip2 }.ifBlank { profile.ip }.ifBlank { profile.hostname }
        require(endpointIp.isNotBlank() && profile.wgPublicKey.isNotBlank()) {
            "WireGuard endpoint or public key missing for ${profile.cityName}"
        }
        val port = portOverride?.takeIf { it in 1..65535 }
            ?: profile.wgPort.takeIf { it in 1..65535 }
            ?: 443
        val localIp = WindscribeApiClient.deriveWireGuardAddress(
            publicKeyBase64 = wgCreds.publicKey,
            hashedCidr = wgCreds.hashedCidr.first(),
        )
        val serverConfig = ServerConfig(
            protocol = if (useAmneziaObfuscation) Protocol.AMNEZIAWG else Protocol.WIREGUARD,
            remark = "${profile.cityName} · Windscribe",
            address = endpointIp,
            port = port,
            secretKey = wgCreds.privateKey,
            peerPublicKey = profile.wgPublicKey,
            preSharedKey = wgCreds.presharedKey,
            localAddresses = listOf(localIp),
            allowedIps = wgCreds.allowedIps.ifEmpty { listOf("0.0.0.0/0") },
            dnsServers = listOf("10.255.255.1"),
            wireguardMtu = 1280,
            wireguardKeepalive = 25,
            awg = if (useAmneziaObfuscation) AwgConfig.amneziaDefaults(junkPacketCount = 4) else AwgConfig(),
        )
        return XrayJsonBuilder.build(
            server = serverConfig,
            options = options,
            forSpeedtest = forSpeedtest,
        )
    }

    fun buildOpenVpnText(
        template: String,
        profile: WindscribeProfile,
        protocol: WindscribeProtocol,
        username: String,
        password: String,
        targetHost: String,
        targetPort: Int,
    ): String {
        val cleanX509 = profile.ovpnX509.trim()
        require(targetHost.isNotBlank() && cleanX509.isNotBlank()) {
            "OpenVPN host or x509 name missing for ${profile.cityName}"
        }
        require(username.isNotBlank() && password.isNotBlank()) {
            "Windscribe OpenVPN credentials missing"
        }
        val proto = if (protocol == WindscribeProtocol.OPENVPN_UDP) "udp" else "tcp-client"
        var insideBlock: String? = null
        val filtered = template.lineSequence().filter { line ->
            val trimmed = line.trim()
            if (insideBlock != null) {
                if (trimmed == "</$insideBlock>") insideBlock = null
                true
            } else if (trimmed.startsWith('<') && !trimmed.startsWith("</")) {
                insideBlock = trimmed.removeSurrounding("<", ">")
                true
            } else {
                val directive = trimmed.substringBefore(' ').lowercase()
                directive !in setOf("remote", "proto", "verify-x509-name", "auth-user-pass", "explicit-exit-notify")
            }
        }.joinToString("\n")
        return buildString {
            append(filtered)
            append('\n')
            append("proto ").append(proto).append('\n')
            append("remote ").append(targetHost).append(' ').append(targetPort).append(' ').append(proto).append('\n')
            append("remote-cert-tls server\n")
            append("verify-x509-name ").append(cleanX509).append(" name\n")
            append("<auth-user-pass>\n")
            append(username).append('\n')
            append(password).append('\n')
            append("</auth-user-pass>\n")
            append("auth-nocache\n")
        }
    }

    fun buildOpenVpnXrayJson(
        profile: WindscribeProfile,
        ovpnCreds: WindscribeOvpnCredentials,
        protocol: WindscribeProtocol,
        options: XrayJsonBuilder.BuildOptions,
        targetHost: String = profile.primaryEndpointIp(protocol),
        targetPort: Int = if (protocol == WindscribeProtocol.OPENVPN_UDP) profile.ovpnUdpPort else profile.ovpnTcpPort,
        forSpeedtest: Boolean = false,
    ): String {
        val ovpnText = buildOpenVpnText(
            template = ovpnCreds.template,
            profile = profile,
            protocol = protocol,
            username = ovpnCreds.username,
            password = ovpnCreds.password,
            targetHost = targetHost,
            targetPort = targetPort,
        )
        val fragment = OvpnConfig.toSingBoxFragment(
            text = ovpnText,
            name = "${profile.cityName} · Windscribe",
            username = ovpnCreds.username,
            password = ovpnCreds.password,
        )
        return XrayJsonBuilder.buildSingBox(
            fragment = fragment,
            carrier = "${profile.cityName} · Windscribe",
            options = options,
            forSpeedtest = forSpeedtest,
        )
    }
}
