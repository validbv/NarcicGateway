package dev.valid7996.narcicgeteway.data.net

import dev.valid7996.narcicgeteway.core.CoreProbe
import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.domain.config.AetherProfile
import dev.valid7996.narcicgeteway.domain.config.CustomConfig
import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.platform.httpTimedTransfer
import dev.valid7996.narcicgeteway.platform.tcpConnectMillis
import dev.valid7996.narcicgeteway.platform.udpProbeMillis
import dev.valid7996.narcicgeteway.platform.tlsConnectMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

object PingService {
    @kotlin.concurrent.Volatile
    var probeOptions: () -> dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder.BuildOptions =
        { dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder.BuildOptions() }

    private const val TCP_TIMEOUT_MS = 2_500

    /** An Aether profile has no server to knock on: its core is started for the test (see AetherDelayProbe) and timed through. */
    private const val AETHER_PROBE_TIMEOUT_MS = 150_000L

    /**
     * Runs a core for an Aether profile and hands the port of its SOCKS listener to the block, whose result it returns.
     * The platform sets it; without it an Aether profile cannot be pinged.
     */
    /**
     * Keeps the no-root SNI spoof engine running (with the settings of the app) until the returned function is called;
     * null when the engine could not be started. A profile that points at 127.0.0.1:40443 has no server of its own: it
     * can only be measured while the engine is up, which is what the real delay needs. The platform sets it.
     */
    @Volatile
    var rstaSpoofLease: (suspend () -> (() -> Unit)?)? = null

    @Volatile
    var aetherTunnel: (suspend (AetherProfile, suspend (Int) -> Long) -> Long)? = null

    @Volatile
    var sniProbe: (suspend (String, String) -> Long)? = null

    /**
     * Starts the real engine of a DNS-tunnel profile (WhiteDNS, MasterDNS, DNSTT) for the test, hands the port of its
     * SOCKS listener to the block and returns the block's result: the delay of a request that really went through the
     * tunnel. It returns null when this platform cannot run that profile's engine; the platform sets it.
     */
    @Volatile
    var dnsEngineTunnel: (suspend (VpnProfile, suspend (Int) -> Long) -> Long?)? = null

    // A DNS tunnel needs minutes to scan resolvers and set up a session, and the engines share ports and (MasterDNS)
    // one global instance, so they are tested one at a time.
    private val dnsEngineLock = Mutex()

    private const val DNS_ENGINE_PROBE_TIMEOUT_MS = 200_000L

    /**
     * Runs real end-to-end HTTPS (`POST /api/locations/ping`) latency probes via Firefox VPN (`narcissus -app`)
     * for the given uppercase country codes (empty list measures all reachable locations, used for `fastest`
     * and batch Ping All). Keys are uppercase location codes (or `"REC"` for recommended) mapped to positive ms
     * or `-1L` when unreachable.
     */
    @kotlin.concurrent.Volatile
    var narcissusTunnelPing: (suspend (List<String>) -> Map<String, Long>)? = null

    /**
     * Runs Narcissus's own active-connection HTTPS test (`POST /api/test`) through the live tunnel.
     */
    @kotlin.concurrent.Volatile
    var narcissusConnectionTest: (suspend () -> dev.valid7996.narcicgeteway.domain.narcissus.NarcissusConnectionTestResult?)? = null

    private val narcissusLock = Mutex()

    private const val NARCISSUS_PROBE_TIMEOUT_MS = 155_000L

    /** Fetches live URnetwork provider countries (platform uses `liburnetwork.so -api locations` when available). */
    @kotlin.concurrent.Volatile
    var urnetworkLocations: (suspend () -> List<dev.valid7996.narcicgeteway.domain.config.UrnetworkLocation>)? = null

    /** Measures URnetwork reachability + active countries for a batch of URnetwork profiles. */
    @kotlin.concurrent.Volatile
    var urnetworkProbe: (suspend (List<VpnProfile>) -> Map<String, Long>)? = null

    /** Measures TunnelBear OpenVPN TLS-over-split reachability and caches healthy backend IPs. */
    @kotlin.concurrent.Volatile
    var tunnelBearProbe: (suspend (VpnProfile) -> Long)? = null

    /** Measures Windscribe WireGuard/OpenVPN endpoint reachability/RTT across platforms. */
    @kotlin.concurrent.Volatile
    var windscribeProbe: (suspend (VpnProfile) -> Long)? = null

    /** Measures real HTTP RTT through Geph5 (`geph5-client`) one country at a time. */
    @kotlin.concurrent.Volatile
    var gephProbe: (suspend (VpnProfile) -> Long)? = null

    /** Measures real HTTP RTT through Cloudflare WARP (`tools/warp-core`). */
    @kotlin.concurrent.Volatile
    var warpProbe: (suspend (VpnProfile) -> Long)? = null

    /** Measures real HTTP RTT through Daffodil (`opera-proxy`). */
    @kotlin.concurrent.Volatile
    var goleNargesProbe: (suspend (VpnProfile) -> Long)? = null

    /** Measures real CONNECT + HTTP 204 RTT through a VeePN free guest proxy of the region. */
    @kotlin.concurrent.Volatile
    var veepnProbe: (suspend (VpnProfile) -> Long)? = null

    /** Performs real 4-step SoftEther SSL-VPN handshake probe (`/vpnsvc/connect.cgi`). */
    @kotlin.concurrent.Volatile
    var softEtherProbe: (suspend (VpnProfile) -> dev.valid7996.narcicgeteway.domain.softether.SoftEtherProbeResult)? = null

    private const val TUNNELBEAR_PROBE_CONCURRENCY = 8

    private val DNS_TUNNEL_KINDS = setOf(VpnManager.KIND_DNS_TUNNEL, VpnManager.KIND_MASTERDNS, VpnManager.KIND_WHITEDNS)

    private const val REAL_PING_CONCURRENCY = 16

    private const val GEO_CONCURRENCY = 8

    const val FAILED_PING = -1

    /**
     * Stored ping for engines that can only be measured through their own
     * live tunnel (Lantern): not a failure, so the UI must not call it a
     * timeout — it shows "connect first" until that entry is the active
     * connection and a real through-tunnel measurement exists.
     */
    const val NEEDS_CONNECTION_PING = -2

    /**
     * Stored ping for VeePN when no usable guest state exists yet (guest
     * sync never ran, or the API was unreachable even through the Lantern
     * bootstrap): not a measured timeout, so the UI must not call it
     * Timeout — it shows "guest sync" until sync produces real servers.
     */
    const val NEEDS_GUEST_SYNC_PING = -3

    private const val PRECHECK_TIMEOUT_MS = 2_200

    private const val PROBE_TIMEOUT_MS = 5_500L

    private const val FIRST_PROBE_TIMEOUT_MS = 3_800L

    private const val FALLBACK_PROBE_TIMEOUT_MS = 2_200L

    private const val REQUEST_PROBE_TIMEOUT_MS = 10_000

    private const val CUSTOM_PROBE_CONCURRENCY = 16

    suspend fun tcpPing(host: String, port: Int, timeoutMs: Int = TCP_TIMEOUT_MS): Long =
        withContext(Dispatchers.IO) { tcpConnectMillis(host, port, timeoutMs) }

    suspend fun realDelay(
        profile: VpnProfile,
        url: String = NetworkInfoRepository.DELAY_TEST_URL,
        chainConfig: (VpnProfile) -> String? = { null },
    ): Long = withContext(Dispatchers.IO) { measureProfile(profile, url, chainConfig) }

    suspend fun activeConnectionHealth(
        url: String = NetworkInfoRepository.DELAY_TEST_URL,
    ): CoreProbe.DelayOutcome = withContext(Dispatchers.IO) {
        val first = probeActiveConnection(url)
        if (first.ok) return@withContext first
        if (url == NetworkInfoRepository.DELAY_TEST_URL) {
            val second = probeActiveConnection(NetworkInfoRepository.DELAY_TEST_URL3)
            if (second.ok) return@withContext second
            val third = probeActiveConnection(NetworkInfoRepository.DELAY_TEST_URL2)
            if (third.ok) return@withContext third
            return@withContext CoreProbe.DelayOutcome(-1L, third.error ?: second.error ?: first.error)
        } else if (url != NetworkInfoRepository.DELAY_TEST_URL2) {
            val second = probeActiveConnection(NetworkInfoRepository.DELAY_TEST_URL2)
            if (second.ok) return@withContext second
            return@withContext CoreProbe.DelayOutcome(-1L, second.error ?: first.error)
        }
        first
    }

    private suspend fun probeActiveConnection(url: String): CoreProbe.DelayOutcome {
        if (VpnManager.activeKind.value == VpnManager.KIND_NARCISSUS) {
            val testHook = narcissusConnectionTest
            if (testHook != null) {
                val res = try {
                    testHook()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    currentCoroutineContext().ensureActive()
                    LogBus.append("W/PingService Firefox VPN test failed: ${e.message}")
                    null
                }
                if (res != null) {
                    return if (res.ok) {
                        CoreProbe.DelayOutcome(res.effectiveDelayMs, null)
                    } else {
                        CoreProbe.DelayOutcome(-1L, res.error.ifBlank { "Firefox VPN connection test failed" })
                    }
                }
            }
        }
        if (runsXrayCore(VpnManager.activeKind.value)) {
            return try {
                CoreProbe.measureDelayDetailed(url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                currentCoroutineContext().ensureActive()
                CoreProbe.DelayOutcome(-1L, e.message)
            }
        }
        return try {
            val timing = httpTimedTransfer(
                url,
                socksPort = VpnManager.activeSocksPort,
                upload = false,
                uploadBytes = 0,
                connectTimeoutMs = 4_000,
                readTimeoutMs = 4_000,
            )
            CoreProbe.DelayOutcome((timing.ttfbNanos / 1_000_000).coerceAtLeast(1), null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            currentCoroutineContext().ensureActive()
            CoreProbe.DelayOutcome(-1L, e.message ?: e.toString())
        }
    }

    fun runsXrayCore(kind: String?): Boolean =
        kind == null || kind == VpnManager.KIND_XRAY || kind == VpnManager.KIND_SNISPOOF ||
            kind == VpnManager.KIND_CROSS_CHAIN

    suspend fun realDelayOfActiveConnection(
        url: String = NetworkInfoRepository.DELAY_TEST_URL,
    ): Long = withContext(Dispatchers.IO) {
        val first = probeActiveConnection(url)
        if (first.ok && first.ms > 0) return@withContext first.ms

        if (url == NetworkInfoRepository.DELAY_TEST_URL) {
            val second = probeActiveConnection(NetworkInfoRepository.DELAY_TEST_URL3)
            if (second.ok && second.ms > 0) return@withContext second.ms
            val third = probeActiveConnection(NetworkInfoRepository.DELAY_TEST_URL2)
            if (third.ok && third.ms > 0) return@withContext third.ms
        } else if (url != NetworkInfoRepository.DELAY_TEST_URL2) {
            val second = probeActiveConnection(NetworkInfoRepository.DELAY_TEST_URL2)
            if (second.ok && second.ms > 0) return@withContext second.ms
        }

        -1L
    }

    suspend fun measureAll(
        profiles: List<VpnProfile>,
        useRealDelay: Boolean,

        concurrency: Int = REAL_PING_CONCURRENCY,
        delayUrl: String = NetworkInfoRepository.DELAY_TEST_URL,

        chainConfig: (VpnProfile) -> String? = { null },
        detectCountry: Boolean = false,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        onResult: (id: String, ms: Int?, countryCode: String?) -> Unit,

    ) = withContext(Dispatchers.IO) {
        val realPermits = concurrency.takeIf { it in 1..128 } ?: REAL_PING_CONCURRENCY
        val url = delayUrl.ifBlank { NetworkInfoRepository.DELAY_TEST_URL }
        val permits = Semaphore(if (useRealDelay) realPermits else realPermits * 2)

        val customPermits = Semaphore(minOf(realPermits, CUSTOM_PROBE_CONCURRENCY))
        val geoPermits = Semaphore(GEO_CONCURRENCY)

        val targets = profiles.filterNot {
            ((it.isManagedTunnel && !it.isSingBoxConfig && !it.isSniSpoof && !it.isNoRootSniSpoof &&
                !it.isMhrvRelay && !it.isSstp && !it.isDnsBasedTunnel && !it.isIkev2 &&
                !it.isOpenConnect && !it.isOpenVpn)) || it.isAether || it.isNarcissus || it.isUrnetwork || it.isTunnelBear || it.isWindscribe || it.isGeph || it.isWarp || it.isGoleNarges || it.isProton || it.isArgo || it.isSoftEther || it.isVeepn || it.isMitm
        }
        val aetherTargets = profiles.filter { it.isAether }
        val narcissusTargets = profiles.filter { it.isNarcissus }
        val urnetworkTargets = profiles.filter { it.isUrnetwork }
        val tunnelBearTargets = profiles.filter { it.isTunnelBear }
        val windscribeTargets = profiles.filter { it.isWindscribe }
        val gephTargets = profiles.filter { it.isGeph }
        val warpTargets = profiles.filter { it.isWarp }
        val goleNargesTargets = profiles.filter { it.isGoleNarges }
        val protonTargets = profiles.filter { it.isProton }
        val argoTargets = profiles.filter { it.isArgo }
        val softEtherTargets = profiles.filter { it.isSoftEther }
        val veepnTargets = profiles.filter { it.isVeepn }
        val lanternTargets = profiles.filter { it.isLantern }
        val narcicTgTargets = profiles.filter { it.isNarcicTg }
        val aetherPermits = Semaphore(1)
        val tunnelBearPermits = Semaphore(TUNNELBEAR_PROBE_CONCURRENCY)
        val windscribePermits = Semaphore(3)
        val gephPermits = Semaphore(1)
        val warpPermits = Semaphore(1)
        val goleNargesPermits = Semaphore(1)
        val protonPermits = Semaphore(minOf(realPermits, 3))
        val argoPermits = Semaphore(minOf(realPermits, 4))
        val softEtherPermits = Semaphore(16)
        val veepnPermits = Semaphore(3)
        val total = targets.size + aetherTargets.size + narcissusTargets.size + urnetworkTargets.size + tunnelBearTargets.size + windscribeTargets.size + gephTargets.size + warpTargets.size + goleNargesTargets.size + protonTargets.size + argoTargets.size + softEtherTargets.size + veepnTargets.size + lanternTargets.size + narcicTgTargets.size
        var done = 0
        val doneLock = Semaphore(1)
        onProgress(0, total)
        val batchLease = if (targets.any { it.isSniSpoof || it.isNoRootSniSpoof || SniSpoofConfig.isSpoofTarget(it.address, it.port) }) rstaSpoofLease?.invoke() else null
        try {
            coroutineScope {
                val geoParent = this
                val aetherJobs = aetherTargets.map { profile ->
                    launch(Dispatchers.IO) {
                        // One core at a time: the cores share the exit proxy and the key files.
                        val ms = aetherPermits.withPermit { aetherDelay(profile, url) }
                        onResult(profile.id, if (ms > 0) ms.toInt() else FAILED_PING, profile.countryCode)
                        doneLock.withPermit { onProgress(++done, total) }
                    }
                }
                val tunnelBearJobs = tunnelBearTargets.map { profile ->
                    launch(Dispatchers.IO) {
                        val ms = tunnelBearPermits.withPermit { tunnelBearDelay(profile, url) }
                        onResult(profile.id, if (ms > 0) ms.toInt() else FAILED_PING, profile.countryCode)
                        doneLock.withPermit { onProgress(++done, total) }
                    }
                }
                val windscribeJobs = windscribeTargets.map { profile ->
                    launch(Dispatchers.IO) {
                        val ms = windscribePermits.withPermit { windscribeDelay(profile, url) }
                        onResult(profile.id, if (ms > 0) ms.toInt() else FAILED_PING, profile.countryCode)
                        doneLock.withPermit { onProgress(++done, total) }
                    }
                }
                val gephJobs = gephTargets.map { profile ->
                    launch(Dispatchers.IO) {
                        val ms = gephPermits.withPermit { gephDelay(profile, url) }
                        onResult(profile.id, if (ms > 0) ms.toInt() else FAILED_PING, profile.countryCode)
                        doneLock.withPermit { onProgress(++done, total) }
                    }
                }
                // One live tunnel, one measurement: lanternDelay returns
                // NEEDS_CONNECTION_PING unless Lantern is the active engine,
                // and the caller narrows ping-all to the active entry so a
                // location never inherits another location's ping.
                val lanternJobs = lanternTargets.map { profile ->
                    launch(Dispatchers.IO) {
                        val ms = lanternDelay(url)
                        onResult(
                            profile.id,
                            when {
                                ms > 0 -> ms.toInt()
                                ms == NEEDS_CONNECTION_PING.toLong() -> NEEDS_CONNECTION_PING
                                else -> FAILED_PING
                            },
                            profile.countryCode,
                        )
                        doneLock.withPermit { onProgress(++done, total) }
                    }
                }
                // Real TCP ping to a Telegram DC; same value for the three
                // gateway modes because they share the same uplink.
                val narcicTgJobs = narcicTgTargets.map { profile ->
                    launch(Dispatchers.IO) {
                        val ms = dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTg.pingDc() ?: -1L
                        onResult(profile.id, if (ms > 0) ms.toInt() else FAILED_PING, profile.countryCode)
                        doneLock.withPermit { onProgress(++done, total) }
                    }
                }
                val warpJobs = warpTargets.map { profile ->
                    launch(Dispatchers.IO) {
                        val ms = warpPermits.withPermit { warpDelay(profile, url) }
                        onResult(profile.id, if (ms > 0) ms.toInt() else FAILED_PING, profile.countryCode)
                        doneLock.withPermit { onProgress(++done, total) }
                    }
                }
                val goleNargesJobs = goleNargesTargets.map { profile ->
                    launch(Dispatchers.IO) {
                        val ms = goleNargesPermits.withPermit { goleNargesDelay(profile, url) }
                        onResult(profile.id, if (ms > 0) ms.toInt() else FAILED_PING, profile.countryCode)
                        doneLock.withPermit { onProgress(++done, total) }
                    }
                }
                val softEtherJobs = softEtherTargets.map { profile ->
                    launch(Dispatchers.IO) {
                        val ms = softEtherPermits.withPermit { softEtherDelay(profile) }
                        onResult(profile.id, if (ms > 0) ms.toInt() else FAILED_PING, profile.countryCode)
                        doneLock.withPermit { onProgress(++done, total) }
                    }
                }
                val veepnJobs = veepnTargets.map { profile ->
                    launch(Dispatchers.IO) {
                        val ms = veepnPermits.withPermit { veepnDelay(profile, url) }
                        onResult(
                            profile.id,
                            when {
                                ms > 0 -> ms.toInt()
                                ms == NEEDS_GUEST_SYNC_PING.toLong() -> NEEDS_GUEST_SYNC_PING
                                else -> FAILED_PING
                            },
                            profile.countryCode,
                        )
                        doneLock.withPermit { onProgress(++done, total) }
                    }
                }
                val protonJobs = protonTargets.map { profile ->
                    launch(Dispatchers.IO) {
                        val ms = protonPermits.withPermit { protonDelay(profile, url) }
                        onResult(profile.id, if (ms > 0) ms.toInt() else FAILED_PING, profile.countryCode)
                        doneLock.withPermit { onProgress(++done, total) }
                    }
                }
                val argoBatch = dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.probeBatchAction
                val argoJobs = if (argoTargets.isEmpty()) {
                    emptyList()
                } else if (argoBatch != null) {
                    listOf(
                        launch(Dispatchers.IO) {
                            val byEndpointId = HashMap<String, MutableList<VpnProfile>>()
                            val unparsed = ArrayList<VpnProfile>()
                            for (profile in argoTargets) {
                                val ep = profile.argoSettings()
                                if (ep != null) {
                                    byEndpointId.getOrPut(ep.endpointId) { ArrayList() }.add(profile)
                                } else {
                                    unparsed += profile
                                }
                            }
                            for (profile in unparsed) {
                                onResult(profile.id, FAILED_PING, profile.countryCode)
                                doneLock.withPermit { onProgress(++done, total) }
                            }
                            val endpoints = byEndpointId.values.mapNotNull { it.firstOrNull()?.argoSettings() }
                            if (endpoints.isNotEmpty()) {
                                val resolved = java.util.Collections.synchronizedSet(HashSet<String>())
                                argoBatch(endpoints) { epId, ms, cc ->
                                    val list = byEndpointId[epId].orEmpty()
                                    if (list.isNotEmpty() && resolved.add(epId)) {
                                        val latency = if (ms > 0L) ms.toInt() else FAILED_PING
                                        for (vp in list) {
                                            onResult(vp.id, latency, cc.ifBlank { vp.countryCode.orEmpty() }.ifBlank { null })
                                            doneLock.withPermit { onProgress(++done, total) }
                                        }
                                    }
                                }
                                for ((epId, list) in byEndpointId) {
                                    if (epId !in resolved) {
                                        for (vp in list) {
                                            onResult(vp.id, FAILED_PING, vp.countryCode)
                                            doneLock.withPermit { onProgress(++done, total) }
                                        }
                                    }
                                }
                            }
                        },
                    )
                } else {
                    argoTargets.map { profile ->
                        launch(Dispatchers.IO) {
                            val ms = argoPermits.withPermit { argoDelay(profile) }
                            onResult(profile.id, if (ms > 0) ms.toInt() else FAILED_PING, profile.countryCode)
                            doneLock.withPermit { onProgress(++done, total) }
                        }
                    }
                }
                val narcissusJobs = if (narcissusTargets.isEmpty()) {
                    emptyList()
                } else {
                    listOf(
                        launch(Dispatchers.IO) {
                            val delays = narcissusBatchDelay(narcissusTargets)
                            for (profile in narcissusTargets) {
                                val ms = delays[profile.id] ?: -1L
                                onResult(profile.id, if (ms > 0) ms.toInt() else FAILED_PING, profile.countryCode)
                                doneLock.withPermit { onProgress(++done, total) }
                            }
                        },
                    )
                }
                val urnetworkJobs = if (urnetworkTargets.isEmpty()) {
                    emptyList()
                } else {
                    listOf(
                        launch(Dispatchers.IO) {
                            val delays = urnetworkBatchDelay(urnetworkTargets)
                            for (profile in urnetworkTargets) {
                                val ms = delays[profile.id] ?: -1L
                                onResult(profile.id, if (ms > 0) ms.toInt() else FAILED_PING, profile.countryCode)
                                doneLock.withPermit { onProgress(++done, total) }
                            }
                        },
                    )
                }
                val targetJobs = targets.map { profile ->
                    launch(Dispatchers.IO) {
                        val isSpoof = profile.isSniSpoof || profile.isNoRootSniSpoof || SniSpoofConfig.isSpoofTarget(profile.address, profile.port)
                        val isSealed = profile.isLocked || profile.source is dev.valid7996.narcicgeteway.domain.config.ProfileSource.Sealed
                        val isMhrv = profile.isMhrvRelay || (isSealed && profile.resolveUnsealed()?.isMhrvRelay == true)
                        val isSpecial = profile.isIkev2 || profile.isOpenConnect || profile.isOpenVpn || profile.isSstp || profile.isNarcissus || profile.isUrnetwork
                        val heavy = useRealDelay || profile.isProxyChain || isSpoof || isSealed || isMhrv || profile.isDnsBasedTunnel || isSpecial
                        val pool = if (heavy && (profile.isCustom || isSealed || isMhrv)) customPermits else permits
                        val ms = pool.withPermit {
                            if (heavy) measureProfile(profile, url, chainConfig)
                            else tcpPing(profile.address, profile.port)
                        }

                        val latency = if (ms > 0) ms.toInt() else FAILED_PING

                        onResult(profile.id, latency, profile.countryCode)
                        doneLock.withPermit { onProgress(++done, total) }

                        val addressForGeo = when {
                            profile.isIkev2 -> profile.ikev2Settings()?.server?.substringBefore(':') ?: profile.address
                            profile.isOpenConnect -> profile.openConnectSettings()?.server?.removePrefix("https://")?.removePrefix("http://")?.substringBefore('/')?.substringBefore(':') ?: profile.address
                            profile.isDnsTunnel -> profile.dnsTunnelSettings()?.domain?.split(',', '\n')?.firstOrNull()?.trim() ?: profile.address
                            profile.isMasterDns -> profile.masterDnsSettings()?.domains?.split(',', '\n')?.firstOrNull()?.trim() ?: profile.address
                            else -> profile.address
                        }

                        if (detectCountry && latency > 0 && profile.countryCode == null) {
                            geoParent.launch(Dispatchers.IO) {
                                val country = geoPermits.withPermit { GeoLookup.countryOf(addressForGeo) }
                                if (country != null) onResult(profile.id, latency, country)
                            }
                        }
                    }
                }
                (aetherJobs + narcissusJobs + urnetworkJobs + tunnelBearJobs + windscribeJobs + gephJobs + warpJobs + goleNargesJobs + softEtherJobs + veepnJobs + protonJobs + argoJobs + targetJobs).joinAll()
            }
        } finally {
            batchLease?.invoke()
        }
    }

    private suspend fun aetherDelay(profile: VpnProfile, url: String): Long {
        val runner = aetherTunnel
        val effective = profile.resolveUnsealed() ?: profile
        val settings = effective.aetherSettings() ?: return -1L
        if (runner != null) {
            return withTimeoutOrNull(AETHER_PROBE_TIMEOUT_MS) {
                runner(settings) { port ->
                    var best = -1L
                    repeat(2) {
                        val ms = try {
                            httpTimedTransfer(url, port, false, 0, REQUEST_PROBE_TIMEOUT_MS, REQUEST_PROBE_TIMEOUT_MS).ttfbNanos / 1_000_000
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            currentCoroutineContext().ensureActive()
                            -1L
                        }
                        if (ms > 0 && (best < 0 || ms < best)) best = ms.coerceAtLeast(1)
                    }
                    best
                }
            } ?: -1L
        }
        val endpoint = settings.endpointText() ?: settings.server.trim().ifBlank { profile.address.trim() }
        val host = if (endpoint.contains(':') && !endpoint.startsWith("[")) endpoint.substringBefore(':') else endpoint
        val port = if (endpoint.contains(':') && !endpoint.startsWith("[")) endpoint.substringAfter(':').toIntOrNull() ?: 2408 else profile.port.takeIf { it in 1..65535 } ?: 2408
        if (host.isNotBlank() && host != "-") {
            val wgInit = byteArrayOf(1, 0, 0, 0)
            val udp = udpProbeMillis(host, port, wgInit, 2_200)
            if (udp > 0) return udp
        }
        return -1L
    }

    private suspend fun ikev2Delay(profile: VpnProfile): Long {
        val ike = profile.ikev2Settings()
        var host = ike?.server?.trim()?.ifBlank { profile.address.trim() } ?: profile.address.trim()
        if (host.isBlank() || host == "-") return -1L
        var targetPort = 500
        if (host.contains(':') && !host.startsWith("[")) {
            val parts = host.split(':')
            host = parts[0]
            targetPort = parts.getOrNull(1)?.toIntOrNull() ?: 500
        }

        // If IKEv2 is actively connected on device, measure true end-to-end HTTP delay through tunnel
        if (VpnManager.activeKind.value == VpnManager.KIND_IKEV2 && VpnManager.deviceVpnActive()) {
            val activeOutcome = probeActiveConnection(NetworkInfoRepository.DELAY_TEST_URL)
            if (activeOutcome.ok && activeOutcome.ms > 0) return activeOutcome.ms
        }

        val spi = ByteArray(8)
        kotlin.random.Random.nextBytes(spi)
        // Standard IKE_SA_INIT probe header
        val ikePkt = spi + ByteArray(8) + byteArrayOf(33, 0x20, 34, 0x08, 0, 0, 0, 0, 0, 0, 0, 32, 0, 0, 0, 4)
        val udp500 = udpProbeMillis(host, targetPort, ikePkt, 1_500)
        if (udp500 > 0) return udp500

        if (targetPort == 500) {
            val nonEspPkt = byteArrayOf(0, 0, 0, 0) + ikePkt
            val udp4500 = udpProbeMillis(host, 4500, nonEspPkt, 1_500)
            if (udp4500 > 0) return udp4500
        }

        return -1L
    }

    private suspend fun openVpnDelay(profile: VpnProfile): Long {
        var host = profile.address.trim()
        if (host.isBlank() || host == "-") return -1L
        var port = if (profile.port in 1..65535) profile.port else 1194
        if (host.contains(':') && !host.startsWith("[")) {
            val parts = host.split(':')
            host = parts[0]
            port = parts.getOrNull(1)?.toIntOrNull() ?: port
        }

        val sessionId = ByteArray(8)
        kotlin.random.Random.nextBytes(sessionId)
        val ovpnPkt = byteArrayOf((7 shl 3).toByte()) + sessionId + byteArrayOf(0, 0, 0, 0, 1)
        val udpDelay = udpProbeMillis(host, port, ovpnPkt, 2_200)
        if (udpDelay > 0) return udpDelay

        val tls = tlsConnectMillis(host, port, 2_000)
        if (tls > 0) return tls

        return -1L
    }

    private suspend fun openConnectDelay(profile: VpnProfile): Long {
        val oc = profile.openConnectSettings()
        var host = oc?.server?.removePrefix("https://")?.removePrefix("http://")?.substringBefore('/')?.substringBefore(':')?.trim()
            ?: profile.address.trim()
        if (host.isBlank() || host == "-") return -1L
        val port = oc?.serverPort() ?: if (profile.port in 1..65535) profile.port else 443

        val tls = tlsConnectMillis(host, port, 2_500)
        if (tls > 0) return tls

        return -1L
    }

    // Used when a connection has no resolvers of its own (the engine then uses its built-in list). Public
    // resolvers come first so the probe does not depend on the first few local ones being reachable.
    private val DEFAULT_FALLBACK_RESOLVERS = listOf(
        "8.8.8.8:53",
        "1.1.1.1:53",
        "9.9.9.9:53",
        "208.67.222.222:53",
        "185.53.142.174:53",
        "217.219.162.200:53",
        "2.188.21.138:53",
        "2.188.21.70:53",
        "2.189.44.68:53",
        "2.189.44.86:53",
        "2.144.2.72:53",
        "2.144.2.154:53",
    )

    /**
     * The delay of a DNS-tunnel profile through its real engine. A resolver that answers a DNS query says nothing
     * about the tunnel behind it, so this starts the engine and times a request through it; only a platform that
     * cannot run the engine falls back to the resolver query.
     */
    private suspend fun dnsEngineDelay(profile: VpnProfile, url: String): Long {
        val live = VpnManager.activeKind.value in DNS_TUNNEL_KINDS && VpnManager.deviceVpnActive() &&
            VpnManager.status.value.serverName == profile.name
        if (live) return realDelayOfActiveConnection(url)

        val runner = dnsEngineTunnel ?: return dnsTunnelDelay(profile)
        return dnsEngineLock.withLock {
            var supported = true
            val ms = withTimeoutOrNull(DNS_ENGINE_PROBE_TIMEOUT_MS) {
                runner(profile) { port ->
                    var best = -1L
                    repeat(2) {
                        val t = try {
                            httpTimedTransfer(url, port, false, 0, REQUEST_PROBE_TIMEOUT_MS, REQUEST_PROBE_TIMEOUT_MS).ttfbNanos / 1_000_000
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            currentCoroutineContext().ensureActive()
                            -1L
                        }
                        if (t > 0 && (best < 0 || t < best)) best = t.coerceAtLeast(1)
                    }
                    best
                }.also { if (it == null) supported = false }
            }
            when {
                ms != null -> ms
                !supported -> dnsTunnelDelay(profile)
                else -> {
                    LogBus.append("W/PingService the engine of ${profile.name} did not come up in time")
                    -1L
                }
            }
        }
    }

    private suspend fun dnsTunnelDelay(profile: VpnProfile): Long {
        val master = profile.masterDnsSettings()
        val white = profile.whiteDnsSettings()
        val dnsTunnel = profile.dnsTunnelSettings()

        val domain = when {
            master != null -> master.domains.split(',', '\n', ' ').map { it.trim().trimEnd('.') }.firstOrNull { it.isNotBlank() } ?: master.domains
            white != null -> white.primaryDomain()
            dnsTunnel != null -> dnsTunnel.domain.split(',', '\n', ' ').map { it.trim().trimEnd('.') }.firstOrNull { it.isNotBlank() } ?: dnsTunnel.domain
            else -> profile.address
        }.trim().trimEnd('.')

        if (domain.isBlank() || domain == "-") return -1L

        val configuredResolvers = when {
            master != null -> master.resolvers.split(',', '\n', ' ').map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("#") }
            white != null -> white.resolverList().filter { !it.contains('/') }
            dnsTunnel != null -> dnsTunnel.resolvers.split(',', '\n', ' ').map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("#") }
            else -> emptyList()
        }
        val resolverCandidates = configuredResolvers.ifEmpty { DEFAULT_FALLBACK_RESOLVERS }

        val txId = ByteArray(2)
        kotlin.random.Random.nextBytes(txId)
        val flagsAndCounts = byteArrayOf(1, 0, 0, 1, 0, 0, 0, 0, 0, 0)
        val qName = buildList {
            domain.split('.').forEach { part ->
                if (part.isNotBlank()) {
                    add(part.length.toByte())
                    addAll(part.encodeToByteArray().toList())
                }
            }
            add(0.toByte())
        }.toByteArray()
        val qTypeAndClass = byteArrayOf(0, 1, 0, 1)
        val dnsQuery = txId + flagsAndCounts + qName + qTypeAndClass

        for (candidate in resolverCandidates.take(if (configuredResolvers.isEmpty()) 8 else 6)) {
            val raw = candidate.trim()
            val host = when {
                raw.startsWith("[") -> raw.substringAfter('[').substringBefore(']')
                ':' in raw -> raw.substringBefore(':')
                else -> raw
            }
            val port = when {
                raw.startsWith("[") -> raw.substringAfter("]:", "").toIntOrNull() ?: 53
                ':' in raw -> raw.substringAfter(':').toIntOrNull() ?: 53
                else -> 53
            }
            val delay = udpProbeMillis(host, port, dnsQuery, 2_000)
            if (delay > 0) return delay
        }

        return -1L
    }

    private suspend fun measureProfile(
        profile: VpnProfile,
        url: String,
        chainConfig: (VpnProfile) -> String? = { null },
    ): Long {
        val effective = profile.resolveUnsealed() ?: profile
        if (effective.isAether) return aetherDelay(effective, url)
        if (effective.isDnsTunnel || effective.isMasterDns || effective.isWhiteDns) return dnsEngineDelay(effective, url)
        if (effective.isIkev2) return ikev2Delay(effective)
        if (effective.isOpenConnect) return openConnectDelay(effective)
        if (effective.isTunnelBear) return tunnelBearDelay(effective, url)
        if (effective.isWindscribe) return windscribeDelay(effective, url)
        if (effective.isGeph) return gephDelay(effective, url)
        if (effective.isWarp) return warpDelay(effective, url)
        if (effective.isGoleNarges) return goleNargesDelay(effective, url)
        if (effective.isSoftEther) return softEtherDelay(effective)
        if (effective.isVeepn) return veepnDelay(effective, url)
        if (effective.isMitm) return mitmDelay(url)
        if (effective.isOutline) return outlineDelay(effective, url)
        if (effective.isProton) return protonDelay(effective, url)
        if (effective.isArgo) return argoDelay(effective)
        if (effective.isTor) return -1L
        if (effective.isLantern) return lanternDelay(url)
        if (effective.isNarcicTg) {
            return dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTg.pingDc() ?: -1L
        }
        if (effective.isOpenVpn) {
            val config = runCatching { effective.toXrayConfigJson(forSpeedtest = true) }.getOrNull()
            // A request through the real core is the answer; a port that happens to be open is not.
            if (config != null) return probeWithTimeout(effective, config, url)
            return openVpnDelay(effective)
        }
        if (effective.isSstp) {
            val sni = effective.address
            val probe = sniProbe?.invoke(effective.address, sni)
            return if (probe != null && probe > 0) probe else -1L
        }
        if (effective.isNarcissus) {
            return narcissusDelay(effective)
        }
        if (effective.isUrnetwork) {
            if (VpnManager.activeKind.value == VpnManager.KIND_URNW && VpnManager.deviceVpnActive()) {
                val activeMs = realDelayOfActiveConnection(url)
                if (activeMs > 0) return activeMs
            }
            return urnetworkBatchDelay(listOf(effective))[effective.id] ?: -1L
        }
        if (effective.isMhrvRelay) {
            val mhrv = effective.mhrvRelaySettings()
            if (mhrv != null) {
                val ip = mhrv.googleIp.trim().ifEmpty { dev.valid7996.narcicgeteway.domain.config.MhrvRelayProfile.DEFAULT_GOOGLE_IP }
                val sni = mhrv.sniList().firstOrNull()?.trim()?.ifEmpty { null }
                    ?: mhrv.frontDomain.trim().ifEmpty { dev.valid7996.narcicgeteway.domain.config.MhrvRelayProfile.DEFAULT_FRONT_DOMAIN }
                val probe = sniProbe?.invoke(ip, sni)
                return if (probe != null && probe > 0) probe else -1L
            }
        }
        if (effective.isProxyChain) {
            val config = chainConfig(effective) ?: return -1L
            return probeWithTimeout(effective, config, url)
        }

        val config = runCatching { effective.toXrayConfigJson(forSpeedtest = true) }
            .onFailure { LogBus.append("W/PingService build config failed for ${effective.name}: ${it.message}") }
            .getOrElse { return -1L }

        return probeWithTimeout(effective, config, url)
    }

    fun shouldPrecheck(profile: VpnProfile): Boolean {
        val effective = profile.resolveUnsealed() ?: profile
        if (effective.isMhrvRelay) return false
        if (effective.isAether) return false
        if (effective.isDnsTunnel || effective.isMasterDns || effective.isWhiteDns) return false
        if (effective.isIkev2) return false
        if (effective.isOpenConnect) return false
        if (effective.isOpenVpn) return false
        if (effective.isSstp) return false
        if (effective.isNarcissus) return false
        if (effective.isUrnetwork) return false
        if (effective.isGeph) return false
        if (effective.isLantern) return false
        if (effective.isWarp) return false
        if (effective.isOutline) return false
        if (effective.isProton) return false
        if (effective.isVeepn) return false
        if (effective.isMitm) return false
        if (effective.isArgo) return false
        if (effective.isProxyChain) return false
        if (effective.isSniSpoof || effective.isNoRootSniSpoof || SniSpoofConfig.isSpoofTarget(effective.address, effective.port)) return false
        if (effective.address.isBlank() || effective.address == "-") return false
        if (effective.port !in 1..65535) return false
        if (effective.isCustom) {
            val raw = effective.rawPayload() ?: return false
            return CustomConfig.tcpProbeable(raw)
        }

        (effective.source as? dev.valid7996.narcicgeteway.domain.config.ProfileSource.SingBox)?.let { src ->
            val servers = dev.valid7996.narcicgeteway.domain.config.SingBoxJson.servers(src.json)
            val server = servers.firstOrNull() ?: return false
            return !server.udp && !src.json.contains("\"detour\"")
        }
        if (effective.isSingBoxConfig) return false
        return effective.protocol !in UDP_OUTBOUND_PROTOCOLS
    }

    private val UDP_OUTBOUND_PROTOCOLS = setOf("WIREGUARD", "AMNEZIAWG", "HYSTERIA")

    private suspend fun probeWithTimeout(profile: VpnProfile, config: String, url: String): Long {
        val isSpoof = profile.isSniSpoof || profile.isNoRootSniSpoof || SniSpoofConfig.isSpoofTarget(profile.address, profile.port)
        if (!isSpoof) return probeCore(profile, config, url)
        val release = rstaSpoofLease?.invoke()
        if (release == null) {
            LogBus.append("W/PingService the SNI spoof engine did not start; ${profile.name} cannot be measured")
            return -1L
        }
        try {
            return probeCore(profile, config, url)
        } finally {
            release()
        }
    }

    private suspend fun probeCore(profile: VpnProfile, config: String, url: String): Long =
        withContext(Dispatchers.IO) {
            val isHeavy = profile.isOpenVpn || profile.isSingBoxConfig || profile.source is dev.valid7996.narcicgeteway.domain.config.ProfileSource.SingBox || config.contains("openvpn") || config.contains("singbox")
            val totalTimeout = if (isHeavy) 15_000L else PROBE_TIMEOUT_MS
            val firstTimeout = if (isHeavy) 10_000L else FIRST_PROBE_TIMEOUT_MS
            withTimeoutOrNull(totalTimeout) {
                val start = System.currentTimeMillis()
                val firstMs = withTimeoutOrNull(firstTimeout) {
                    try {
                        CoreProbe.measureOutboundDelay(config, url)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        currentCoroutineContext().ensureActive()
                        LogBus.append("W/PingService real delay failed for ${profile.name}: ${e.message}")
                        -1L
                    }
                } ?: -1L

                if (firstMs > 0) return@withTimeoutOrNull firstMs

                val elapsed = System.currentTimeMillis() - start
                val remainingTime = totalTimeout - elapsed
                // If first attempt timed out or almost exhausted time, don't waste time on fallback
                if (remainingTime < 1_500L) return@withTimeoutOrNull -1L

                val fallbackUrl = if (url != NetworkInfoRepository.DELAY_TEST_URL2) {
                    NetworkInfoRepository.DELAY_TEST_URL2
                } else {
                    "http://cp.cloudflare.com/generate_204"
                }

                val fallbackTimeout = minOf(remainingTime, if (isHeavy) 5_000L else FALLBACK_PROBE_TIMEOUT_MS)
                withTimeoutOrNull(fallbackTimeout) {
                    try {
                        CoreProbe.measureOutboundDelay(config, fallbackUrl)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        currentCoroutineContext().ensureActive()
                        LogBus.append("W/PingService fallback delay failed for ${profile.name}: ${e.message}")
                        -1L
                    }
                } ?: -1L
            } ?: run {
                LogBus.append("W/PingService real delay timed out for ${profile.name}")
                -1L
            }
        }

    internal fun resolveNarcissusDelay(profile: NarcissusProfile, results: Map<String, Long>): Long {
        if (results.isEmpty()) return -1L
        val ms = when {
            profile.isFastest -> results.values.filter { it > 0L }.minOrNull() ?: -1L
            profile.isRecommended -> results[NarcissusProfile.CODE_RECOMMENDED_CODE] ?: -1L
            else -> results[profile.countryCode.trim().uppercase()] ?: -1L
        }
        return if (ms > 0L) ms else -1L
    }

    private suspend fun narcissusDelay(profile: VpnProfile): Long =
        narcissusBatchDelay(listOf(profile))[profile.id] ?: -1L

    private suspend fun narcissusBatchDelay(profiles: List<VpnProfile>): Map<String, Long> {
        if (profiles.isEmpty()) return emptyMap()
        val pingFn = narcissusTunnelPing ?: return profiles.associate { it.id to -1L }
        val parsed = profiles.mapNotNull { profile ->
            profile.narcissusSettings()?.let { profile to it }
        }
        if (parsed.isEmpty()) return profiles.associate { it.id to -1L }
        val queryCodes = if (parsed.any { (_, np) -> np.isFastest }) {
            emptyList()
        } else {
            parsed.mapNotNull { (_, np) -> np.pingQueryCode() }.distinct()
        }
        val results = narcissusLock.withLock {
            withTimeoutOrNull(NARCISSUS_PROBE_TIMEOUT_MS) {
                try {
                    pingFn(queryCodes)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    currentCoroutineContext().ensureActive()
                    LogBus.append("W/PingService Firefox VPN ping failed: ${e.message}")
                    emptyMap()
                }
            }
        }.orEmpty()
        return profiles.associate { profile ->
            val np = profile.narcissusSettings()
            profile.id to if (np != null) resolveNarcissusDelay(np, results) else -1L
        }
    }

    private suspend fun urnetworkBatchDelay(profiles: List<VpnProfile>): Map<String, Long> {
        if (profiles.isEmpty()) return emptyMap()
        val hook = urnetworkProbe
        if (hook != null) {
            val probed = withTimeoutOrNull(45_000L) {
                try {
                    hook(profiles)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    currentCoroutineContext().ensureActive()
                    null
                }
            }
            if (probed != null) return probed
        }
        val tls = tlsConnectMillis("api.bringyour.com", 443, 2_500)
        return profiles.associate { it.id to tls }
    }

    private suspend fun tunnelBearDelay(profile: VpnProfile, url: String): Long {
        if (VpnManager.activeKind.value == VpnManager.KIND_XRAY &&
            VpnManager.deviceVpnActive() &&
            VpnManager.status.value.serverName == profile.name
        ) {
            val activeMs = realDelayOfActiveConnection(url)
            if (activeMs > 0) return activeMs
        }
        val probe = tunnelBearProbe
        if (probe != null) {
            val ms = withTimeoutOrNull(12_000L) {
                try {
                    probe(profile)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    currentCoroutineContext().ensureActive()
                    -1L
                }
            } ?: -1L
            if (ms > 0) return ms
        }
        return -1L
    }

    private suspend fun windscribeDelay(profile: VpnProfile, url: String): Long {
        if (VpnManager.activeKind.value == VpnManager.KIND_XRAY &&
            VpnManager.deviceVpnActive() &&
            VpnManager.status.value.serverName == profile.name
        ) {
            val activeMs = realDelayOfActiveConnection(url)
            if (activeMs > 0) return activeMs
        }
        val probe = windscribeProbe
        if (probe != null) {
            val ms = withTimeoutOrNull(15_000L) {
                try {
                    probe(profile)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    currentCoroutineContext().ensureActive()
                    -1L
                }
            } ?: -1L
            if (ms > 0) return ms
        }
        return -1L
    }

    /**
     * Real Lantern ping: an HTTP request timed through the core's mixed
     * SOCKS inbound (127.0.0.1:10970), the same path traffic takes — this
     * is the number the home screen shows. There is no standalone probe:
     * the core owns server selection, so a location can only be measured
     * while it is the connected entry. When Lantern is not the active
     * engine this returns [NEEDS_CONNECTION_PING] instead of a fake
     * timeout; when it is active but the SOCKS path fails, -1 (a real
     * failure).
     */
    private suspend fun lanternDelay(url: String): Long {
        if (VpnManager.activeKind.value != VpnManager.KIND_LANTERN) {
            return NEEDS_CONNECTION_PING.toLong()
        }
        val urls = listOf(
            url,
            NetworkInfoRepository.DELAY_TEST_URL3,
            NetworkInfoRepository.DELAY_TEST_URL2,
        ).distinct()
        for (candidate in urls) {
            val ms = try {
                val timing = httpTimedTransfer(
                    candidate,
                    socksPort = dev.valid7996.narcicgeteway.domain.config.LanternDefaults.SOCKS_PORT,
                    upload = false,
                    uploadBytes = 0,
                    connectTimeoutMs = 4_000,
                    readTimeoutMs = 4_000,
                )
                (timing.ttfbNanos / 1_000_000).coerceAtLeast(1)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                currentCoroutineContext().ensureActive()
                -1L
            }
            if (ms > 0) return ms
        }
        return -1L
    }

    private suspend fun gephDelay(profile: VpnProfile, url: String): Long {
        if (VpnManager.activeKind.value == VpnManager.KIND_GEPH && VpnManager.deviceVpnActive()) {
            val activeMs = realDelayOfActiveConnection(url)
            if (activeMs > 0) return activeMs
        }
        val probe = gephProbe
        if (probe != null) {
            val ms = withTimeoutOrNull(55_000L) {
                try {
                    probe(profile)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    currentCoroutineContext().ensureActive()
                    -1L
                }
            } ?: -1L
            if (ms > 0) return ms
        }
        return -1L
    }

    private suspend fun warpDelay(profile: VpnProfile, url: String): Long {
        if (VpnManager.activeKind.value == VpnManager.KIND_WARP && VpnManager.deviceVpnActive()) {
            val activeMs = realDelayOfActiveConnection(url)
            if (activeMs > 0) return activeMs
        }
        val probe = warpProbe
        if (probe != null) {
            val ms = withTimeoutOrNull(95_000L) {
                try {
                    probe(profile)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    currentCoroutineContext().ensureActive()
                    -1L
                }
            } ?: -1L
            if (ms > 0) return ms
        }
        return -1L
    }

    private suspend fun goleNargesDelay(profile: VpnProfile, url: String): Long {
        if (VpnManager.activeKind.value == VpnManager.KIND_GOLE_NARGES && VpnManager.deviceVpnActive()) {
            val activeMs = realDelayOfActiveConnection(url)
            if (activeMs > 0) return activeMs
        }
        val probe = goleNargesProbe ?: return -1L
        val ms = withTimeoutOrNull(70_000L) {
            try {
                probe(profile)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                currentCoroutineContext().ensureActive()
                -1L
            }
        } ?: -1L
        return if (ms > 0) ms else -1L
    }

    /** MITM has no server to probe: real delay only while it is connected. */
    private suspend fun mitmDelay(url: String): Long {
        if (VpnManager.activeKind.value == VpnManager.KIND_MITM && VpnManager.deviceVpnActive()) {
            val activeMs = realDelayOfActiveConnection(url)
            if (activeMs > 0) return activeMs
        }
        return NEEDS_CONNECTION_PING.toLong()
    }

    private suspend fun veepnDelay(profile: VpnProfile, url: String): Long {
        if (VpnManager.activeKind.value == VpnManager.KIND_VEEPN && VpnManager.deviceVpnActive()) {
            val activeMs = realDelayOfActiveConnection(url)
            if (activeMs > 0) return activeMs
        }
        val probe = veepnProbe ?: return NEEDS_GUEST_SYNC_PING.toLong()
        val region = profile.veepnSettings()?.region ?: "nl"
        val runtime = dev.valid7996.narcicgeteway.domain.veepn.VeepnRuntime
        // No guest token / no cached credentials yet (Continue as guest
        // never pressed, or the API was filtered): run the guest sync
        // automatically — direct first, Lantern proxy-only bootstrap
        // inside syncGuest — instead of probing nothing and storing a
        // fake Timeout. Coalesced in VeepnRuntime for ping-all.
        if (!runtime.guestReady(region)) {
            val synced = withTimeoutOrNull(210_000L) {
                try {
                    runtime.ensureGuestSynced(region)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    currentCoroutineContext().ensureActive()
                    false
                }
            } ?: false
            if (!synced) return NEEDS_GUEST_SYNC_PING.toLong()
        }
        suspend fun runProbe(): Long {
            val ms = withTimeoutOrNull(45_000L) {
                try {
                    probe(profile)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    currentCoroutineContext().ensureActive()
                    -1L
                }
            } ?: -1L
            return if (ms > 0) ms else -1L
        }
        val first = runProbe()
        if (first > 0) return first
        // Probe failed: credentials may be stale or the API path filtered.
        // Force one coalesced guest re-sync (Lantern bootstrap inside) and
        // probe again. Only a failure after a successful re-sync is a real
        // measured Timeout; a failed re-sync is reported as guest-sync.
        val resynced = withTimeoutOrNull(210_000L) {
            try {
                runtime.ensureGuestSynced(region, force = true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                currentCoroutineContext().ensureActive()
                false
            }
        } ?: false
        if (!resynced) return NEEDS_GUEST_SYNC_PING.toLong()
        return runProbe()
    }

    private suspend fun softEtherDelay(profile: VpnProfile): Long {
        val se = profile.softEtherSettings() ?: return -1L
        val probe = softEtherProbe
        if (probe != null) {
            val res = withTimeoutOrNull(25_000L) {
                try {
                    probe(profile)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    currentCoroutineContext().ensureActive()
                    null
                }
            }
            if (res != null) {
                if (se.hostName.isNotBlank()) {
                    dev.valid7996.narcicgeteway.domain.softether.SoftEtherRuntime.putHandshake(se.hostName, res)
                }
                return when (res) {
                    is dev.valid7996.narcicgeteway.domain.softether.SoftEtherProbeResult.Ok -> res.ms.toLong()
                    is dev.valid7996.narcicgeteway.domain.softether.SoftEtherProbeResult.Failed -> -1L
                }
            }
        }
        return tcpPing(se.dialHost(), se.effectivePort(), timeoutMs = 3_000)
    }

    private suspend fun outlineDelay(profile: VpnProfile, url: String): Long {
        val outline = profile.outlineSettings() ?: return -1L
        val mode = dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.settings.value.carrierMode
        val tryDirectFirst = mode != dev.valid7996.narcicgeteway.domain.outline.OutlineCarrierMode.ALWAYS_WARP && !outline.viaCf
        if (tryDirectFirst) {
            val tcpMs = tcpConnectMillis(outline.host, outline.port, timeoutMs = TCP_TIMEOUT_MS)
            if (tcpMs > 0) {
                val directCfg = runCatching {
                    dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.buildXrayConfigJson(
                        outline = outline,
                        forSpeedtest = true,
                        forceCarrier = false,
                    )
                }.getOrNull()
                if (directCfg != null) {
                    val directMs = probeWithTimeout(profile, directCfg, url)
                    if (directMs > 0) {
                        dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.viaCfUpdater?.invoke(profile.id, false, directMs.toInt())
                        return directMs
                    }
                }
            }
        }
        if (mode != dev.valid7996.narcicgeteway.domain.outline.OutlineCarrierMode.DIRECT_ONLY) {
            if (dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.carrierServerConfig() == null) {
                dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.ensureCarrierAction?.invoke()
            }
            if (dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.carrierServerConfig() != null) {
                val warpCfg = runCatching {
                    dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.buildXrayConfigJson(
                        outline = outline,
                        forSpeedtest = true,
                        forceCarrier = true,
                    )
                }.getOrNull()
                if (warpCfg != null) {
                    val warpMs = probeWithTimeout(profile, warpCfg, url)
                    if (warpMs > 0) {
                        dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.viaCfUpdater?.invoke(profile.id, true, warpMs.toInt())
                        return warpMs
                    }
                }
            }
        }
        dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.viaCfUpdater?.invoke(profile.id, outline.viaCf, FAILED_PING)
        return -1L
    }

    private suspend fun protonDelay(profile: VpnProfile, url: String): Long {
        val proton = profile.protonSettings() ?: return -1L
        val relay = runCatching {
            dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime.startRelayAction?.invoke(proton)
        }.getOrNull()
        return try {
            val host = if (relay != null) "127.0.0.1" else proton.entryIp
            val port = relay?.localUdpPort ?: proton.wgPort
            val cfg = runCatching {
                dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime.buildWireGuardXrayJson(
                    proton = proton,
                    endpointHost = host,
                    endpointPort = port,
                    forSpeedtest = true,
                )
            }.getOrNull() ?: return -1L
            probeWithTimeout(profile, cfg, url)
        } finally {
            runCatching { relay?.close() }
        }
    }

    private suspend fun argoDelay(profile: VpnProfile): Long {
        val argo = profile.argoSettings() ?: return -1L
        val probe = dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.probeProfileAction ?: return -1L
        return runCatching { probe(argo) }.getOrDefault(-1L)
    }
}
