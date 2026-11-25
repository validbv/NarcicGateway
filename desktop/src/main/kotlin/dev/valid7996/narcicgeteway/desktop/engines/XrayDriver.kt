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
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.util.concurrent.TimeUnit

class XrayDriver {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private var process: ManagedProcess? = null
    private var apiPort: Int? = null
    private var xrayBinary: File? = null

    data class PreparedConfig(
        val configJson: String,
        val socksPort: Int,
        val httpPort: Int,
        val apiPort: Int,
    )

    fun prepareConfig(
        rawConfigJson: String,
        preferredSocksPort: Int,
        preferredHttpPort: Int,
        allowLan: Boolean = false,
    ): PreparedConfig {
        val root = runCatching { json.parseToJsonElement(rawConfigJson).jsonObject }
            .getOrElse { throw IllegalArgumentException("Invalid Xray configuration JSON") }

        val listenAddr = if (allowLan) "0.0.0.0" else "127.0.0.1"
        val (socksPort, httpPort) = PortAllocator.allocateMixedPair(preferredSocksPort, preferredHttpPort)
        val statsApiPort = PortAllocator.allocateTcp(exclude = setOf(socksPort, httpPort))

        val existingInbounds = (root["inbounds"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val hasApiInbound = existingInbounds.any { it["tag"]?.let { t -> (t as? JsonPrimitive)?.contentOrNull } == "api" }
        val nonLocalInbounds = existingInbounds.filter { inb ->
            val proto = (inb["protocol"] as? JsonPrimitive)?.contentOrNull?.lowercase()
            proto != "socks" && proto != "http" && proto != "mixed" && proto != "dokodemo-door"
        }

        val rebuiltInbounds = buildJsonArray {
            addJsonObject {
                put("tag", "socks-in")
                put("port", socksPort)
                put("listen", listenAddr)
                put("protocol", "socks")
                putJsonObject("settings") {
                    put("auth", "noauth")
                    put("udp", true)
                }
                putJsonObject("sniffing") {
                    put("enabled", true)
                    putJsonArray("destOverride") {
                        add(JsonPrimitive("http"))
                        add(JsonPrimitive("tls"))
                        add(JsonPrimitive("quic"))
                    }
                    put("routeOnly", true)
                }
            }
            addJsonObject {
                put("tag", "http-in")
                put("port", httpPort)
                put("listen", listenAddr)
                put("protocol", "http")
                putJsonObject("sniffing") {
                    put("enabled", true)
                    putJsonArray("destOverride") {
                        add(JsonPrimitive("http"))
                        add(JsonPrimitive("tls"))
                        add(JsonPrimitive("quic"))
                    }
                    put("routeOnly", true)
                }
            }
            addJsonObject {
                put("tag", "api")
                put("port", statsApiPort)
                put("listen", "127.0.0.1")
                put("protocol", "dokodemo-door")
                putJsonObject("settings") {
                    put("address", "127.0.0.1")
                }
            }
            nonLocalInbounds.forEach { if (it["tag"]?.let { t -> (t as? JsonPrimitive)?.contentOrNull } != "api") add(it) }
        }

        val existingRouting = root["routing"] as? JsonObject
        val existingRules = (existingRouting?.get("rules") as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val hasApiRule = existingRules.any { (it["outboundTag"] as? JsonPrimitive)?.contentOrNull == "api" }
        val rebuiltRouting = buildJsonObject {
            existingRouting?.forEach { (k, v) -> if (k != "rules") put(k, v) }
            if (existingRouting == null) put("domainStrategy", "IPIfNonMatch")
            putJsonArray("rules") {
                if (!hasApiRule) {
                    addJsonObject {
                        put("type", "field")
                        putJsonArray("inboundTag") { add(JsonPrimitive("api")) }
                        put("outboundTag", "api")
                    }
                }
                existingRules.forEach { add(it) }
            }
        }

        val hasObservatory = root.containsKey("observatory") || root.containsKey("burstObservatory")
        val rawDns = root["dns"] as? JsonObject
        val rebuiltDns = rawDns?.let { dnsObj ->
            val servers = (dnsObj["servers"] as? JsonArray)
            if (servers != null) {
                val updatedServers = buildJsonArray {
                    var replacedCf = false
                    for (srv in servers) {
                        val prim = (srv as? JsonPrimitive)?.contentOrNull
                        if (prim != null && prim.equals("https://cloudflare-dns.com/dns-query", ignoreCase = true)) {
                            add(JsonPrimitive("tcp://8.8.8.8"))
                            replacedCf = true
                        } else {
                            add(srv)
                        }
                    }
                    if (!replacedCf && servers.isEmpty()) add(JsonPrimitive("tcp://8.8.8.8"))
                }
                buildJsonObject {
                    dnsObj.forEach { (k, v) -> if (k != "servers") put(k, v) }
                    put("servers", updatedServers)
                }
            } else {
                dnsObj
            }
        }

        val rewritten = buildJsonObject {
            root.forEach { (k, v) ->
                if (k != "inbounds" && k != "routing" && k != "stats" && k != "api" && k != "policy" && k != "dns") {
                    put(k, v)
                }
            }
            if (rebuiltDns != null) put("dns", rebuiltDns)
            put("inbounds", rebuiltInbounds)
            put("routing", rebuiltRouting)
            putJsonObject("stats") {}
            putJsonObject("api") {
                put("tag", "api")
                putJsonArray("services") {
                    add(JsonPrimitive("StatsService"))
                    if (hasObservatory) add(JsonPrimitive("ObservatoryService"))
                }
            }
            val oldPolicy = root["policy"] as? JsonObject
            putJsonObject("policy") {
                oldPolicy?.forEach { (k, v) -> if (k != "system") put(k, v) }
                putJsonObject("system") {
                    put("statsInboundUplink", true)
                    put("statsInboundDownlink", true)
                    put("statsOutboundUplink", true)
                    put("statsOutboundDownlink", true)
                }
            }
        }

        return PreparedConfig(
            configJson = rewritten.toString(),
            socksPort = socksPort,
            httpPort = httpPort,
            apiPort = statsApiPort,
        )
    }

    fun start(prepared: PreparedConfig): Result<Unit> {
        stop()
        val bin = EngineWorkspace.ensureXraySet()
            ?: return Result.failure(IllegalStateException("xray binary is not available"))
        xrayBinary = bin
        apiPort = prepared.apiPort

        val work = HostOs.workDir("xray").apply { mkdirs() }
        val cfgFile = File(work, "xray-runtime.json").apply { writeText(prepared.configJson) }
        val geoDir = HostOs.geoDir().apply { mkdirs() }

        val proc = ProcessSupervisor.start(
            tag = "Xray",
            command = listOf(bin.absolutePath, "run", "-c", cfgFile.absolutePath),
            workingDir = work,
            env = mapOf("XRAY_LOCATION_ASSET" to geoDir.absolutePath),
        )
        process = proc

        if (!proc.waitForTcpPort(prepared.socksPort, timeoutMs = 10_000L)) {
            val snippet = proc.recentOutput(10)
            stop()
            val detail = snippet.ifBlank { "local port ${prepared.socksPort} did not open" }
            return Result.failure(IllegalStateException("Xray failed to start: $detail"))
        }
        LogBus.append("I/Xray listening on socks=${prepared.socksPort}, http=${prepared.httpPort}")
        return Result.success(Unit)
    }

    /** Returns cumulative (downloadBytes, uploadBytes) from Xray StatsService. */
    fun queryTrafficTotals(): Pair<Long, Long>? {
        val bin = xrayBinary ?: return null
        val port = apiPort ?: return null
        if (process?.isAlive != true) return null

        val out = runCatching {
            val p = ProcessBuilder(
                bin.absolutePath,
                "api",
                "statsquery",
                "--server=127.0.0.1:$port",
            ).redirectErrorStream(true).start()
            val txt = p.inputStream.bufferedReader().readText()
            if (p.waitFor(2, TimeUnit.SECONDS) && p.exitValue() == 0) txt else null
        }.getOrNull() ?: return null

        return parseStatsQueryOutput(out)
    }

    internal fun parseStatsQueryOutput(raw: String): Pair<Long, Long>? {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val stats = root["stat"] as? JsonArray ?: return null
        var down = 0L
        var up = 0L
        var foundInbound = false
        for (el in stats) {
            val obj = el as? JsonObject ?: continue
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val value = (obj["value"] as? JsonPrimitive)?.longOrNull ?: 0L
            if (name.startsWith("inbound>>>")) {
                if (name.contains(">>>api>>>")) continue
                foundInbound = true
                if (name.endsWith(">>>downlink")) down += value
                else if (name.endsWith(">>>uplink")) up += value
            }
        }
        return if (foundInbound) down to up else null
    }

    fun isAlive(): Boolean = process?.isAlive == true

    fun stop() {
        process?.stop()
        process = null
        apiPort = null
    }
}
