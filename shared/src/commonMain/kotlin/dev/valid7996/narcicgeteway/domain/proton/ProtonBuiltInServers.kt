package dev.valid7996.narcicgeteway.domain.proton

import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.Protocol
import dev.valid7996.narcicgeteway.domain.config.VpnProfile

/**
 * Built-in helpers and WireGuard `.conf` importer for Proton VPN (`proton-engine`).
 */
object ProtonBuiltInServers {
    const val SUBSCRIPTION_ID = "proton-engine"
    const val SUBSCRIPTION_NAME = "Proton VPN"
    const val DEVICE_NAME = "NarcicGetway"
    const val SIGN_IN_URL = "https://account.protonvpn.com/downloads#wireguard-configuration"
    const val OPENVPN_URL = "https://account.protonvpn.com/downloads#openvpn-configuration"
    const val SIGN_UP_URL = "https://account.protonvpn.com/signup?from=mobile"

    fun isProtonHost(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return h == "proton.me" || h.endsWith(".proton.me") ||
            h == "protonvpn.com" || h.endsWith(".protonvpn.com")
    }

    fun profileIdFor(entryIp: String, logicalName: String = ""): String {
        val cleanIp = entryIp.trim().replace(':', '_').replace('.', '-')
        return if (cleanIp.isNotBlank()) "proton-$cleanIp"
        else "proton-${logicalName.lowercase().replace(Regex("[^a-z0-9]"), "-")}"
    }

    fun isProtonProfile(profile: VpnProfile): Boolean =
        profile.source is ProfileSource.Proton || profile.subscriptionId == SUBSCRIPTION_ID

    /** Captured Proton OpenVPN profiles live under the Proton subscription as sing-box profiles. */
    fun isProtonOpenVpnProfile(profile: VpnProfile): Boolean =
        profile.subscriptionId == SUBSCRIPTION_ID && profile.isOpenVpn

    fun openVpnProfileId(host: String, port: Int, network: String, name: String): String {
        val slug = listOf(host, port.toString(), network, name).joinToString("-")
            .lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        return "proton-ovpn-$slug"
    }

    /** Server/country name for a captured Proton .ovpn, from the file name or first remote host. */
    fun openVpnName(fileName: String?, ovpnText: String): String {
        val fromFile = fileName?.trim()?.substringAfterLast('/')
            ?.let { dev.valid7996.narcicgeteway.domain.config.OvpnConfig.stripOvpnExtension(it) }
            ?.replace('_', ' ')?.trim()
        if (!fromFile.isNullOrBlank()) return fromFile
        val info = runCatching { dev.valid7996.narcicgeteway.domain.config.OvpnConfig.inspect(ovpnText) }.getOrNull()
        return info?.name?.takeIf { it.isNotBlank() } ?: "Proton OpenVPN"
    }

    fun openVpnCountryCode(name: String, host: String): String {
        val fromName = inferCountryCode(name)
        if (fromName.isNotBlank()) return fromName
        val m = Regex("^([a-z]{2})[-.]").find(host.trim().lowercase())
        return m?.groupValues?.getOrNull(1)?.uppercase().orEmpty()
    }

    fun toProfile(
        settings: ProtonProfile,
        addedAt: Long,
        subscriptionId: String = SUBSCRIPTION_ID,
        existing: VpnProfile? = null,
    ): VpnProfile {
        val transportTag = buildString {
            append("Stealth · WG")
            if (!settings.entryIpv6.isNullOrBlank()) append(" · IPv6")
        }
        return VpnProfile(
            id = existing?.id ?: profileIdFor(settings.entryIp, settings.logicalName),
            name = settings.logicalName.ifBlank { "Proton ${settings.entryIp}" },
            protocol = Protocol.WIREGUARD.name,
            address = settings.entryIp,
            port = settings.wgPort,
            transportLabel = transportTag,
            source = ProfileSource.Proton(settings),
            addedAt = existing?.addedAt ?: addedAt,
            lastPingMs = existing?.lastPingMs,
            bytesDown = existing?.bytesDown ?: 0L,
            bytesUp = existing?.bytesUp ?: 0L,
            subscriptionId = subscriptionId,
            countryCode = settings.countryCode.ifBlank { null } ?: existing?.countryCode,
        )
    }

    /** Parses a WireGuard `.conf` downloaded from Proton VPN's dashboard into [ProtonProfile]. */
    fun parseWireGuardConf(confText: String, fallbackName: String? = null): ProtonProfile? {
        var section = ""
        var privateKey = ""
        var localAddr = "10.2.0.2/32"
        var dns = "10.2.0.1"
        var publicKey = ""
        var endpoint = ""
        var parsedCommentName: String? = null

        for (rawLine in confText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#")) {
                val comment = line.removePrefix("#").trim()
                if (section == "peer" && comment.isNotBlank() && !comment.startsWith("Key for", ignoreCase = true)) {
                    parsedCommentName = comment
                }
                continue
            }
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.substring(1, line.length - 1).trim().lowercase()
                continue
            }
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val k = line.substring(0, eq).trim().lowercase()
            val v = line.substring(eq + 1).trim()
            when (section to k) {
                "interface" to "privatekey" -> privateKey = v
                "interface" to "address" -> localAddr = v.split(',').firstOrNull()?.trim().orEmpty().ifBlank { localAddr }
                "interface" to "dns" -> dns = v.split(',').firstOrNull()?.trim().orEmpty().ifBlank { dns }
                "peer" to "publickey" -> publicKey = v
                "peer" to "endpoint" -> endpoint = v
            }
        }
        if (privateKey.isBlank() || publicKey.isBlank() || endpoint.isBlank()) return null
        val (host, port) = splitEndpoint(endpoint) ?: return null
        val name = (parsedCommentName ?: fallbackName?.removeSuffix(".conf"))
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "Proton $host"
        val cc = inferCountryCode(name)
        return ProtonProfile(
            logicalName = name,
            countryCode = cc,
            entryIp = host,
            wgPublicKey = publicKey,
            privateKey = privateKey,
            localAddress = localAddr,
            dns = dns,
            wgPort = port,
        )
    }

    private fun splitEndpoint(endpoint: String): Pair<String, Int>? {
        val e = endpoint.trim()
        if (e.startsWith("[")) {
            val close = e.indexOf(']')
            if (close < 0) return null
            val port = e.substring(close + 1).removePrefix(":").toIntOrNull() ?: 51820
            return e.substring(1, close) to port
        }
        val sep = e.lastIndexOf(':')
        return if (sep > 0) {
            e.substring(0, sep) to (e.substring(sep + 1).toIntOrNull() ?: 51820)
        } else {
            e to 51820
        }
    }

    private fun inferCountryCode(name: String): String {
        val m = Regex("^(?:[A-Za-z]+\\s+)?([A-Z]{2})(?=[-#\\s]|$)").find(name.trim().uppercase())
        return m?.groupValues?.getOrNull(1).orEmpty()
    }
}
