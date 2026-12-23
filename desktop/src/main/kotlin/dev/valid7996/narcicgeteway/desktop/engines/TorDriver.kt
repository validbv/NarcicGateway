package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.tor.TorBridgeRanking
import dev.valid7996.narcicgeteway.core.tor.TorBridgeScore
import dev.valid7996.narcicgeteway.core.tor.TorControlAuth
import dev.valid7996.narcicgeteway.core.tor.TorControlClient
import dev.valid7996.narcicgeteway.core.tor.TorFragmentProxy
import dev.valid7996.narcicgeteway.core.tor.TorRcWriter
import dev.valid7996.narcicgeteway.core.tor.WebTunnelHandshake
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopSettingsRepository
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ManagedProcess
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.tor.TorBinaryStatus
import dev.valid7996.narcicgeteway.domain.tor.TorEngineSettings
import dev.valid7996.narcicgeteway.domain.tor.TorFlowStageId
import dev.valid7996.narcicgeteway.domain.tor.TorLastConnect
import dev.valid7996.narcicgeteway.domain.tor.TorLiveFlow
import dev.valid7996.narcicgeteway.domain.tor.TorPhase
import dev.valid7996.narcicgeteway.domain.tor.TorRuntime
import dev.valid7996.narcicgeteway.domain.tor.TorStatusStore
import dev.valid7996.narcicgeteway.domain.tor.WebTunnelBridge
import dev.valid7996.narcicgeteway.domain.tor.WebTunnelBridgeParser
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class TorDriver {
    private var process: ManagedProcess? = null
    private var fragmentProxy: TorFragmentProxy? = null
    private var lastControlPort: Int = 0
    private val scores = ConcurrentHashMap<String, TorBridgeScore>()

    fun wireRuntime(settingsRepository: DesktopSettingsRepository) {
        val torBin = EngineWorkspace.ensureTorTree()
        val ptDir = torBin?.parentFile?.let { File(it, "pt") }
        val webtunnelBin = ptDir?.let { File(it, HostOs.current.exeName("webtunnel")) }?.takeIf { it.exists() }
        TorRuntime.setSettings(settingsRepository.settings.value.tor)
        TorRuntime.updateSettingsAction = { transform ->
            settingsRepository.update { cur ->
                val nextTor = transform(cur.tor).validated()
                TorRuntime.setSettings(nextTor)
                cur.copy(tor = nextTor)
            }
        }
        TorRuntime.setBinaryStatus(
            TorBinaryStatus(
                torReady = torBin?.exists() == true,
                webtunnelReady = webtunnelBin != null,
            ),
        )
        TorRuntime.scanBridgesAction = { bridges ->
            WebTunnelHandshake.scanLive(bridges, minCandidates = 1, budgetMs = 8_000L)
        }
        TorRuntime.applyLiveExitAction = { settings ->
            val cp = lastControlPort
            if (cp > 0 && process?.isAlive == true) {
                val eff = settings.validated().let { s ->
                    if (s.exitCountryCode.isNotEmpty()) s.copy(exitStrict = true) else s
                }
                TorControlClient.setExitCountry(cp, null, eff.exitCountryCode, eff.exitStrict, eff.fastExit)
            } else {
                false
            }
        }
    }

    fun start(
        settings: AppSettings,
        preferredSocksPort: Int,
        upstreamSocksPort: Int? = null,
    ): Result<Int> {
        stop()
        val torBin = EngineWorkspace.ensureTorTree()
            ?: return Result.failure(IllegalStateException("Tor runtime tree is missing from desktop resources"))

        val torDir = torBin.parentFile
        val ptDir = File(torDir, "pt")
        val webtunnelBin = File(ptDir, HostOs.current.exeName("webtunnel")).takeIf { it.isFile }
            ?: return Result.failure(IllegalStateException("WebTunnel transport plugin is missing from desktop resources"))

        val dataDir = HostOs.workDir("tor-data").apply { mkdirs() }
        val socksPort = PortAllocator.allocateTcp(preferredSocksPort)
        val controlPort = PortAllocator.allocateTcp(exclude = setOf(socksPort))
        lastControlPort = controlPort

        val torSettings = settings.tor.validated().copy(
            socksPort = socksPort,
            controlPort = controlPort,
        )

        TorLiveFlow.reset()
        TorLiveFlow.start(TorFlowStageId.POOL)
        val bundled = loadBundledBridges(torDir)
        val user = WebTunnelBridgeParser.parseAll(torSettings.bridgeLines)
        val merged = (user + bundled.shuffled()).distinctBy { it.raw.lowercase() }
        if (merged.isEmpty()) {
            return Result.failure(IllegalStateException("No WebTunnel bridges available"))
        }
        TorLiveFlow.done(TorFlowStageId.POOL, "${merged.size} bridges")

        TorLiveFlow.start(TorFlowStageId.SCAN, "HTTP 101 pre-scan")
        val scan = runCatching { runBlocking { WebTunnelHandshake.scanLive(merged) } }.getOrDefault(emptyMap())
        scan.forEach { (b, ms) ->
            scores[TorBridgeRanking.key(b)] = TorBridgeScore(latencyMs = ms, lastSeen = System.currentTimeMillis())
        }
        val ranked = TorBridgeRanking.order(
            (scan.entries.sortedBy { it.value }.map { it.key } + merged).distinct(),
            scores,
        )
        TorLiveFlow.done(TorFlowStageId.SCAN, "${scan.size}/${minOf(merged.size, WebTunnelHandshake.MAX_PROBE)} live")

        val useFragment = upstreamSocksPort == null && torSettings.fragmentEnabled
        val fragPort = if (useFragment) {
            runCatching {
                TorFragmentProxy(
                    chunkBytes = torSettings.fragmentLength,
                    delayMs = torSettings.fragmentDelayMs,
                    helloOnly = torSettings.fragmentPacket.equals("tlshello", ignoreCase = true),
                    socketBufferBytes = if (torSettings.bigBuffers) 262_144 else 0,
                ).also { fragmentProxy = it }.start()
            }.getOrDefault(0)
        } else 0
        if (fragPort > 0) {
            TorLiveFlow.done(TorFlowStageId.FRAGMENT, "127.0.0.1:$fragPort")
        } else {
            TorLiveFlow.skip(TorFlowStageId.FRAGMENT, if (upstreamSocksPort != null) "chained" else "off")
        }

        val batches = ranked.chunked(WebTunnelHandshake.MAX_LAUNCH).take(3)
        val geoip = File(torDir, "geoip").takeIf { it.isFile }
        val geoip6 = File(torDir, "geoip6").takeIf { it.isFile }

        val startedAt = System.currentTimeMillis()
        var lastError = ""
        for ((idx, batch) in batches.withIndex()) {
            TorLiveFlow.newAttempt()
            TorLiveFlow.start(TorFlowStageId.BATCH, "${idx + 1}/${batches.size}")
            TorStatusStore.update(TorPhase.BRIDGING, 0, "WebTunnel batch ${idx + 1}/${batches.size}")

            val password = TorControlAuth.newPassword()
            TorControlClient.controlPassword = password
            val torrcBody = TorRcWriter.render(
                settings = torSettings,
                dataDirectory = dataDir,
                webtunnelPlugin = webtunnelBin,
                bridges = batch,
                geoIpFile = geoip,
                geoIp6File = geoip6,
                fragmentProxyPort = fragPort,
                upstreamSocksPort = upstreamSocksPort,
                hashedControlPassword = TorControlAuth.hash(password),
                listenSocksPort = socksPort,
            )
            val torrc = File(HostOs.workDir("tor"), "torrc").apply {
                parentFile.mkdirs()
                writeText(torrcBody)
            }
            val env = when (HostOs.current) {
                HostOs.LINUX -> mapOf("LD_LIBRARY_PATH" to torDir.absolutePath)
                HostOs.MACOS -> mapOf("DYLD_LIBRARY_PATH" to torDir.absolutePath)
                HostOs.WINDOWS -> emptyMap()
            }

            val bootstrapped = java.util.concurrent.atomic.AtomicBoolean(false)
            val proc = ProcessSupervisor.start(
                tag = "Tor",
                command = listOf(torBin.absolutePath, "-f", torrc.absolutePath),
                workingDir = torDir,
                env = env,
            ) { line ->
                if ("Bootstrapped 100%" in line) bootstrapped.set(true)
                Regex("""Bootstrapped (\d{1,3})%""").find(line)?.groupValues?.get(1)?.toIntOrNull()?.let { pct ->
                    TorLiveFlow.onBootstrap(pct, TorLiveFlow.phaseOf(line))
                    TorStatusStore.update(TorPhase.BOOTSTRAPPING, pct, "Bootstrapping Tor $pct%")
                }
            }
            process = proc

            if (!proc.waitForTcpPort(socksPort, timeoutMs = 20_000L)) {
                lastError = "SOCKS port $socksPort never opened: ${proc.recentOutput(8)}"
                proc.stop()
                process = null
                continue
            }

            val deadline = System.currentTimeMillis() + 90_000L
            while (!bootstrapped.get() && System.currentTimeMillis() < deadline && proc.isAlive) {
                val pct = TorControlClient.bootstrapPercent(controlPort, null) ?: 0
                if (pct in 1..99) {
                    TorLiveFlow.onBootstrap(pct, "")
                    TorStatusStore.update(TorPhase.BOOTSTRAPPING, pct, "Bootstrapping Tor $pct%")
                }
                if (pct >= 100) {
                    bootstrapped.set(true)
                    break
                }
                Thread.sleep(350)
            }

            if (bootstrapped.get() && proc.isAlive) {
                val winner = batch.firstOrNull()
                TorLiveFlow.done(TorFlowStageId.BATCH)
                TorLiveFlow.done(TorFlowStageId.CIRCUITS, winner?.label ?: "webtunnel")
                TorLiveFlow.finish(winner?.label.orEmpty())
                TorRuntime.setLastConnect(
                    TorLastConnect(
                        atMillis = System.currentTimeMillis(),
                        bridgeEndpoint = winner?.label.orEmpty(),
                        bootstrapMs = System.currentTimeMillis() - startedAt,
                        fragment = fragPort > 0,
                        warm = false,
                    ),
                )
                TorStatusStore.update(TorPhase.CONNECTED, 100, "Tor / WebTunnel ready · SOCKS 127.0.0.1:$socksPort")
                LogBus.append("I/Tor WebTunnel ready on 127.0.0.1:$socksPort")
                return Result.success(socksPort)
            }

            lastError = "Tor exited/stalled on batch ${idx + 1}: ${proc.recentOutput(8)}"
            proc.stop()
            process = null
            TorLiveFlow.branch("batch ${idx + 1}", lastError, if (idx + 1 < batches.size) "next batch" else "failed")
        }

        stop()
        TorStatusStore.update(TorPhase.FAILED, 0, lastError)
        return Result.failure(IllegalStateException(lastError.ifBlank { "WebTunnel bootstrap failed" }))
    }

    private fun loadBundledBridges(torDir: File): List<WebTunnelBridge> {
        val local = File(torDir, "bridges-webtunnel.txt")
        val text = if (local.isFile) {
            local.readText()
        } else {
            EngineWorkspace::class.java.getResourceAsStream("/assets/bridges-webtunnel.txt")
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
        }
        return WebTunnelBridgeParser.parseAll(text)
    }

    fun stop() {
        process?.stop()
        process = null
        lastControlPort = 0
        runCatching { fragmentProxy?.stop() }
        fragmentProxy = null
        TorControlClient.controlPassword = ""
        TorStatusStore.reset()
    }
}
