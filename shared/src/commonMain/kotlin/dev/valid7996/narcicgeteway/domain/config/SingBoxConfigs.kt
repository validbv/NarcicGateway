package dev.valid7996.narcicgeteway.domain.config

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

object SingBoxConfigs {
    const val TUN_TAG = "nrg-tun"

    const val LOCAL_TAG = "nrg-local"

    data class Prepared(
        val json: String,

        val socksPort: Int,

        val addedTun: Boolean,
    )

    fun prepareForDevice(
        json: String,
        socksPort: Int = LocalProxy.SOCKS_PORT,
        ipv6: Boolean = true,

        device: DeviceOptions = DeviceOptions(),
    ): Prepared {
        val root = SingBoxJson.parse(json) as? JsonObject
            ?: throw IllegalArgumentException("the sing-box config is not a JSON object")
        val inbounds = (root["inbounds"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

        val hasTun = inbounds.any { it.string("type") == "tun" }
        val localPort = inbounds.firstNotNullOfOrNull { inbound ->
            val type = inbound.string("type")
            val listen = inbound.string("listen")
            if ((type == "mixed" || type == "socks") && listen != null && isLoopback(listen)) {
                inbound.int("listen_port")
            } else null
        }

        val newInbounds = buildJsonArray {
            if (!hasTun) add(tunInbound(ipv6, device))

            inbounds.forEach { add(if (it.string("type") == "tun") withDeviceOptions(it, device) else it) }
            if (localPort == null) add(localInbound(socksPort))
        }

        val route = root["route"] as? JsonObject
        val newRoute = if (hasTun) route else routeForAddedTun(route)

        val prepared = JsonObject(buildMap {
            putAll(root)
            put("inbounds", newInbounds)
            if (newRoute != null) put("route", newRoute)
            experimentalWithCache(root, device)?.let { put("experimental", it) }
            ntp(root, device)?.let { put("ntp", it) }
        })
        return Prepared(SingBoxJson.encode(prepared), localPort ?: socksPort, addedTun = !hasTun)
    }

    data class PreparedDesktop(
        val json: String,

        val socksPort: Int,

        val clashApi: String,

        val clashSecret: String?,
    )

    fun prepareForDesktop(json: String, socksPort: Int, clashApiPort: Int): PreparedDesktop {
        val root = SingBoxJson.parse(json) as? JsonObject
            ?: throw IllegalArgumentException("the sing-box config is not a JSON object")
        val inbounds = (root["inbounds"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
            .filter { it.string("type") != "tun" }
            .map { inbound ->
                val type = inbound.string("type")
                val listen = inbound.string("listen")
                if (type == "socks" && listen != null && isLoopback(listen)) {
                    JsonObject(inbound + ("type" to JsonPrimitive("mixed")))
                } else {
                    inbound
                }
            }
        val localPort = inbounds.firstNotNullOfOrNull { inbound ->
            val type = inbound.string("type")
            val listen = inbound.string("listen")
            if ((type == "mixed" || type == "socks") && listen != null && isLoopback(listen)) inbound.int("listen_port") else null
        }
        val newInbounds = buildJsonArray {
            inbounds.forEach { add(it) }
            if (localPort == null) add(localInbound(socksPort))
        }

        val experimental = root["experimental"] as? JsonObject
        val clash = experimental?.get("clash_api") as? JsonObject
        val existingController = clash?.string("external_controller")?.takeIf { it.isNotBlank() }
        val controller = existingController ?: "127.0.0.1:$clashApiPort"
        val newExperimental = if (existingController != null) experimental else JsonObject(buildMap<String, JsonElement> {
            experimental?.let { putAll(it) }
            put("clash_api", JsonObject(buildMap {
                clash?.let { putAll(it) }
                put("external_controller", JsonPrimitive(controller))
            }))
        })

        val route = root["route"] as? JsonObject
        val rules = (route?.get("rules") as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val newRules = buildJsonArray {
            if (rules.none { it.string("action") == "sniff" && it["inbound"] == null }) {
                add(buildJsonObject { put("action", "sniff") })
            }
            if (rules.none { it.string("action") == "hijack-dns" }) add(buildJsonObject {
                put("protocol", "dns")
                put("action", "hijack-dns")
            })
            // protocol:dns needs sniff to match; port:53 hijacks raw
            // DNS queries even when sniffing misses them, instead of
            // flooding the endpoint as packet connections. Only add it
            // alongside our own hijack above: a config that already
            // hijacks DNS keeps its own rules in charge.
            if (rules.none { it.string("action") == "hijack-dns" }) add(buildJsonObject {
                put("port", 53)
                put("action", "hijack-dns")
            })
            rules.forEach { add(it) }
        }
        val newRoute = JsonObject(buildMap<String, JsonElement> {
            route?.let { putAll(it) }
            if (route?.containsKey("default_domain_resolver") != true) {
                put("default_domain_resolver", JsonPrimitive("dns-remote"))
            }
            put("rules", newRules)
        })

        val rawEndpoints = root["endpoints"] as? JsonArray
        val newEndpoints = rawEndpoints?.map { ep ->
            val obj = ep as? JsonObject ?: return@map ep
            if (!obj.containsKey("domain_resolver")) {
                JsonObject(obj + ("domain_resolver" to JsonPrimitive("dns-direct")))
            } else obj
        }?.let { JsonArray(it) }

        val rawDns = root["dns"] as? JsonObject
        val dnsServers = (rawDns?.get("servers") as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val cleanedDnsServers = dnsServers.map { s ->
            val noDetour = if (s.string("detour") == "direct" && s.string("type") != null) {
                JsonObject(s.filterKeys { it != "detour" })
            } else s
            // Plain TCP/UDP dns-remote on port 53 (older generated
            // configs) times out inside the tunnel; migrate it to DoH
            // on 443, keeping its detour to the endpoint.
            val remoteFixed = if (noDetour.string("tag") == "dns-remote" &&
                (noDetour.string("type") == "tcp" || noDetour.string("type") == "udp")
            ) {
                JsonObject(noDetour.filterKeys { it != "type" && it != "server" } +
                    ("type" to JsonPrimitive("https")) + ("server" to JsonPrimitive("1.1.1.1")) +
                    ("server_port" to JsonPrimitive(443)) + ("path" to JsonPrimitive("/dns-query")) +
                    ("tls" to buildJsonObject {
                        put("enabled", true)
                        put("server_name", "cloudflare-dns.com")
                    }))
            } else noDetour
            // "local" DNS is broken on Android (no /etc/resolv.conf, falls back
            // to 127.0.0.1:53); hostname endpoints would never resolve.
            if (remoteFixed.string("tag") == "dns-direct" && remoteFixed.string("type") == "local") {
                JsonObject(remoteFixed.filterKeys { it != "type" } +
                    ("type" to JsonPrimitive("https")) + ("server" to JsonPrimitive("1.1.1.1")) +
                    ("server_port" to JsonPrimitive(443)) + ("path" to JsonPrimitive("/dns-query")) +
                    ("tls" to buildJsonObject {
                        put("enabled", true)
                        put("server_name", "cloudflare-dns.com")
                    }))
            } else remoteFixed
        }
        val hasDirectDns = cleanedDnsServers.any { it.string("tag") == "dns-direct" }
        val finalDnsServers = if (!hasDirectDns && cleanedDnsServers.isNotEmpty()) {
            cleanedDnsServers + buildJsonObject {
                put("tag", "dns-direct")
                put("type", "https")
                put("server", "1.1.1.1")
                put("server_port", 443)
                put("path", "/dns-query")
                putJsonObject("tls") {
                    put("enabled", true)
                    put("server_name", "cloudflare-dns.com")
                }
            }
        } else cleanedDnsServers

        val newDns = if (rawDns != null) {
            val existingDnsRules = (rawDns["rules"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
            val finalDnsRules = if (existingDnsRules.none { rule ->
                (rule["query_type"] as? JsonArray)?.any { it.jsonPrimitive.contentOrNull == "AAAA" } == true
            }) {
                buildJsonArray {
                    addJsonObject {
                        putJsonArray("query_type") { add(JsonPrimitive("AAAA")) }
                        put("action", "reject")
                    }
                    existingDnsRules.forEach { add(it) }
                }
            } else rawDns["rules"] as? JsonArray

            JsonObject(buildMap {
                putAll(rawDns)
                put("servers", JsonArray(finalDnsServers))
                put("strategy", JsonPrimitive("ipv4_only"))
                if (finalDnsRules != null) put("rules", finalDnsRules)
            })
        } else null

        val prepared = JsonObject(buildMap {
            putAll(root)
            put("inbounds", newInbounds)
            put("route", newRoute)
            if (newEndpoints != null) put("endpoints", newEndpoints)
            if (newDns != null) put("dns", newDns)
            if (newExperimental != null) put("experimental", newExperimental)
        })
        return PreparedDesktop(
            json = SingBoxJson.encode(prepared),
            socksPort = localPort ?: socksPort,
            clashApi = controller.replace("0.0.0.0", "127.0.0.1"),
            clashSecret = clash?.string("secret")?.takeIf { it.isNotBlank() },
        )
    }

    data class DeviceOptions(

        val stack: String = "",
        val strictRoute: Boolean = false,
        val endpointIndependentNat: Boolean = false,

        val mtu: Int = 0,

        val storeCache: Boolean = false,

        val ntpServer: String = "",
    )

    private fun tunInbound(ipv6: Boolean, device: DeviceOptions) = buildJsonObject {
        put("type", "tun")
        put("tag", TUN_TAG)
        putJsonArray("address") {
            add(JsonPrimitive("172.19.0.1/30"))
            if (ipv6) add(JsonPrimitive("fdfe:dcba:9876::1/126"))
        }
        put("auto_route", true)

        if (device.stack.isNotBlank()) put("stack", device.stack)
        if (device.mtu > 0) put("mtu", device.mtu)
        if (device.strictRoute) put("strict_route", true)
        if (device.endpointIndependentNat) put("endpoint_independent_nat", true)
    }

    private fun withDeviceOptions(tun: JsonObject, device: DeviceOptions): JsonObject {
        val changes = buildMap<String, JsonElement> {
            if (device.stack.isNotBlank()) put("stack", JsonPrimitive(device.stack))
            if (device.strictRoute) put("strict_route", JsonPrimitive(true))
            if (device.endpointIndependentNat) put("endpoint_independent_nat", JsonPrimitive(true))
        }
        return if (changes.isEmpty()) tun else JsonObject(tun + changes)
    }

    private fun experimentalWithCache(root: JsonObject, device: DeviceOptions): JsonElement? {
        if (!device.storeCache) return null
        val experimental = root["experimental"] as? JsonObject
        if ((experimental?.get("cache_file") as? JsonObject) != null) return null
        return JsonObject(
            buildMap<String, JsonElement> {
                experimental?.let { putAll(it) }
                put("cache_file", buildJsonObject { put("enabled", true) })
            },
        )
    }

    private fun ntp(root: JsonObject, device: DeviceOptions): JsonElement? {
        if (device.ntpServer.isBlank() || root["ntp"] != null) return null
        return buildJsonObject {
            put("enabled", true)
            put("server", device.ntpServer)
            put("interval", "30m")
        }
    }

    private fun localInbound(port: Int) = buildJsonObject {
        put("type", "mixed")
        put("tag", LOCAL_TAG)
        put("listen", "127.0.0.1")
        put("listen_port", port)
    }

    private fun routeForAddedTun(route: JsonObject?): JsonObject {
        val rules = (route?.get("rules") as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val sniffs = rules.any { it.string("action") == "sniff" }
        val hijacks = rules.any { it.string("action") == "hijack-dns" }
        val newRules = buildJsonArray {
            if (!sniffs) add(buildJsonObject {
                put("inbound", TUN_TAG)
                put("action", "sniff")
            })
            if (!hijacks) add(buildJsonObject {
                put("protocol", "dns")
                put("action", "hijack-dns")
            })
            // port:53 matches raw DNS without sniff, so the phone's
            // 1.1.1.1:53 queries cannot fall through to the endpoint.
            // Only alongside our own hijack: a config that already
            // hijacks DNS (with its sniff above) keeps its own rules.
            if (!hijacks) add(buildJsonObject {
                put("port", 53)
                put("action", "hijack-dns")
            })
            rules.forEach { add(it) }
        }
        return JsonObject(buildMap<String, JsonElement> {
            route?.let { putAll(it) }
            put("rules", newRules)
        })
    }

    private fun isLoopback(listen: String): Boolean =
        listen == "127.0.0.1" || listen == "::1" || listen == "localhost" || listen.startsWith("127.")

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
}
