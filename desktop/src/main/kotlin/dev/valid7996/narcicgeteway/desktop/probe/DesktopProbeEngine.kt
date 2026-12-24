package dev.valid7996.narcicgeteway.desktop.probe

import dev.valid7996.narcicgeteway.core.CoreProbe
import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.desktop.engines.AetherDriver
import dev.valid7996.narcicgeteway.desktop.engines.DnsTunnelDriver
import dev.valid7996.narcicgeteway.desktop.engines.SingBoxDriver
import dev.valid7996.narcicgeteway.desktop.engines.XrayDriver
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ManagedProcess
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import dev.valid7996.narcicgeteway.domain.config.AetherProfile
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.model.AppSettings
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
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

object DesktopProbeEngine {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val seq = AtomicInteger(0)

    private val permissiveSslContext: SSLContext by lazy {
        val sc = SSLContext.getInstance("TLS")
        sc.init(
            null,
            arrayOf<TrustManager>(
                object : X509TrustManager {
                    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                },
            ),
            SecureRandom(),
        )
        sc
    }

    fun measureActiveDelayDetailed(url: String): CoreProbe.DelayOutcome {
        val socksPort = VpnManager.activeSocksPort
        return runCatching {
            val ms = if (socksPort != null) {
                measureViaSocks5(url, socksPort, timeoutMs = 5_500)
            } else {
                measureDirectHttp(url, timeoutMs = 5_500)
            }
            if (ms > 0) CoreProbe.DelayOutcome(ms, null) else CoreProbe.DelayOutcome(-1L, "No response")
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
                listOf(xrayBin.absolutePath, "singbox", "-c", cfgFile.absolutePath)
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
                if (!proc.isAlive) {
                    val snippet = proc.recentOutput(4)
                    if (snippet.isNotBlank()) {
                        LogBus.append("W/DesktopProbe core exited early (${if (isSingBox) "singbox" else "xray"}): $snippet")
                    }
                }
                return -1L
            }

            val maxAttempts = if (heavy) 2 else 1
            for (attempt in 1..maxAttempts) {
                val res = runCatching {
                    measureViaSocks5(url, port, timeoutMs = if (heavy) 8_000 else 4_500)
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

    /**
     * Launches a dedicated Xray core for [configJson] already declaring a SOCKS inbound on [port],
     * returning a cleanup lambda once loopback TCP accepts connections.
     */
    fun startSocksCore(configJson: String, port: Int): (() -> Unit)? {
        val xrayBin = EngineWorkspace.ensureXraySet() ?: return null
        val work = HostOs.workDir("probe").apply { mkdirs() }
        val id = seq.incrementAndGet()
        val cfgFile = File(work, "socks-probe-$id.json").apply { writeText(configJson) }
        val proc = runCatching {
            ProcessSupervisor.start(
                tag = "SocksProbe-$id",
                command = listOf(xrayBin.absolutePath, "run", "-c", cfgFile.absolutePath),
                workingDir = work,
                env = mapOf("XRAY_LOCATION_ASSET" to HostOs.geoDir().apply { mkdirs() }.absolutePath),
                logToBus = false,
            )
        }.getOrNull() ?: run {
            runCatching { cfgFile.delete() }
            return null
        }
        if (!proc.waitForTcpPort(port, timeoutMs = 4_500L)) {
            runCatching { proc.stop(300L) }
            runCatching { cfgFile.delete() }
            return null
        }
        return {
            runCatching { proc.stop(300L) }
            runCatching { cfgFile.delete() }
        }
    }

    suspend fun runAetherDelayProbe(
        settings: AppSettings,
        profile: AetherProfile,
        measure: suspend (Int) -> Long,
    ): Long {
        val driver = AetherDriver()
        val res = driver.start(
            profile = profile,
            settings = settings,
            preferredSocksPort = PortAllocator.allocateTcp(),
            keysDir = HostOs.workDir("aether-probe-keys"),
        )
        if (res.isFailure) return -1L
        return try {
            measure(res.getOrThrow())
        } finally {
            driver.stop()
        }
    }

    suspend fun runDnsEngineDelayProbe(
        profile: VpnProfile,
        settings: AppSettings,
        measure: suspend (Int) -> Long,
    ): Long? {
        // While a DNS tunnel is connected (TUN up), a second engine's resolver traffic would
        // loop through it; the caller falls back to a resolver query, as on Android.
        val activeKind = VpnManager.activeKind.value
        if (VpnManager.status.value.state.isActive &&
            activeKind in setOf(VpnManager.KIND_DNS_TUNNEL, VpnManager.KIND_MASTERDNS, VpnManager.KIND_WHITEDNS)
        ) {
            return null
        }
        val driver = DnsTunnelDriver()
        val portRes: Result<Int> = when {
            profile.whiteDnsSettings() != null -> driver.startWhiteDns(
                profile.whiteDnsSettings()!!, settings, PortAllocator.allocateTcp(),
                idleTimeoutMs = DnsTunnelDriver.PROBE_IDLE_TIMEOUT_MS,
                maxTimeoutMs = DnsTunnelDriver.PROBE_MAX_TIMEOUT_MS,
            ).map { it.socksPort }
            profile.masterDnsSettings() != null -> driver.startMasterDns(
                profile.masterDnsSettings()!!, settings, PortAllocator.allocateTcp(),
                idleTimeoutMs = DnsTunnelDriver.PROBE_IDLE_TIMEOUT_MS,
                maxTimeoutMs = DnsTunnelDriver.PROBE_MAX_TIMEOUT_MS,
            ).map { it.socksPort }
            profile.dnsTunnelSettings() != null ->
                driver.startDnsTunnel(profile.dnsTunnelSettings()!!, PortAllocator.allocateTcp())
            else -> return null
        }
        if (portRes.isFailure) {
            LogBus.append("W/DesktopProbe DNS engine probe failed: ${portRes.exceptionOrNull()?.message}")
            return -1L
        }
        return try {
            measure(portRes.getOrThrow())
        } finally {
            driver.stop()
        }
    }

    internal fun measureViaSocks5(urlStr: String, socksPort: Int, timeoutMs: Int): Long {
        val uri = URI.create(urlStr)
        val https = uri.scheme.equals("https", ignoreCase = true)
        val host = uri.host ?: error("Missing host in $urlStr")
        val targetPort = if (uri.port > 0) uri.port else if (https) 443 else 80
        val path = buildString {
            append(uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/")
            uri.rawQuery?.let { append('?').append(it) }
        }

        val startNanos = System.nanoTime()
        Socket().use { raw ->
            raw.connect(InetSocketAddress("127.0.0.1", socksPort), timeoutMs)
            raw.soTimeout = timeoutMs

            val out = raw.getOutputStream()
            val inp = raw.getInputStream()

            // SOCKS5 greeting: version 5, 1 auth method (no auth)
            out.write(byteArrayOf(5, 1, 0))
            out.flush()
            val authReply = readFully(inp, 2)
            if (authReply[0].toInt() != 5 || authReply[1].toInt() != 0) {
                error("SOCKS5 auth failed")
            }

            // SOCKS5 CONNECT with remote domain resolution (ATYP 0x03)
            val hostBytes = host.toByteArray(Charsets.US_ASCII)
            val req = ByteArray(7 + hostBytes.size)
            req[0] = 5
            req[1] = 1 // CONNECT
            req[2] = 0
            req[3] = 3 // Domain name
            req[4] = hostBytes.size.toByte()
            System.arraycopy(hostBytes, 0, req, 5, hostBytes.size)
            req[5 + hostBytes.size] = (targetPort ushr 8).toByte()
            req[6 + hostBytes.size] = (targetPort and 0xFF).toByte()
            out.write(req)
            out.flush()

            val rep = readFully(inp, 4)
            if (rep[1].toInt() != 0) error("SOCKS5 connect rejected (${rep[1].toInt() and 0xFF})")
            val skipLen = when (rep[3].toInt() and 0xFF) {
                1 -> 6
                3 -> (readFully(inp, 1)[0].toInt() and 0xFF) + 2
                4 -> 18
                else -> error("Invalid ATYP")
            }
            readFully(inp, skipLen)

            val transportSocket: Socket = if (https) {
                val ssl = permissiveSslContext.socketFactory.createSocket(raw, host, targetPort, true) as SSLSocket
                ssl.sslParameters = ssl.sslParameters.apply {
                    serverNames = listOf(SNIHostName(host))
                }
                ssl.soTimeout = timeoutMs
                ssl.startHandshake()
                ssl
            } else {
                raw
            }

            val reqText = "GET $path HTTP/1.1\r\nHost: $host\r\nUser-Agent: Mozilla/5.0\r\nConnection: close\r\n\r\n"
            transportSocket.getOutputStream().write(reqText.toByteArray(Charsets.US_ASCII))
            transportSocket.getOutputStream().flush()

            val statusLine = transportSocket.getInputStream().bufferedReader().readLine()
                ?: error("Empty HTTP response")
            val code = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: 0
            if (code !in 100..499) error("Unexpected HTTP status: $statusLine")
            return ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(1L)
        }
    }

    private fun measureDirectHttp(urlStr: String, timeoutMs: Int): Long {
        val start = System.nanoTime()
        val conn = (URI.create(urlStr).toURL().openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            requestMethod = "GET"
            instanceFollowRedirects = false
        }
        return try {
            val code = conn.responseCode
            if (code in 100..499) ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L) else -1L
        } finally {
            conn.disconnect()
        }
    }

    private fun readFully(inp: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var off = 0
        while (off < count) {
            val n = inp.read(buf, off, count - off)
            if (n < 0) throw EOFException("Unexpected EOF from SOCKS5")
            off += n
        }
        return buf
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
            root.forEach { (k, v) ->
                if (k !in drop) {
                    if (k == "outbounds" && v is JsonArray) {
                        put("outbounds", XrayDriver.sanitizeOutbounds(v, ensureBlock = false))
                    } else {
                        put(k, v)
                    }
                }
            }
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
            putJsonObject("routing") {
                put("domainStrategy", "AsIs")
            }
            putJsonObject("dns") {
                putJsonArray("servers") {
                    add(JsonPrimitive("tcp://8.8.8.8"))
                }
            }
        }.toString()
    }
}
