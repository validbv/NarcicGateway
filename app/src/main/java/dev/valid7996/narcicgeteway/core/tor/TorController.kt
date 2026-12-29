package dev.valid7996.narcicgeteway.core.tor

import android.content.Context
import dev.valid7996.narcicgeteway.core.ConnectStage
import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.core.NetworkKind
import dev.valid7996.narcicgeteway.data.settings.SettingsRepository
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.tor.TorBinaryStatus
import dev.valid7996.narcicgeteway.domain.tor.TorEngineSettings
import dev.valid7996.narcicgeteway.domain.tor.TorFlowStageId
import dev.valid7996.narcicgeteway.domain.tor.TorFlowState
import dev.valid7996.narcicgeteway.domain.tor.TorLastConnect
import dev.valid7996.narcicgeteway.domain.tor.TorLiveFlow
import dev.valid7996.narcicgeteway.domain.tor.TorPhase
import dev.valid7996.narcicgeteway.domain.tor.TorRuntime
import dev.valid7996.narcicgeteway.domain.tor.TorStatusStore
import dev.valid7996.narcicgeteway.domain.tor.WebTunnelBridge
import dev.valid7996.narcicgeteway.domain.tor.WebTunnelBridgeParser
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Coordinates WebTunnel pre-scanning, ClientHello fragmentation, Tor 0.4.9.11 bootstrap,
 * per-network bridge scoring, fast middle relay selection, and lightweight health checks.
 */
class TorController(
    private val context: Context,
    private val settings: AppSettings,
    private val onBootstrapped: () -> Unit,
    private val onStopped: (String?) -> Unit,
    private val upstreamSocksPort: Int? = null,
    private val onProgress: (Int) -> Unit = {},
    val socksPort: Int = TorEngineSettings.SOCKS_PORT,
) {
    private val appContext = context.applicationContext
    private val daemon = TorDaemon(appContext)
    private val engineStore = TorEngineStore(appContext)
    private val scoreStore = TorBridgeScoreStore(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val active = AtomicBoolean(false)

    @Volatile private var launchJob: Job? = null
    @Volatile private var watchdogJob: Job? = null
    @Volatile private var fragmentProxy: TorFragmentProxy? = null
    @Volatile private var lastBridges: List<WebTunnelBridge> = emptyList()
    @Volatile private var sessionBridge: WebTunnelBridge? = null
    @Volatile private var sessionNetworkKey: String = "unknown"
    @Volatile private var fastRelaysApplied = false
    @Volatile private var throughputMeasured = false
    @Volatile private var lastTrafficRead = 0L
    @Volatile private var lastTrafficAt = 0L
    @Volatile private var slowTicks = 0
    @Volatile private var lastSlowSwapAt = 0L
    @Volatile private var connectedAt = 0L
    @Volatile private var watchdogFailures = 0

    val isRunning: Boolean get() = active.get() || daemon.isRunning()

    fun start(): Boolean {
        if (active.get()) stop()
        active.set(true)
        synchronized(LIVE_LOCK) { liveInstance = this }
        val torSettings = settings.tor.validated()
            .let { base -> if (socksPort != base.socksPort) base.copy(socksPort = socksPort).validated() else base }

        launchJob = scope.launch {
            try {
                TorLiveFlow.reset()
                sessionNetworkKey = currentNetworkKey()
                fastRelaysApplied = false
                throughputMeasured = false
                lastTrafficRead = 0L
                lastTrafficAt = 0L
                slowTicks = 0
                watchdogFailures = 0
                connectedAt = 0L

                TorLiveFlow.start(TorFlowStageId.POOL)
                val bridges = orderedBridges(torSettings, sessionNetworkKey, publish = true)
                check(bridges.isNotEmpty()) {
                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "No WebTunnel bridges available; add webtunnel lines in Tor settings.",
                        fa = "هیچ پل WebTunnel در دسترس نیست؛ در تنظیمات Tor خطوط webtunnel را وارد کنید.",
                        ar = "لا توجد جسور WebTunnel متاحة؛ أضف سطور webtunnel في إعدادات Tor.",
                        es = "No hay puentes WebTunnel disponibles; añade líneas webtunnel en ajustes de Tor.",
                        ru = "Нет доступных мостов WebTunnel; добавьте строки webtunnel в настройках Tor.",
                        zh = "没有可用的 WebTunnel 网桥；请在 Tor 设置中添加 webtunnel 线路。",
                    )
                }
                val startedAt = System.currentTimeMillis()
                val winner = try {
                    bootstrap(torSettings, bridges, sessionNetworkKey)
                } catch (error: Throwable) {
                    TorLiveFlow.failRunning(error.message.orEmpty())
                    TorLiveFlow.finish("")
                    throw error
                }
                if (!active.get()) return@launch

                val bootstrapMs = System.currentTimeMillis() - startedAt
                TorLiveFlow.done(
                    TorFlowStageId.CIRCUITS,
                    winner?.label ?: "webtunnel",
                    listOf(
                        "guards" to if (torSettings.dualGuards && lastBridges.size >= 2) "2 (conflux)" else "1",
                        "bridge" to (winner?.label ?: "?"),
                        "exit" to torSettings.exitCountryCode.ifBlank { if (torSettings.fastExit) "fast" else "auto" },
                    ),
                )
                sessionBridge = winner
                connectedAt = System.currentTimeMillis()
                if (winner != null) {
                    engineStore.saveLastGoodBridge(sessionNetworkKey, winner.raw)
                    scoreStore.recordSuccess(sessionNetworkKey, winner)
                }
                val fragmented = fragmentProxy != null
                engineStore.saveLastConnect(
                    TorLastConnect(
                        atMillis = System.currentTimeMillis(),
                        bridgeEndpoint = winner?.label.orEmpty(),
                        bootstrapMs = bootstrapMs,
                        fragment = fragmented,
                        warm = !daemon.lastStartWasCold,
                    ),
                )
                TorStatusStore.update(
                    TorPhase.CONNECTED,
                    100,
                    "Tor / WebTunnel ready · SOCKS 127.0.0.1:$socksPort",
                )
                TorLiveFlow.done(TorFlowStageId.TUN, "Front / Tun", emptyList())
                TorLiveFlow.finish(winner?.label.orEmpty())
                if (torSettings.watchdog) {
                    TorLiveFlow.start(TorFlowStageId.WATCHDOG, "every 60s")
                    startWatchdog(torSettings)
                } else {
                    TorLiveFlow.skip(TorFlowStageId.WATCHDOG, "off")
                }
                onBootstrapped()
            } catch (ce: CancellationException) {
                if (active.compareAndSet(true, false)) {
                    onStopped(null)
                }
            } catch (t: Throwable) {
                LogBus.append("E/Tor: ${t.message ?: "bootstrap failed"}")
                TorStatusStore.update(TorPhase.FAILED, 0, t.message.orEmpty())
                cleanupRuntime()
                if (active.compareAndSet(true, false)) {
                    onStopped(t.message ?: "Tor failed to bootstrap")
                }
            }
        }
        return true
    }

    fun applyLiveExit(nextSettings: TorEngineSettings): Boolean {
        if (!daemon.isRunning()) return false
        val validated = nextSettings.validated().let { base ->
            if (base.exitCountryCode.isNotEmpty()) base.copy(exitStrict = true) else base
        }
        return daemon.applyExitCountry(validated)
    }

    fun stop() {
        val wasActive = active.getAndSet(false)
        synchronized(LIVE_LOCK) {
            if (liveInstance === this) liveInstance = null
        }
        launchJob?.cancel()
        launchJob = null
        watchdogJob?.cancel()
        watchdogJob = null
        cleanupRuntime()
        if (wasActive) {
            if (TorLiveFlow.snapshot.value.stage(TorFlowStageId.WATCHDOG).state == TorFlowState.RUNNING) {
                TorLiveFlow.done(TorFlowStageId.WATCHDOG, "stopped")
            }
        }
    }

    private fun cleanupRuntime() {
        runCatching { daemon.stop() }
        stopFragmentProxy()
    }

    private fun stopFragmentProxy() {
        runCatching { fragmentProxy?.stop() }
        fragmentProxy = null
    }

    private fun ensureFragmentProxy(torSettings: TorEngineSettings): Int {
        if (upstreamSocksPort != null && upstreamSocksPort in 1024..65_535) {
            stopFragmentProxy()
            return 0
        }
        val wanted = when (torSettings.fragmentMode) {
            TorEngineSettings.FRAGMENT_OFF -> false
            TorEngineSettings.FRAGMENT_ON -> true
            else -> !engineStore.ptProxyUnsupported
        }
        if (!wanted) {
            stopFragmentProxy()
            return 0
        }
        fragmentProxy?.let { if (it.port > 0) return it.port }
        val proxy = TorFragmentProxy(
            chunkBytes = torSettings.fragmentLength,
            delayMs = torSettings.fragmentDelayMs,
            helloOnly = torSettings.fragmentPacket.equals("tlshello", ignoreCase = true),
            socketBufferBytes = if (torSettings.bigBuffers) 262_144 else 0,
        )
        return runCatching { proxy.start() }
            .onSuccess { fragmentProxy = proxy }
            .onFailure { LogBus.append("W/Tor fragment proxy failed: ${it.message}") }
            .getOrDefault(0)
    }

    private suspend fun bootstrap(
        torSettings: TorEngineSettings,
        bridges: List<WebTunnelBridge>,
        networkKey: String,
    ): WebTunnelBridge? {
        TorStatusStore.update(TorPhase.BRIDGING, 0, "Checking WebTunnel bridges")
        LogBus.append("I/Tor: WebTunnel candidates=${bridges.size}")
        if (VpnManager.status.value.engineKind == VpnManager.KIND_TOR) {
            VpnManager.onStage(ConnectStage.Scan)
        }
        TorLiveFlow.start(TorFlowStageId.SCAN, "TLS / HTTP 101 probe")
        val scan = WebTunnelHandshake.scanLive(bridges)
        if (scan.isNotEmpty()) scoreStore.recordScan(networkKey, scan)
        val best = scan.minByOrNull { it.value }
        TorLiveFlow.done(
            TorFlowStageId.SCAN,
            "${scan.size}/${minOf(bridges.size, WebTunnelHandshake.MAX_PROBE)} live",
            listOf(
                "probed" to minOf(bridges.size, WebTunnelHandshake.MAX_PROBE).toString(),
                "live" to scan.size.toString(),
                "best" to (best?.let { "${it.value}ms · ${it.key.label}" } ?: "-"),
            ),
        )
        val scores = scoreStore.scores(networkKey)
        val live = TorBridgeRanking.order(
            scan.entries.sortedBy { it.value }.map { it.key },
            scores,
            System.currentTimeMillis(),
        )
        val ranked = (live + bridges.filterNot { it in scan.keys }).distinct()
        val batches = ranked.chunked(WebTunnelHandshake.MAX_LAUNCH).take(MAX_BATCHES)
        var lastError: Throwable? = null
        var processUp = false
        var fragmentPort = ensureFragmentProxy(torSettings)
        publishFragment(torSettings, fragmentPort)
        var blameFragmentOnSuccess = false
        var index = 0
        while (index < batches.size) {
            if (!active.get()) throw CancellationException("Tor stopped")
            val batch = batches[index]
            TorLiveFlow.start(
                TorFlowStageId.BATCH,
                "${index + 1}/${batches.size}",
                listOf(
                    "batch" to "${index + 1}/${batches.size}",
                    "bridges" to batch.joinToString { it.label },
                    "mode" to if (processUp && torSettings.singleProcess) "control-swap" else "fresh",
                ),
            )
            TorStatusStore.update(
                TorPhase.BRIDGING,
                0,
                "WebTunnel batch ${index + 1}/${batches.size} · ${batch.size} bridge(s)",
            )
            try {
                val swapped = processUp && torSettings.singleProcess && daemon.isRunning() &&
                    daemon.swapBridges(batch, TorDaemon.BRIDGE_BOOTSTRAP_TIMEOUT_MS, onProgress)
                if (!swapped) {
                    daemon.start(
                        settings = torSettings,
                        bridges = batch,
                        listenSocksPort = socksPort,
                        timeoutMs = TorDaemon.BRIDGE_BOOTSTRAP_TIMEOUT_MS,
                        fragmentProxyPort = fragmentPort,
                        upstreamSocksPort = upstreamSocksPort,
                        keepOnFailure = torSettings.singleProcess,
                        onProgress = onProgress,
                    )
                }
                lastBridges = batch
                TorLiveFlow.done(TorFlowStageId.BATCH, facts = listOf("cache" to if (daemon.lastStartWasCold) "cold" else "warm"))
                if (blameFragmentOnSuccess && torSettings.fragmentMode == TorEngineSettings.FRAGMENT_AUTO) {
                    engineStore.ptProxyUnsupported = true
                }
                return resolveUsedBridge(batch)
            } catch (error: Throwable) {
                if (error is CancellationException && error !is TimeoutCancellationException) {
                    throw error
                }
                lastError = error
                processUp = daemon.isRunning()
                if (error is TorPtCrashLoopException && fragmentPort > 0) {
                    LogBus.append("W/Tor: PT crash loop with fragment proxy; retrying without fragment")
                    blameFragmentOnSuccess = true
                    stopFragmentProxy()
                    fragmentPort = 0
                    TorLiveFlow.branch("batch ${index + 1}", "PT crash loop with fragment", "retry without fragment")
                    publishFragment(torSettings, 0)
                    processUp = false
                    continue
                }
                if (error is TorPtProxyRefusedException && fragmentPort > 0) {
                    LogBus.append("W/Tor: PT refused fragment proxy; retrying without fragment")
                    if (torSettings.fragmentMode == TorEngineSettings.FRAGMENT_AUTO) engineStore.ptProxyUnsupported = true
                    stopFragmentProxy()
                    fragmentPort = 0
                    TorLiveFlow.branch("batch ${index + 1}", "PT refused fragment proxy", "retry without fragment")
                    publishFragment(torSettings, 0)
                    processUp = false
                    continue
                }
                if (error is TorPtCrashLoopException) {
                    runCatching { daemon.stop() }
                    throw error
                }
                scoreStore.recordFailure(networkKey, batch)
                LogBus.append("W/Tor: batch ${index + 1} failed: ${error.message.orEmpty()}")
                if (!torSettings.singleProcess) runCatching { daemon.stop() }
                TorLiveFlow.branch(
                    "batch ${index + 1}/${batches.size}",
                    error.message.orEmpty(),
                    if (index + 1 < batches.size) "batch ${index + 2}" else "exhausted",
                )
                index++
            }
        }
        runCatching { daemon.stop() }
        throw IllegalStateException(
            lastError?.message?.ifBlank { null } ?: "None of the WebTunnel bridges bootstrapped",
            lastError,
        )
    }

    private fun startWatchdog(torSettings: TorEngineSettings) {
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            while (isActive && active.get()) {
                delay(WATCHDOG_INTERVAL_MS)
                if (!active.get() || !daemon.isRunning()) break
                val inGrace = connectedAt == 0L || System.currentTimeMillis() - connectedAt < WATCHDOG_GRACE_MS
                val ok = socksCheck(socksPort)
                if (ok) {
                    watchdogFailures = 0
                    if (!inGrace) maybeApplyFastRelays(torSettings)
                    maybeMeasureThroughput(torSettings)
                    if (!inGrace) maybeSwapSlowCircuit(torSettings)
                    maybeRefreshBridges(torSettings)
                } else if (!inGrace) {
                    watchdogFailures++
                    LogBus.append("W/Tor watchdog check failed ($watchdogFailures/$WATCHDOG_MAX_FAILURES)")
                    if (watchdogFailures == WATCHDOG_NEWNYM_AFTER) daemon.signal("NEWNYM")
                    if (watchdogFailures >= WATCHDOG_MAX_FAILURES) {
                        if (active.compareAndSet(true, false)) {
                            cleanupRuntime()
                            onStopped("Tor circuit stalled")
                        }
                        break
                    }
                }
            }
        }
    }

    private fun maybeApplyFastRelays(settings: TorEngineSettings) {
        if (fastRelaysApplied) return
        fastRelaysApplied = true
        if (!settings.fastRelays) return
        var list = engineStore.fastRelayList.split(',').filter { it.length == 40 }
        if (list.size < TorFastRelays.MIN_USABLE || System.currentTimeMillis() - engineStore.fastRelayAt > TorFastRelays.REFRESH_MS) {
            val body = daemon.controlBigInfo("ns/all")
            val picked = body?.let { TorFastRelays.pickMiddles(TorFastRelays.parse(it)) }.orEmpty()
            if (picked.size >= TorFastRelays.MIN_USABLE) {
                list = picked
                engineStore.fastRelayList = picked.joinToString(",")
            }
        }
        val conf = TorFastRelays.middleNodesConf(list)
        val ok = daemon.setConf(conf)
        if (ok && list.size >= TorFastRelays.MIN_USABLE) daemon.signal("NEWNYM")
    }

    private fun maybeMeasureThroughput(settings: TorEngineSettings) {
        if (!settings.throughputScoring || throughputMeasured) return
        val bridge = sessionBridge ?: return
        throughputMeasured = true
        TorLiveFlow.start(TorFlowStageId.THROUGHPUT, "256 KB probe")
        val kbps = runCatching { TorThroughputProbe.measureKbps(socksPort) }.getOrDefault(0)
        if (kbps > 0) {
            TorLiveFlow.done(TorFlowStageId.THROUGHPUT, "$kbps KB/s", listOf("bridge" to bridge.label))
            scoreStore.recordThroughput(sessionNetworkKey, bridge, kbps)
        } else {
            TorLiveFlow.fail(TorFlowStageId.THROUGHPUT, "probe failed")
        }
    }

    private fun maybeSwapSlowCircuit(settings: TorEngineSettings) {
        if (!settings.slowCircuitSwap) return
        val read = daemon.controlInfo("traffic/read")
            ?.let { Regex("""traffic/read=(\d+)""").find(it)?.groupValues?.get(1)?.toLongOrNull() } ?: return
        val now = System.currentTimeMillis()
        val prevBytes = lastTrafficRead
        val prevAt = lastTrafficAt
        lastTrafficRead = read
        lastTrafficAt = now
        if (prevAt == 0L || read < prevBytes || now <= prevAt) return
        val delta = read - prevBytes
        val kbps = ((delta / 1024.0) / ((now - prevAt) / 1000.0)).toInt()
        val slowUnderLoad = delta >= SLOW_LOAD_BYTES && kbps < SLOW_KBPS
        slowTicks = if (slowUnderLoad) slowTicks + 1 else 0
        if (slowTicks >= 2 && now - lastSlowSwapAt >= SLOW_SWAP_MIN_INTERVAL_MS) {
            slowTicks = 0
            lastSlowSwapAt = now
            LogBus.append("I/Tor: slow circuits ($kbps KB/s); SIGNAL NEWNYM")
            daemon.signal("NEWNYM")
        }
    }

    private fun maybeRefreshBridges(settings: TorEngineSettings) {
        if (!settings.bridgeRefresh) return
        runCatching {
            TorBridgeRefresh.run(
                settings = settings.copy(socksPort = socksPort),
                existingRefreshed = engineStore.refreshedBridges,
                lastRefreshAt = engineStore.lastRefreshAt,
            ) { updated, at ->
                engineStore.refreshedBridges = updated
                engineStore.lastRefreshAt = at
            }
        }
    }

    private fun socksCheck(port: Int): Boolean = runCatching {
        Socket(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))).use { socket ->
            socket.soTimeout = WATCHDOG_TIMEOUT_MS
            socket.connect(InetSocketAddress.createUnresolved(WATCHDOG_HOST, 80), WATCHDOG_TIMEOUT_MS)
            socket.getOutputStream().apply {
                write("HEAD /generate_204 HTTP/1.0\r\nHost: $WATCHDOG_HOST\r\n\r\n".toByteArray(Charsets.US_ASCII))
                flush()
            }
            socket.getInputStream().read() >= 0
        }
    }.getOrDefault(false)

    private fun resolveUsedBridge(batch: List<WebTunnelBridge>): WebTunnelBridge? {
        if (batch.size == 1) return batch.first()
        val used = runCatching { daemon.usedBridgeFingerprints() }.getOrDefault(emptyList())
        return used.firstNotNullOfOrNull { fp -> batch.firstOrNull { it.fingerprint == fp } }
    }

    private fun orderedBridges(
        torSettings: TorEngineSettings,
        networkKey: String,
        publish: Boolean = false,
    ): List<WebTunnelBridge> {
        val bundled = WebTunnelBridgeCatalog.loadBundled(appContext)
        val refreshed = WebTunnelBridgeParser.parseAll(engineStore.refreshedBridges)
        val merged = WebTunnelBridgeCatalog.merge(
            userLines = torSettings.bridgeLines,
            lastGoodRaw = engineStore.lastGoodBridge(networkKey),
            bundled = bundled,
            refreshed = refreshed,
        )
        val scores = scoreStore.scores(networkKey)
        val now = System.currentTimeMillis()
        if (publish) {
            TorLiveFlow.done(
                TorFlowStageId.POOL,
                "${merged.size} bridges",
                listOf(
                    "last-good" to if (engineStore.lastGoodBridge(networkKey).isBlank()) "0" else "1",
                    "pasted" to WebTunnelBridgeParser.parseAll(torSettings.bridgeLines).size.toString(),
                    "bundled" to bundled.size.toString(),
                    "refreshed" to refreshed.size.toString(),
                ),
            )
        }
        return TorBridgeRanking.order(merged, scores, now)
    }

    private fun publishFragment(settings: TorEngineSettings, port: Int) {
        if (port > 0) {
            TorLiveFlow.done(
                TorFlowStageId.FRAGMENT,
                "127.0.0.1:$port",
                listOf(
                    "mode" to settings.fragmentMode,
                    "effective" to "on",
                    "port" to port.toString(),
                    "chunk" to "${settings.fragmentPacket} · ${settings.fragmentLength}B · ${settings.fragmentDelayMs}ms",
                ),
            )
        } else {
            val why = if (settings.fragmentMode == TorEngineSettings.FRAGMENT_OFF) "off" else "bypassed"
            TorLiveFlow.skip(TorFlowStageId.FRAGMENT, why)
        }
    }

    private fun currentNetworkKey(): String =
        NetworkKind.current(appContext) ?: "unknown"

    companion object {
        private const val MAX_BATCHES = 3
        private const val WATCHDOG_INTERVAL_MS = 60_000L
        private const val WATCHDOG_GRACE_MS = 60_000L
        private const val WATCHDOG_TIMEOUT_MS = 15_000
        private const val WATCHDOG_MAX_FAILURES = 5
        private const val WATCHDOG_NEWNYM_AFTER = 3
        private const val SLOW_LOAD_BYTES = 3L * 1024 * 1024
        private const val SLOW_KBPS = 150
        private const val SLOW_SWAP_MIN_INTERVAL_MS = 120_000L
        private const val WATCHDOG_HOST = "clients3.google.com"

        private val LIVE_LOCK = Any()
        @Volatile private var liveInstance: TorController? = null

        fun wireRuntime(context: Context, settingsRepository: SettingsRepository) {
            val app = context.applicationContext
            TorEngineStore(app).syncRuntime()
            TorRuntime.setSettings(settingsRepository.settings.value.tor)
            TorRuntime.updateSettingsAction = { transform ->
                settingsRepository.update { cur ->
                    val nextTor = transform(cur.tor).validated()
                    TorRuntime.setSettings(nextTor)
                    cur.copy(tor = nextTor)
                }
            }
            val torReady = TorNativeRuntime.locateBinary(app, "tor", "libtor.so") != null
            val webtunnelReady = TorNativeRuntime.locateBinary(app, "webtunnel", "libwebtunnel.so") != null
            TorRuntime.setBinaryStatus(TorBinaryStatus(torReady = torReady, webtunnelReady = webtunnelReady))
            TorRuntime.scanBridgesAction = { bridges ->
                WebTunnelHandshake.scanLive(bridges, minCandidates = 1, budgetMs = 8_000L)
            }
            TorRuntime.applyLiveExitAction = { torSettings ->
                val inst = synchronized(LIVE_LOCK) { liveInstance }
                inst?.applyLiveExit(torSettings) ?: false
            }
        }
    }
}
