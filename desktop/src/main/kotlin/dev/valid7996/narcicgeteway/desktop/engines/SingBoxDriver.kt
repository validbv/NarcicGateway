package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ManagedProcess
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class SingBoxDriver {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private var process: ManagedProcess? = null
    private var clashPort: Int? = null
    private var clashSecret: String? = null

    data class PreparedConfig(
        val configJson: String,
        val socksPort: Int,
        val httpPort: Int,
        val clashPort: Int,
        val clashSecret: String?,
    )

    fun prepareConfig(
        rawSingBoxJson: String,
        preferredSocksPort: Int,
        preferredHttpPort: Int,
        enableIpv6: Boolean = false,
        allowLan: Boolean = false,
    ): PreparedConfig {
        val root = runCatching { json.parseToJsonElement(stripJsonComments(rawSingBoxJson)).jsonObject }
            .getOrElse { throw IllegalArgumentException("Invalid sing-box JSON configuration") }

        val listenAddr = if (allowLan) "0.0.0.0" else "127.0.0.1"
        val (socksPort, httpPort) = PortAllocator.allocateMixedPair(preferredSocksPort, preferredHttpPort)
        val clashApiPort = PortAllocator.allocateTcp(exclude = setOf(socksPort, httpPort))

        val targetTag = findTargetTag(root)

        val inbounds = buildJsonArray {
            addJsonObject {
                put("type", "mixed")
                put("tag", "mixed-in")
                put("listen", listenAddr)
                put("listen_port", socksPort)
            }
            addJsonObject {
                put("type", "http")
                put("tag", "http-in")
                put("listen", listenAddr)
                put("listen_port", httpPort)
            }
        }

        val cleanedOutbounds = (root["outbounds"] as? JsonArray)?.let { arr ->
            JsonArray(
                arr.map { el ->
                    val obj = el as? JsonObject ?: return@map el
                    val detour = (obj["detour"] as? JsonPrimitive)?.contentOrNull
                    if (detour == "direct" || detour == "") {
                        JsonObject(obj.filterKeys { it != "detour" })
                    } else {
                        obj
                    }
                },
            )
        }

        val cleanedEndpoints = (root["endpoints"] as? JsonArray)?.let { arr ->
            JsonArray(
                arr.map { el ->
                    val obj = el as? JsonObject ?: return@map el
                    val detour = (obj["detour"] as? JsonPrimitive)?.contentOrNull
                    if (detour == "direct" || detour == "") {
                        JsonObject(obj.filterKeys { it != "detour" })
                    } else {
                        obj
                    }
                },
            )
        }

        val rawDns = root["dns"] as? JsonObject
        val rewrittenDns = rebuildDns(rawDns, targetTag, enableIpv6)
        val rebuiltRoute = rebuildRoute(root["route"] as? JsonObject, targetTag)

        val oldExperimental = root["experimental"] as? JsonObject
        val oldClash = oldExperimental?.get("clash_api") as? JsonObject
        val existingSecret = (oldClash?.get("secret") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

        val rewrittenExperimental = buildJsonObject {
            oldExperimental?.forEach { (k, v) -> if (k != "clash_api") put(k, v) }
            putJsonObject("clash_api") {
                put("external_controller", "127.0.0.1:$clashApiPort")
                if (existingSecret != null) put("secret", existingSecret)
            }
        }

        val rewritten = buildJsonObject {
            root.forEach { (k, v) ->
                if (k != "inbounds" && k != "dns" && k != "route" && k != "experimental" &&
                    k != "outbounds" && k != "endpoints" && k != "log"
                ) {
                    put(k, v)
                }
            }
            putJsonObject("log") {
                put("level", "info")
                put("timestamp", false)
            }
            put("inbounds", inbounds)
            if (cleanedOutbounds != null) put("outbounds", cleanedOutbounds)
            if (cleanedEndpoints != null) put("endpoints", cleanedEndpoints)
            put("dns", rewrittenDns)
            put("route", rebuiltRoute)
            put("experimental", rewrittenExperimental)
        }

        return PreparedConfig(
            configJson = rewritten.toString(),
            socksPort = socksPort,
            httpPort = httpPort,
            clashPort = clashApiPort,
            clashSecret = existingSecret,
        )
    }

    private fun findTargetTag(root: JsonObject): String {
        val eps = root["endpoints"] as? JsonArray
        val firstEp = eps?.firstOrNull() as? JsonObject
        if (firstEp != null) {
            return (firstEp["tag"] as? JsonPrimitive)?.contentOrNull
                ?: (firstEp["type"] as? JsonPrimitive)?.contentOrNull
                ?: "proxy"
        }
        val outs = (root["outbounds"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val nonUtility = outs.firstOrNull { o ->
            val t = (o["type"] as? JsonPrimitive)?.contentOrNull?.lowercase()
            t != "direct" && t != "block" && t != "dns"
        }
        return (nonUtility?.get("tag") as? JsonPrimitive)?.contentOrNull
            ?: (outs.firstOrNull()?.get("tag") as? JsonPrimitive)?.contentOrNull
            ?: "proxy"
    }

    private fun rebuildDns(rawDns: JsonObject?, targetTag: String, enableIpv6: Boolean): JsonObject {
        val rawServers = (rawDns?.get("servers") as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val cleaned = rawServers.map { s ->
            val detour = (s["detour"] as? JsonPrimitive)?.contentOrNull
            val type = (s["type"] as? JsonPrimitive)?.contentOrNull
            if (detour == "direct" && type != null) {
                JsonObject(s.filterKeys { it != "detour" })
            } else {
                s
            }
        }
        val hasRemote = cleaned.any { (it["tag"] as? JsonPrimitive)?.contentOrNull == "dns-remote" }
        val hasDirect = cleaned.any { (it["tag"] as? JsonPrimitive)?.contentOrNull == "dns-direct" }

        val finalServers = buildJsonArray {
            if (!hasRemote) {
                addJsonObject {
                    put("tag", "dns-remote")
                    put("type", "tcp")
                    put("server", "8.8.8.8")
                    put("detour", targetTag)
                }
            }
            cleaned.forEach { add(it) }
            if (!hasDirect) {
                addJsonObject {
                    put("tag", "dns-direct")
                    put("type", "local")
                }
            }
        }

        val existingRules = (rawDns?.get("rules") as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val hasAaaaReject = existingRules.any { r ->
            (r["query_type"] as? JsonArray)?.any { (it as? JsonPrimitive)?.contentOrNull == "AAAA" } == true
        }
        val finalRules = buildJsonArray {
            if (!enableIpv6 && !hasAaaaReject) {
                addJsonObject {
                    putJsonArray("query_type") { add(JsonPrimitive("AAAA")) }
                    put("action", "reject")
                }
            }
            existingRules.forEach { add(it) }
        }

        return buildJsonObject {
            rawDns?.forEach { (k, v) ->
                if (k != "servers" && k != "rules" && k != "strategy") put(k, v)
            }
            put("servers", finalServers)
            put("rules", finalRules)
            put("strategy", if (enableIpv6) "prefer_ipv4" else "ipv4_only")
        }
    }

    private fun rebuildRoute(rawRoute: JsonObject?, targetTag: String): JsonObject {
        val existingRules = (rawRoute?.get("rules") as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val hasDnsHijack = existingRules.any { (it["action"] as? JsonPrimitive)?.contentOrNull == "hijack-dns" }

        val rules = buildJsonArray {
            if (!hasDnsHijack) {
                addJsonObject {
                    put("protocol", "dns")
                    put("action", "hijack-dns")
                }
            }
            addJsonObject {
                putJsonArray("ip_cidr") {
                    add(JsonPrimitive("224.0.0.0/4"))
                    add(JsonPrimitive("169.254.0.0/16"))
                    add(JsonPrimitive("255.255.255.255/32"))
                    add(JsonPrimitive("ff00::/8"))
                }
                put("network", "udp")
                put("action", "reject")
            }
            addJsonObject {
                put("network", "udp")
                putJsonArray("port") {
                    add(JsonPrimitive(137))
                    add(JsonPrimitive(138))
                    add(JsonPrimitive(1900))
                    add(JsonPrimitive(5355))
                }
                put("action", "reject")
            }
            existingRules.forEach { add(it) }
        }

        return buildJsonObject {
            rawRoute?.forEach { (k, v) ->
                if (k != "rules" && k != "default_domain_resolver") put(k, v)
            }
            // Force remote DNS resolution inside tunnel to bypass local DNS poisoning
            put("default_domain_resolver", "dns-remote")
            put("rules", rules)
            if (rawRoute?.containsKey("final") != true) {
                put("final", targetTag)
            }
        }
    }

    fun start(prepared: PreparedConfig): Result<Unit> {
        stop()
        val bin = EngineWorkspace.ensureXraySet()
            ?: return Result.failure(
                IllegalStateException(
                    "desktop sing-box core is not bundled: it needs the combined " +
                        "xray-core-desktop pin (singbox subcommand), not the patterniha core",
                ),
            )

        clashPort = prepared.clashPort
        clashSecret = prepared.clashSecret

        val work = HostOs.workDir("singbox").apply { mkdirs() }
        val cfgFile = File(work, "singbox-runtime.json").apply { writeText(prepared.configJson) }

        val proc = ProcessSupervisor.start(
            tag = "SingBox",
            command = listOf(bin.absolutePath, "singbox", "-c", cfgFile.absolutePath),
            workingDir = work,
        )
        process = proc

        if (!proc.waitForTcpPort(prepared.socksPort, timeoutMs = 12_000L)) {
            val snippet = proc.recentOutput(10)
            stop()
            val detail = snippet.ifBlank { "local port ${prepared.socksPort} did not open" }
            return Result.failure(IllegalStateException("SingBox failed to start: $detail"))
        }
        LogBus.append("I/SingBox listening on mixed=${prepared.socksPort}, http=${prepared.httpPort}")
        return Result.success(Unit)
    }

    /** Returns total (downloadBytes, uploadBytes) from Clash API `/connections`. */
    fun queryTrafficTotals(): Pair<Long, Long>? {
        val port = clashPort ?: return null
        if (process?.isAlive != true) return null
        return runCatching {
            val conn = (URL("http://127.0.0.1:$port/connections").openConnection() as HttpURLConnection).apply {
                connectTimeout = 800
                readTimeout = 800
                clashSecret?.let { setRequestProperty("Authorization", "Bearer $it") }
            }
            try {
                if (conn.responseCode !in 200..299) return null
                val body = conn.inputStream.bufferedReader().readText()
                val obj = json.parseToJsonElement(body).jsonObject
                val down = (obj["downloadTotal"] as? JsonPrimitive)?.longOrNull ?: 0L
                val up = (obj["uploadTotal"] as? JsonPrimitive)?.longOrNull ?: 0L
                down to up
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private fun stripJsonComments(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        var inString = false
        var escaped = false
        while (i < input.length) {
            val c = input[i]
            if (inString) {
                sb.append(c)
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') inString = false
                i++
                continue
            }
            if (c == '"') {
                inString = true
                sb.append(c)
                i++
            } else if (c == '/' && i + 1 < input.length && input[i + 1] == '/') {
                i += 2
                while (i < input.length && input[i] != '\n') i++
            } else if (c == '/' && i + 1 < input.length && input[i + 1] == '*') {
                i += 2
                while (i + 1 < input.length && !(input[i] == '*' && input[i + 1] == '/')) i++
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    fun isAlive(): Boolean = process?.isAlive == true

    fun stop() {
        process?.stop()
        process = null
        clashPort = null
        clashSecret = null
    }
}
