package dev.valid7996.narcicgeteway.desktop.probe

import dev.valid7996.narcicgeteway.core.CoreProbe
import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.desktop.engines.AetherDriver
import dev.valid7996.narcicgeteway.desktop.engines.DnsTunnelDriver
import dev.valid7996.narcicgeteway.desktop.engines.SingBoxDriver
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ManagedProcess
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import dev.valid7996.narcicgeteway.domain.config.AetherProfile
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.platform.httpTimedTransfer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

object DesktopProbeEngine {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val seq = AtomicInteger(0)

    fun measureActiveDelayDetailed(url: String): CoreProbe.DelayOutcome {
        val socksPort = VpnManager.activeSocksPort
        return runCatching {
            val timing = kotlinx.coroutines.runBlocking {
                httpTimedTransfer(
                    url = url,
                    socksPort = socksPort,
                    upload = false,
                    uploadBytes = 0,
                    connectTimeoutMs = 5_000,
                    readTimeoutMs = 6_000,
                )
            }
            val ms = (timing.ttfbNanos / 1_000_000L).coerceAtLeast(1L)
            CoreProbe.DelayOutcome(ms, null)
        }.getOrElse { e ->
            CoreProbe.DelayOutcome(-1L, e.message ?: e.toString())
        }
    }

    fun measureActiveDelay(url: String): Long = measureActiveDelayDetailed(url).ms

    fun measureOutboundDelay(configJson: String, url: String): Long {
        val xrayBin = EngineWorkspace.ensureXraySet() ?: return -1L
        val port = PortAllocator.allocateTcp()
        val isSingBox = isRawSingBoxConfig(configJson)
        val probeCfg = buildProbeConfig(configJson, port, isSingBox) ?: return -1L

        val work = HostOs.workDir("probe").apply { mkdirs() }
        val id = seq.incrementAndGet()
        val cfgFile = File(work, "probe-$id.json").apply { writeText(probeCfg) }

        var proc: ManagedProcess? = null
        return try {
            val cmd = if (isSingBox) {
                listOf(xrayBin.absolutePath, "singbox", "run", "-c", cfgFile.absolutePath)
            } else {
                listOf(xrayBin.absolutePath, "run", "-c", cfgFile.absolutePath)
            }
            proc = ProcessSupervisor.start(
                tag = "Probe-$id",
                command = cmd,
                workingDir = work,
                env = mapOf("XRAY_LOCATION_ASSET" to HostOs.geoDir().apply { mkdirs() }.absolutePath),
                logToBus = false,
            )

            val heavy = isSingBox || configJson.contains("\"singbox\"") || configJson.contains("openvpn") || configJson.contains("wireguard")
            val startupWaitMs = if (heavy) 10_000L else 4_500L
            if (!proc.waitForTcpPort(port, timeoutMs = startupWaitMs)) {
                return -1L
            }

            // Retry a brief HTTP probe if the inner tunnel (e.g. OpenVPN TLS handshake) needs an extra second
            val maxAttempts = if (heavy) 2 else 1
            for (attempt in 1..maxAttempts) {
                val res = runCatching {
                    kotlinx.coroutines.runBlocking {
                        val t = httpTimedTransfer(
                            url = url,
                            socksPort = port,
                            upload = false,
                            uploadBytes = 0,
                            connectTimeoutMs = if (heavy) 8_000 else 4_500,
                            readTimeoutMs = if (heavy) 8_000 else 4_500,
                        )
                        (t.ttfbNanos / 1_000_000L).coerceAtLeast(1L)
                    }
                }.getOrDefault(-1L)
                if (res > 0) return res
                if (attempt < maxAttempts && proc.isAlive) Thread.sleep(250)
            }
            -1L
        } catch (t: Throwable) {
            LogBus.append("W/DesktopProbe exception: ${t.message}")
            -1L
        } finally {
            runCatching { proc?.stop(300L) }
            runCatching { cfgFile.delete() }
        }
    }

    suspend fun runAetherDelayProbe(
        settings: AppSettings,
        profile: AetherProfile,
        measure: suspend (Int) -> Long,
    ): Long {
        val driver = AetherDriver()
        val res = driver.start(profile, settings, preferredSocksPort = PortAllocator.allocateTcp())
        if (res.isFailure) return -1L
        return try {
            measure(res.getOrThrow())
        } finally {
            driver.stop()
        }
    }

    suspend fun runDnsEngineDelayProbe(
        profile: VpnProfile,
        measure: suspend (Int) -> Long,
    ): Long? {
        val driver = DnsTunnelDriver()
        val portRes = when {
            profile.masterDnsSettings() != null -> driver.startMasterDns(profile.masterDnsSettings()!!, PortAllocator.allocateTcp())
            profile.dnsTunnelSettings() != null -> driver.startDnsTunnel(profile.dnsTunnelSettings()!!, PortAllocator.allocateTcp())
            else -> return null
        }
        if (portRes.isFailure) return -1L
        return try {
            measure(portRes.getOrThrow())
        } finally {
            driver.stop()
        }
    }

    internal fun isRawSingBoxConfig(configJson: String): Boolean {
        val root = runCatching { json.parseToJsonElement(configJson).jsonObject }.getOrNull() ?: return false
        if (root.containsKey("endpoints")) return true
        val outbounds = root["outbounds"] as? JsonArray
        val first = outbounds?.firstOrNull() as? JsonObject ?: return false
        return first.containsKey("type") && !first.containsKey("protocol")
    }

    internal fun buildProbeConfig(configJson: String, port: Int, isSingBox: Boolean): String? {
        if (isSingBox) {
            val sbDriver = SingBoxDriver()
            val prepared = runCatching {
                sbDriver.prepareConfig(
                    rawSingBoxJson = configJson,
                    preferredSocksPort = port,
                    preferredHttpPort = PortAllocator.allocateTcp(exclude = setOf(port)),
                    enableIpv6 = false,
                    allowLan = false,
                )
            }.getOrNull() ?: return null
            // Override socksPort inside mixed inbound cleanly to exact allocated probe port
            val root = json.parseToJsonElement(prepared.configJson).jsonObject
            return buildJsonObject {
                root.forEach { (k, v) ->
                    if (k != "inbounds" && k != "experimental" && k != "log") put(k, v)
                }
                putJsonObject("log") { put("level", "error") }
                putJsonArray("inbounds") {
                    addJsonObject {
                        put("type", "socks")
                        put("tag", "probe-in")
                        put("listen", "127.0.0.1")
                        put("listen_port", port)
                    }
                }
            }.toString()
        }

        val root = runCatching { json.parseToJsonElement(configJson).jsonObject }.getOrNull() ?: return null
        val drop = setOf("inbounds", "routing", "dns", "metrics", "stats", "policy", "log", "api", "observatory", "burstObservatory")
        return buildJsonObject {
            root.forEach { (k, v) -> if (k !in drop) put(k, v) }
            putJsonObject("log") { put("loglevel", "none") }
            putJsonArray("inbounds") {
                addJsonObject {
                    put("tag", "probe-in")
                    put("port", port)
                    put("protocol", "socks")
                    put("listen", "127.0.0.1")
                    putJsonObject("settings") {
                        put("auth", "noauth")
                        put("udp", false)
                    }
                }
            }
            putJsonObject("dns") {
                putJsonArray("servers") {
                    add(JsonPrimitive("https://1.1.1.1/dns-query"))
                    add(JsonPrimitive("8.8.8.8"))
                }
            }
        }.toString()
    }
}
