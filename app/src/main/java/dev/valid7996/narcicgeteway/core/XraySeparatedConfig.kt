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
 * unchanged. The only additions are the loopback StatsService API, outbound
 * traffic statistics, and (when requested) a loopback SOCKS inbound.
 */
internal object XraySeparatedConfig {
    private val json = Json { ignoreUnknownKeys = true }

    data class SingBoxPlan(
        val configJson: String,
        val bridgePorts: Map<String, Int>,
    )

    data class Prepared(
        val configJson: String,
        val apiPort: Int,
        val metricsPort: Int,
        val socksPort: Int?,
        val singBox: SingBoxPlan?,
    )

    fun prepare(
        configJson: String,
        allocatePort: () -> Int,
        ensureSocksPort: Int? = null,
    ): Prepared {
        val root = json.parseToJsonElement(configJson).jsonObject
        val outbounds = root["outbounds"]?.jsonArray?.map { it.jsonObject }.orEmpty()
        val singBoxOutbounds = outbounds.filter { protocol(it) == "singbox" }

        val bridgePorts = LinkedHashMap<String, Int>()
        val carrierPorts = LinkedHashMap<String, Int>()
        singBoxOutbounds.forEachIndexed { index, outbound ->
            val tag = tag(outbound) ?: "singbox-$index"
            bridgePorts[tag] = allocatePort()
            if (dialerProxy(outbound) != null) carrierPorts[tag] = allocatePort()
        }

        val singBoxPlan = if (singBoxOutbounds.isEmpty()) {
            null
        } else {
            SingBoxPlan(
                configJson = mergedSingBoxConfig(singBoxOutbounds, bridgePorts, carrierPorts),
                bridgePorts = bridgePorts,
            )
        }

        val rewrittenOutbounds = outbounds.map { outbound ->
            if (protocol(outbound) != "singbox") {
                outbound
            } else {
                val tag = tag(outbound) ?: bridgePorts.keys.first { bridgePorts[it] != null }
                socksOutbound(outbound, tag, bridgePorts.getValue(tag))
            }
        }

        val inbounds = root["inbounds"]?.jsonArray?.map { it.jsonObject }.orEmpty().toMutableList()
        val carrierRules = mutableListOf<JsonObject>()
        singBoxOutbounds.forEach { outbound ->
            val tag = tag(outbound) ?: return@forEach
            val carrierPort = carrierPorts[tag] ?: return@forEach
            val dialer = dialerProxy(outbound) ?: return@forEach
            val inboundTag = "narcic-singbox-carrier-$tag"
            inbounds += socksInbound(inboundTag, carrierPort)
            carrierRules += JsonObject(
                mapOf(
                    "type" to JsonPrimitive("field"),
                    "inboundTag" to JsonArray(listOf(JsonPrimitive(inboundTag))),
                    "outboundTag" to JsonPrimitive(dialer),
                ),
            )
        }

        var socksPort = findSocksPort(inbounds)
        if (ensureSocksPort != null && socksPort == null) {
            inbounds += socksInbound("socks-in", ensureSocksPort)
            socksPort = ensureSocksPort
        }

        val apiPort = allocatePort()
        val metricsPort = allocatePort()
        val rewritten = JsonObject(
            root.toMutableMap().apply {
                put("outbounds", JsonArray(rewrittenOutbounds))
                put("inbounds", JsonArray(inbounds))
                put("api", apiConfig(root["api"] as? JsonObject, apiPort))
                put("metrics", metricsConfig(root["metrics"] as? JsonObject, metricsPort))
                put("stats", root["stats"] as? JsonObject ?: JsonObject(emptyMap()))
                put("policy", statsPolicy(root["policy"] as? JsonObject))
                if (carrierRules.isNotEmpty()) {
                    val routing = root["routing"] as? JsonObject ?: JsonObject(emptyMap())
                    val rules = routing["rules"]?.jsonArray?.toList().orEmpty()
                    put(
                        "routing",
                        JsonObject(
                            routing.toMutableMap().apply {
                                put("rules", JsonArray(carrierRules + rules))
                            },
                        ),
                    )
                }
            },
        )
        return Prepared(
            configJson = rewritten.toString(),
            apiPort = apiPort,
            metricsPort = metricsPort,
            socksPort = socksPort,
            singBox = singBoxPlan,
        )
    }

    private fun mergedSingBoxConfig(
        singBoxOutbounds: List<JsonObject>,
        bridgePorts: Map<String, Int>,
        carrierPorts: Map<String, Int>,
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
                ),
            )
            mergedRouteRules.add(
                0,
                JsonObject(
                    mapOf(
                        "inbound" to JsonArray(listOf(JsonPrimitive(inboundTag))),
                        "outbound" to JsonPrimitive(finalTag),
                    ),
                ),
            )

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

    private fun socksOutbound(original: JsonObject, tag: String, port: Int): JsonObject {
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

    private fun socksInbound(tag: String, port: Int): JsonObject = JsonObject(
        mapOf(
            "tag" to JsonPrimitive(tag),
            "listen" to JsonPrimitive("127.0.0.1"),
            "port" to JsonPrimitive(port),
            "protocol" to JsonPrimitive("socks"),
            "settings" to JsonObject(
                mapOf(
                    "auth" to JsonPrimitive("noauth"),
                    "udp" to JsonPrimitive(true),
                    "ip" to JsonPrimitive("127.0.0.1"),
                ),
            ),
        ),
    )

    private fun apiConfig(existing: JsonObject?, port: Int): JsonObject {
        val services = existing?.get("services")?.jsonArray
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
            .orEmpty()
            .toMutableList()
        if (services.none { it.equals("StatsService", ignoreCase = true) }) {
            services += "StatsService"
        }
        return JsonObject(
            (existing?.toMutableMap() ?: mutableMapOf()).apply {
                if (get("tag")?.jsonPrimitive?.contentOrNull.isNullOrBlank()) {
                    put("tag", JsonPrimitive("narcic-api"))
                }
                put("listen", JsonPrimitive("127.0.0.1:$port"))
                put("services", JsonArray(services.map { JsonPrimitive(it) }))
            },
        )
    }

    private fun metricsConfig(existing: JsonObject?, port: Int): JsonObject =
        JsonObject(
            (existing?.toMutableMap() ?: mutableMapOf()).apply {
                if (get("tag")?.jsonPrimitive?.contentOrNull.isNullOrBlank()) {
                    put("tag", JsonPrimitive("narcic-metrics"))
                }
                // Loopback only: /debug/vars carries autoselect status and
                // the Narcic autoselect pin/kick endpoints live here too.
                put("listen", JsonPrimitive("127.0.0.1:$port"))
            },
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

    /** Parses `xray api statsquery` JSON into the old libv2ray raw format. */
    fun statsRawFromApiJson(apiJson: String): String {
        val root = runCatching { json.parseToJsonElement(apiJson).jsonObject }.getOrNull() ?: return ""
        val stats = root["stat"]?.jsonArray ?: root["stats"]?.jsonArray ?: return ""
        val lines = mutableListOf<String>()
        for (entry in stats) {
            val item = entry as? JsonObject ?: continue
            val name = item["name"]?.jsonPrimitive?.contentOrNull ?: continue
            val value = item["value"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
            val parts = name.split(">>>")
            if (parts.size != 4 || parts[0] != "outbound" || parts[2] != "traffic") continue
            val direction = when (parts[3]) {
                "uplink" -> "uplink"
                "downlink" -> "downlink"
                else -> continue
            }
            lines += "${parts[1]},$direction,$value"
        }
        return lines.joinToString(";")
    }

    fun booleanValue(element: JsonElement?): Boolean? =
        (element as? JsonPrimitive)?.booleanOrNull
}
