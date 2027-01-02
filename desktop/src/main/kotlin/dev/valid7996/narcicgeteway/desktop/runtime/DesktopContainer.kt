package dev.valid7996.narcicgeteway.desktop.runtime

import dev.valid7996.narcicgeteway.core.AutoSelect
import dev.valid7996.narcicgeteway.core.CoreProbe
import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.data.net.PingService
import dev.valid7996.narcicgeteway.desktop.DesktopBuildConfig
import dev.valid7996.narcicgeteway.desktop.engines.DesktopAetherActions
import dev.valid7996.narcicgeteway.desktop.engines.SniSpoofDriver
import dev.valid7996.narcicgeteway.desktop.probe.DesktopProbeEngine
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import dev.valid7996.narcicgeteway.desktop.sys.SystemProxyController
import dev.valid7996.narcicgeteway.domain.ai.AiAppBridge
import dev.valid7996.narcicgeteway.domain.ai.AppAiBridge
import dev.valid7996.narcicgeteway.domain.config.ConfigParser
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.RoutingMigration
import dev.valid7996.narcicgeteway.domain.config.effectiveLocalProxyPort
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.platform.AppInfo
import dev.valid7996.narcicgeteway.platform.DesktopLogSink
import dev.valid7996.narcicgeteway.platform.DeviceIdentity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

class DesktopContainer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val store = DesktopKeyValueStore(File(HostOs.dataDir(), "narcic_store.json"))
    val settingsRepository = DesktopSettingsRepository(store)
    val configRepository: ConfigRepository = ConfigRepository(store)
    val geoAssets = DesktopGeoAssets()
    val platform = DesktopPlatform(geoAssets)
    val aetherActions = DesktopAetherActions()
    val windscribeActions = dev.valid7996.narcicgeteway.domain.windscribe.JvmWindscribeActions(configRepository)
    val gephDriver = dev.valid7996.narcicgeteway.desktop.engines.GephDriver()
    val gephActions = dev.valid7996.narcicgeteway.domain.geph.JvmGephActions(configRepository)
    val warpDriver = dev.valid7996.narcicgeteway.desktop.engines.WarpDriver()
    val goleNargesDriver = dev.valid7996.narcicgeteway.desktop.engines.GoleNargesDriver()
    val warpActions = dev.valid7996.narcicgeteway.domain.warp.JvmWarpActions(configRepository)
    val narcissusDriver = dev.valid7996.narcicgeteway.desktop.engines.NarcissusDriver()
    val narcissusActions: dev.valid7996.narcicgeteway.domain.narcissus.NarcissusActions =
        dev.valid7996.narcicgeteway.domain.narcissus.JvmNarcissusActions(
            supportsEmbeddedBrowserSignIn = false,
            isAvailableFn = { narcissusDriver.isAvailable() },
            ensureDaemonStartedFn = { narcissusDriver.ensureDaemonStarted().getOrThrow() },
            hasUsableAccountFn = { narcissusDriver.hasUsableAccount() },
        )
    val urnetworkDriver = dev.valid7996.narcicgeteway.desktop.engines.UrnetworkDriver(store)
    val urnetworkActions = dev.valid7996.narcicgeteway.desktop.engines.DesktopUrnetworkActions(
        driver = urnetworkDriver,
        configRepository = configRepository,
    )
    val planner = DesktopPlanner(
        configRepository = configRepository,
        settingsRepository = settingsRepository,
        geoAssets = geoAssets,
        narcissusAvailable = { narcissusDriver.isAvailable() },
        narcissusHasAccount = { narcissusDriver.hasUsableAccount() },
        gephAvailable = { gephDriver.isAvailable() },
        warpAvailable = { warpDriver.isAvailable() },
        goleNargesAvailable = { goleNargesDriver.isAvailable() },
        urnetworkAvailable = { urnetworkDriver.isAvailable() },
        urnetworkHasAccount = { urnetworkDriver.hasAccount() },
    )
    val connectionManager = DesktopConnectionManager(
        configRepository = configRepository,
        settingsRepository = settingsRepository,
        planner = planner,
        scope = scope,
        onToast = { platform.toast(it) },
        narcissusDriver = narcissusDriver,
        gephDriver = gephDriver,
        warpDriver = warpDriver,
        goleNargesDriver = goleNargesDriver,
        urnetworkDriver = urnetworkDriver,
    )

    val aiBridge: AiAppBridge = AppAiBridge(
        repository = configRepository,
        readSettings = { settingsRepository.settings.value },
        writeSettings = { next -> settingsRepository.update { next } },
        connectFn = {
            connectionManager.toggleConnection()
            "Connection initiated"
        },
        disconnectFn = {
            connectionManager.disconnectBlocking()
            "Disconnected"
        },
        mtuHintFn = {
            val active = configRepository.activeProfile()
            val link = (active?.source as? ProfileSource.Link)?.link
            val parsed = link?.let { runCatching { ConfigParser.parse(it) }.getOrNull() }
            val host = parsed?.address?.takeIf { it.isNotBlank() } ?: active?.address.orEmpty()
            if (host.isBlank()) null
            else dev.valid7996.narcicgeteway.data.net.MtuServerHint(
                host = host,
                overhead = parsed?.let { dev.valid7996.narcicgeteway.data.net.MtuOverheads.ofServer(it) }
                    ?: dev.valid7996.narcicgeteway.data.net.MtuOverheads.worstCase(),
            )
        },
    )

    init {
        AppInfo.versionName = DesktopBuildConfig.VERSION_NAME
        initDesktopLogger()
        SystemProxyController.recoverIfDirty()

        val id = store.getString("device_id") ?: UUID.randomUUID().toString().also {
            store.putString("device_id", it)
        }
        DeviceIdentity.id = id

        // Shipped subscriptions (when enabled for this build) and ready-to-use Firefox VPN + TunnelBear + Windscribe + Outline servers load cleanly on startup
        dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearRuntime.install(store)
        dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime.install(store)
        dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.install(store)
        dev.valid7996.narcicgeteway.domain.outline.JvmOutlineActions(
            repository = configRepository,
            socksPortProvider = { VpnManager.activeSocksPort ?: settingsRepository.settings.value.effectiveLocalProxyPort },
        ).installHooks()
        dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime.install(store)
        dev.valid7996.narcicgeteway.domain.proton.JvmProtonActions(
            repository = configRepository,
            socksPortProvider = { VpnManager.activeSocksPort ?: settingsRepository.settings.value.effectiveLocalProxyPort },
        ).installHooks()
        dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.install(store)
        dev.valid7996.narcicgeteway.domain.argo.JvmArgoActions(
            repository = configRepository,
            socksPortProvider = { VpnManager.activeSocksPort ?: settingsRepository.settings.value.effectiveLocalProxyPort },
        ).installHooks()
        dev.valid7996.narcicgeteway.domain.cloud.CloudRuntime.install(store)
        dev.valid7996.narcicgeteway.domain.cloud.JvmCloudActions(
            socksPortProvider = { VpnManager.activeSocksPort ?: settingsRepository.settings.value.effectiveLocalProxyPort },
        ).installHooks()
        // Engines added after 4.3.9: VeePN guest + MITM. Same shared
        // runtimes as Android; desktop supplies encrypted guest storage
        // and the OS CA install flow.
        dev.valid7996.narcicgeteway.domain.veepn.VeepnRuntime.encryptAction = { plain ->
            dev.valid7996.narcicgeteway.desktop.engines.DesktopVeepnSecureStore.encrypt(plain)
        }
        dev.valid7996.narcicgeteway.domain.veepn.VeepnRuntime.decryptAction = { cipherText ->
            dev.valid7996.narcicgeteway.desktop.engines.DesktopVeepnSecureStore.decrypt(cipherText)
        }
        dev.valid7996.narcicgeteway.domain.veepn.VeepnRuntime.install(store)
        dev.valid7996.narcicgeteway.domain.veepn.VeepnActions(configRepository).installHooks()
        dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime.refreshCaAction = {
            dev.valid7996.narcicgeteway.desktop.engines.DesktopMitmCa.status()
        }
        dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime.installCaAction = {
            dev.valid7996.narcicgeteway.desktop.engines.DesktopMitmCa.install()
        }
        dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime.exportCaAction = {
            dev.valid7996.narcicgeteway.desktop.engines.DesktopMitmCa.export()
        }
        dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime.regenerateCaAction = {
            dev.valid7996.narcicgeteway.desktop.engines.DesktopMitmCa.regenerate()
        }
        dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime.deleteCaAction = {
            dev.valid7996.narcicgeteway.desktop.engines.DesktopMitmCa.delete()
        }
        dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime.install(store)
        dev.valid7996.narcicgeteway.domain.tgproxy.TgProxyRuntime.install(store)
        dev.valid7996.narcicgeteway.domain.tgproxy.JvmTgProxyManager(
            scope = scope,
            socksPortProvider = { VpnManager.activeSocksPort ?: settingsRepository.settings.value.effectiveLocalProxyPort },
        ).installHooks()
        gephDriver.installHost()
        dev.valid7996.narcicgeteway.domain.geph.GephRuntime.attachStore(
            kv = store,
            actualHasCredential = dev.valid7996.narcicgeteway.domain.geph.GephEngineHost.hasStoredCredential(),
        )
        warpDriver.installHost()
        dev.valid7996.narcicgeteway.domain.warp.WarpRuntime.attachStore(store)
        configRepository.ensureBuiltInNarcissusServers()
        configRepository.ensureBuiltInTunnelBearServers()
        configRepository.ensureBuiltInWindscribeServers()
        configRepository.ensureBuiltInGephServers()
        configRepository.ensureBuiltInOutlineServers()
        configRepository.ensureBuiltInArgoServers()
        configRepository.ensureBuiltInGoleNargesServers()
        configRepository.ensureBuiltInSoftEtherServers()
        configRepository.ensureBuiltInTorServers()
        configRepository.ensureBuiltInUrnetworkServers()
        configRepository.ensureBuiltInVeepnServers()
        configRepository.ensureBuiltInMitmServers()
        if (DesktopBuildConfig.INCLUDE_DEFAULT_SUBSCRIPTIONS) {
            val workerUrl = DesktopBuildConfig.vaultWorkerUrl()
            if (workerUrl.isNotEmpty()) {
                dev.valid7996.narcicgeteway.data.config.VaultSyncBridge.isAvailable = { true }
                dev.valid7996.narcicgeteway.data.config.VaultSyncBridge.fetcher = { secret ->
                    val activeSocks = VpnManager.activeSocksPort?.takeIf { port ->
                        port in 1024..65535 &&
                            VpnManager.status.value.state == ConnectionState.Connected
                    } ?: 0
                    dev.valid7996.narcicgeteway.crypto.JvmVaultClient.fetchOrThrow(
                        workerUrl = workerUrl,
                        secret = secret,
                        socksPort = activeSocks,
                    )
                }
                scope.launch(Dispatchers.IO) {
                    var wasConnected = false
                    VpnManager.status.collect { status ->
                        val nowConnected = status.state == ConnectionState.Connected &&
                            (VpnManager.activeSocksPort ?: 0) in 1024..65535
                        if (nowConnected && !wasConnected) {
                            wasConnected = true
                            kotlinx.coroutines.delay(800L)
                            val hasVault = configRepository.subscriptions.value.any {
                                dev.valid7996.narcicgeteway.data.config.ConfigRepository.isVaultSubscription(it.id)
                            }
                            if (!hasVault && configRepository.hasRedeemedVaultSecret()) {
                                runCatching { configRepository.refreshVaultSubscriptions() }
                            }
                        } else if (!nowConnected) {
                            wasConnected = false
                        }
                    }
                }
            }
            configRepository.ensureDefaultSubscriptions(
                autoFetch = configRepository.hasRedeemedVaultSecret(),
            )
        }
        dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime.setCoreAvailable(narcissusDriver.isAvailable())
        dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesRuntime.setCoreAvailable(goleNargesDriver.isAvailable())
        dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime.setCoreAvailable(urnetworkDriver.isAvailable())
        dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime.setHasAccount(urnetworkDriver.hasAccount())
        scope.launch(Dispatchers.IO) {
            narcissusDriver.syncAccountsQuietly()
            if (gephDriver.isAvailable()) {
                runCatching {
                    if (dev.valid7996.narcicgeteway.domain.geph.GephRuntime.exits.value.isEmpty()) {
                        gephActions.syncExits()
                    }
                    if (dev.valid7996.narcicgeteway.domain.geph.GephEngineHost.hasStoredCredential()) {
                        gephActions.refreshAccountInfo()
                    }
                }
            }
        }

        runCatching {
            RoutingMigration.seedIfFresh(settingsRepository.settings.value)?.let { seeded ->
                settingsRepository.update { seeded }
            }
        }

        VpnManager.deviceVpnProbe = { connectionManager.isDeviceVpnActive() }

        CoreProbe.measureDelay = { url -> DesktopProbeEngine.measureActiveDelay(url) }
        CoreProbe.measureDelayDetailed = { url -> DesktopProbeEngine.measureActiveDelayDetailed(url) }
        CoreProbe.measureOutboundDelay = { cfg, url -> DesktopProbeEngine.measureOutboundDelay(cfg, url) }
        CoreProbe.startSocksCore = { cfg, port -> DesktopProbeEngine.startSocksCore(cfg, port) }

        PingService.aetherTunnel = { profile, measure ->
            DesktopProbeEngine.runAetherDelayProbe(settingsRepository.settings.value, profile, measure)
        }
        PingService.dnsEngineTunnel = { profile, measure ->
            DesktopProbeEngine.runDnsEngineDelayProbe(profile, settingsRepository.settings.value, measure)
        }
        PingService.rstaSpoofLease = {
            SniSpoofDriver.lease(settingsRepository.settings.value)
        }
        PingService.narcissusTunnelPing = { codes ->
            narcissusActions.pingLocations(codes)
                .onFailure { LogBus.append("W/Narcissus tunnel ping failed: ${it.message}") }
                .getOrDefault(emptyMap())
        }
        PingService.narcissusConnectionTest = {
            narcissusActions.testConnection()
                .onFailure { LogBus.append("W/Narcissus connection test failed: ${it.message}") }
                .getOrNull()
        }
        PingService.tunnelBearProbe = { profile ->
            dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearLatencyProbe.measure(
                host = profile.address,
                splitTcp = dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearRuntime.useSplitTcp.value,
            )
        }
        PingService.windscribeProbe = { profile ->
            dev.valid7996.narcicgeteway.domain.windscribe.WindscribeSessionManager.probeServer(profile)
        }
        PingService.gephProbe = { profile ->
            gephDriver.installHost()
            dev.valid7996.narcicgeteway.domain.geph.GephEngineHost.measureCountry(
                profile.gephSettings()?.normalizedCountry().orEmpty(),
            )
        }
        PingService.warpProbe = { profile ->
            warpDriver.installHost()
            val wp = profile.warpSettings() ?: dev.valid7996.narcicgeteway.domain.config.WarpProfile()
            dev.valid7996.narcicgeteway.domain.warp.WarpEngineHost.measureDelay(wp)
        }
        PingService.urnetworkLocations = {
            urnetworkActions.fetchLocations()
        }
        PingService.urnetworkProbe = { profiles ->
            val locations = urnetworkActions.fetchLocations()
            val liveIds = locations.map { it.id }.toSet()
            val controlMs = measureTlsHandshakeMs("api.bringyour.com", 443, 3_000)
            val activeId = configRepository.activeProfile()?.id
            val urnUp = VpnManager.activeKind.value == VpnManager.KIND_URNW &&
                VpnManager.status.value.state == ConnectionState.Connected
            val activeMs = if (urnUp) {
                runCatching {
                    DesktopProbeEngine.measureActiveDelay(
                        dev.valid7996.narcicgeteway.data.net.NetworkInfoRepository.DELAY_TEST_URL,
                    )
                }.getOrDefault(-1L)
            } else {
                -1L
            }
            profiles.associate { profile ->
                val settings = profile.urNetworkSettings()
                when {
                    settings == null -> profile.id to -1L
                    urnUp && profile.id == activeId && activeMs > 0L -> profile.id to activeMs
                    settings.isBest -> profile.id to controlMs
                    else -> {
                        val id = dev.valid7996.narcicgeteway.desktop.engines.DesktopUrnetworkActions
                            .locationIdFrom(settings.locationJson)
                        profile.id to if (id.isNotBlank() && id in liveIds) controlMs else -1L
                    }
                }
            }
        }
        PingService.goleNargesProbe = { profile ->
            val region = profile.goleNargesSettings()?.region
                ?: dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesRegion.Europe
            goleNargesDriver.measureRegion(region)
        }
        val vpnGateRepository = dev.valid7996.narcicgeteway.domain.softether.VpnGateRepository.install(
            dev.valid7996.narcicgeteway.domain.softether.VpnGateRepository(
                dataDir = File(HostOs.dataDir(), "vpngate"),
                store = store,
                onMyListUpdated = { servers, fetchedAt ->
                    configRepository.syncSoftEtherServers(servers, fetchedAt)
                },
            ),
        )
        // Real VeePN ping: rank the region's free servers by an actual
        // HTTPS CONNECT (same probe Android uses), never a placeholder.
        PingService.veepnProbe = { profile ->
            val region = profile.veepnSettings()?.region ?: "nl"
            val ranked = dev.valid7996.narcicgeteway.domain.veepn.VeepnClient
                .rankRegionServers(region)
            ranked.firstOrNull()?.second ?: -1L
        }
        PingService.softEtherProbe = { profile ->
            val se = profile.softEtherSettings()
            if (se == null) {
                dev.valid7996.narcicgeteway.domain.softether.SoftEtherProbeResult.Failed(
                    dev.valid7996.narcicgeteway.domain.softether.SoftEtherProbeResult.Failure.UNREACHABLE,
                )
            } else {
                dev.valid7996.narcicgeteway.domain.softether.SoftEtherProbe.probe(
                    host = se.dialHost(),
                    port = se.effectivePort(),
                )
            }
        }
        scope.launch(Dispatchers.IO) {
            runCatching { vpnGateRepository.loadOfflineOnly() }
        }

        AutoSelect.supportsPinning = false

        // Track successful connections & server data usage cleanly
        scope.launch {
            var countedSession = -1
            var activeUsageId: String? = null
            var usageSession = -1
            var lastDown = 0L
            var lastUp = 0L

            VpnManager.status.collect { s ->
                when (s.state) {
                    ConnectionState.Connected -> {
                        if (s.sessionId != countedSession) {
                            countedSession = s.sessionId
                            settingsRepository.update { it.copy(successfulConnections = it.successfulConnections + 1) }
                        }
                        if (s.sessionId != usageSession) {
                            usageSession = s.sessionId
                            lastDown = 0L
                            lastUp = 0L
                            activeUsageId = configRepository.activeId.value
                        }
                        val targetId = AutoSelect.session.value?.takeIf { it.profileId == activeUsageId }?.selectedProfileId
                            ?: activeUsageId
                        if (targetId != null) {
                            val dDown = (s.totalDownload - lastDown).coerceAtLeast(0L)
                            val dUp = (s.totalUpload - lastUp).coerceAtLeast(0L)
                            if (dDown > 0 || dUp > 0) {
                                configRepository.addUsage(targetId, dDown, dUp, persist = false)
                                lastDown = s.totalDownload
                                lastUp = s.totalUpload
                            }
                        }
                    }
                    ConnectionState.Idle, ConnectionState.Error -> {
                        activeUsageId?.let { configRepository.addUsage(it, 0, 0, persist = true) }
                        activeUsageId = null
                        usageSession = -1
                        lastDown = 0L
                        lastUp = 0L
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun initDesktopLogger() {
        val logFile = File(HostOs.logsDir(), "desktop.log")
        runCatching {
            if (logFile.exists() && logFile.length() > 4 * 1024 * 1024) {
                logFile.delete()
            }
        }
        DesktopLogSink.fileWriter = { line ->
            runCatching {
                logFile.appendText(line + "\n")
            }
        }
        LogBus.append("I/Desktop Narcic Getway ${DesktopBuildConfig.VERSION_NAME} initialized (${HostOs.current}/${HostOs.arch})")
    }

    fun shutdown() {
        connectionManager.shutdownSync()
        urnetworkDriver.shutdown()
        narcissusDriver.shutdown()
        gephDriver.shutdown()
        ProcessSupervisor.stopAll()
    }

    private fun measureTlsHandshakeMs(host: String, port: Int, timeoutMs: Int): Long = runCatching {
        val start = System.nanoTime()
        java.net.Socket().use { raw ->
            raw.tcpNoDelay = true
            raw.connect(java.net.InetSocketAddress(host, port), timeoutMs)
            raw.soTimeout = timeoutMs
            val ssl = (javax.net.ssl.SSLSocketFactory.getDefault() as javax.net.ssl.SSLSocketFactory)
                .createSocket(raw, host, port, true) as javax.net.ssl.SSLSocket
            ssl.soTimeout = timeoutMs
            ssl.use { it.startHandshake() }
        }
        ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
    }.getOrDefault(-1L)
}
