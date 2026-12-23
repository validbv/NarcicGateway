package dev.valid7996.narcicgeteway.domain.windscribe

import dev.valid7996.narcicgeteway.domain.config.DnsGuard
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.WindscribeProfile
import dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.net.InetAddress

/**
 * Exact Xray JSON builder for Windscribe WireGuard tunnels ported from Blackdey (`WgXrayConfig` +
 * `WgEndpoints`):
 * - Uses Xray userspace `wireguard` outbound (`noKernelTun = true`, `domainStrategy = ForceIPv4`/`ForceIP`)
 * - Optional `wg-junk` `freedom` hop with `noises` (`Jc=4`, `40-70` bytes, `1-3ms` delay) via `dialerProxy`
 * - Resolves non-IP endpoint hostnames upfront so tunnel DNS (`10.255.255.1`) cannot deadlock itself
 * - Routes `dns-query` & tunnel DNS IPs (`10.255.255.1`) through `proxy` **before** private CIDR bypass!
 */
object WindscribeConfigBuilder {
    private val json = Json { prettyPrint = false }

    private val PRIVATE_CIDRS = listOf(
        "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "127.0.0.0/8", "169.254.0.0/16",
        "fc00::/7", "fe80::/10", "::1/128",
    )

    private val DEFAULT_DIRECT_DOMAINS = listOf("1.1.1.1", "9.9.9.9")

    data class TunnelParams(
        val privateKey: String,
        val addresses: List<String>,
        val peerPublicKey: String,
        val presharedKey: String,
        val endpointHost: String,
        val endpointPort: Int,
        val allowedIps: List<String>,
        val dns: List<String>,
        val mtu: Int,
        val reserved: List<Int>,
        val keepAliveSeconds: Int,
    ) {
        val hasIpv6: Boolean get() = addresses.any { ':' in it }
        val formattedEndpoint: String
            get() = if (':' in endpointHost && !endpointHost.startsWith("[")) {
                "[$endpointHost]:$endpointPort"
            } else {
                "$endpointHost:$endpointPort"
            }
    }

    /**
     * Resolves a Windscribe datacenter or manual `.conf` profile into concrete [TunnelParams],
     * resolving any non-literal endpoint host before Xray starts to prevent DNS-through-tunnel deadlock.
     */
    fun resolveParams(
        profile: WindscribeProfile,
        wgCreds: WindscribeWireGuardCredentials?,
        derivedAddress: String? = null,
        dnsOverride: String? = null,
        portOverride: Int? = null,
    ): TunnelParams {
        val priv: String
        val addresses: List<String>
        val psk: String
        val allowed: List<String>
        val rawDns: List<String>
        val mtu: Int
        val keepAlive: Int
        val reserved: List<Int>

        if (profile.hasInlineWireGuard()) {
            priv = profile.inlinePrivateKey
            addresses = profile.inlineAddresses.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            psk = profile.inlinePresharedKey
            allowed = profile.inlineAllowedIps.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                .ifEmpty { listOf("0.0.0.0/0", "::/0") }
            rawDns = profile.inlineDns.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            mtu = profile.inlineMtu.coerceIn(576, 1500)
            keepAlive = profile.inlineKeepAlive
            reserved = parseReservedList(profile.inlineReserved)
        } else {
            val creds = wgCreds ?: error("WireGuard credentials missing")
            priv = creds.privateKey
            val addr = derivedAddress ?: WindscribeApiClient.deriveWireGuardAddress(
                publicKeyBase64 = creds.publicKey,
                hashedCidr = creds.hashedCidr.firstOrNull() ?: error("HashedCIDR missing"),
            )
            addresses = addr.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map {
                if ('/' in it) it else "$it/32"
            }
            psk = creds.presharedKey
            allowed = creds.allowedIps.ifEmpty { listOf("0.0.0.0/0") }
            rawDns = (dnsOverride ?: WindscribeApiClient.DEFAULT_DNS)
                .split(',').map { it.trim() }.filter { it.isNotEmpty() }
            mtu = WindscribeProfile.DEFAULT_WG_MTU
            keepAlive = 0
            reserved = emptyList()
        }

        val rawHost = profile.primaryEndpointIp().ifBlank { profile.hostname }.trim()
        require(rawHost.isNotBlank() && profile.wgPublicKey.isNotBlank()) {
            "WireGuard endpoint or public key missing for ${profile.cityName}"
        }
        val resolvedHost = resolveHostIfNeeded(rawHost)
        val port = portOverride?.takeIf { it in 1..65535 } ?: profile.resolvedWgPort()

        return TunnelParams(
            privateKey = priv,
            addresses = addresses,
            peerPublicKey = profile.wgPublicKey,
            presharedKey = psk,
            endpointHost = resolvedHost,
            endpointPort = port,
            allowedIps = allowed,
            dns = rawDns,
            mtu = mtu,
            reserved = reserved,
            keepAliveSeconds = keepAlive,
        )
    }

    /** Full runtime Xray config used for connecting Windscribe on Android & Desktop. */
    fun buildWireGuardXrayJson(
        params: TunnelParams,
        socksPort: Int = LocalPorts.XRAY_SOCKS,
        options: XrayJsonBuilder.BuildOptions = XrayJsonBuilder.BuildOptions(),
        useJunkPackets: Boolean = false,
    ): String = buildConfig(
        params = params,
        socksPort = socksPort,
        options = options,
        useJunkPackets = useJunkPackets,
        probeOnly = false,
    )

    /** Dedicated ephemeral probe Xray config (`WgProbe`: loopback SOCKS, udp=false, error log). */
    fun buildProbeXrayJson(
        params: TunnelParams,
        probeSocksPort: Int,
        useJunkPackets: Boolean = false,
    ): String = buildConfig(
        params = params,
        socksPort = probeSocksPort,
        options = XrayJsonBuilder.BuildOptions(logLevel = "error", bypassLan = true, bypassIran = false),
        useJunkPackets = useJunkPackets,
        probeOnly = true,
    )

    private fun buildConfig(
        params: TunnelParams,
        socksPort: Int,
        options: XrayJsonBuilder.BuildOptions,
        useJunkPackets: Boolean,
        probeOnly: Boolean,
    ): String {
        val v6 = params.hasIpv6
        val dnsIps = params.dns.filter { XrayJsonBuilder.isIpLiteral(it) }.ifEmpty { DEFAULT_DIRECT_DOMAINS }

        val config = buildJsonObject {
            putJsonObject("log") {
                put("loglevel", if (probeOnly) "error" else options.logLevel)
                if (!probeOnly && options.logLevel != "debug" && options.logLevel != "info") {
                    put("access", "none")
                }
            }

            putJsonObject("dns") {
                put("tag", "dns-query")
                putJsonArray("servers") { dnsIps.forEach { add(it) } }
                put("queryStrategy", if (v6) "UseIP" else "UseIPv4")
            }

            putJsonArray("inbounds") {
                addJsonObject {
                    put("tag", "socks-in")
                    put("listen", "127.0.0.1")
                    put("port", socksPort)
                    put("protocol", "socks")
                    putJsonObject("settings") {
                        put("auth", "noauth")
                        put("udp", !probeOnly)
                        if (!probeOnly) put("userLevel", 8)
                        put("ip", "127.0.0.1")
                    }
                    putJsonObject("sniffing") {
                        put("enabled", true)
                        putJsonArray("destOverride") {
                            add("http"); add("tls"); add("quic")
                        }
                        put("routeOnly", true)
                    }
                }
                if (!probeOnly && options.appendHttpProxy) {
                    addJsonObject {
                        put("tag", "http-in")
                        put("listen", "127.0.0.1")
                        put("port", socksPort + 1)
                        put("protocol", "http")
                        putJsonObject("settings") { put("userLevel", 8) }
                    }
                }
                if (!probeOnly) {
                    options.lan?.takeIf {
                        (!it.auth || (it.username.isNotBlank() && it.password.isNotBlank())) &&
                            it.port in 1..65534 && !LocalPorts.isInternal(it.port) && !LocalPorts.isInternal(it.port + 1)
                    }?.let { lan ->
                        addJsonObject {
                            put("tag", "socks-lan")
                            put("listen", "0.0.0.0")
                            put("port", lan.port)
                            put("protocol", "socks")
                            putJsonObject("settings") {
                                if (lan.auth) {
                                    put("auth", "password")
                                    putJsonArray("accounts") {
                                        addJsonObject {
                                            put("user", lan.username)
                                            put("pass", lan.password)
                                        }
                                    }
                                } else {
                                    put("auth", "noauth")
                                }
                                put("udp", lan.udp)
                                put("userLevel", 8)
                            }
                            putJsonObject("sniffing") {
                                put("enabled", true)
                                putJsonArray("destOverride") { add("http"); add("tls"); add("quic") }
                                put("routeOnly", options.routeOnly)
                            }
                        }
                        if (options.appendHttpProxy) {
                            addJsonObject {
                                put("tag", "http-lan")
                                put("listen", "0.0.0.0")
                                put("port", lan.port + 1)
                                put("protocol", "http")
                                putJsonObject("settings") {
                                    if (lan.auth) {
                                        putJsonArray("accounts") {
                                            addJsonObject {
                                                put("user", lan.username)
                                                put("pass", lan.password)
                                            }
                                        }
                                    }
                                    put("userLevel", 8)
                                }
                            }
                        }
                    }
                }
            }

            putJsonArray("outbounds") {
                addJsonObject {
                    put("tag", "proxy")
                    put("protocol", "wireguard")
                    putJsonObject("settings") {
                        put("secretKey", params.privateKey)
                        putJsonArray("address") { params.addresses.forEach { add(it) } }
                        putJsonArray("peers") {
                            addJsonObject {
                                put("publicKey", params.peerPublicKey)
                                put("endpoint", params.formattedEndpoint)
                                putJsonArray("allowedIPs") { params.allowedIps.forEach { add(it) } }
                                if (params.presharedKey.isNotBlank()) put("preSharedKey", params.presharedKey)
                                if (params.keepAliveSeconds > 0) put("keepAlive", params.keepAliveSeconds)
                            }
                        }
                        put("mtu", params.mtu)
                        put("noKernelTun", true)
                        put("domainStrategy", if (v6) "ForceIP" else "ForceIPv4")
                        if (params.reserved.size == 3) {
                            putJsonArray("reserved") { params.reserved.forEach { add(it) } }
                        }
                    }
                    if (useJunkPackets) {
                        putJsonObject("streamSettings") {
                            putJsonObject("sockopt") {
                                put("dialerProxy", "wg-junk")
                            }
                        }
                    }
                }
                if (useJunkPackets) {
                    add(iranJunkOutbound("wg-junk"))
                }
                addJsonObject {
                    put("tag", "direct")
                    put("protocol", "freedom")
                    putJsonObject("settings") { put("domainStrategy", "AsIs") }
                }
                addJsonObject {
                    put("tag", "block")
                    put("protocol", "blackhole")
                    putJsonObject("settings") {}
                }
                addJsonObject {
                    put("tag", "dns-out")
                    put("protocol", "dns")
                    putJsonObject("settings") {}
                }
            }

            putJsonObject("routing") {
                put("domainStrategy", "IPIfNonMatch")
                putJsonArray("rules") {
                    if (!probeOnly && options.tunTraffic && !options.carrier) {
                        XrayJsonBuilder.tunNoiseRules("socks-in").forEach { add(it) }
                    }
                    add(rule {
                        putJsonArray("inboundTag") { add("socks-in") }
                        put("port", "53")
                        put("outboundTag", "dns-out")
                    })
                    // Tunnel DNS (e.g. 10.255.255.1) MUST match proxy BEFORE PRIVATE_CIDRS -> direct!
                    add(rule {
                        putJsonArray("inboundTag") { add("dns-query") }
                        put("outboundTag", "proxy")
                    })
                    add(rule {
                        putJsonArray("ip") { dnsIps.forEach { add(it) } }
                        put("outboundTag", "proxy")
                    })

                    if (!probeOnly) {
                        val directDomains = options.customDirectRules
                            .map { it.trim().trimStart('.').lowercase() }
                            .filter { it.isNotEmpty() && !it.contains(':') && !it.startsWith("geosite:") }
                            .distinct().take(500)
                        if (directDomains.isNotEmpty()) {
                            add(rule {
                                putJsonArray("domain") {
                                    directDomains.forEach { add(if (it.contains('.')) "domain:$it" else it) }
                                }
                                put("outboundTag", "direct")
                            })
                        }
                        if (options.bypassIran && options.geoAssetsAvailable) {
                            add(rule {
                                putJsonArray("domain") { add("geosite:category-ir") }
                                put("outboundTag", "direct")
                            })
                            add(rule {
                                putJsonArray("ip") { add("geoip:ir") }
                                put("outboundTag", "direct")
                            })
                        }
                        if (options.blockAds && options.geoAssetsAvailable) {
                            add(rule {
                                putJsonArray("domain") { add("geosite:category-ads-all") }
                                put("outboundTag", "block")
                            })
                        }
                    }

                    if (probeOnly || options.bypassLan) {
                        add(rule {
                            putJsonArray("ip") { PRIVATE_CIDRS.forEach { add(it) } }
                            put("outboundTag", "direct")
                        })
                    }
                    if (!v6) {
                        add(rule {
                            putJsonArray("ip") { add("::/0") }
                            put("outboundTag", "block")
                        })
                    }
                    add(rule {
                        put("network", "tcp,udp")
                        put("outboundTag", "proxy")
                    })
                }
            }

            if (!probeOnly) {
                putJsonObject("policy") {
                    putJsonObject("levels") {
                        putJsonObject("8") {
                            put("connIdle", 300)
                            put("downlinkOnly", 1)
                            put("handshake", 4)
                            put("uplinkOnly", 1)
                            put("statsUserUplink", false)
                            put("statsUserDownlink", false)
                        }
                    }
                    putJsonObject("system") {
                        put("statsOutboundUplink", true)
                        put("statsOutboundDownlink", true)
                    }
                }
                putJsonObject("stats") {}
            }
        }
        return json.encodeToString(JsonObject.serializer(), config)
    }

    /** Exact Blackdey "J - Iran Junk Packets" hop (`Jc=4, Jmin=40, Jmax=70, delay=1-3`). */
    private fun iranJunkOutbound(tag: String): JsonObject = buildJsonObject {
        put("tag", tag)
        put("protocol", "freedom")
        putJsonObject("settings") {
            put("domainStrategy", "UseIPv4")
            putJsonArray("noises") {
                repeat(4) {
                    addJsonObject {
                        put("type", "rand")
                        put("packet", "40-70")
                        put("delay", "1-3")
                    }
                }
            }
        }
    }

    private inline fun rule(block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): JsonObject =
        buildJsonObject {
            put("type", "field")
            block()
        }

    private fun resolveHostIfNeeded(host: String): String {
        val bare = host.removeSurrounding("[", "]")
        if (XrayJsonBuilder.isIpLiteral(bare)) return bare
        val systemIp = runCatching {
            DnsGuard.clean(InetAddress.getAllByName(bare).mapNotNull { it.hostAddress }).firstOrNull()
        }.getOrNull()
        if (!systemIp.isNullOrBlank()) return systemIp
        val dohIp = runCatching {
            kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                DnsGuard.lookup(bare)
            }
        }.getOrNull()
        return dohIp?.takeIf { it.isNotBlank() } ?: bare
    }

    private fun parseReservedList(raw: String): List<Int> {
        val clean = raw.trim()
        if (clean.isEmpty()) return emptyList()
        val parts = clean.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size == 3 && parts.all { it.toIntOrNull()?.let { n -> n in 0..255 } == true }) {
            return parts.map { it.toInt() }
        }
        return emptyList()
    }
}
