package dev.valid7996.narcicgeteway.desktop.runtime

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.SshController
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.desktop.engines.AetherDriver
import dev.valid7996.narcicgeteway.desktop.engines.DnsTunnelDriver
import dev.valid7996.narcicgeteway.desktop.engines.Ikev2Driver
import dev.valid7996.narcicgeteway.desktop.engines.NarcissusDriver
import dev.valid7996.narcicgeteway.desktop.engines.PsiphonDriver
import dev.valid7996.narcicgeteway.desktop.engines.SingBoxDriver
import dev.valid7996.narcicgeteway.desktop.engines.SniSpoofDriver
import dev.valid7996.narcicgeteway.desktop.engines.SoftEtherNativeDriver
import dev.valid7996.narcicgeteway.desktop.engines.SstpDriver
import dev.valid7996.narcicgeteway.desktop.engines.TorDriver
import dev.valid7996.narcicgeteway.desktop.engines.XrayDriver
import dev.valid7996.narcicgeteway.desktop.sys.DesktopTunEngine
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.desktop.sys.ServerEndpointExtractor
import dev.valid7996.narcicgeteway.desktop.sys.SystemProxyController
import dev.valid7996.narcicgeteway.desktop.sys.TunController
import dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.domain.model.RunMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.concurrent.atomic.AtomicBoolean

class DesktopConnectionManager(
    private val configRepository: ConfigRepository,
    private val settingsRepository: DesktopSettingsRepository,
    private val planner: DesktopPlanner,
    private val scope: CoroutineScope,
    private val onToast: (String) -> Unit,
    private val narcissusDriver: NarcissusDriver = NarcissusDriver(),
    private val gephDriver: dev.valid7996.narcicgeteway.desktop.engines.GephDriver =
        dev.valid7996.narcicgeteway.desktop.engines.GephDriver(),
    private val warpDriver: dev.valid7996.narcicgeteway.desktop.engines.WarpDriver =
        dev.valid7996.narcicgeteway.desktop.engines.WarpDriver(),
    private val goleNargesDriver: dev.valid7996.narcicgeteway.desktop.engines.GoleNargesDriver =
        dev.valid7996.narcicgeteway.desktop.engines.GoleNargesDriver(),
    private val urnetworkDriver: dev.valid7996.narcicgeteway.desktop.engines.UrnetworkDriver =
        dev.valid7996.narcicgeteway.desktop.engines.UrnetworkDriver(),
) {
    private val busy = AtomicBoolean(false)

    private val xrayDriver = XrayDriver()
    private val bridgeXrayDriver = XrayDriver()
    private val singBoxDriver = SingBoxDriver()
    private val ikev2Driver = Ikev2Driver()
    private val sstpDriver = SstpDriver()
    private val softEtherNativeDriver = SoftEtherNativeDriver()
    private val torDriver = TorDriver()
    private val psiphonDriver = PsiphonDriver()
    private val dnsTunnelDriver = DnsTunnelDriver()
    private val aetherDriver = AetherDriver()
    private val sniSpoofDriver = SniSpoofDriver()
    private val outerTorDriver = TorDriver()
    private val outerXrayDriver = XrayDriver()
    private val outerSingBoxDriver = SingBoxDriver()
    private var sshController: SshController? = null
    @Volatile private var tunnelBearRelay: dev.valid7996.narcicgeteway.domain.tunnelbear.OpenVpnSplitRelay? = null
    @Volatile private var protonRelay: dev.valid7996.narcicgeteway.domain.proton.ProtonRelayHandle? = null
    @Volatile private var argoKeepaliveJob: Job? = null
    @Volatile private var veepnServer: dev.valid7996.narcicgeteway.domain.veepn.VeepnSocksServer? = null
    @Volatile private var mitmServer: dev.valid7996.narcicgeteway.domain.mitm.MitmSocksServer? = null

    private val tunController = TunController()
    private var monitorJob: Job? = null
    private var activeHttpPort: Int? = null
    private var isSystemTunnelEngine: Boolean = false
    @Volatile private var perAppTunActive: Boolean = false

    init {
        torDriver.wireRuntime(settingsRepository)
    }

    fun isDeviceVpnActive(): Boolean {
        val state = VpnManager.status.value.state
        if (!state.isActive) return false
        return tunController.isAlive() || ikev2Driver.isConnected() || sstpDriver.isConnected() ||
            softEtherNativeDriver.isConnected()
    }

    fun toggleConnection() {
        val state = VpnManager.status.value.state
        if (state.isActive || state.isTransitioning) {
            disconnectAsync()
            return
        }
        if (!busy.compareAndSet(false, true)) return

        val profile = configRepository.activeProfile()
        if (profile == null) {
            busy.set(false)
            onToast("Please select a server first")
            return
        }

        val remark = profile.name
        VpnManager.onStarting(remark)

        scope.launch(Dispatchers.IO) {
            try {
                val plan = planner.plan(profile)
                if (plan is DesktopPlanner.Plan.NeedsNarcissusAuth) {
                    VpnManager.onDisconnected()
                    dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime.requestAuth(
                        profileId = plan.profileId,
                        serverName = plan.remark,
                        autoConnectAfterAuth = true,
                        reason = plan.reason,
                    )
                    return@launch
                }
                if (plan is DesktopPlanner.Plan.NeedsUrnetworkAuth) {
                    VpnManager.onDisconnected()
                    dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime.requestAuth(
                        profileId = plan.profileId,
                        serverName = plan.remark,
                        autoConnectAfterAuth = true,
                        reason = plan.reason,
                    )
                    return@launch
                }
                if (plan is DesktopPlanner.Plan.NeedsTunnelBearAuth) {
                    VpnManager.onDisconnected()
                    dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearRuntime.requestAuth(
                        profileId = plan.profileId,
                        serverName = plan.remark,
                        autoConnectAfterAuth = true,
                        reason = plan.reason,
                    )
                    return@launch
                }
                if (plan is DesktopPlanner.Plan.NeedsWindscribeAuth) {
                    VpnManager.onDisconnected()
                    dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime.requestAuth(
                        profileId = plan.profileId,
                        serverName = plan.remark,
                        autoConnectAfterAuth = true,
                        reason = plan.reason,
                    )
                    return@launch
                }
                if (plan is DesktopPlanner.Plan.Failure) {
                    LogBus.append("E/DesktopVpn ${plan.message}")
                    VpnManager.onError(plan.message)
                    onToast(plan.message)
                    return@launch
                }

                val settings = settingsRepository.settings.value
                // Clear a stale loopback system proxy before the engine starts: a DNS engine
                // scans resolvers for minutes, and traffic must not keep flowing into a dead
                // proxy (or an old tunnel) while it does. The proxy is re-applied, verified,
                // only once the new engine and its bridge are actually accepting.
                if (settings.runMode != RunMode.ProxyOnly) {
                    SystemProxyController.clearIfLocalProxyActive()
                }
                val startResult = executePlan(plan, settings)
                if (startResult.isFailure) {
                    val msg = startResult.exceptionOrNull()?.message ?: "Connection failed"
                    LogBus.append("E/DesktopVpn $msg")
                    stopAllDriversAndRouting()
                    VpnManager.onError(msg)
                    onToast(msg)
                    return@launch
                }

                val endpointInfo = startResult.getOrThrow()
                VpnManager.activeSocksPort = endpointInfo.socksPort
                activeHttpPort = endpointInfo.httpPort
                isSystemTunnelEngine = endpointInfo.systemTunnel

                // Per-app routing only exists on the sing-box TUN. Fail closed
                // instead of silently proxying every app through a mode the
                // user did not pick for it (system proxy, proxy-only, or an
                // OS tunnel such as IKEv2/SSTP that has no SOCKS port).
                if (settings.perAppProxyEnabled && (endpointInfo.systemTunnel || settings.runMode != RunMode.Vpn)) {
                    val err = trRuntime(
                        "Per-app routing works only in VPN (TUN) mode. Switch the run mode to VPN or turn per-app off.",
                        "تفکیک برنامه‌ها فقط در حالت VPN (TUN) کار می‌کند. حالت اجرا را روی VPN بگذارید یا تفکیک برنامه‌ها را خاموش کنید.",
                        "يعمل التوجيه لكل تطبيق في وضع VPN (TUN) فقط. بدّل وضع التشغيل إلى VPN أو أوقف التوجيه لكل تطبيق.",
                        "El enrutamiento por app solo funciona en modo VPN (TUN). Cambia el modo a VPN o desactívalo.",
                        "Маршрутизация по приложениям работает только в режиме VPN (TUN). Переключите режим на VPN или отключите её.",
                        "按应用分流仅在 VPN (TUN) 模式下可用。请将运行模式切换为 VPN，或关闭按应用分流。",
                    )
                    LogBus.append("E/DesktopVpn per-app refused outside TUN mode")
                    stopAllDriversAndRouting()
                    VpnManager.onError(err)
                    onToast(err)
                    return@launch
                }

                // Apply System Proxy or TUN when not a built-in OS tunnel (IKEv2/SSTP)
                if (endpointInfo.systemTunnel) {
                    SystemProxyController.clearIfLocalProxyActive()
                } else if (endpointInfo.socksPort != null) {
                    val mode = settings.runMode
                    when (mode) {
                        RunMode.Vpn -> {
                            SystemProxyController.clearIfLocalProxyActive()
                            // Resolver routes bypass the TUN: a DNS engine's own queries must
                            // reach its resolvers directly, never loop back through the tunnel.
                            val bypassIps = (
                                ServerEndpointExtractor.resolveBypassIpv4s(endpointInfo.bypassHosts) +
                                    endpointInfo.bypassRoutes
                                ).distinct()
                            val tunRes = if (settings.perAppProxyEnabled) {
                                tunController.startPerApp(
                                    socksPort = endpointInfo.socksPort,
                                    mtu = endpointInfo.tunMtu ?: settings.vpnMtu,
                                    bypassIpv4s = bypassIps,
                                    bypassMode = settings.perAppBypassMode,
                                    selections = settings.perAppPackages,
                                    enableIpv6 = settings.enableIpv6,
                                    stack = settings.singBoxTunStack.value,
                                    strictRoute = settings.singBoxStrictRoute,
                                    endpointIndependentNat = settings.singBoxEndpointIndependentNat,
                                )
                            } else {
                                val tunEngine = if (settings.useZepTun) DesktopTunEngine.ZEPTUN else DesktopTunEngine.HEV
                                tunController.start(
                                    socksPort = endpointInfo.socksPort,
                                    engine = tunEngine,
                                    mtu = endpointInfo.tunMtu ?: settings.vpnMtu,
                                    bypassIpv4s = bypassIps,
                                    allowLan = settings.proxySharing,
                                    dnsServers = tunDnsServers(settings, bypassIps),
                                )
                            }
                            if (tunRes.isFailure) {
                                val err = tunRes.exceptionOrNull()?.message ?: "TUN startup failed"
                                LogBus.append("E/DesktopVpn TUN failed: $err")
                                stopAllDriversAndRouting()
                                VpnManager.onError(err)
                                onToast(err)
                                return@launch
                            }
                            perAppTunActive = settings.perAppProxyEnabled
                            if (!settings.perAppProxyEnabled) {
                                // With per-app on, a system proxy would send
                                // every app into the tunnel and undo the split.
                                val http = endpointInfo.httpPort ?: endpointInfo.socksPort
                                if (!SystemProxyController.enable(httpPort = http, socksPort = endpointInfo.socksPort)) {
                                    LogBus.append("W/DesktopVpn system proxy could not be applied; TUN routing still covers traffic")
                                }
                            }
                        }
                        RunMode.SystemProxy -> {
                            val http = endpointInfo.httpPort ?: endpointInfo.socksPort
                            // Safe start: only claim "connected" once the bridge accepts and the
                            // OS proxy really points at it. Otherwise apps would silently go
                            // direct while the UI says connected.
                            val bridgeReady = portAccepts(http) && portAccepts(endpointInfo.socksPort)
                            val applied = bridgeReady &&
                                SystemProxyController.enable(httpPort = http, socksPort = endpointInfo.socksPort)
                            if (!applied) {
                                val err = if (!bridgeReady) {
                                    "Local proxy bridge did not open its ports"
                                } else {
                                    "System proxy could not be applied"
                                }
                                LogBus.append("E/DesktopVpn $err")
                                stopAllDriversAndRouting()
                                VpnManager.onError(err)
                                onToast(err)
                                return@launch
                            }
                        }
                        RunMode.ProxyOnly -> {
                            SystemProxyController.clearIfLocalProxyActive()
                            LogBus.append("I/Desktop running in Proxy-Only mode (SOCKS=${endpointInfo.socksPort}, HTTP=${endpointInfo.httpPort})")
                        }
                    }
                }

                VpnManager.onConnected(endpointInfo.remark)
                startTelemetryMonitor(VpnManager.status.value.sessionId)
            } catch (t: Throwable) {
                LogBus.append("E/DesktopVpn unexpected failure: ${t.message}")
                stopAllDriversAndRouting()
                VpnManager.onError(t.message ?: "Unexpected error")
            } finally {
                busy.set(false)
            }
        }
    }

    fun switchActiveServer() {
        if (!VpnManager.status.value.state.isActive) return
        scope.launch {
            disconnectBlocking()
            // disconnectBlocking already waits until the previous session is fully gone, so
            // a fixed sleep here only made switching servers slower.
            toggleConnection()
        }
    }

    fun disconnectAsync() {
        if (!busy.compareAndSet(false, true)) {
            // Even if busy starting, force stop
            scope.launch(Dispatchers.IO) {
                stopAllDriversAndRouting()
                VpnManager.onDisconnected()
                busy.set(false)
            }
            return
        }
        VpnManager.onStopping()
        scope.launch(Dispatchers.IO) {
            try {
                stopAllDriversAndRouting()
                VpnManager.onDisconnected()
            } finally {
                busy.set(false)
            }
        }
    }

    suspend fun disconnectBlocking() {
        if (VpnManager.status.value.state == ConnectionState.Idle) return
        disconnectAsync()
        withTimeoutOrNull(8_000L) {
            VpnManager.status.first { !it.state.isActive && !it.state.isTransitioning }
        }
    }

    fun shutdownSync() {
        monitorJob?.cancel()
        monitorJob = null
        stopAllDriversAndRouting()
        VpnManager.onDisconnected()
    }

    private data class EndpointResult(
        val remark: String,
        val socksPort: Int?,
        val httpPort: Int?,
        val bypassHosts: Set<String> = emptySet(),
        /** Ready-made TUN bypass routes (IPv4 literals / CIDRs), e.g. a DNS engine's resolvers. */
        val bypassRoutes: List<String> = emptyList(),
        /** TUN MTU override; DNS tunnels run at 1280, as on Android. */
        val tunMtu: Int? = null,
        val systemTunnel: Boolean = false,
    )

    private fun portAccepts(port: Int): Boolean = runCatching {
        java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", port), 800) }
        true
    }.getOrDefault(false)

    private fun executePlan(plan: DesktopPlanner.Plan, settings: AppSettings): Result<EndpointResult> {
        return when (plan) {
            is DesktopPlanner.Plan.Failure -> Result.failure(IllegalStateException(plan.message))

            is DesktopPlanner.Plan.NeedsNarcissusAuth -> Result.failure(
                IllegalStateException(
                    trRuntime(
                        "Create and sign in to a Firefox VPN profile first",
                        "ابتدا پروفایل Firefox VPN بسازید و احراز هویت کنید",
                        "أنشئ ملف Firefox VPN وسجّل الدخول أولاً",
                        "Crea e inicia sesión en un perfil de Firefox VPN primero",
                        "Сначала создайте профиль Firefox VPN и войдите",
                        "请先创建并登录 Firefox VPN 配置文件",
                    ),
                ),
            )

            is DesktopPlanner.Plan.NeedsUrnetworkAuth -> Result.failure(
                IllegalStateException(
                    trRuntime(
                        "Create a URnetwork account first",
                        "اول حساب URnetwork را بسازید",
                        "أنشئ حساب URnetwork أولاً",
                        "Crea una cuenta URnetwork primero",
                        "Сначала создайте аккаунт URnetwork",
                        "请先创建 URnetwork 账户",
                    ),
                ),
            )

            is DesktopPlanner.Plan.NeedsTunnelBearAuth -> Result.failure(
                IllegalStateException(
                    trRuntime(
                        "Enter TunnelBear username and password first",
                        "ابتدا نام کاربری و رمز TunnelBear را وارد کنید",
                        "أدخل اسم مستخدم TunnelBear وكلمة المرور أولاً",
                        "Ingresa primero el usuario y la contraseña de TunnelBear",
                        "Сначала введите логин и пароль TunnelBear",
                        "请先输入 TunnelBear 用户名和密码",
                    ),
                ),
            )

            is DesktopPlanner.Plan.NeedsWindscribeAuth -> Result.failure(
                IllegalStateException(
                    trRuntime(
                        "Sign in to your Windscribe account first",
                        "ابتدا وارد حساب Windscribe شوید",
                        "سجّل الدخول إلى حساب Windscribe أولاً",
                        "Inicia sesión en tu cuenta de Windscribe primero",
                        "Сначала войдите в аккаунт Windscribe",
                        "请先登录您的 Windscribe 账户",
                    ),
                ),
            )

            is DesktopPlanner.Plan.Xray -> {
                VpnManager.setActiveKind(plan.kind)
                val tbPrepared = dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearSessionHelper.prepareSession(plan.configJson)
                if (tbPrepared.relay != null) {
                    runCatching { tunnelBearRelay?.close() }
                    tunnelBearRelay = tbPrepared.relay
                }
                val prepared = xrayDriver.prepareConfig(
                    rawConfigJson = tbPrepared.configJson,
                    preferredSocksPort = plan.socksPort,
                    preferredHttpPort = plan.httpPort,
                    allowLan = settings.proxySharing,
                )
                xrayDriver.start(prepared).map {
                    EndpointResult(
                        remark = plan.remark,
                        socksPort = prepared.socksPort,
                        httpPort = prepared.httpPort,
                        bypassHosts = ServerEndpointExtractor.extractHosts(plan.configJson) + tbPrepared.upstreamHosts,
                    )
                }
            }

            is DesktopPlanner.Plan.SingBox -> {
                VpnManager.setActiveKind(plan.kind)
                val prepared = singBoxDriver.prepareConfig(
                    rawSingBoxJson = plan.configJson,
                    preferredSocksPort = plan.socksPort,
                    preferredHttpPort = plan.httpPort,
                    enableIpv6 = settings.enableIpv6,
                    allowLan = settings.proxySharing,
                )
                singBoxDriver.start(prepared).map {
                    EndpointResult(
                        remark = plan.remark,
                        socksPort = prepared.socksPort,
                        httpPort = prepared.httpPort,
                        bypassHosts = ServerEndpointExtractor.extractHosts(plan.configJson),
                    )
                }
            }

            is DesktopPlanner.Plan.Ikev2 -> {
                VpnManager.setActiveKind(VpnManager.KIND_IKEV2)
                ikev2Driver.connect(
                    profile = plan.profile,
                    enableIpv6 = settings.enableIpv6,
                    mtu = settings.vpnMtu,
                ).map {
                    EndpointResult(remark = plan.remark, socksPort = null, httpPort = null, systemTunnel = true)
                }
            }

            is DesktopPlanner.Plan.Sstp -> {
                VpnManager.setActiveKind(VpnManager.KIND_SSTP)
                sstpDriver.connect(
                    profile = plan.profile,
                    enableIpv6 = settings.enableIpv6,
                    mtu = settings.vpnMtu,
                ).map {
                    EndpointResult(remark = plan.remark, socksPort = null, httpPort = null, systemTunnel = true)
                }
            }

            is DesktopPlanner.Plan.SoftEtherNative -> {
                VpnManager.setActiveKind(VpnManager.KIND_SOFTETHER)
                softEtherNativeDriver.connect(plan.profile).map {
                    EndpointResult(remark = plan.remark, socksPort = null, httpPort = null, systemTunnel = true)
                }
            }

            is DesktopPlanner.Plan.Tor -> {
                VpnManager.setActiveKind(VpnManager.KIND_TOR)
                val backendPort = PortAllocator.allocateTcp()
                torDriver.start(plan.settings, backendPort).flatMap { socks ->
                    wrapWithHttpAndStatsBridge(plan.remark, socks, plan.socksPort, settings)
                }
            }

            is DesktopPlanner.Plan.Psiphon -> {
                VpnManager.setActiveKind(VpnManager.KIND_PSIPHON)
                psiphonDriver.start(plan.profile, plan.socksPort, plan.httpPort).map { (socks, http) ->
                    EndpointResult(remark = plan.remark, socksPort = socks, httpPort = http)
                }
            }

            is DesktopPlanner.Plan.Ssh -> {
                VpnManager.setActiveKind(VpnManager.KIND_SSH)
                val backendPort = PortAllocator.allocateTcp(startPortHint(plan.socksPort + 20))
                val ctrl = SshController(
                    profile = plan.profile,
                    cipher = settings.sshCipher,
                    compression = settings.sshCompression,
                    listenPort = backendPort,
                )
                val bound = withTimeoutStartSsh(ctrl)
                if (bound <= 0) {
                    Result.failure(IllegalStateException(ctrl.lastError ?: "SSH connection failed"))
                } else {
                    sshController = ctrl
                    wrapWithHttpAndStatsBridge(
                        plan.remark,
                        bound,
                        plan.socksPort,
                        settings,
                        bypassHosts = setOf(plan.profile.host),
                    )
                }
            }

            is DesktopPlanner.Plan.DnsTunnel -> {
                VpnManager.setActiveKind(VpnManager.KIND_DNS_TUNNEL)
                val backendPort = PortAllocator.allocateTcp()
                dnsTunnelDriver.startDnsTunnel(plan.profile, backendPort).flatMap { socks ->
                    wrapWithHttpAndStatsBridge(
                        plan.remark, socks, plan.socksPort, settings,
                        bypassRoutes = dev.valid7996.narcicgeteway.desktop.engines.DnsTunnelDriver
                            .bypassRoutes(
                                plan.profile.resolvers.split(',', '\n').map { it.trim() }
                                    .filter { it.isNotEmpty() }
                                    .ifEmpty { listOf("8.8.8.8") },
                                emptyList(),
                            ),
                        tunMtu = DNS_TUN_MTU,
                    )
                }
            }

            is DesktopPlanner.Plan.MasterDns -> {
                VpnManager.setActiveKind(VpnManager.KIND_MASTERDNS)
                val backendPort = PortAllocator.allocateTcp()
                dnsTunnelDriver.startMasterDns(plan.profile, settings, backendPort).flatMap { started ->
                    wrapWithHttpAndStatsBridge(
                        plan.remark, started.socksPort, plan.socksPort, settings,
                        bypassRoutes = started.bypassRoutes,
                        tunMtu = DNS_TUN_MTU,
                    )
                }
            }

            is DesktopPlanner.Plan.WhiteDns -> {
                VpnManager.setActiveKind(VpnManager.KIND_WHITEDNS)
                val backendPort = PortAllocator.allocateTcp()
                dnsTunnelDriver.startWhiteDns(plan.profile, settings, backendPort).flatMap { started ->
                    wrapWithHttpAndStatsBridge(
                        plan.remark, started.socksPort, plan.socksPort, settings,
                        bypassRoutes = started.bypassRoutes,
                        tunMtu = DNS_TUN_MTU,
                    )
                }
            }

            is DesktopPlanner.Plan.Aether -> {
                VpnManager.setActiveKind(VpnManager.KIND_AETHER)
                val backendPort = PortAllocator.allocateTcp()
                aetherDriver.start(plan.profile, settings, backendPort, plan.frontConfigJson).flatMap { socks ->
                    val bypass = buildSet {
                        plan.profile.server.takeIf { it.isNotBlank() }?.let { add(it) }
                        aetherDriver.activePeerHost?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                    wrapWithHttpAndStatsBridge(plan.remark, socks, plan.socksPort, settings, bypassHosts = bypass)
                }
            }

            is DesktopPlanner.Plan.Narcissus -> {
                VpnManager.setActiveKind(VpnManager.KIND_NARCISSUS)
                narcissusDriver.start(plan.profile).flatMap { socks ->
                    wrapWithHttpAndStatsBridge(
                        remark = plan.remark,
                        backendSocksPort = socks,
                        preferredFrontPort = plan.socksPort,
                        settings = settings,
                        bypassHosts = narcissusDriver.currentBypassHosts(plan.profile),
                    )
                }
            }

            is DesktopPlanner.Plan.Urnetwork -> {
                VpnManager.setActiveKind(VpnManager.KIND_URNW)
                val backendPort = PortAllocator.allocateTcp()
                urnetworkDriver.start(
                    profile = plan.profile,
                    preferredSocksPort = backendPort,
                    tunMode = settings.runMode == RunMode.Vpn,
                ).flatMap { socks ->
                    wrapWithHttpAndStatsBridge(
                        remark = plan.remark,
                        backendSocksPort = socks,
                        preferredFrontPort = plan.socksPort,
                        settings = settings,
                    )
                }
            }

            is DesktopPlanner.Plan.Geph -> {
                VpnManager.setActiveKind(VpnManager.KIND_GEPH)
                gephDriver.start(plan.profile).flatMap { socks ->
                    wrapWithHttpAndStatsBridge(
                        remark = plan.remark,
                        backendSocksPort = socks,
                        preferredFrontPort = plan.socksPort,
                        settings = settings,
                        bypassHosts = gephDriver.currentBypassHosts(),
                    )
                }
            }

            is DesktopPlanner.Plan.Warp -> {
                VpnManager.setActiveKind(VpnManager.KIND_WARP)
                warpDriver.start(plan.profile, plan.socksPort).flatMap { socks ->
                    wrapWithHttpAndStatsBridge(
                        remark = plan.remark,
                        backendSocksPort = socks,
                        preferredFrontPort = plan.socksPort,
                        settings = settings,
                        bypassHosts = warpDriver.currentBypassHosts(),
                    )
                }
            }

            is DesktopPlanner.Plan.GoleNarges -> {
                VpnManager.setActiveKind(VpnManager.KIND_GOLE_NARGES)
                val backendPort = PortAllocator.allocateTcp()
                goleNargesDriver.start(plan.profile, backendPort).flatMap { socks ->
                    wrapWithHttpAndStatsBridge(
                        remark = plan.remark,
                        backendSocksPort = socks,
                        preferredFrontPort = plan.socksPort,
                        settings = settings,
                        bypassHosts = goleNargesDriver.currentBypassHosts(),
                    )
                }
            }

            is DesktopPlanner.Plan.SniSpoof -> {
                VpnManager.setActiveKind(VpnManager.KIND_SNISPOOF)
                val (origHost, origPort) = SniSpoofConfig.outboundOf(plan.xrayConfigJson)
                    ?: ("127.0.0.1" to SniSpoofConfig.RSTA_LOCAL_PORT)
                val target = SniSpoofConfig.target(plan.profile, origHost, origPort)
                    ?: (SniSpoofConfig.defaultConnectIp to SniSpoofConfig.defaultConnectPort)
                val targetIp = runCatching { java.net.InetAddress.getByName(target.first).hostAddress }.getOrNull()
                    ?: target.first
                val localSpoofPort = PortAllocator.allocateTcp()
                sniSpoofDriver.startSingle(
                    listenPort = localSpoofPort,
                    targetHost = targetIp,
                    targetPort = target.second,
                    fakeSni = plan.profile.fakeSni,
                    method = plan.profile.method,
                ).flatMap { boundPort ->
                    val rewritten = SniSpoofConfig.withOutbound(plan.xrayConfigJson, "127.0.0.1", boundPort)
                    val prepared = xrayDriver.prepareConfig(
                        rawConfigJson = rewritten,
                        preferredSocksPort = plan.socksPort,
                        preferredHttpPort = plan.httpPort,
                        allowLan = settings.proxySharing,
                    )
                    xrayDriver.start(prepared).map {
                        EndpointResult(
                            remark = plan.remark,
                            socksPort = prepared.socksPort,
                            httpPort = prepared.httpPort,
                            bypassHosts = setOf(targetIp, target.first),
                        )
                    }
                }
            }

            is DesktopPlanner.Plan.Veepn -> {
                VpnManager.setActiveKind(VpnManager.KIND_VEEPN)
                // Same path as Android: load the region's free servers, rank
                // by a real HTTPS CONNECT, expose the SOCKS front, then hard
                // verify real traffic through it before Connected.
                val servers = dev.valid7996.narcicgeteway.domain.veepn.VeepnClient
                    .ensureServers(plan.profile.region, socksPort = null)
                val ranked = dev.valid7996.narcicgeteway.domain.veepn.VeepnClient
                    .rankRegionServers(plan.profile.region)
                val bestPing = ranked.firstOrNull()?.second ?: -1L
                if (bestPing <= 0) {
                    Result.failure(
                        IllegalStateException(
                            trRuntime(
                                "VeePN free servers for ${plan.profile.locationName} did not answer. Sync as guest and try another country.",
                                "سرورهای رایگان VeePN برای ${plan.profile.locationName} جواب ندادند. به‌عنوان مهمان همگام کنید و کشور دیگری را امتحان کنید.",
                                "لم تستجب خوادم VeePN المجانية لـ ${plan.profile.locationName}. زامن كضيف وجرّب دولة أخرى.",
                                "Los servidores gratis de VeePN para ${plan.profile.locationName} no respondieron. Sincroniza como invitado y prueba otro país.",
                                "Бесплатные серверы VeePN для ${plan.profile.locationName} не ответили. Синхронизируйтесь как гость и попробуйте другую страну.",
                                "VeePN ${plan.profile.locationName} 免费服务器无响应。以访客同步后换一个国家试试。",
                            ),
                        ),
                    )
                } else {
                    val proven = ranked.map { it.first }
                    val provenSet = proven.toSet()
                    val ordered = proven + servers.filter { it !in provenSet }
                    val backendPort = PortAllocator.allocateTcp()
                    val server = dev.valid7996.narcicgeteway.domain.veepn.VeepnSocksServer(
                        region = plan.profile.region,
                        requestedPort = backendPort,
                        initialServers = ordered,
                    )
                    val bound = server.start()
                    veepnServer = server
                    LogBus.append(
                        "I/Veepn desktop region=${plan.profile.region} servers=${servers.size} " +
                            "proven=${proven.size} ping=${bestPing}ms socks=$bound",
                    )
                    if (!dev.valid7996.narcicgeteway.desktop.engines.DesktopSocksVerify
                            .https204ThroughSocks(bound)
                    ) {
                        server.stop()
                        veepnServer = null
                        Result.failure(
                            IllegalStateException(
                                trRuntime(
                                    "VeePN connected but carried no traffic. Try another country.",
                                    "VeePN وصل شد ولی ترافیک رد نکرد. کشور دیگری را امتحان کنید.",
                                    "اتصل VeePN لكنه لم يمرر حركة. جرّب دولة أخرى.",
                                    "VeePN conectó pero no pasó tráfico. Prueba otro país.",
                                    "VeePN подключился, но трафик не пошёл. Попробуйте другую страну.",
                                    "VeePN 已连接但没有流量。换一个国家试试。",
                                ),
                            ),
                        )
                    } else {
                        wrapWithHttpAndStatsBridge(
                            plan.remark,
                            bound,
                            plan.socksPort,
                            settings,
                            bypassHosts = ordered.mapNotNull { it.address.takeIf { h -> h.isNotBlank() } }.toSet(),
                        )
                    }
                }
            }

            is DesktopPlanner.Plan.Mitm -> {
                VpnManager.setActiveKind(VpnManager.KIND_MITM)
                val ca = dev.valid7996.narcicgeteway.domain.mitm.MitmCa.loadOrCreate(
                    dev.valid7996.narcicgeteway.desktop.engines.DesktopMitmCa.dir(),
                )
                val installed = dev.valid7996.narcicgeteway.desktop.engines.DesktopMitmCa.isInstalled(ca)
                LogBus.append("I/Mitm desktop CA fingerprint=${ca.fingerprintHex} installed=$installed")
                if (!installed) {
                    LogBus.append(
                        "W/Mitm CA is not in the OS trust store; apps that do not trust it " +
                            "use the plain tunnel. Install it from the MITM panel.",
                    )
                }
                val backendPort = PortAllocator.allocateTcp()
                val server = dev.valid7996.narcicgeteway.domain.mitm.MitmSocksServer(backendPort, ca) {
                    dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime.settings.value
                }
                dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime.resetStats(running = true)
                val bound = server.start()
                mitmServer = server
                if (!dev.valid7996.narcicgeteway.desktop.engines.DesktopSocksVerify
                        .https204ThroughSocks(bound, ca)
                ) {
                    server.stop()
                    mitmServer = null
                    dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime.resetStats(running = false)
                    Result.failure(IllegalStateException("MITM upstream verification failed"))
                } else {
                    wrapWithHttpAndStatsBridge(plan.remark, bound, plan.socksPort, settings)
                }
            }

            is DesktopPlanner.Plan.CrossChain -> {
                VpnManager.setActiveKind(VpnManager.KIND_CROSS_CHAIN)
                executeCrossChain(plan, settings)
            }

            is DesktopPlanner.Plan.Proton -> {
                VpnManager.setActiveKind(VpnManager.KIND_PROTON)
                val relay = runCatching {
                    dev.valid7996.narcicgeteway.domain.proton.ProtonStealthRelay(
                        proton = plan.profile,
                        mode = dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime.settings.value.transportMode,
                        socksProxyPort = null,
                    )
                }.getOrElse { err ->
                    return Result.failure(IllegalStateException("Proton Stealth relay failed: ${err.message}", err))
                }
                protonRelay = relay
                val sentinel = "127.0.0.1:${DesktopPlanner.PROTON_RELAY_SENTINEL_PORT}"
                val rewritten = plan.xrayTemplateJson.replace(sentinel, "127.0.0.1:${relay.localUdpPort}")
                val prepared = xrayDriver.prepareConfig(
                    rawConfigJson = rewritten,
                    preferredSocksPort = plan.socksPort,
                    preferredHttpPort = plan.httpPort,
                    allowLan = settings.proxySharing,
                )
                val bypass = buildSet {
                    plan.profile.entryIp.trim().takeIf { it.isNotEmpty() }?.let(::add)
                    plan.profile.entryIpv6?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
                }
                xrayDriver.start(prepared).map {
                    EndpointResult(
                        remark = plan.remark,
                        socksPort = prepared.socksPort,
                        httpPort = prepared.httpPort,
                        bypassHosts = bypass,
                    )
                }
            }

            is DesktopPlanner.Plan.Argo -> {
                VpnManager.setActiveKind(VpnManager.KIND_ARGO)
                val rawConfigJson = runCatching {
                    val prep = dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.prepareXrayConfigAction
                    if (prep != null) {
                        kotlinx.coroutines.runBlocking {
                            prep(plan.profile, plan.options, plan.fallbackProfiles)
                        }
                    } else {
                        dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.buildXrayConfigJson(
                            profile = plan.profile,
                            options = plan.options,
                        )
                    }
                }.getOrElse { err ->
                    return Result.failure(IllegalStateException(err.message ?: "Argo session startup failed", err))
                }
                val prepared = xrayDriver.prepareConfig(
                    rawConfigJson = rawConfigJson,
                    preferredSocksPort = plan.socksPort,
                    preferredHttpPort = plan.httpPort,
                    allowLan = settings.proxySharing,
                )
                xrayDriver.start(prepared).map {
                    startArgoKeepaliveLoop(prepared.socksPort)
                    EndpointResult(
                        remark = plan.remark,
                        socksPort = prepared.socksPort,
                        httpPort = prepared.httpPort,
                        bypassHosts = ServerEndpointExtractor.extractHosts(rawConfigJson),
                    )
                }
            }
        }
    }

    private fun startArgoKeepaliveLoop(socksPort: Int) {
        argoKeepaliveJob?.cancel()
        argoKeepaliveJob = scope.launch(Dispatchers.IO) {
            while (true) {
                delay(10L * 60_000L)
                runCatching {
                    dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.sendKeepaliveAction?.invoke(socksPort)
                }
            }
        }
    }

    private fun startPortHint(p: Int): Int = if (p in 1025..65000) p else 10820

    private fun withTimeoutStartSsh(ctrl: SshController): Int = runCatching { ctrl.start() }.getOrDefault(-1)

    private fun executeCrossChain(plan: DesktopPlanner.Plan.CrossChain, settings: AppSettings): Result<EndpointResult> {
        val outerRes = executeCarrierPlan(plan.outer, settings)
        if (outerRes.isFailure) return Result.failure(outerRes.exceptionOrNull()!!)
        val (outerSocks, bypass) = outerRes.getOrThrow()

        return when (val inner = plan.inner) {
            is DesktopPlanner.Plan.Tor -> {
                val backendPort = PortAllocator.allocateTcp()
                torDriver.start(inner.settings, backendPort, upstreamSocksPort = outerSocks).flatMap { s ->
                    wrapWithHttpAndStatsBridge(plan.remark, s, inner.socksPort, settings, bypassHosts = bypass)
                }
            }
            is DesktopPlanner.Plan.Ssh -> {
                val backendPort = PortAllocator.allocateTcp()
                val ctrl = SshController(
                    profile = inner.profile,
                    cipher = settings.sshCipher,
                    compression = settings.sshCompression,
                    listenPort = backendPort,
                    proxySocksHost = "127.0.0.1",
                    proxySocksPort = outerSocks,
                )
                val bound = withTimeoutStartSsh(ctrl)
                if (bound <= 0) {
                    Result.failure(IllegalStateException(ctrl.lastError ?: "Cross-chain SSH failed"))
                } else {
                    sshController = ctrl
                    wrapWithHttpAndStatsBridge(plan.remark, bound, inner.socksPort, settings, bypassHosts = bypass)
                }
            }
            is DesktopPlanner.Plan.Psiphon -> {
                psiphonDriver.start(inner.profile, inner.socksPort, inner.httpPort, upstreamSocksPort = outerSocks).map { (s, h) ->
                    EndpointResult(plan.remark, s, h, bypassHosts = bypass)
                }
            }
            else -> executePlan(inner, settings)
        }
    }

    private fun executeCarrierPlan(outer: DesktopPlanner.Plan, settings: AppSettings): Result<Pair<Int, Set<String>>> {
        return when (outer) {
            is DesktopPlanner.Plan.Xray -> {
                val p = outerXrayDriver.prepareConfig(outer.configJson, outer.socksPort, outer.socksPort + 1, false)
                outerXrayDriver.start(p).map { p.socksPort to ServerEndpointExtractor.extractHosts(outer.configJson) }
            }
            is DesktopPlanner.Plan.SingBox -> {
                val p = outerSingBoxDriver.prepareConfig(outer.configJson, outer.socksPort, outer.socksPort + 1, settings.enableIpv6, false)
                outerSingBoxDriver.start(p).map { p.socksPort to ServerEndpointExtractor.extractHosts(outer.configJson) }
            }
            is DesktopPlanner.Plan.Tor -> outerTorDriver.start(outer.settings, outer.socksPort).map { it to emptySet() }
            else -> Result.failure(IllegalStateException("Unsupported outer carrier in cross-chain"))
        }
    }

    private fun wrapWithHttpAndStatsBridge(
        remark: String,
        backendSocksPort: Int,
        preferredFrontPort: Int,
        settings: AppSettings,
        bypassHosts: Set<String> = emptySet(),
        bypassRoutes: List<String> = emptyList(),
        tunMtu: Int? = null,
    ): Result<EndpointResult> {
        val bridgeConfig = buildJsonObject {
            putJsonObject("log") { put("loglevel", "warning") }
            putJsonArray("inbounds") {
                addJsonObject {
                    put("tag", "socks-in")
                    put("port", preferredFrontPort)
                    put("listen", if (settings.proxySharing) "0.0.0.0" else "127.0.0.1")
                    put("protocol", "socks")
                    putJsonObject("settings") { put("auth", "noauth"); put("udp", true) }
                }
            }
            putJsonArray("outbounds") {
                addJsonObject {
                    put("tag", "proxy")
                    put("protocol", "socks")
                    putJsonObject("settings") {
                        putJsonArray("servers") {
                            addJsonObject {
                                put("address", "127.0.0.1")
                                put("port", backendSocksPort)
                            }
                        }
                    }
                }
            }
        }.toString()

        val prepared = bridgeXrayDriver.prepareConfig(
            rawConfigJson = bridgeConfig,
            preferredSocksPort = preferredFrontPort,
            preferredHttpPort = preferredFrontPort + 1,
            allowLan = settings.proxySharing,
        )
        return bridgeXrayDriver.start(prepared).map {
            EndpointResult(
                remark = remark,
                socksPort = prepared.socksPort,
                httpPort = prepared.httpPort,
                bypassHosts = bypassHosts,
                bypassRoutes = bypassRoutes,
                tunMtu = tunMtu,
            )
        }
    }

    private inline fun <T, R> Result<T>.flatMap(transform: (T) -> Result<R>): Result<R> {
        val err = exceptionOrNull()
        return if (err != null) Result.failure(err) else transform(getOrThrow())
    }

    private fun startTelemetryMonitor(sessionId: Int) {
        monitorJob?.cancel()
        monitorJob = scope.launch(Dispatchers.IO) {
            val startTimeMs = System.currentTimeMillis()
            var prevDown = 0L
            var prevUp = 0L
            var systemMissCount = 0
            while (VpnManager.status.value.state == ConnectionState.Connected &&
                VpnManager.status.value.sessionId == sessionId
            ) {
                delay(1000)
                val kind = VpnManager.activeKind.value
                val totals = when {
                    xrayDriver.isAlive() -> xrayDriver.queryTrafficTotals()
                    bridgeXrayDriver.isAlive() -> bridgeXrayDriver.queryTrafficTotals()
                    singBoxDriver.isAlive() -> singBoxDriver.queryTrafficTotals()
                    kind == VpnManager.KIND_IKEV2 -> ikev2Driver.queryTrafficTotals()
                    kind == VpnManager.KIND_SSTP -> sstpDriver.queryTrafficTotals()
                    kind == VpnManager.KIND_SOFTETHER -> softEtherNativeDriver.queryTrafficTotals()
                    else -> null
                }
                val totalDown = totals?.first ?: prevDown
                val totalUp = totals?.second ?: prevUp
                val downBps = (totalDown - prevDown).coerceAtLeast(0L)
                val upBps = (totalUp - prevUp).coerceAtLeast(0L)
                prevDown = totalDown
                prevUp = totalUp

                val duration = ((System.currentTimeMillis() - startTimeMs) / 1000L).toInt()
                VpnManager.onMetrics(duration, downBps, upBps, totalDown, totalUp)

                // Check unexpected process / OS tunnel drop
                val died = when (kind) {
                    VpnManager.KIND_XRAY, VpnManager.KIND_MHRV, VpnManager.KIND_PROTON, VpnManager.KIND_ARGO -> !xrayDriver.isAlive()
                    VpnManager.KIND_SNISPOOF -> !xrayDriver.isAlive() || !sniSpoofDriver.isAlive()
                    VpnManager.KIND_SINGBOX, VpnManager.KIND_OPENCONNECT ->
                        !singBoxDriver.isAlive()
                    VpnManager.KIND_SOFTETHER ->
                        !singBoxDriver.isAlive() && !softEtherNativeDriver.isConnected()
                    VpnManager.KIND_PSIPHON -> !psiphonDriver.isAlive()
                    VpnManager.KIND_NARCISSUS -> !narcissusDriver.isAlive() || !bridgeXrayDriver.isAlive()
                    VpnManager.KIND_URNW -> !urnetworkDriver.isAlive() || !bridgeXrayDriver.isAlive()
                    VpnManager.KIND_GEPH -> !gephDriver.isAlive() || !bridgeXrayDriver.isAlive()
                    VpnManager.KIND_WARP -> !warpDriver.isAlive() || !bridgeXrayDriver.isAlive()
                    VpnManager.KIND_GOLE_NARGES -> !goleNargesDriver.isAlive()
                    VpnManager.KIND_VEEPN -> veepnServer?.isRunning != true || !bridgeXrayDriver.isAlive()
                    VpnManager.KIND_MITM -> mitmServer?.isRunning != true || !bridgeXrayDriver.isAlive()
                    VpnManager.KIND_DNS_TUNNEL, VpnManager.KIND_MASTERDNS, VpnManager.KIND_WHITEDNS ->
                        !dnsTunnelDriver.isAlive() || !bridgeXrayDriver.isAlive()
                    VpnManager.KIND_IKEV2 -> {
                        systemMissCount = if (ikev2Driver.isConnected()) 0 else systemMissCount + 1
                        systemMissCount >= 2
                    }
                    VpnManager.KIND_SSTP -> {
                        systemMissCount = if (sstpDriver.isConnected()) 0 else systemMissCount + 1
                        systemMissCount >= 2
                    }
                    else -> false
                }
                if (perAppTunActive && !tunController.isAlive()) {
                    LogBus.append("E/DesktopVpn per-app TUN (sing-box) exited unexpectedly")
                    stopAllDriversAndRouting()
                    VpnManager.onError("Per-app TUN terminated unexpectedly")
                    break
                }
                if (died) {
                    LogBus.append("E/DesktopVpn engine process exited unexpectedly")
                    stopAllDriversAndRouting()
                    VpnManager.onError("Engine terminated unexpectedly")
                    break
                }
            }
        }
    }

    private fun stopAllDriversAndRouting() {
        monitorJob?.cancel()
        monitorJob = null

        if (SystemProxyController.isApplied) {
            SystemProxyController.clear()
        } else {
            SystemProxyController.clearIfLocalProxyActive()
        }
        tunController.stop()

        runCatching { ikev2Driver.disconnect() }
        runCatching { sstpDriver.disconnect() }
        runCatching { softEtherNativeDriver.disconnect() }
        runCatching { bridgeXrayDriver.stop() }
        runCatching { xrayDriver.stop() }
        runCatching { singBoxDriver.stop() }
        runCatching { torDriver.stop() }
        runCatching { psiphonDriver.stop() }
        runCatching { dnsTunnelDriver.stop() }
        runCatching { aetherDriver.stop() }
        runCatching { narcissusDriver.stopTunnel() }
        runCatching { gephDriver.stopTunnel() }
        runCatching { urnetworkDriver.stop() }
        runCatching { warpDriver.stop() }
        runCatching { goleNargesDriver.stop() }
        runCatching { sniSpoofDriver.stop() }
        runCatching { sshController?.stop() }
        sshController = null
        runCatching { tunnelBearRelay?.close() }
        tunnelBearRelay = null
        runCatching { protonRelay?.close() }
        protonRelay = null
        argoKeepaliveJob?.cancel()
        argoKeepaliveJob = null
        runCatching { veepnServer?.stop() }
        veepnServer = null
        runCatching { mitmServer?.stop() }
        mitmServer = null
        dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime.resetStats(running = false)
        dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.setActiveSession(null)
        runCatching { outerTorDriver.stop() }
        runCatching { outerXrayDriver.stop() }
        runCatching { outerSingBoxDriver.stop() }

        activeHttpPort = null
        isSystemTunnelEngine = false
        perAppTunActive = false
    }

    companion object {
        /** DNS tunnels run the TUN at 1280, as on Android. */
        const val DNS_TUN_MTU = 1280

        /**
         * DNS servers for the TUN interface. They must not be among the bypass routes: if the TUN's
         * own DNS server bypassed the TUN, system DNS would go direct (a leak) instead of through
         * the tunnel. A DNS engine's accepted resolvers often include 8.8.8.8 / 1.1.1.1.
         */
        internal fun tunDnsServers(settings: AppSettings, bypassRoutes: List<String>): List<String> {
            val bypassIps = bypassRoutes.map { it.substringBefore('/') }.toSet()
            val candidates = buildList {
                settings.vpnDns.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }.forEach { add(it) }
                addAll(listOf("8.8.8.8", "1.1.1.1", "9.9.9.9", "8.8.4.4", "1.0.0.1", "149.112.112.112"))
            }
            return candidates.filter { it !in bypassIps }.distinct().take(2)
                .ifEmpty { listOf("9.9.9.9") }
        }
    }
}
