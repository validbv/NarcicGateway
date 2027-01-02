package dev.valid7996.narcicgeteway.di

import android.content.Context
import dev.valid7996.narcicgeteway.BuildConfig
import dev.valid7996.narcicgeteway.core.CoreProbe
import dev.valid7996.narcicgeteway.core.LogcatTail
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.core.XrayController
import dev.valid7996.narcicgeteway.data.assets.GeoAssetsRepository
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.data.settings.SettingsRepository
import dev.valid7996.narcicgeteway.domain.config.effectiveLocalProxyPort
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.platform.AndroidKeyValueStore
import dev.valid7996.narcicgeteway.platform.AppInfo
import dev.valid7996.narcicgeteway.platform.DeviceIdentity
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import libv2ray.Libv2ray

class AppContainer(context: Context) {
    val settingsRepository: SettingsRepository = SettingsRepository(context)
    val tunnelBearStore = AndroidKeyValueStore(context, "nrg_tunnelbear").also {
        dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearRuntime.install(it)
    }
    val windscribeStore = AndroidKeyValueStore(context, "nrg_windscribe").also {
        dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime.install(it)
    }
    val outlineStore = AndroidKeyValueStore(context, "nrg_outline").also {
        dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.install(it)
    }
    val protonStore = AndroidKeyValueStore(context, "nrg_proton").also {
        dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime.install(it)
    }
    val cloudStore = AndroidKeyValueStore(context, "nrg_cloud").also {
        dev.valid7996.narcicgeteway.domain.cloud.CloudRuntime.install(it)
    }
    val tgProxyStore = AndroidKeyValueStore(context, "nrg_tgproxy").also {
        dev.valid7996.narcicgeteway.domain.tgproxy.TgProxyRuntime.install(it)
    }
    val argoStore = AndroidKeyValueStore(context, "nrg_argo").also {
        dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.install(it)
    }
    // Cipher hooks first: the guest token/credentials are only ever
    // persisted as Android KeyStore AES-GCM ciphertext.
    val veepnStore = AndroidKeyValueStore(context, "nrg_veepn").also {
        dev.valid7996.narcicgeteway.core.VeepnSecureStore.install()
        dev.valid7996.narcicgeteway.domain.veepn.VeepnRuntime.install(it)
    }
    val mitmStore = AndroidKeyValueStore(context, "nrg_mitm").also {
        dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime.install(it)
    }
    val vpnGateStore = AndroidKeyValueStore(context, "nrg_vpngate")
    val configRepository: ConfigRepository = ConfigRepository(AndroidKeyValueStore(context, "nrg_configs")).apply {
        ensureBuiltInNarcissusServers()
        ensureBuiltInUrnetworkServers()
        ensureBuiltInTunnelBearServers()
        ensureBuiltInWindscribeServers()
        ensureBuiltInGephServers()
        ensureBuiltInOutlineServers()
        ensureBuiltInArgoServers()
        ensureBuiltInGoleNargesServers()
        ensureBuiltInVeepnServers()
        ensureBuiltInMitmServers()
        ensureBuiltInSoftEtherServers()
        ensureBuiltInTorServers()
        // Sync only user-redeemed Vault subscriptions; no GitHub subscriptions or secrets ship in the binary.
        if (BuildConfig.INCLUDE_DEFAULT_SUBSCRIPTIONS) {
            dev.valid7996.narcicgeteway.data.config.VaultSyncBridge.isAvailable = {
                dev.valid7996.narcicgeteway.vault.NarcicVaultBridge.isLoaded()
            }
            dev.valid7996.narcicgeteway.data.config.VaultSyncBridge.fetcher = { secret ->
                val activeSocks = VpnManager.activeSocksPort?.takeIf { port ->
                    port in 1024..65535 &&
                        VpnManager.status.value.state == ConnectionState.Connected
                } ?: 0
                dev.valid7996.narcicgeteway.vault.NarcicVaultBridge.fetchVaultJson(
                    context.applicationContext,
                    secret,
                    activeSocks,
                )
            }
            ensureDefaultSubscriptions(autoFetch = hasRedeemedVaultSecret())
        }
    }
    val windscribeActions = dev.valid7996.narcicgeteway.domain.windscribe.JvmWindscribeActions(configRepository)
    val gephActions = dev.valid7996.narcicgeteway.domain.geph.JvmGephActions(configRepository)
    val warpActions = dev.valid7996.narcicgeteway.domain.warp.JvmWarpActions(configRepository)
    val outlineActions = dev.valid7996.narcicgeteway.domain.outline.JvmOutlineActions(
        repository = configRepository,
        socksPortProvider = { VpnManager.activeSocksPort ?: settingsRepository.settings.value.effectiveLocalProxyPort },
    ).apply { installHooks() }
    val protonActions = dev.valid7996.narcicgeteway.domain.proton.JvmProtonActions(
        repository = configRepository,
        // Engine core port first (Lantern 10970): the routing-front port
        // closed Proton's TLS on device; protonHttp probes fallbacks anyway.
        socksPortProvider = {
            VpnManager.engineSocksPort ?: VpnManager.activeSocksPort
                ?: settingsRepository.settings.value.effectiveLocalProxyPort
        },
    ).apply { installHooks() }
    val veepnActions = dev.valid7996.narcicgeteway.domain.veepn.VeepnActions(
        repository = configRepository,
    ).apply { installHooks() }
    val argoActions = dev.valid7996.narcicgeteway.domain.argo.JvmArgoActions(
        repository = configRepository,
        socksPortProvider = { VpnManager.activeSocksPort ?: settingsRepository.settings.value.effectiveLocalProxyPort },
    ).apply { installHooks() }
    val narcissusControlHost: dev.valid7996.narcicgeteway.core.NarcissusControlHost =
        dev.valid7996.narcicgeteway.core.NarcissusControlHost(context)

    private val scopeExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        android.util.Log.e("AppContainer", "Uncaught background coroutine error", throwable)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + scopeExceptionHandler)

    val cloudActions = dev.valid7996.narcicgeteway.domain.cloud.JvmCloudActions(
        socksPortProvider = { VpnManager.activeSocksPort ?: settingsRepository.settings.value.effectiveLocalProxyPort },
    ).apply { installHooks() }

    val tgProxyManager = dev.valid7996.narcicgeteway.domain.tgproxy.JvmTgProxyManager(
        scope = scope,
        socksPortProvider = { VpnManager.activeSocksPort ?: settingsRepository.settings.value.effectiveLocalProxyPort },
    ).apply { installHooks() }

    init {
        val appContext = context.applicationContext
        // Proton guest cold-start bootstrap: start Lantern (free, no
        // account, device-proven in Iran) proxy-only just for the guest
        // sync when nothing is connected, then disconnect it again so
        // the user's previous state is restored.
        dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime.bootstrapTunnelAction = {
            bootstrapLanternForProton(appContext)
        }
        dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime.refreshCaAction = {
            dev.valid7996.narcicgeteway.core.MitmCaInstall.status(appContext)
        }
        dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime.installCaAction = {
            dev.valid7996.narcicgeteway.core.MitmCaInstall.install(appContext)
        }
        dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime.regenerateCaAction = {
            dev.valid7996.narcicgeteway.core.MitmCaInstall.regenerate(appContext)
        }
        dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime.deleteCaAction = {
            dev.valid7996.narcicgeteway.core.MitmCaInstall.delete(appContext)
        }
        dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime.exportCaAction = {
            dev.valid7996.narcicgeteway.core.MitmCaInstall.exportToDownloads(appContext)
        }
        dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime.refreshCa()
        dev.valid7996.narcicgeteway.domain.veepn.VeepnRuntime.bootstrapTunnelAction = {
            bootstrapLanternForProton(appContext)?.let { handle ->
                dev.valid7996.narcicgeteway.domain.veepn.VeepnRuntime.BootstrapHandle(
                    handle.socksPort,
                    handle.release,
                )
            }
        }
        AppInfo.versionName = BuildConfig.VERSION_NAME
        dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime.setCoreAvailable(
            dev.valid7996.narcicgeteway.core.NarcissusSupport.isBinaryAvailable(appContext),
        )
        dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesRuntime.setCoreAvailable(
            dev.valid7996.narcicgeteway.core.GoleNargesSupport.isBinaryAvailable(appContext),
        )
        dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime.setCoreAvailable(
            dev.valid7996.narcicgeteway.core.UrnetworkSupport.isBinaryAvailable(appContext),
        )
        dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime.setHasAccount(
            dev.valid7996.narcicgeteway.core.UrnetworkSupport.hasAccount(appContext),
        )
        dev.valid7996.narcicgeteway.core.GephSupport.install(appContext)
        dev.valid7996.narcicgeteway.domain.geph.GephRuntime.attachStore(
            kv = AndroidKeyValueStore(appContext, "nrg_geph"),
            actualHasCredential = dev.valid7996.narcicgeteway.domain.geph.GephEngineHost.hasStoredCredential(),
        )
        dev.valid7996.narcicgeteway.domain.warp.WarpRuntime.attachStore(
            kv = AndroidKeyValueStore(appContext, "nrg_warp"),
        )
        dev.valid7996.narcicgeteway.core.WarpSupport.install(appContext)
        scope.launch(Dispatchers.IO) {
            runCatching { narcissusControlHost.syncAccountsQuietly() }
            runCatching {
                val list = dev.valid7996.narcicgeteway.ui.UrnetworkActionsAndroid.fetchLocations(appContext)
                if (list.isNotEmpty()) configRepository.syncUrnetworkServers(list)
            }
            if (gephActions.isBinaryAvailable()) {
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

        DeviceIdentity.id = runCatching {
            android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ANDROID_ID,
            )
        }.getOrNull().orEmpty()

        dev.valid7996.narcicgeteway.data.net.AndroidMtuProbe.install(context)

        val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java)
        val activeVpnNetwork: () -> android.net.Network? = {
            if (VpnManager.status.value.state == ConnectionState.Connected) {
                connectivity?.allNetworks?.firstOrNull { network ->
                    connectivity.getNetworkCapabilities(network)
                        ?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true
                }
            } else {
                null
            }
        }
        VpnManager.deviceVpnProbe = { connectivity != null && anyVpnNetwork(connectivity) }
        dev.valid7996.narcicgeteway.platform.VpnNet.urlOpener = { url ->
            val vpnNetwork = activeVpnNetwork()
            if (vpnNetwork != null) {
                vpnNetwork.openConnection(url) as java.net.HttpURLConnection
            } else {
                url.openConnection() as java.net.HttpURLConnection
            }
        }
        dev.valid7996.narcicgeteway.platform.VpnNet.socketFactoryProvider = {
            activeVpnNetwork()?.socketFactory
        }
        dev.valid7996.narcicgeteway.platform.VpnNet.hostResolver = { host ->
            activeVpnNetwork()?.let { runCatching { it.getAllByName(host) }.getOrNull() }
        }
        CoreProbe.measureDelay = { url -> XrayController.measureDelay(url) }
        CoreProbe.measureDelayDetailed = { url -> XrayController.measureDelayDetailed(url) }
        CoreProbe.measureOutboundDelay = { cfg, url ->
            runCatching { Libv2ray.measureOutboundDelay(cfg, url) }.getOrDefault(-1L)
        }
        CoreProbe.startSocksCore = { cfg, port ->
            startEphemeralSocksCore(appContext, cfg, port)
        }
        dev.valid7996.narcicgeteway.data.net.PingService.narcissusTunnelPing = { codes ->
            narcissusControlHost.actions.pingLocations(codes)
                .onFailure { dev.valid7996.narcicgeteway.core.LogBus.append("W/Narcissus tunnel ping failed: ${it.message}") }
                .getOrDefault(emptyMap())
        }
        dev.valid7996.narcicgeteway.data.net.PingService.narcissusConnectionTest = {
            narcissusControlHost.actions.testConnection()
                .onFailure { dev.valid7996.narcicgeteway.core.LogBus.append("W/Narcissus connection test failed: ${it.message}") }
                .getOrNull()
        }
        dev.valid7996.narcicgeteway.data.net.PingService.urnetworkLocations = {
            dev.valid7996.narcicgeteway.ui.UrnetworkActionsAndroid.fetchLocations(context.applicationContext)
        }
        dev.valid7996.narcicgeteway.data.net.PingService.urnetworkProbe = { profiles ->
            dev.valid7996.narcicgeteway.ui.UrnetworkActionsAndroid.probeProfiles(context.applicationContext, profiles)
        }
        dev.valid7996.narcicgeteway.data.net.PingService.tunnelBearProbe = { profile ->
            dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearLatencyProbe.measure(
                host = profile.address,
                splitTcp = dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearRuntime.useSplitTcp.value,
            )
        }
        dev.valid7996.narcicgeteway.data.net.PingService.windscribeProbe = { profile ->
            dev.valid7996.narcicgeteway.domain.windscribe.WindscribeSessionManager.probeServer(profile)
        }
        dev.valid7996.narcicgeteway.data.net.PingService.gephProbe = { profile ->
            dev.valid7996.narcicgeteway.core.GephSupport.install(appContext)
            dev.valid7996.narcicgeteway.domain.geph.GephEngineHost.measureCountry(
                profile.gephSettings()?.normalizedCountry().orEmpty(),
            )
        }
        dev.valid7996.narcicgeteway.data.net.PingService.warpProbe = { profile ->
            dev.valid7996.narcicgeteway.core.WarpSupport.install(appContext)
            val wp = profile.warpSettings() ?: dev.valid7996.narcicgeteway.domain.config.WarpProfile()
            dev.valid7996.narcicgeteway.domain.warp.WarpEngineHost.measureDelay(wp)
        }
        dev.valid7996.narcicgeteway.data.net.PingService.veepnProbe = { profile ->
            val region = profile.veepnSettings()?.region ?: "nl"
            dev.valid7996.narcicgeteway.domain.veepn.VeepnClient.measureRegion(region)
        }
        dev.valid7996.narcicgeteway.data.net.PingService.goleNargesProbe = { profile ->
            val region = profile.goleNargesSettings()?.region
                ?: dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesRegion.Europe
            dev.valid7996.narcicgeteway.core.GoleNargesSupport.measureRegion(appContext, region)
        }
        val vpnGateRepository = dev.valid7996.narcicgeteway.domain.softether.VpnGateRepository.install(
            dev.valid7996.narcicgeteway.domain.softether.VpnGateRepository(
                dataDir = java.io.File(context.filesDir, "vpngate"),
                store = vpnGateStore,
                onMyListUpdated = { servers, fetchedAt ->
                    configRepository.syncSoftEtherServers(servers, fetchedAt)
                },
            ),
        )
        dev.valid7996.narcicgeteway.data.net.PingService.softEtherProbe = { profile ->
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

        dev.valid7996.narcicgeteway.core.AutoSelect.readStatus = {
            runCatching { Libv2ray.autoSelectStatus() }.getOrNull()
        }
        dev.valid7996.narcicgeteway.core.AutoSelect.pinMember = { group, member ->
            runCatching { Libv2ray.autoSelectPin(group, member) }.getOrDefault(false)
        }
        dev.valid7996.narcicgeteway.core.AutoSelect.networkChanged = {
            runCatching { Libv2ray.autoSelectNetworkChanged() }
        }
        dev.valid7996.narcicgeteway.core.AutoSelect.supportsPinning = true
        TrafficAccountant(configRepository, scope)
        dev.valid7996.narcicgeteway.core.tor.TorController.wireRuntime(context, settingsRepository)

        LogcatTail.register(scope)

        scope.launch {
            runCatching { GeoAssetsRepository(context).seedBundled(BuildConfig.VERSION_CODE.toLong()) }
        }

        runCatching {
            dev.valid7996.narcicgeteway.domain.config.RoutingMigration
                .seedIfFresh(settingsRepository.settings.value)
                ?.let { seeded -> settingsRepository.update { seeded } }
        }

        scope.launch {
            combine(settingsRepository.settings, configRepository.subscriptions) { s, subs -> s to subs }
                .distinctUntilChangedBy { (s, subs) ->
                    Triple(
                        s.autoUpdateSubscriptions,
                        dev.valid7996.narcicgeteway.domain.config.SubscriptionSchedule
                            .periodHours(subs, s.subscriptionUpdateIntervalHours),
                        subs.any { it.enabled },
                    )
                }
                .collect { (s, subs) ->
                    runCatching {
                        dev.valid7996.narcicgeteway.core.SubscriptionUpdateScheduler.sync(context, s, subs)
                    }
                }
        }

        if (BuildConfig.INCLUDE_DEFAULT_SUBSCRIPTIONS) {
            scope.launch(Dispatchers.IO) {
                var wasConnected = false
                VpnManager.status.collect { status ->
                    val nowConnected = status.state == ConnectionState.Connected &&
                        (VpnManager.activeSocksPort ?: 0) in 1024..65535
                    if (nowConnected && !wasConnected) {
                        wasConnected = true
                        kotlinx.coroutines.delay(800L)
                        val hasVault = configRepository.subscriptions.value.any {
                            ConfigRepository.isVaultSubscription(it.id)
                        }
                        if (!hasVault && configRepository.hasRedeemedVaultSecret()) {
                            runCatching { configRepository.refreshVaultSubscriptions() }
                        }
                        val emptyDefaults = configRepository.subscriptions.value.filter { sub ->
                            ConfigRepository.isDefaultSubscription(sub.id) &&
                                !ConfigRepository.isEngineSubscription(sub.id) &&
                                !ConfigRepository.isVaultSubscription(sub.id) &&
                                sub.serverCount == 0
                        }
                        emptyDefaults.forEach { sub ->
                            runCatching { configRepository.updateSubscription(sub.id) }
                        }
                    } else if (!nowConnected) {
                        wasConnected = false
                    }
                }
            }
        }

        scope.launch {
            var counted = -1
            VpnManager.status.collect { s ->
                if (s.state == ConnectionState.Connected && s.sessionId != counted) {
                    counted = s.sessionId
                    settingsRepository.update { it.copy(successfulConnections = it.successfulConnections + 1) }
                }
            }
        }

        // Sleep reactively until the active locked profile actually expires instead of polling every second 24/7.
        scope.launch {
            combine(
                VpnManager.status.map { it.state.isActive }.distinctUntilChanged(),
                configRepository.activeId,
                configRepository.profiles,
            ) { active, activeId, profiles ->
                if (!active || activeId == null) null
                else profiles.firstOrNull { it.id == activeId }?.takeIf { it.isLocked }?.expiresAt
            }
                .distinctUntilChanged()
                .collectLatest { exp ->
                    if (exp == null) return@collectLatest
                    while (true) {
                        val remaining = exp - System.currentTimeMillis()
                        if (remaining <= 0L) break
                        kotlinx.coroutines.delay(remaining.coerceAtMost(60L * 60_000L))
                    }
                    android.util.Log.i("AppContainer", "Active locked profile has expired, disconnecting VPN")
                    if (dev.valid7996.narcicgeteway.core.Ikev2Controller.isActive) {
                        dev.valid7996.narcicgeteway.core.Ikev2Controller.stop(context)
                    } else {
                        dev.valid7996.narcicgeteway.core.AndroidVpn.stop(context)
                    }
                    VpnManager.onError(context.getString(dev.valid7996.narcicgeteway.R.string.zsx_expired))
                }
        }
    }
}

@Suppress("DEPRECATION")
private fun anyVpnNetwork(connectivity: android.net.ConnectivityManager): Boolean =
    connectivity.allNetworks.any { network ->
        connectivity.getNetworkCapabilities(network)
            ?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true
    }

private class TrafficAccountant(
    private val repository: ConfigRepository,
    scope: CoroutineScope,
) {
    init {
        scope.launch {
            var session = -1
            var lastDown = 0L
            var lastUp = 0L
            var activeId: String? = null

            VpnManager.status.collect { s ->
                when (s.state) {
                    ConnectionState.Connected -> {
                        if (s.sessionId != session) {
                            session = s.sessionId
                            lastDown = 0
                            lastUp = 0
                            activeId = repository.activeId.value
                        }

                        val autoMember = dev.valid7996.narcicgeteway.core.AutoSelect.session.value
                            ?.takeIf { it.profileId == activeId }?.selectedProfileId
                        val id = autoMember ?: activeId ?: return@collect
                        val dDown = (s.totalDownload - lastDown).coerceAtLeast(0)
                        val dUp = (s.totalUpload - lastUp).coerceAtLeast(0)
                        if (dDown > 0 || dUp > 0) {
                            repository.addUsage(id, dDown, dUp, persist = false)
                            lastDown = s.totalDownload
                            lastUp = s.totalUpload
                        }
                    }
                    ConnectionState.Idle, ConnectionState.Error -> {
                        activeId?.let { repository.addUsage(it, 0, 0, persist = true) }
                        activeId = null
                        session = -1
                        lastDown = 0
                        lastUp = 0
                    }
                    else -> Unit
                }
            }
        }
    }
}

/**
 * Start Lantern proxy-only for a Proton guest sync. Returns null when
 * something is already active/transitioning (existing flow untouched),
 * when no Lantern profile exists, or when Lantern does not connect in
 * time. The handle's release disconnects only this bootstrap session.
 */
private suspend fun AppContainer.bootstrapLanternForProton(
    appContext: Context,
): dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime.BootstrapHandle? {
    val log = dev.valid7996.narcicgeteway.core.LogBus
    val state = VpnManager.status.value.state
    if (state.isActive || state.isTransitioning) {
        log.append("I/ProtonGuestSync bootstrap skipped: engine already $state")
        return null
    }
    val profile = configRepository.profiles.value.firstOrNull { it.isLantern }
    if (profile == null) {
        log.append("W/ProtonGuestSync bootstrap unavailable: no Lantern profile")
        return null
    }
    val plan = dev.valid7996.narcicgeteway.core.StartPlanner(appContext).plan(profile)
    if (plan !is dev.valid7996.narcicgeteway.core.StartPlanner.Plan.Start) {
        log.append("W/ProtonGuestSync bootstrap unavailable: Lantern plan $plan")
        return null
    }
    log.append("I/ProtonGuestSync bootstrap via Lantern: starting proxy-only")
    VpnManager.onStarting(plan.remark, plan.kind, plan.engine)
    dev.valid7996.narcicgeteway.core.AndroidVpn.start(
        appContext, plan.configJson, plan.remark, plan.socksPort, plan.kind,
        proxyOnly = true, engineLabel = plan.engine,
    )
    val deadline = System.currentTimeMillis() + 90_000L
    while (System.currentTimeMillis() < deadline) {
        val status = VpnManager.status.value
        if (status.state == ConnectionState.Connected) {
            val port = VpnManager.engineSocksPort
                ?: dev.valid7996.narcicgeteway.domain.config.LocalPorts.LANTERN_SOCKS
            val session = status.sessionId
            log.append("I/ProtonGuestSync bootstrap via Lantern connected socks=$port")
            return dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime.BootstrapHandle(port) {
                val now = VpnManager.status.value
                if (now.state == ConnectionState.Connected && now.sessionId == session) {
                    log.append("I/ProtonGuestSync bootstrap done; disconnecting Lantern")
                    dev.valid7996.narcicgeteway.core.AndroidVpn.stop(appContext)
                } else {
                    log.append("I/ProtonGuestSync bootstrap done; leaving engine state as-is")
                }
            }
        }
        if (status.state == ConnectionState.Error ||
            (status.state == ConnectionState.Idle && System.currentTimeMillis() > deadline - 85_000L)
        ) {
            log.append("W/ProtonGuestSync bootstrap via Lantern failed: state=${status.state} error=${status.error}")
            return null
        }
        kotlinx.coroutines.delay(500L)
    }
    log.append("W/ProtonGuestSync bootstrap via Lantern timed out")
    dev.valid7996.narcicgeteway.core.AndroidVpn.stop(appContext)
    return null
}

private fun startEphemeralSocksCore(
    appContext: Context,
    configJson: String,
    port: Int,
): (() -> Unit)? {
    dev.valid7996.narcicgeteway.core.XrayController.init(appContext)
    val controller = Libv2ray.newCoreController(object : libv2ray.CoreCallbackHandler {
        override fun onEmitStatus(status: Long, message: String?): Long = 0
        override fun startup(): Long = 0
        override fun shutdown(): Long = 0
    })
    val running = runCatching {
        controller.startLoop(configJson, 0)
        controller.isRunning
    }.getOrDefault(false)
    if (!running) {
        runCatching { controller.stopLoop() }
        return null
    }
    val deadline = System.currentTimeMillis() + 4_000L
    while (controller.isRunning && System.currentTimeMillis() < deadline) {
        val open = runCatching {
            java.net.Socket(java.net.Proxy.NO_PROXY).use { sock ->
                sock.connect(java.net.InetSocketAddress("127.0.0.1", port), 120)
            }
            true
        }.getOrDefault(false)
        if (open) {
            return { runCatching { controller.stopLoop() } }
        }
        try {
            Thread.sleep(25L)
        } catch (_: InterruptedException) {
            break
        }
    }
    runCatching { controller.stopLoop() }
    return null
}
