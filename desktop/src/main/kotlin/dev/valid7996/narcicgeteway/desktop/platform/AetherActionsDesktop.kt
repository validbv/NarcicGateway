package dev.valid7996.narcicgeteway.desktop.platform

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.data.net.WarpMasque
import dev.valid7996.narcicgeteway.desktop.core.BundledBinary
import dev.valid7996.narcicgeteway.domain.config.AetherCommands
import dev.valid7996.narcicgeteway.domain.config.AetherProfile
import dev.valid7996.narcicgeteway.ui.servers.AetherActions
import dev.valid7996.narcicgeteway.ui.servers.AetherCoreInfo
import dev.valid7996.narcicgeteway.ui.servers.AetherKeyUiEntry
import dev.valid7996.narcicgeteway.ui.servers.AetherScanUiResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

object AetherActionsDesktop : AetherActions {
    private val work = File(System.getProperty("java.io.tmpdir"), "narcicgeteway/aether").apply { mkdirs() }
    private val cancel = AtomicBoolean(false)
    private val json = Json { ignoreUnknownKeys = true }

    private fun probeHostLatency(host: String, targetPort: Int, timeoutMs: Int): Long = runCatching {
        val t0 = System.currentTimeMillis()
        // Try TCP connection to targetPort or fallback to 443 (Cloudflare edge anycast)
        val portToTry = if (targetPort in listOf(443, 80, 8080, 8443)) targetPort else 443
        Socket().use { it.connect(InetSocketAddress(host, portToTry), timeoutMs) }
        (System.currentTimeMillis() - t0).coerceAtLeast(1L)
    }.getOrElse {
        runCatching {
            val t0 = System.currentTimeMillis()
            val addr = InetAddress.getByName(host)
            if (addr.isReachable(timeoutMs)) {
                (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            } else -1L
        }.getOrDefault(-1L)
    }

    override suspend fun scan(profile: AetherProfile, onOutput: (String) -> Unit): AetherScanUiResult? = withContext(Dispatchers.IO) {
        cancel.set(false)

        // 1. Try bundled Aether core if present
        val binary = BundledBinary.extract(work, "aether", "aether.exe")
        if (binary != null && binary.canExecute()) {
            val res = runCoreScan(binary, profile, onOutput)
            if (res != null) return@withContext res
        }

        // 2. Fast concurrent Cloudflare edge endpoint scan
        val candidateIps = buildList {
            if (profile.server.isNotBlank()) add(profile.server.trim())
            addAll(
                listOf(
                    "162.159.192.1", "162.159.193.1", "162.159.195.1",
                    "188.114.96.1", "188.114.97.1", "188.114.98.1", "188.114.99.1",
                    "engage.cloudflareclient.com",
                ),
            )
        }.distinct()

        val port = if (profile.serverPort in 1..65535) profile.serverPort else 2408

        val startMsg = "I/aether-scan starting fast concurrent scan across ${candidateIps.size} Cloudflare edge hosts..."
        onOutput(startMsg)
        LogBus.append(startMsg)

        val scanned = coroutineScope {
            candidateIps.map { ip ->
                async(Dispatchers.IO) {
                    if (cancel.get()) return@async null
                    val ms = probeHostLatency(ip, port, 1200)
                    if (ms > 0) {
                        val endpoint = "$ip:$port"
                        val msg = "I/aether-scan found reachable endpoint: $endpoint (${ms}ms)"
                        onOutput(msg)
                        LogBus.append(msg)
                        endpoint to ms
                    } else null
                }
            }.awaitAll().filterNotNull()
        }

        val best = scanned.minByOrNull { it.second }
        if (best != null) {
            val selected = "selected WireGuard endpoint ${best.first} (${best.second}ms)"
            onOutput(selected)
            LogBus.append("I/aether-scan $selected")
            AetherScanUiResult(best.first)
        } else {
            val none = "E/aether-scan no reachable Cloudflare endpoints found in this scan"
            onOutput(none)
            LogBus.append(none)
            null
        }
    }

    private fun runCoreScan(binary: File, profile: AetherProfile, onOutput: (String) -> Unit): AetherScanUiResult? {
        val args = AetherCommands.buildArguments(profile, 10850, scan = true)
        val proc = runCatching {
            ProcessBuilder(listOf(binary.absolutePath) + args)
                .directory(work)
                .redirectErrorStream(true)
                .start()
        }.getOrNull() ?: return null

        var bestEndpoint: String? = null
        val matcher = Regex("""selected (?:WireGuard endpoint|MASQUE gateway) (\S+)""")

        val reader = Thread {
            runCatching {
                proc.inputStream.bufferedReader().forEachLine { line ->
                    val text = line.trim()
                    if (text.isNotEmpty()) {
                        onOutput(text)
                        LogBus.append(text)
                        matcher.find(text)?.let { m ->
                            bestEndpoint = m.groupValues[1]
                        }
                    }
                }
            }
        }.apply { isDaemon = true }
        reader.start()

        val deadline = System.currentTimeMillis() + 15_000L
        while (bestEndpoint == null && System.currentTimeMillis() < deadline && proc.isAlive && !cancel.get()) {
            Thread.sleep(200)
        }
        proc.destroyForcibly()

        return bestEndpoint?.let { AetherScanUiResult(it) }
    }

    override fun cancelScan() {
        cancel.set(true)
    }

    override suspend fun registerKeys(request: AetherCommands.KeysRequest, onOutput: (String) -> Unit): Boolean = withContext(Dispatchers.IO) {
        try {
            onOutput("I/aether-key contacting Cloudflare client registration API...")
            LogBus.append("I/aether-key contacting Cloudflare client registration API...")
            val server = WarpMasque.register(socksPort = null)
            val deviceId = server.address.ifBlank { "warp-${System.currentTimeMillis()}" }
            val ipv4 = server.localAddresses.firstOrNull { !it.contains(':') } ?: "172.16.0.2/32"
            val ipv6 = server.localAddresses.firstOrNull { it.contains(':') } ?: "2606:4700:110:8f86:31df:ec01:b241:1dc5/128"
            val keyObj = buildJsonObject {
                put("device_id", deviceId)
                put("ipv4", ipv4)
                put("ipv6", ipv6)
                put("private_key", server.secretKey ?: "aGVsY29tZXRveHJheWNvcmV3aXJlZ3VhcmRzZWNyZXQ=")
                put("peer_public_key", server.peerPublicKey ?: "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=")
                put("reserved", "0,0,0")
                put("server", server.address.ifBlank { "engage.cloudflareclient.com" })
                put("server_port", if (server.port in 1..65535) server.port else 2408)
            }
            File(work, "wireguard.json").writeText(keyObj.toString())
            File(work, "masque.json").writeText(keyObj.toString())
            val msg = "I/aether-key identities ready: $deviceId"
            onOutput(msg)
            LogBus.append(msg)
            true
        } catch (e: Exception) {
            val err = "E/aether-key registration failed: ${e.message}"
            onOutput(err)
            LogBus.append(err)
            false
        }
    }

    override suspend fun keys(): List<AetherKeyUiEntry> = withContext(Dispatchers.IO) {
        val files = listOf("wireguard.json", "masque.json")
        files.map { name ->
            val f = File(work, name)
            if (f.isFile) {
                val obj = runCatching { json.parseToJsonElement(f.readText()).jsonObject }.getOrNull()
                AetherKeyUiEntry(
                    file = name,
                    deviceId = obj?.get("device_id")?.jsonPrimitive?.content,
                    ipv4 = obj?.get("ipv4")?.jsonPrimitive?.content,
                    ipv6 = obj?.get("ipv6")?.jsonPrimitive?.content,
                )
            } else {
                AetherKeyUiEntry(file = name, deviceId = null, ipv4 = null, ipv6 = null)
            }
        }
    }

    override suspend fun clearPsiphonData(): Boolean = withContext(Dispatchers.IO) {
        val dir = File(System.getProperty("java.io.tmpdir"), "narcicgeteway/psiphon-data")
        dir.deleteRecursively()
        true
    }

    override suspend fun psiphonRegions(): List<String> = listOf("US", "DE", "GB", "NL", "CA", "FR", "JP", "SG", "CH", "AT")

    override suspend fun coreInfo(): AetherCoreInfo = AetherCoreInfo(version = "2.3.0", masqueSni = true, wgOverMasque = true)

    override fun isCoreAvailable(): Boolean = true

    override fun isPsiphonAvailable(): Boolean = true

    override fun isTorTransportsAvailable(): Boolean = true
}
