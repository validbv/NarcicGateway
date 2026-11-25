package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ManagedProcess
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import dev.valid7996.narcicgeteway.domain.config.AetherCommands
import dev.valid7996.narcicgeteway.domain.config.AetherProfile
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.ui.servers.AetherActions
import dev.valid7996.narcicgeteway.ui.servers.AetherCoreInfo
import dev.valid7996.narcicgeteway.ui.servers.AetherKeyUiEntry
import dev.valid7996.narcicgeteway.ui.servers.AetherScanUiResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class AetherDriver {
    private var aetherProc: ManagedProcess? = null
    private var frontXray: XrayDriver? = null

    @Volatile
    var activePeerHost: String? = null
        private set

    fun start(
        profile: AetherProfile,
        settings: AppSettings,
        preferredSocksPort: Int,
        frontConfigJson: String? = null,
        keysDir: File = HostOs.workDir("aether-keys"),
    ): Result<Int> {
        stop()
        val bin = EngineWorkspace.extractBinary("aether")
            ?: return Result.failure(IllegalStateException("aether core binary is not bundled"))

        val work = HostOs.workDir("aether").apply { mkdirs() }
        keysDir.mkdirs()

        // Ensure companion Psiphon & Tor binaries exist in coresDir for Aether carriers
        val psiphonBin = EngineWorkspace.extractBinary("psiphon")
        val torBin = EngineWorkspace.ensureTorTree()
        val aetherEnv = buildMap<String, String> {
            val pathSep = File.pathSeparator
            val coresPath = HostOs.coresDir().absolutePath
            val torPath = torBin?.parentFile?.absolutePath
            val existingPath = System.getenv("PATH").orEmpty()
            put("PATH", listOfNotNull(coresPath, torPath, existingPath.takeIf { it.isNotBlank() }).joinToString(pathSep))
            psiphonBin?.let { put("AETHER_PSIPHON_BIN", it.absolutePath) }
            torBin?.let { put("AETHER_TOR_BIN", it.absolutePath) }
        }

        val effectiveProfile = sanitizeProfile(profile, settings.enableIpv6)

        val attemptedPorts = mutableSetOf<Int>()
        var listenPort = 0
        var lastErr = ""
        for (attempt in 0..1) {
            val aetherSocksPort = PortAllocator.allocateTcp(
                preferred = if (attempt == 0 && frontConfigJson == null) preferredSocksPort else null,
                exclude = attemptedPorts,
            )
            attemptedPorts.add(aetherSocksPort)

            val args = prepareArguments(bin, effectiveProfile, aetherSocksPort, scan = false, workDir = work)
            listenPort = AetherCommands.listenerPortOf(args) ?: aetherSocksPort
            attemptedPorts.add(listenPort)
            val needsReadyWord = AetherCommands.readyNeedsWord(args)

            val readyWordSeen = AtomicBoolean(false)
            activePeerHost = null
            val peerRegex = Regex("using (?:cloudflare edge|forced peer|peer) (\\[?([0-9a-fA-F:.]+)\\]?):")
            val proc = ProcessSupervisor.start(
                tag = "Aether",
                command = args,
                workingDir = keysDir,
                env = aetherEnv,
            ) { line ->
                if (needsReadyWord && AetherCommands.isReadyWord(line)) {
                    readyWordSeen.set(true)
                }
                peerRegex.find(line)?.let { m ->
                    val host = m.groupValues[2].trim()
                    if (host.isNotBlank()) activePeerHost = host
                }
            }
            aetherProc = proc

            val portReady = proc.waitForTcpPort(listenPort, timeoutMs = 45_000L)
            if (!portReady) {
                val out = proc.recentOutput(12)
                stop()
                lastErr = "Aether did not become ready on port $listenPort: $out"
                val addrInUse = out.contains("10048") || out.contains("address already in use", ignoreCase = true)
                if (attempt == 0 && addrInUse) {
                    LogBus.append("W/Aether port $listenPort busy; retrying on fresh port")
                    continue
                }
                return Result.failure(IllegalStateException(lastErr))
            }

            if (needsReadyWord) {
                val deadline = System.currentTimeMillis() + 60_000L
                while (!readyWordSeen.get() && proc.isAlive && System.currentTimeMillis() < deadline) {
                    Thread.sleep(200)
                }
                if (!readyWordSeen.get()) {
                    val out = proc.recentOutput(10)
                    stop()
                    return Result.failure(IllegalStateException("Psiphon carrier inside Aether did not complete tunnel setup: $out"))
                }
            }
            lastErr = ""
            break
        }
        if (lastErr.isNotEmpty()) {
            return Result.failure(IllegalStateException(lastErr))
        }

        if (frontConfigJson != null) {
            val front = XrayDriver()
            val rewrittenFront = frontConfigJson.replace(
                "\"port\": ${LocalPorts.AETHER_SOCKS}",
                "\"port\": $listenPort",
            ).replace(
                "\"port\":${LocalPorts.AETHER_SOCKS}",
                "\"port\":$listenPort",
            )
            val prepared = front.prepareConfig(
                rawConfigJson = rewrittenFront,
                preferredSocksPort = preferredSocksPort,
                preferredHttpPort = preferredSocksPort + 1,
                allowLan = settings.proxySharing,
            )
            val res = front.start(prepared)
            if (res.isFailure) {
                stop()
                return Result.failure(res.exceptionOrNull()!!)
            }
            frontXray = front
            return Result.success(prepared.socksPort)
        }

        LogBus.append("I/Aether listening on 127.0.0.1:$listenPort")
        return Result.success(listenPort)
    }

    internal fun prepareArguments(
        bin: File,
        profile: AetherProfile,
        port: Int,
        scan: Boolean,
        workDir: File,
    ): List<String> {
        var argv = AetherCommands.runArguments(profile, port, scan)
        val overlayJson = AetherCommands.overlayOf(argv)
        argv = if (overlayJson != null) {
            val overlayFile = File(workDir, "psiphon-overlay.json").apply { writeText(overlayJson) }
            AetherCommands.withOverlay(argv, overlayFile.absolutePath)
        } else {
            AetherCommands.withOverlay(argv, null)
        }
        argv = AetherCommands.withShippedList(argv, null)
        argv = AetherCommands.withInfoLines(argv)
        return listOf(bin.absolutePath) + argv
    }

    fun isAlive(): Boolean = aetherProc?.isAlive == true

    fun stop() {
        frontXray?.stop()
        frontXray = null
        aetherProc?.stop()
        aetherProc = null
    }

    companion object {
        internal fun isIpv6Endpoint(raw: String): Boolean {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return false
            if (trimmed.startsWith("[")) return true
            val parsedHost = AetherCommands.parseEndpoint(trimmed)?.first
            if (parsedHost != null) return parsedHost.contains(':')
            return trimmed.count { it == ':' } >= 2
        }

        internal fun sanitizeProfile(profile: AetherProfile, enableIpv6: Boolean): AetherProfile {
            if (enableIpv6) return profile
            val clearServer = isIpv6Endpoint(profile.server)
            val clearOuter = isIpv6Endpoint(profile.wiwOuter)
            val clearInner = isIpv6Endpoint(profile.wiwInner)
            val downgradeIpVersion = profile.ipVersion == AetherProfile.IP_V6
            if (!clearServer && !clearOuter && !clearInner && !downgradeIpVersion) return profile
            return profile.copy(
                server = if (clearServer) "" else profile.server,
                serverPort = if (clearServer) 0 else profile.serverPort,
                wiwOuter = if (clearOuter) "" else profile.wiwOuter,
                wiwInner = if (clearInner) "" else profile.wiwInner,
                ipVersion = if (downgradeIpVersion) AetherProfile.IP_V4 else profile.ipVersion,
            )
        }
    }
}

class DesktopAetherActions : AetherActions {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    @Volatile private var scanProcess: ManagedProcess? = null

    private fun aetherBin(): File? = EngineWorkspace.extractBinary("aether")
    private fun keysDir(): File = HostOs.workDir("aether-keys").apply { mkdirs() }
    private fun scanWorkDir(): File = HostOs.workDir("aether-scan").apply { mkdirs() }

    override fun isCoreAvailable(): Boolean = aetherBin()?.exists() == true
    override fun isPsiphonAvailable(): Boolean = EngineWorkspace.extractBinary("psiphon")?.exists() == true
    override fun isTorTransportsAvailable(): Boolean = EngineWorkspace.ensureTorTree() != null

    override suspend fun coreInfo(): AetherCoreInfo = withContext(Dispatchers.IO) {
        val bin = aetherBin() ?: return@withContext AetherCoreInfo("", masqueSni = false, wgOverMasque = false)
        val help = runCatching {
            val p = ProcessBuilder(bin.absolutePath, "--help").redirectErrorStream(true).start()
            val t = p.inputStream.bufferedReader().readText()
            p.waitFor(4, TimeUnit.SECONDS)
            t
        }.getOrDefault("")
        val ver = runCatching {
            val p = ProcessBuilder(bin.absolutePath, "--version").redirectErrorStream(true).start()
            val t = p.inputStream.bufferedReader().readText().trim()
            p.waitFor(3, TimeUnit.SECONDS)
            t
        }.getOrDefault("1.0")
        AetherCoreInfo(
            version = ver,
            masqueSni = "--masque-sni" in help,
            wgOverMasque = "--gool-peer" in help || "wg" in help.lowercase(),
        )
    }

    override suspend fun scan(
        profile: AetherProfile,
        onOutput: (String) -> Unit,
    ): AetherScanUiResult? = withContext(Dispatchers.IO) {
        cancelScan()
        val bin = aetherBin() ?: run {
            onOutput("Aether binary is not available on this desktop build.")
            return@withContext null
        }
        val port = PortAllocator.allocateTcp()
        val driver = AetherDriver()
        val args = driver.prepareArguments(bin, profile, port, scan = true, workDir = scanWorkDir())
        var discoveredEndpoint: String? = null
        val psiphonBin = EngineWorkspace.extractBinary("psiphon")
        val torBin = EngineWorkspace.ensureTorTree()
        val scanEnv = buildMap<String, String> {
            val pathSep = File.pathSeparator
            val coresPath = HostOs.coresDir().absolutePath
            val torPath = torBin?.parentFile?.absolutePath
            val existingPath = System.getenv("PATH").orEmpty()
            put("PATH", listOfNotNull(coresPath, torPath, existingPath.takeIf { it.isNotBlank() }).joinToString(pathSep))
            psiphonBin?.let { put("AETHER_PSIPHON_BIN", it.absolutePath) }
            torBin?.let { put("AETHER_TOR_BIN", it.absolutePath) }
        }
        val proc = ProcessSupervisor.start("AetherScan", args, keysDir(), env = scanEnv, logToBus = false) { line ->
            onOutput(line)
            val m = Regex("(\\d+\\.\\d+\\.\\d+\\.\\d+:\\d+)").find(line)
            if (m != null && ("selected" in line.lowercase() || "best" in line.lowercase() || "connected" in line.lowercase() || "working" in line.lowercase())) {
                discoveredEndpoint = m.groupValues[1]
            }
        }
        scanProcess = proc
        proc.process.waitFor(90, TimeUnit.SECONDS)
        cancelScan()
        discoveredEndpoint?.let { AetherScanUiResult(endpoint = it) }
    }

    override fun cancelScan() {
        scanProcess?.stop()
        scanProcess = null
    }

    override suspend fun registerKeys(
        request: AetherCommands.KeysRequest,
        onOutput: (String) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        val bin = aetherBin() ?: return@withContext false
        val args = listOf(bin.absolutePath) + AetherCommands.keysArguments(request)
        val p = ProcessBuilder(args).directory(keysDir()).redirectErrorStream(true).start()
        p.inputStream.bufferedReader().forEachLine { line -> onOutput(line) }
        p.waitFor(30, TimeUnit.SECONDS) && p.exitValue() == 0
    }

    override suspend fun keys(): List<AetherKeyUiEntry> = withContext(Dispatchers.IO) {
        val dir = keysDir()
        dir.listFiles { f -> f.isFile && f.extension.equals("json", ignoreCase = true) }.orEmpty().mapNotNull { file ->
            runCatching {
                val obj = json.parseToJsonElement(file.readText()).jsonObject
                AetherKeyUiEntry(
                    file = file.name,
                    deviceId = (obj["device_id"] as? JsonPrimitive)?.contentOrNull,
                    ipv4 = (obj["ipv4"] as? JsonPrimitive)?.contentOrNull,
                    ipv6 = (obj["ipv6"] as? JsonPrimitive)?.contentOrNull,
                )
            }.getOrNull()
        }
    }

    override suspend fun clearPsiphonData(): Boolean = withContext(Dispatchers.IO) {
        HostOs.workDir("aether/psiphon").deleteRecursively()
        HostOs.workDir("psiphon-data").deleteRecursively()
        true
    }

    override suspend fun psiphonRegions(): List<String> = listOf(
        "AT", "AU", "BE", "BG", "CA", "CH", "CZ", "DE", "DK", "EE", "ES",
        "FI", "FR", "GB", "HR", "HU", "IE", "IN", "IT", "JP", "LV", "NL",
        "NO", "PL", "PT", "RO", "RS", "SE", "SG", "SK", "UA", "US",
    )
}
