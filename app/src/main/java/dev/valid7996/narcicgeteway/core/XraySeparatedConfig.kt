package dev.valid7996.narcicgeteway.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.SecureRandom

/**
 * Rewrites a Narcic Xray config for the standalone patterniha core.
 *
 * The patterniha core has no Cluvex `singbox` outbound. Every such outbound
 * becomes a loopback SOCKS outbound to [SingBoxBridge]; all sing-box
 * fragments in one Xray config are merged into one libbox instance with
 * namespaced tags and one SOCKS inbound per original outbound. A
 * `dialerProxy` on a singbox outbound is preserved by exposing that Xray
 * outbound through a loopback SOCKS inbound and giving the sing-box leaves a
 * `detour` to it, so chains and fragment carriers keep their order.
 *
 * Everything else, including raw-JSON core options, is passed through
 * unchanged, with two deliberate exceptions: a raw `api` section is dropped
 * and a raw `metrics` section is replaced, because both would open an
 * unauthenticated loopback listener (metrics also serves pprof). Instead
 * metrics runs tag-only (no TCP listener) behind a per-session
 * authenticated loopback SOCKS inbound routed only to the metrics
 * outbound; traffic statistics and autoselect status/pin/kick go through
 * it. Bridge/carrier/probe SOCKS hops likewise use random per-session
 * credentials, so other local apps cannot use them.
 */
internal object XraySeparatedConfig {
    private val json = Json { ignoreUnknownKeys = true }

    data class SingBoxPlan(
        val configJson: String,
        val bridgePorts: Map<String, Int>,
    )

    data class Prepared(
        val configJson: String,
        /** Authenticated loopback SOCKS inbound routed only to metrics. */
        val metricsSocksPort: Int,
        val metricsUser: String,
        val metricsPass: String,
        val socksPort: Int?,
        /** Credentials of the probe SOCKS inbound, when one was added. */
        val socksUser: String? = null,
        val socksPass: String? = null,
        val singBox: SingBoxPlan?,
    )

    fun prepare(
        configJson: String,
        allocatePort: () -> Int,
        ensureSocksPort: Int? = null,
        newSecret: () -> String = { randomSecret() },
    ): Prepared {
        val root = json.parseToJsonElement(configJson).jsonObject
        val outbounds = root["outbounds"]?.jsonArray?.map { it.jsonObject }.orEmpty()
        val singBoxOutbounds = outbounds.filter { protocol(it) == "singbox" }
        val existingInbounds = root["inbounds"]?.jsonArray?.map { it.jsonObject }.orEmpty()
        val usedTags = (outbounds + existingInbounds).mapNotNull { tag(it) }.toMutableSet()
        (root["api"] as? JsonObject)?.let { tag(it)?.let(usedTags::add) }
        (root["metrics"] as? JsonObject)?.let { tag(it)?.let(usedTags::add) }
        fun uniqueTag(base: String): String {
            var candidate = base
            var suffix = 2
            while (!usedTags.add(candidate)) candidate = "$base-${suffix++}"
            return candidate
        }

        val bridgePorts = LinkedHashMap<String, Int>()
        val carrierPorts = LinkedHashMap<String, Int>()
        val bridgeAuth = LinkedHashMap<String, Pair<String, String>>()
        val carrierAuth = LinkedHashMap<String, Pair<String, String>>()
        singBoxOutbounds.forEachIndexed { index, outbound ->
            val tag = tag(outbound) ?: "singbox-$index"
            bridgePorts[tag] = allocatePort()
            bridgeAuth[tag] = "narcic-bridge" to newSecret()
            if (dialerProxy(outbound) != null) {
                carrierPorts[tag] = allocatePort()
                carrierAuth[tag] = "narcic-carrier" to newSecret()
            }
        }

        val singBoxPlan = if (singBoxOutbounds.isEmpty()) {
            null
        } else {
            SingBoxPlan(
                configJson = mergedSingBoxConfig(
                    singBoxOutbounds, bridgePorts, carrierPorts, bridgeAuth, carrierAuth,
                ),
                bridgePorts = bridgePorts,
            )
        }

        val rewrittenOutbounds = outbounds.map { outbound ->
            if (protocol(outbound) != "singbox") {
                outbound
            } else {
                val tag = tag(outbound) ?: bridgePorts.keys.first { bridgePorts[it] != null }
                socksOutbound(outbound, tag, bridgePorts.getValue(tag), bridgeAuth.getValue(tag))
            }
        }

        val inbounds = existingInbounds.toMutableList()
        val internalRules = mutableListOf<JsonObject>()
        singBoxOutbounds.forEach { outbound ->
            val tag = tag(outbound) ?: return@forEach
            val carrierPort = carrierPorts[tag] ?: return@forEach
            val dialer = dialerProxy(outbound) ?: return@forEach
            val inboundTag = uniqueTag("narcic-singbox-carrier-$tag")
            inbounds += socksInbound(inboundTag, carrierPort, carrierAuth.getValue(tag))
            internalRules += JsonObject(
                mapOf(
                    "type" to JsonPrimitive("field"),
                    "inboundTag" to JsonArray(listOf(JsonPrimitive(inboundTag))),
                    "outboundTag" to JsonPrimitive(dialer),
                ),
            )
        }

        var socksPort = findSocksPort(inbounds)
        var socksUser: String? = null
        var socksPass: String? = null
        if (ensureSocksPort != null && socksPort == null) {
            socksUser = "narcic-probe"
            socksPass = newSecret()
            inbounds += socksInbound(
                uniqueTag("socks-in"), ensureSocksPort, socksUser to socksPass,
            )
            socksPort = ensureSocksPort
        }

        // Metrics without a listener: tag-only metrics registers an
        // outbound handler; the only way in is this authenticated SOCKS
        // inbound, routed exclusively to that outbound. No API listener
        // and no pprof port exist in the separated process.
        val metricsTag = uniqueTag("narcic-metrics")
        val metricsInboundTag = uniqueTag("narcic-metrics-in")
        val metricsSocksPort = allocatePort()
        val metricsUser = "narcic-metrics"
        val metricsPass = newSecret()
        inbounds += socksInbound(metricsInboundTag, metricsSocksPort, metricsUser to metricsPass)
        internalRules.add(
            0,
            JsonObject(
                mapOf(
                    "type" to JsonPrimitive("field"),
                    "inboundTag" to JsonArray(listOf(JsonPrimitive(metricsInboundTag))),
                    "outboundTag" to JsonPrimitive(metricsTag),
                ),
            ),
        )

        val rewritten = JsonObject(
            root.toMutableMap().apply {
                put("outbounds", JsonArray(rewrittenOutbounds))
                put("inbounds", JsonArray(inbounds))
                // A raw api/metrics section would open an unauthenticated
                // loopback listener (metrics with pprof); never keep it.
                remove("api")
                put("metrics", JsonObject(mapOf("tag" to JsonPrimitive(metricsTag))))
                put("stats", root["stats"] as? JsonObject ?: JsonObject(emptyMap()))
                put("policy", statsPolicy(root["policy"] as? JsonObject))
                val routing = root["routing"] as? JsonObject ?: JsonObject(emptyMap())
                val rules = routing["rules"]?.jsonArray?.toList().orEmpty()
                put(
                    "routing",
                    JsonObject(
                        routing.toMutableMap().apply {
                            put("rules", JsonArray(internalRules + rules))
                        },
                    ),
                )
            },
        )
        return Prepared(
            configJson = rewritten.toString(),
            metricsSocksPort = metricsSocksPort,
            metricsUser = metricsUser,
            metricsPass = metricsPass,
            socksPort = socksPort,
            socksUser = socksUser,
            socksPass = socksPass,
            singBox = singBoxPlan,
        )
    }

    private fun randomSecret(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun mergedSingBoxConfig(
        singBoxOutbounds: List<JsonObject>,
        bridgePorts: Map<String, Int>,
        carrierPorts: Map<String, Int>,
        bridgeAuth: Map<String, Pair<String, String>>,
        carrierAuth: Map<String, Pair<String, String>>,
    ): String {
        val mergedInbounds = mutableListOf<JsonElement>()
        val mergedOutbounds = mutableListOf<JsonElement>()
        val mergedEndpoints = mutableListOf<JsonElement>()
        val mergedDnsServers = mutableListOf<JsonElement>()
        val mergedDnsRules = mutableListOf<JsonElement>()
        val mergedRouteRules = mutableListOf<JsonElement>()
        var firstDns: JsonObject? = null
        var firstRoute: JsonObject? = null
        var firstLog: JsonElement? = null
        var firstExperimental: JsonObject? = null
        var firstFinal: String? = null

        singBoxOutbounds.forEachIndexed { index, outbound ->
            val outboundTag = tag(outbound) ?: "singbox-$index"
            val settings = outbound["settings"]?.jsonObject
                ?: throw IllegalArgumentException("singbox outbound $outboundTag has no settings")
            val config = settings["config"]?.jsonObject
                ?: throw IllegalArgumentException("singbox outbound $outboundTag has no embedded config")
            val prefix = "narcic-sb$index-"
            val carrierPort = carrierPorts[outboundTag]
            val carrierTag = prefix + "xray-carrier"

            val rawOutbounds = config["outbounds"]?.jsonArray?.map { it.jsonObject }.orEmpty()
            val rawEndpoints = config["endpoints"]?.jsonArray?.map { it.jsonObject }.orEmpty()
            val rawDns = config["dns"] as? JsonObject
            val rawDnsServers = rawDns?.get("servers")?.jsonArray?.map { it.jsonObject }.orEmpty()
            val tags = LinkedHashSet<String>()
            (rawOutbounds + rawEndpoints).forEachIndexed { itemIndex, item ->
                tags += tag(item) ?: defaultSingBoxTag(item, itemIndex)
            }
            rawDnsServers.forEachIndexed { itemIndex, item ->
                tags += tag(item) ?: "dns-$itemIndex"
            }

            fun namespaced(element: JsonElement): JsonElement = namespace(element, prefix, tags)

            val outbounds = rawOutbounds.mapIndexed { itemIndex, item ->
                val withTag = ensureTag(item, defaultSingBoxTag(item, itemIndex))
                val renamed = namespaced(withTag).jsonObject
                if (carrierPort != null && isSingBoxLeaf(renamed) && renamed["detour"] == null) {
                    JsonObject(renamed + ("detour" to JsonPrimitive(carrierTag)))
                } else {
                    renamed
                }
            }
            val endpoints = rawEndpoints.mapIndexed { itemIndex, item ->
                val withTag = ensureTag(item, defaultSingBoxTag(item, itemIndex))
                val renamed = namespaced(withTag).jsonObject
                if (carrierPort != null && renamed["detour"] == null) {
                    JsonObject(renamed + ("detour" to JsonPrimitive(carrierTag)))
                } else {
                    renamed
                }
            }
            mergedOutbounds += outbounds
            mergedEndpoints += endpoints
            if (carrierPort != null) {
                mergedOutbounds += JsonObject(
                    mapOf(
                        "type" to JsonPrimitive("socks"),
                        "tag" to JsonPrimitive(carrierTag),
                        "server" to JsonPrimitive("127.0.0.1"),
                        "server_port" to JsonPrimitive(carrierPort),
                        "version" to JsonPrimitive("5"),
                        "username" to JsonPrimitive(carrierAuth.getValue(outboundTag).first),
                        "password" to JsonPrimitive(carrierAuth.getValue(outboundTag).second),
                    ),
                )
            }

            val dnsServers = rawDnsServers.mapIndexed { itemIndex, item ->
                namespaced(ensureTag(item, "dns-$itemIndex"))
            }
            mergedDnsServers += dnsServers
            rawDns?.get("rules")?.jsonArray?.forEach { mergedDnsRules += namespaced(it) }
            if (firstDns == null && rawDns != null) {
                firstDns = namespaced(rawDns).jsonObject
            }

            val rawRoute = config["route"] as? JsonObject
            if (firstRoute == null && rawRoute != null) {
                firstRoute = namespaced(rawRoute).jsonObject
            }
            rawRoute?.get("rules")?.jsonArray?.forEach { rule ->
                val renamed = namespaced(rule).jsonObject
                // The original inbounds (usually TUN) are replaced by the
                // bridge SOCKS inbound below; an inbound condition naming a
                // removed inbound would make the rule unreachable.
                mergedRouteRules += JsonObject(renamed - "inbound")
            }

            val use = settings["use"]?.jsonPrimitive?.contentOrNull
            val routeFinal = rawRoute?.get("final")?.jsonPrimitive?.contentOrNull
            val finalTag = when {
                use != null -> prefix + use
                routeFinal != null -> prefix + routeFinal
                outbounds.isNotEmpty() -> tag(outbounds.first())
                endpoints.isNotEmpty() -> tag(endpoints.first())
                else -> null
            } ?: throw IllegalArgumentException("singbox outbound $outboundTag has no sing-box outbound")
            if (firstFinal == null) firstFinal = finalTag

            val inboundTag = prefix + "in"
            mergedInbounds += JsonObject(
                mapOf(
                    "type" to JsonPrimitive("socks"),
                    "tag" to JsonPrimitive(inboundTag),
                    "listen" to JsonPrimitive("127.0.0.1"),
                    "listen_port" to JsonPrimitive(bridgePorts.getValue(outboundTag)),
                    "users" to JsonArray(
                        listOf(
                            JsonObject(
                                mapOf(
                                    "username" to JsonPrimitive(bridgeAuth.getValue(outboundTag).first),
                                    "password" to JsonPrimitive(bridgeAuth.getValue(outboundTag).second),
                                ),
                            ),
                        ),
                    ),
                ),
            )
            // WireGuard split-route: an endpoint whose peers only allow
            // some CIDRs must receive only those destinations. Sending
            // everything to it (the plain inbound->final rule) blackholes
            // the rest inside cryptokey routing; the old singbox outbound
            // let non-allowed destinations go direct. Reproduce that:
            // allowed CIDRs -> endpoint, everything else -> direct.
            val splitCidrs = wireGuardSplitCidrs(endpoints, finalTag)
            if (splitCidrs == null) {
                mergedRouteRules.add(
                    0,
                    JsonObject(
                        mapOf(
                            "inbound" to JsonArray(listOf(JsonPrimitive(inboundTag))),
                            "outbound" to JsonPrimitive(finalTag),
                        ),
                    ),
                )
            } else {
                val directTag = prefix + "split-direct"
                mergedOutbounds += JsonObject(
                    mapOf(
                        "type" to JsonPrimitive("direct"),
                        "tag" to JsonPrimitive(directTag),
                    ),
                )
                mergedRouteRules.add(
                    0,
                    JsonObject(
                        mapOf(
                            "inbound" to JsonArray(listOf(JsonPrimitive(inboundTag))),
                            "outbound" to JsonPrimitive(directTag),
                        ),
                    ),
                )
                mergedRouteRules.add(
                    0,
                    JsonObject(
                        mapOf(
                            "inbound" to JsonArray(listOf(JsonPrimitive(inboundTag))),
                            "ip_cidr" to JsonArray(splitCidrs.map { JsonPrimitive(it) }),
                            "outbound" to JsonPrimitive(finalTag),
                        ),
                    ),
                )
            }

            if (firstLog == null) firstLog = config["log"]
            if (firstExperimental == null) {
                val experimental = config["experimental"] as? JsonObject
                if (experimental != null) {
                    // A clash API listener from a full config would collide
                    // with the main sing-box engine; the bridge needs none.
                    firstExperimental = JsonObject(experimental - "clash_api")
                }
            }
        }

        val route = JsonObject(
            (firstRoute?.toMutableMap() ?: mutableMapOf()).apply {
                put("rules", JsonArray(mergedRouteRules))
                if (firstFinal != null) put("final", JsonPrimitive(firstFinal))
                // auto_detect_interface would fight the VPN service's own
                // protect() calls for bridge sockets.
                remove("auto_detect_interface")
                remove("override_android_vpn")
            },
        )
        val merged = mutableMapOf<String, JsonElement>(
            "inbounds" to JsonArray(mergedInbounds),
            "outbounds" to JsonArray(mergedOutbounds),
            "route" to route,
        )
        if (mergedEndpoints.isNotEmpty()) merged["endpoints"] = JsonArray(mergedEndpoints)
        if (mergedDnsServers.isNotEmpty() || firstDns != null) {
            merged["dns"] = JsonObject(
                (firstDns?.toMutableMap() ?: mutableMapOf()).apply {
                    put("servers", JsonArray(mergedDnsServers))
                    put("rules", JsonArray(mergedDnsRules))
                },
            )
        }
        firstLog?.let { merged["log"] = it }
        firstExperimental?.takeIf { it.isNotEmpty() }?.let { merged["experimental"] = it }
        return JsonObject(merged).toString()
    }

    /**
     * Allowed CIDRs when [finalTag] is a WireGuard endpoint with split
     * (non-default) peer allowed_ips; null when routing everything to it
     * is correct (not WireGuard, or allowed_ips covers all traffic).
     */
    private fun wireGuardSplitCidrs(endpoints: List<JsonObject>, finalTag: String): List<String>? {
        val endpoint = endpoints.firstOrNull { tag(it) == finalTag } ?: return null
        if (endpoint["type"]?.jsonPrimitive?.contentOrNull?.lowercase() != "wireguard") return null
        val peers = endpoint["peers"]?.jsonArray?.map { it.jsonObject }.orEmpty()
        if (peers.isEmpty()) return null
        val cidrs = peers.flatMap { peer ->
            peer["allowed_ips"]?.jsonArray
                ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                ?: listOf("0.0.0.0/0", "::/0")
        }.distinct()
        if ("0.0.0.0/0" in cidrs && "::/0" in cidrs) return null
        return cidrs.ifEmpty { null }
    }

    private fun namespace(element: JsonElement, prefix: String, tags: Set<String>): JsonElement =
        when (element) {
            is JsonObject -> JsonObject(
                element.mapValues { (key, value) ->
                    when {
                        key in TAG_KEYS && value is JsonPrimitive && value.contentOrNull in tags &&
                            // "server" is a host on an outbound and a DNS
                            // server tag only inside a DNS rule.
                            (key != "server" || element.keys.any { it in DNS_RULE_KEYS }) ->
                            JsonPrimitive(prefix + value.content)
                        key in TAG_LIST_KEYS && value is JsonArray -> JsonArray(
                            value.map { item ->
                                if (item is JsonPrimitive && item.contentOrNull in tags) {
                                    JsonPrimitive(prefix + item.content)
                                } else {
                                    namespace(item, prefix, tags)
                                }
                            },
                        )
                        else -> namespace(value, prefix, tags)
                    }
                },
            )
            is JsonArray -> JsonArray(element.map { namespace(it, prefix, tags) })
            else -> element
        }

    private val TAG_KEYS = setOf(
        "tag", "detour", "default", "final", "outbound", "server",
        "default_domain_resolver", "download_detour",
    )
    private val DNS_RULE_KEYS = setOf(
        "domain", "domain_suffix", "domain_keyword", "domain_regex",
        "query_type", "rule_set", "ip_cidr", "ip_is_private", "clash_mode",
    )
    private val TAG_LIST_KEYS = setOf("outbounds", "inbound")

    private fun isSingBoxLeaf(outbound: JsonObject): Boolean {
        val type = outbound["type"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: return false
        return type !in setOf("direct", "block", "dns", "selector", "urltest")
    }

    private fun defaultSingBoxTag(item: JsonObject, index: Int): String =
        item["type"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: "outbound-$index"

    private fun ensureTag(item: JsonObject, fallback: String): JsonObject =
        if (tag(item) != null) item else JsonObject(item + ("tag" to JsonPrimitive(fallback)))

    private fun socksOutbound(
        original: JsonObject,
        tag: String,
        port: Int,
        auth: Pair<String, String>,
    ): JsonObject {
        val result = original.toMutableMap()
        result["tag"] = JsonPrimitive(tag)
        result["protocol"] = JsonPrimitive("socks")
        result["settings"] = JsonObject(
            mapOf(
                "servers" to JsonArray(
                    listOf(
                        JsonObject(
                            mapOf(
                                "address" to JsonPrimitive("127.0.0.1"),
                                "port" to JsonPrimitive(port),
                                "users" to JsonArray(
                                    listOf(
                                        JsonObject(
                                            mapOf(
                                                "user" to JsonPrimitive(auth.first),
                                                "pass" to JsonPrimitive(auth.second),
                                            ),
                                        ),
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val stream = original["streamSettings"] as? JsonObject
        if (stream != null) {
            val sockopt = stream["sockopt"] as? JsonObject
            val keptSockopt = sockopt?.filterKeys {
                it !in setOf("dialerProxy", "dialMode", "tcpUserTimeout")
            }.orEmpty()
            val keptStream = stream.toMutableMap()
            if (keptSockopt.isEmpty()) {
                keptStream.remove("sockopt")
            } else {
                keptStream["sockopt"] = JsonObject(keptSockopt)
            }
            // TLS/transport settings belonged to the sing-box server, not to
            // the loopback SOCKS hop that replaces it.
            keptStream.keys.retainAll(setOf("sockopt"))
            if (keptStream.isEmpty()) result.remove("streamSettings") else {
                result["streamSettings"] = JsonObject(keptStream)
            }
        }
        return JsonObject(result)
    }

    private fun socksInbound(
        tag: String,
        port: Int,
        auth: Pair<String, String>,
    ): JsonObject = JsonObject(
        mapOf(
            "tag" to JsonPrimitive(tag),
            "listen" to JsonPrimitive("127.0.0.1"),
            "port" to JsonPrimitive(port),
            "protocol" to JsonPrimitive("socks"),
            "settings" to JsonObject(
                mapOf(
                    "auth" to JsonPrimitive("password"),
                    "accounts" to JsonArray(
                        listOf(
                            JsonObject(
                                mapOf(
                                    "user" to JsonPrimitive(auth.first),
                                    "pass" to JsonPrimitive(auth.second),
                                ),
                            ),
                        ),
                    ),
                    "udp" to JsonPrimitive(true),
                    "ip" to JsonPrimitive("127.0.0.1"),
                ),
            ),
        ),
    )

    /** Extracts the autoselect array from a metrics /debug/vars payload. */
    fun autoSelectStatusFromMetricsJson(metricsJson: String): String? {
        val root = runCatching { json.parseToJsonElement(metricsJson).jsonObject }.getOrNull()
            ?: return null
        return root["autoselect"]?.toString()
    }

    private fun statsPolicy(existing: JsonObject?): JsonObject {
        val system = existing?.get("system") as? JsonObject ?: JsonObject(emptyMap())
        return JsonObject(
            (existing?.toMutableMap() ?: mutableMapOf()).apply {
                put(
                    "system",
                    JsonObject(
                        system + mapOf(
                            "statsOutboundUplink" to JsonPrimitive(true),
                            "statsOutboundDownlink" to JsonPrimitive(true),
                        ),
                    ),
                )
            },
        )
    }

    private fun findSocksPort(inbounds: List<JsonObject>): Int? =
        inbounds.firstNotNullOfOrNull { inbound ->
            val protocol = protocol(inbound)
            if (protocol != "socks" && protocol != "mixed") return@firstNotNullOfOrNull null
            val listen = inbound["listen"]?.jsonPrimitive?.contentOrNull
            if (!listen.isNullOrBlank() && listen !in setOf("127.0.0.1", "localhost", "::1")) {
                return@firstNotNullOfOrNull null
            }
            inbound["port"]?.jsonPrimitive?.intOrNull
        }

    private fun protocol(item: JsonObject): String? =
        item["protocol"]?.jsonPrimitive?.contentOrNull?.lowercase()

    private fun tag(item: JsonObject): String? =
        item["tag"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun dialerProxy(outbound: JsonObject): String? {
        val stream = outbound["streamSettings"] as? JsonObject ?: return null
        val sockopt = stream["sockopt"] as? JsonObject ?: return null
        return sockopt["dialerProxy"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    }

    /**
     * Cumulative outbound counters from a metrics /debug/vars payload:
     * tag -> (uplink, downlink). Metrics stats are cumulative, so callers
     * diff successive snapshots instead of spawning `xray api statsquery`.
     */
    fun outboundCountersFromMetricsJson(metricsJson: String): Map<String, Pair<Long, Long>> {
        val root = runCatching { json.parseToJsonElement(metricsJson).jsonObject }.getOrNull()
            ?: return emptyMap()
        val outbound = root["stats"]?.jsonObject?.get("outbound")?.jsonObject ?: return emptyMap()
        return outbound.mapValues { (_, value) ->
            val directions = value.jsonObject
            val up = directions["uplink"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            val down = directions["downlink"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            up to down
        }
    }

    /** Delta raw format (`tag,uplink,n;tag,downlink,n`) between snapshots. */
    fun trafficDeltaRaw(
        previous: Map<String, Pair<Long, Long>>,
        current: Map<String, Pair<Long, Long>>,
    ): String {
        val lines = mutableListOf<String>()
        for ((tag, counters) in current) {
            val (prevUp, prevDown) = previous[tag] ?: (0L to 0L)
            // A counter going backwards means the core restarted; count
            // the new cumulative value as the delta, never a negative.
            val up = if (counters.first >= prevUp) counters.first - prevUp else counters.first
            val down = if (counters.second >= prevDown) counters.second - prevDown else counters.second
            if (up > 0) lines += "$tag,uplink,$up"
            if (down > 0) lines += "$tag,downlink,$down"
        }
        return lines.joinToString(";")
    }

    fun booleanValue(element: JsonElement?): Boolean? =
        (element as? JsonPrimitive)?.booleanOrNull
}
