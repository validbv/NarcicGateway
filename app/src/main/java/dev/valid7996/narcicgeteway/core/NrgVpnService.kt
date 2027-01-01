package dev.valid7996.narcicgeteway.core

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.Looper
import android.os.ParcelFileDescriptor
import dev.valid7996.narcicgeteway.core.AppLog as Log
import dev.valid7996.narcicgeteway.domain.config.AetherProfile
import dev.amirzr.flutter_v2ray_client.v2ray.core.HevTunCore
import dev.valid7996.narcicgeteway.R
import dev.valid7996.narcicgeteway.data.settings.SettingsRepository
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig
import dev.valid7996.narcicgeteway.domain.config.SniSpoofProfile
import dev.valid7996.narcicgeteway.domain.config.RoutingMigration
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.RulesetItem
import dev.valid7996.narcicgeteway.domain.model.VpnBypassLan
import dev.valid7996.narcicgeteway.domain.model.VpnInterfaceAddress
import dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder
import dev.valid7996.narcicgeteway.domain.config.effectiveLocalProxyPort
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

class NrgVpnService : VpnService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val container: dev.valid7996.narcicgeteway.di.AppContainer get() = (application as dev.valid7996.narcicgeteway.NrgSecureApp).container
    private var tun: ParcelFileDescriptor? = null
    private var statsJob: Job? = null
    private var remark: String = ""
    private val notifications by lazy { VpnNotifications(this) }

    private var stage: VpnNotifications.Stage = VpnNotifications.Stage.Preparing

    private var connectWhen: Long = 0L

    private var showSpeed: Boolean = true
    private var livePromotion: Boolean = true
private var bentoCard: Boolean = false
    private var engineName: String = dev.valid7996.narcicgeteway.domain.config.VpnProfile.ENGINE_XRAY
    private var localAuth: dev.valid7996.narcicgeteway.domain.config.LocalProxyAuth.Credentials? = null
    private var underlyingWatch: android.net.ConnectivityManager.NetworkCallback? = null
    @Volatile private var underlyingNetwork: android.net.Network? = null
    private var underlyingJob: kotlinx.coroutines.Job? = null
    private val startLock = kotlinx.coroutines.sync.Mutex()
    private var localProxyPort: Int = LocalPorts.XRAY_SOCKS
    private var notifChip: dev.valid7996.narcicgeteway.domain.model.NotifChip =
        dev.valid7996.narcicgeteway.domain.model.NotifChip.Speed
    private var psiphon: PsiphonController? = null
    private var aether: AetherController? = null
    private var dnsTunnel: DnsTunnelController? = null
    private var masterDns: MasterDnsController? = null
    private var whiteDns: WhiteDnsController? = null
    private var mhrv: MhrvRelayController? = null
    private var tor: dev.valid7996.narcicgeteway.core.tor.TorController? = null
    private var ssh: SshController? = null

    @Volatile
    private var sniSpoofEdge: String? = null

    /** True while this session holds the no-root SNI spoof engine (the profile points at 127.0.0.1:40443). */
    private var rstaHeld = false
    private var openConnect: OpenConnectController? = null
    private var sstp: dev.valid7996.narcicgeteway.core.sstp.SstpController? = null
    private var softEther: dev.valid7996.narcicgeteway.core.softether.SoftEtherController? = null
    private var narcissus: NarcissusController? = null
    private var urnetwork: UrnetworkController? = null
    private var geph: GephController? = null
    private var lantern: LanternController? = null
    private var warp: WarpController? = null
    private var goleNarges: GoleNargesController? = null
    private var veepn: VeepnController? = null
    private var mitm: MitmController? = null
    @Volatile private var tunnelBearRelay: dev.valid7996.narcicgeteway.domain.tunnelbear.OpenVpnSplitRelay? = null
    @Volatile private var protonRelay: dev.valid7996.narcicgeteway.domain.proton.ProtonRelayHandle? = null
    @Volatile private var argoKeepaliveJob: kotlinx.coroutines.Job? = null
    private var singBox: SingBoxEngine? = null

    private var singBoxLastUp = 0L
    private var singBoxLastDown = 0L
    private var socksShim: SocksTunBridge? = null
    private var kind: String = VpnManager.KIND_XRAY

    private var outerPsiphon: PsiphonController? = null
    private var outerLantern: LanternController? = null
    private var outerTor: dev.valid7996.narcicgeteway.core.tor.TorController? = null
    private var outerSsh: SshController? = null
    private var outerDnsTunnel: DnsTunnelController? = null
    private var crossOuterKind: String? = null
    private var crossInnerKind: String? = null

    @Volatile private var userStop = false
    private var killSwitchEnabled = false

    private var killSwitchActive = false

    private var connected = false

    private var proxyOnly = false

    private var autoSelectSession = false
    private var networkWatch: android.net.ConnectivityManager.NetworkCallback? = null

    private var hevIpv4: String = VpnInterfaceAddress.Option2.ipv4Client
    private var hevIpv6: String? = null
    private var hevLogLevel: String = HevTunCore.DEFAULT_LOG_LEVEL
    private var hevRwTimeout: String = HevTunCore.DEFAULT_RW_TIMEOUT

    private var useHevTun: Boolean = false
    private var useZepTun: Boolean = true

    private var lastDownBps = 0L
    private var lastUpBps = 0L
    private var lastTotalDown = 0L
    private var lastTotalUp = 0L

    override fun attachBaseContext(base: Context) {
        val tag = SettingsRepository.readLanguageTag(base)
        super.attachBaseContext(dev.valid7996.narcicgeteway.core.platform.LocaleManager.wrap(base, tag))
    }

    override fun onCreate() {
        super.onCreate()
        notifications.createChannel()

        XrayController.warmUp(this)
        XrayController.onCoreShutdown = { onTunnelFailed(null) }
        FrontCore.onLost = { onTunnelFailed(null) }
        dev.valid7996.narcicgeteway.domain.softether.SoftEtherProbe.socketProtector = { sock -> protect(sock) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val command = intent?.getStringExtra(VpnManager.EXTRA_COMMAND)

        if (command != VpnManager.CMD_STOP) {
            val wentForeground = runCatching {
                startInForeground(
                    if (connected) connectedNotification(0, 0, 0, 0) else connectingNotification(),
                )
            }.isSuccess
            if (!wentForeground) {
                Log.w(TAG, "could not enter the foreground; standing down")
                VpnManager.onError(getString(R.string.engine_missing_config))
                stopSelf()
                return START_NOT_STICKY
            }
        }
        when {
            command == VpnManager.CMD_START && intent != null -> {
                val config = intent.getStringExtra(VpnManager.EXTRA_CONFIG)
                    ?: intent.getStringExtra(VpnManager.EXTRA_CONFIG_PATH)?.let { path ->

                        runCatching { java.io.File(path).let { f -> f.readText().also { f.delete() } } }
                            .getOrNull()
                    }
                remark = intent.getStringExtra(VpnManager.EXTRA_REMARK).orEmpty()
                val socksPort = intent.getIntExtra(VpnManager.EXTRA_SOCKS_PORT, LocalPorts.XRAY_SOCKS)
                kind = intent.getStringExtra(VpnManager.EXTRA_KIND) ?: VpnManager.KIND_XRAY
                val engineExtra = intent.getStringExtra(VpnManager.EXTRA_ENGINE)
                engineName = engineExtra ?: dev.valid7996.narcicgeteway.domain.config.VpnProfile.ENGINE_XRAY
                proxyOnly = intent.getBooleanExtra(VpnManager.EXTRA_PROXY_ONLY, false)
                if (kind == VpnManager.KIND_NARCIC_TG) {
                    LogBus.append("I/NARCIC-TG start command received proxyOnly=$proxyOnly")
                }
                if (config.isNullOrBlank()) {
                    VpnManager.onError(getString(R.string.engine_missing_config))
                    stopForeground(Service.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }

                if (Ikev2Controller.isActive) Ikev2Controller.stop(this)

                resetSessionState()
                stage = VpnNotifications.Stage.Preparing
                VpnManager.onStarting(remark, kind, engineExtra)
                startInForeground(connectingNotification())
                scope.launch {
                    startLock.withLock {
                        if (tun != null || urnetwork != null || geph != null || lantern != null || warp != null || goleNarges != null || veepn != null || mitm != null || protonRelay != null) stopEngines()
                        startTunnel(config, socksPort, kind)
                    }
                }
            }
            command == VpnManager.CMD_STOP -> { userStop = true; stopEverything() }

            command == VpnManager.CMD_START_ACTIVE -> startActiveProfile(allowProxyOnly = true)

            intent?.action == VpnService.SERVICE_INTERFACE -> startActiveProfile(allowProxyOnly = false)

            intent == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && isAlwaysOn ->
                startActiveProfile(allowProxyOnly = false)
            else -> stopEverything()
        }
        return START_STICKY
    }

    private fun startActiveProfile(allowProxyOnly: Boolean) {
        val state = VpnManager.status.value.state
        if (state.isActive || state.isTransitioning) {
            startInForeground(if (connected) connectedNotification(0, 0, 0, 0) else connectingNotification())
            return
        }
        if (Ikev2Controller.isActive) Ikev2Controller.stop(this)
        resetSessionState()
        val container = (application as dev.valid7996.narcicgeteway.NrgSecureApp).container
        remark = container.configRepository.activeProfile()?.name.orEmpty()
        VpnManager.onStarting(remark)
        kind = VpnManager.KIND_XRAY
        proxyOnly = false
        stage = VpnNotifications.Stage.Preparing

        startInForeground(connectingNotification())
        scope.launch {
            when (val plan = StartPlanner(this@NrgVpnService).planActive(allowProxyOnly)) {
                is StartPlanner.Plan.Start -> {
                    VpnManager.onStarting(plan.remark, plan.kind, plan.engine)
                    remark = plan.remark
                    kind = plan.kind
                    proxyOnly = plan.proxyOnly
                    if (plan.kind == VpnManager.KIND_NARCIC_TG) {
                        LogBus.append("I/NARCIC-TG start command received (active profile) proxyOnly=${plan.proxyOnly}")
                    }
                    startTunnel(plan.configJson, plan.socksPort, plan.kind)
                }
                is StartPlanner.Plan.Ikev2 -> {
                    VpnManager.onError(getString(R.string.engine_ikev2_needs_app))
                    stopEverything()
                }
                is StartPlanner.Plan.NeedsNarcissusAuth -> {
                    dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime.requestAuth(
                        profileId = plan.profileId,
                        serverName = plan.remark,
                        autoConnectAfterAuth = true,
                        reason = plan.reason,
                    )
                    VpnManager.onError(
                        trRuntime(
                            en = "Create and authenticate a Firefox VPN profile first",
                            fa = "ابتدا پروفایل Firefox VPN بسازید و احراز هویت کنید",
                            ar = "أنشئ ملف Firefox VPN وصادق عليه أولًا",
                            es = "Crea y autentica un perfil de Firefox VPN primero",
                            ru = "Сначала создайте и авторизуйте профиль Firefox VPN",
                            zh = "请先创建并认证 Firefox VPN 配置",
                        ),
                    )
                    stopEverything()
                }
                is StartPlanner.Plan.NeedsUrnetworkAuth -> {
                    dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime.requestAuth(
                        profileId = plan.profileId,
                        serverName = plan.remark,
                        autoConnectAfterAuth = true,
                        reason = plan.reason,
                    )
                    VpnManager.onError(
                        trRuntime(
                            en = "Create or sign in to a URnetwork account first",
                            fa = "ابتدا حساب URnetwork را بسازید و وارد شوید",
                            ar = "أنشئ حساب URnetwork أو سجّل الدخول أولًا",
                            es = "Crea o inicia sesión en una cuenta URnetwork primero",
                            ru = "Сначала создайте или войдите в аккаунт URnetwork",
                            zh = "请先创建并登录 URnetwork 账号",
                        ),
                    )
                    stopEverything()
                }
                is StartPlanner.Plan.NeedsTunnelBearAuth -> {
                    dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearRuntime.requestAuth(
                        profileId = plan.profileId,
                        serverName = plan.remark,
                        autoConnectAfterAuth = true,
                        reason = plan.reason,
                    )
                    VpnManager.onError(
                        trRuntime(
                            en = "Enter your TunnelBear username and password first",
                            fa = "ابتدا نام کاربری و رمز TunnelBear را وارد کنید",
                            ar = "أدخل اسم مستخدم TunnelBear وكلمة المرور أولًا",
                            es = "Ingresa primero tu usuario y contraseña de TunnelBear",
                            ru = "Сначала введите логин и пароль TunnelBear",
                            zh = "请先输入 TunnelBear 用户名和密码",
                        ),
                    )
                    stopEverything()
                }
                is StartPlanner.Plan.NeedsWindscribeAuth -> {
                    dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime.requestAuth(
                        profileId = plan.profileId,
                        serverName = plan.remark,
                        autoConnectAfterAuth = true,
                        reason = plan.reason,
                    )
                    VpnManager.onError(
                        trRuntime(
                            en = "Sign in to your Windscribe account first",
                            fa = "ابتدا وارد حساب Windscribe شوید",
                            ar = "سجّل الدخول إلى حساب Windscribe أولًا",
                            es = "Inicia sesión en tu cuenta de Windscribe primero",
                            ru = "Сначала войдите в аккаунт Windscribe",
                            zh = "请先登录 Windscribe 账号",
                        ),
                    )
                    stopEverything()
                }
                is StartPlanner.Plan.Failure -> {
                    VpnManager.onError(plan.message)
                    stopEverything()
                }
            }
        }
    }

    private fun startTunnel(configJson: String, socksPort: Int, kind: String) {
        val settings = SettingsRepository(this).settings.value
        killSwitchEnabled = settings.killSwitch
        userStop = false
        killSwitchActive = false
        connected = false
        showSpeed = settings.speedInNotification
        livePromotion = settings.liveNotification
        notifChip = settings.notifChip
        val iface = settings.vpnInterfaceAddress
        hevIpv4 = iface.ipv4Client
        hevIpv6 = if (settings.enableIpv6) iface.ipv6Client else null
        useHevTun = settings.useHevTun
        useZepTun = settings.useZepTun
        hevLogLevel = settings.hevTunLogLevel.value
        hevRwTimeout = settings.hevTunRwTimeout

        if (kind == VpnManager.KIND_NARCIC_TG) { startNarcicTg(configJson); return }

        if (proxyOnly) {
            if (kind == VpnManager.KIND_XRAY || kind == VpnManager.KIND_ARGO) {
                startProxyOnly(configJson, socksPort)
                if (kind == VpnManager.KIND_ARGO) startArgoKeepaliveLoop(socksPort)
                return
            }
            if (kind == VpnManager.KIND_PROTON) {
                val prepared = prepareProtonRuntimeConfig(configJson) ?: return
                startProxyOnly(prepared, socksPort)
                return
            }
            if (kind in StartPlanner.PROXY_ENGINES) { startEngineProxyOnly(configJson, settings); return }
            proxyOnly = false
        }

        if (kind == VpnManager.KIND_OPENCONNECT) { startOpenConnect(configJson, settings); return }

        if (kind == VpnManager.KIND_SSTP) { startSstp(configJson, settings); return }

        if (kind == VpnManager.KIND_SOFTETHER) { startSoftEther(configJson, settings); return }

        if (kind == VpnManager.KIND_SINGBOX) { startSingBox(configJson, settings); return }

        if (kind == VpnManager.KIND_URNW) { startUrnetworkBeforeTun(configJson, settings); return }

        val dnsInChain = kind == VpnManager.KIND_DNS_TUNNEL || kind == VpnManager.KIND_MASTERDNS ||
            kind == VpnManager.KIND_WHITEDNS ||
            (kind == VpnManager.KIND_CROSS_CHAIN && crossChainHasDnsTunnel(configJson))
        val tunMtu = if (dnsInChain) 1280
        else settings.vpnMtu.coerceIn(1000, 9000)

        val bypassLan = shouldBypassLan(settings, configJson, kind)

        val spoofBypassIp = when {
            kind == VpnManager.KIND_SNISPOOF -> sniSpoofEdgeIp(configJson)
            kind == VpnManager.KIND_XRAY -> {
                val target = SniSpoofConfig.outboundOf(configJson)
                if (target != null && SniSpoofConfig.isRstaTarget(target.first, target.second)) {
                    val appSettings = SettingsRepository(this).settings.value
                    val ip = appSettings.rstaSpoofConnectIp.trim().ifEmpty { SniSpoofConfig.defaultConnectIp }
                    runCatching { java.net.InetAddress.getByName(ip).hostAddress }.getOrNull() ?: ip
                } else null
            }
            else -> null
        }

        sniSpoofEdge = spoofBypassIp
        val descriptor = buildTunDescriptor(configJson, settings, kind, tunMtu, bypassLan, spoofBypassIp)
        if (descriptor == null) {
            VpnManager.onError(getString(R.string.engine_no_interface))
            stopEverything()
            return
        }
        tun = descriptor
        advance(VpnNotifications.Stage.Interface)
        VpnManager.onStage(ConnectStage.Interface)

        VpnManager.setActiveKind(kind)

        when (kind) {
            VpnManager.KIND_PSIPHON -> startPsiphon(configJson, descriptor, tunMtu)
            VpnManager.KIND_AETHER -> startAether(configJson, descriptor, tunMtu)
            VpnManager.KIND_NARCISSUS -> startNarcissus(configJson, descriptor, tunMtu)
            VpnManager.KIND_GEPH -> startGeph(configJson, descriptor, tunMtu)
            VpnManager.KIND_LANTERN -> startLantern(configJson, descriptor, tunMtu)
            VpnManager.KIND_WARP -> startWarp(configJson, descriptor, tunMtu)
            VpnManager.KIND_GOLE_NARGES -> startGoleNarges(configJson, descriptor, tunMtu)
            VpnManager.KIND_VEEPN -> startVeepn(configJson, descriptor, tunMtu)
            VpnManager.KIND_MITM -> startMitm(configJson, descriptor, tunMtu)
            VpnManager.KIND_DNS_TUNNEL -> startDnsTunnel(configJson, descriptor, tunMtu, settings)
            VpnManager.KIND_MASTERDNS -> startMasterDns(configJson, descriptor, tunMtu, settings)
            VpnManager.KIND_WHITEDNS -> startWhiteDns(configJson, descriptor, tunMtu, settings)
            VpnManager.KIND_MHRV -> startMhrv(configJson, descriptor, tunMtu, settings)
            VpnManager.KIND_TOR -> startTor(settings, descriptor, tunMtu)
            VpnManager.KIND_SSH -> startSsh(configJson, descriptor, tunMtu, settings)
            VpnManager.KIND_SNISPOOF -> startSniSpoof(configJson, socksPort, descriptor, tunMtu)
            VpnManager.KIND_PROTON -> {
                val prepared = prepareProtonRuntimeConfig(configJson) ?: return
                startXray(prepared, socksPort, descriptor, tunMtu)
            }
            VpnManager.KIND_ARGO -> {
                startXray(configJson, socksPort, descriptor, tunMtu)
                startArgoKeepaliveLoop(socksPort)
            }
            VpnManager.KIND_CROSS_CHAIN -> startCrossChain(configJson, descriptor, tunMtu, settings)
            else -> startXray(configJson, socksPort, descriptor, tunMtu)
        }
    }

    private fun startSniSpoof(configJson: String, socksPort: Int, descriptor: ParcelFileDescriptor, tunMtu: Int) {
        scope.launch {
            try {
                val wrapper = JSONObject(configJson)
                val xray = wrapper.getJSONObject("xray")
                val sni = wrapper.getJSONObject("sni")
                val fakeSni = sni.optString("fakeSni")
                val cleanIp = sni.optString("cleanIp")

                val orig = readProxyOutbound(xray)
                if (orig == null) {
                    VpnManager.onError(getString(R.string.engine_snispoof_no_outbound))
                    stopEverything(); return@launch
                }
                val (realHost, realPort) = orig

                val listenPort = SNISPOOF_PORT
                val method = SniSpoofConfig.method(sni.optString("method"))
                val target = SniSpoofConfig.target(
                    SniSpoofProfile(
                        link = "", fakeSni = fakeSni, cleanIp = cleanIp, noRoot = true,
                        method = method, connectPort = sni.optInt("connectPort", 0),
                    ),
                    realHost, realPort,
                )
                if (target == null) {
                    VpnManager.onError(getString(R.string.snispoof_noroot_failed))
                    stopEverything(); return@launch
                }
                val ip = sniSpoofEdge
                    ?: runCatching { java.net.InetAddress.getByName(target.first).hostAddress }.getOrNull()
                    ?: target.first

                VpnManager.onStage(ConnectStage.CoreStart)
                // Run the Go spoof engine inside the isolated :snispoof process
                RstaSpoofClient.start(this@NrgVpnService, listenPort, ip, target.second, fakeSni, method)
                if (!RstaSpoofClient.awaitListener(listenPort, timeoutMs = 5_000L)) {
                    VpnManager.onError(getString(R.string.snispoof_noroot_failed))
                    stopEverything(); return@launch
                }

                writeProxyOutbound(xray, "127.0.0.1", listenPort, realHost, fakeSni)

                VpnManager.onStage(ConnectStage.Dial)
                if (!startSeparatedXray(xray.toString())) {
                    VpnManager.onError(coreStartError())
                    stopEverything(); return@launch
                }

                if (!bridge(descriptor, socksPort, tunMtu, pipeline = true)) return@launch

                VpnManager.onStage(ConnectStage.Verify)
                val ready = TunnelReadiness.verify(socksPort, timeoutMs = 4_000, attempts = 2)
                if (!ready) {
                    Log.w(TAG, "SNI-spoof: HTTP readiness probe timed out (likely port 80 filtered), proceeding with connection")
                }
                VpnManager.activeSocksPort = socksPort
                finishConnected()
            } catch (e: Exception) {
                Log.e(TAG, "sni-spoof start failed", e)
                VpnManager.onError(engineFailed(R.string.engine_failed_snispoof, e.message))
                stopEverything()
            }
        }
    }

    private fun readProxyOutbound(xray: JSONObject): Pair<String, Int>? {
        val ob = proxyOutbound(xray) ?: return null
        val settings = ob.optJSONObject("settings") ?: return null
        val node = settings.optJSONArray("vnext")?.optJSONObject(0)
            ?: settings.optJSONArray("servers")?.optJSONObject(0) ?: return null
        val host = node.optString("address").ifBlank { return null }
        val port = node.optInt("port", 0).takeIf { it > 0 } ?: return null
        return host to port
    }

    private fun writeProxyOutbound(
        xray: JSONObject,
        host: String,
        port: Int,
        origHost: String,
        fakeSni: String = "",
    ) {
        val ob = proxyOutbound(xray) ?: return
        val settings = ob.optJSONObject("settings") ?: return
        val node = settings.optJSONArray("vnext")?.optJSONObject(0)
            ?: settings.optJSONArray("servers")?.optJSONObject(0) ?: return
        node.put("address", host)
        node.put("port", port)

        val fallbackSni = fakeSni.trim().ifBlank { SniSpoofConfig.defaultFakeSni }

        // Make sure streamSettings SNI is explicitly kept to the real remote host or fallback
        val stream = ob.optJSONObject("streamSettings")
        if (stream != null) {
            val wsHost = stream.optJSONObject("wsSettings")?.optJSONObject("headers")?.optString("Host")
                ?: stream.optJSONObject("wsSettings")?.optString("host")
            val httpHost = stream.optJSONObject("httpSettings")?.optJSONObject("headers")?.optString("Host")
                ?: stream.optJSONObject("httpSettings")?.optString("host")
            val xhttpHost = stream.optJSONObject("xhttpSettings")?.optString("host")
            val grpcAuth = stream.optJSONObject("grpcSettings")?.optString("authority")
            val candidateHost = listOf(wsHost, httpHost, xhttpHost, grpcAuth)
                .firstOrNull { !it.isNullOrBlank() && !it.startsWith("127.") && it != "localhost" }

            val tlsSettings = stream.optJSONObject("tlsSettings")
            if (tlsSettings != null) {
                var current = tlsSettings.optString("serverName").trim()
                if (current.isBlank() || current.startsWith("127.") || current == "localhost") {
                    current = if (!origHost.startsWith("127.") && origHost != "localhost" && origHost.isNotBlank()) {
                        origHost
                    } else if (!candidateHost.isNullOrBlank()) {
                        candidateHost
                    } else {
                        fallbackSni
                    }
                    tlsSettings.put("serverName", current)
                }
                tlsSettings.remove("allowInsecure")
                if (!tlsSettings.has("verifyPeerCertByName") && !tlsSettings.has("pinnedPeerCertSha256")) {
                    tlsSettings.put("verifyPeerCertByName", current)
                }
            }
            val realitySettings = stream.optJSONObject("realitySettings")
            if (realitySettings != null) {
                var current = realitySettings.optString("serverName").trim()
                if (current.isBlank() || current.startsWith("127.") || current == "localhost") {
                    current = if (!origHost.startsWith("127.") && origHost != "localhost" && origHost.isNotBlank()) {
                        origHost
                    } else if (!candidateHost.isNullOrBlank()) {
                        candidateHost
                    } else {
                        fallbackSni
                    }
                    realitySettings.put("serverName", current)
                }
                realitySettings.remove("allowInsecure")
            }
            // Remove domainStrategy UseIP since destination is 127.0.0.1
            stream.optJSONObject("sockopt")?.remove("domainStrategy")
        }
    }

    private fun proxyOutbound(xray: JSONObject): JSONObject? {
        val arr = xray.optJSONArray("outbounds") ?: return null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("tag") == "proxy") return o
        }
        return arr.optJSONObject(0)
    }

    private fun startSsh(
        configJson: String,
        descriptor: ParcelFileDescriptor?,
        tunMtu: Int,
        appSettings: AppSettings,
    ) {
        val sshProfile = try {
            kotlinx.serialization.json.Json.decodeFromString(
                dev.valid7996.narcicgeteway.domain.config.SshProfile.serializer(), configJson,
            )
        } catch (e: Exception) {
            Log.e(TAG, "bad SSH config", e)
            VpnManager.onError(getString(R.string.engine_invalid_config_ssh))
            stopEverything(); return
        }
        scope.launch {
            val controller = SshController(
                profile = sshProfile,
                cipher = appSettings.sshCipher,
                compression = appSettings.sshCompression,
                listenPort = LocalPorts.SSH,
                maxListenPort = LocalPorts.SSH_MAX,
            )
            ssh = controller
            VpnManager.onStage(ConnectStage.Dial)
            val port = controller.start()
            if (port < 0) {
                VpnManager.onError(engineFailed(R.string.engine_failed_ssh, controller.lastError))
                stopEverything(); return@launch
            }
            bridgeEngine(descriptor, port, tunMtu)
        }
    }

    private fun startTor(settings: AppSettings, descriptor: ParcelFileDescriptor?, tunMtu: Int) {
        val bridged = java.util.concurrent.atomic.AtomicBoolean(false)
        val torPort = LocalPortPicker.pick(LocalPorts.TOR_SOCKS)
        val controller = dev.valid7996.narcicgeteway.core.tor.TorController(
            context = this,
            settings = settings,
            onBootstrapped = {
                if (bridged.compareAndSet(false, true)) bridgeEngine(descriptor, torPort, tunMtu, onion = true)
            },
            onProgress = { pct ->
                LogBus.append("I/Tor bootstrap $pct%")
                if (kind == VpnManager.KIND_TOR) {
                    VpnManager.onStage(
                        ConnectStage.Handshake,
                        label = trRuntime(
                            en = "Bootstrapping the Tor network… $pct%",
                            fa = "بوت‌استرپ شبکه Tor… $pct٪",
                            ar = "جارٍ إقلاع شبكة Tor… $pct%",
                            es = "Iniciando la red Tor… $pct%",
                            ru = "Бутстрап сети Tor… $pct%",
                            zh = "正在引导 Tor 网络… $pct%",
                        ),
                        subPercent = pct,
                    )
                }
            },
            onStopped = { reason ->
                onTunnelFailed(reason)
            },
            socksPort = torPort,
        )
        tor = controller
        if (!controller.start()) stopEverything() else armTorBootstrapDeadline(bridged)
    }

    private fun startDnsTunnel(
        configJson: String,
        descriptor: ParcelFileDescriptor?,
        tunMtu: Int,
        appSettings: AppSettings,
    ) {
        val dnsProfile = try {
            kotlinx.serialization.json.Json.decodeFromString(
                dev.valid7996.narcicgeteway.domain.config.DnsTunnelProfile.serializer(), configJson,
            )
        } catch (e: Exception) {
            Log.e(TAG, "bad DNS-tunnel config", e)
            VpnManager.onError(getString(R.string.engine_invalid_config_dnstunnel))
            stopEverything(); return
        }
        val pool = if (appSettings.dnsPoolEnabled) {
            appSettings.dnsPoolText.split('\n', ',').map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
        } else emptyList()
        val controller = DnsTunnelController(
            dnsProfile,
            listenPort = LocalPorts.DNS_TUNNEL,
            maxListenPort = LocalPorts.DNS_TUNNEL_MAX,
            pool = pool,
            poolFullVerification = appSettings.dnsPoolFullVerification,
        )
        dnsTunnel = controller
        VpnManager.onStage(ConnectStage.Dial)
        val port = controller.start()
        if (port < 0) {
            VpnManager.onError(engineFailed(R.string.engine_failed_dnstunnel, controller.lastError))
            stopEverything(); return
        }

        val upstreamPort = if (dnsProfile.sshEnabled) {
            val directSsh = dnsProfile.sshHost.isBlank() ||
                dnsProfile.sshHost == "127.0.0.1" ||
                dnsProfile.sshHost == "localhost" ||
                dnsProfile.sshHost.equals(dnsProfile.domain.trim(), ignoreCase = true)

            val sshProfile = dev.valid7996.narcicgeteway.domain.config.SshProfile(
                host = if (directSsh) "127.0.0.1" else dnsProfile.sshHost,
                port = if (directSsh) port else dnsProfile.sshPort,
                username = dnsProfile.sshUsername,
                authType = dnsProfile.sshAuthType,
                password = dnsProfile.sshPassword,
                privateKey = dnsProfile.sshPrivateKey,
                keyPassphrase = dnsProfile.sshKeyPassphrase,
            )
            val sshController = SshController(
                profile = sshProfile,
                cipher = appSettings.sshCipher,
                compression = appSettings.sshCompression,
                listenPort = LocalPorts.SSH_OVER_DNS,
                maxListenPort = LocalPorts.SSH_OVER_DNS_MAX,
                proxySocksHost = if (directSsh) null else "127.0.0.1",
                proxySocksPort = if (directSsh) 0 else port,
                proxySocksUser = if (directSsh) "" else dnsProfile.socksUser,
                proxySocksPass = if (directSsh) "" else dnsProfile.socksPass,
            )
            ssh = sshController
            val sshPort = sshController.start()
            if (sshPort < 0) {
                VpnManager.onError(engineFailed(R.string.engine_failed_ssh_over_dns, sshController.lastError))
                stopEverything(); return
            }
            Log.i(TAG, "DNS+SSH: SSH SOCKS on $sshPort (via DNS tunnel $port)")
            sshPort
        } else {
            port
        }

        bridgeEngine(descriptor, upstreamPort, tunMtu, unreachable = R.string.dns_tunnel_unreachable)
    }

    private fun startMasterDns(
        configJson: String,
        descriptor: ParcelFileDescriptor?,
        tunMtu: Int,
        appSettings: AppSettings,
    ) {
        val profile = try {
            kotlinx.serialization.json.Json.decodeFromString(
                dev.valid7996.narcicgeteway.domain.config.MasterDnsProfile.serializer(), configJson,
            )
        } catch (e: Exception) {
            Log.e(TAG, "bad MasterDNS config", e)
            VpnManager.onError(getString(R.string.engine_invalid_config_masterdns))
            stopEverything(); return
        }

        val bundled = bundledWhiteDnsResolvers()
        val effective = when {
            appSettings.dnsGlobalResolverEnabled && appSettings.dnsGlobalResolvers.isNotBlank() ->
                profile.copy(resolvers = appSettings.dnsGlobalResolvers)
            profile.resolvers.isNotBlank() -> profile
            else -> profile.copy(resolvers = bundled.joinToString(","))
        }
        val pool = when {
            appSettings.dnsPoolEnabled && appSettings.dnsPoolText.isNotBlank() ->
                appSettings.dnsPoolText.split('\n', ',').map { it.trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") }
            appSettings.dnsPoolEnabled -> bundled
            profile.resolvers.isBlank() -> bundled
            else -> emptyList()
        }
        val controller = MasterDnsController(
            effective, filesDir,
            listenPort = LocalPorts.MASTER_DNS,
            maxListenPort = LocalPorts.MASTER_DNS_MAX,
            pool = pool,
            poolFullVerification = appSettings.dnsPoolFullVerification,
        )
        masterDns = controller
        VpnManager.onStage(ConnectStage.Dial)
        val port = controller.start()
        if (port < 0) {
            if (controller.stopped) return
            VpnManager.onError(masterDnsError(controller))
            stopEverything(); return
        }

        VpnManager.onStage(ConnectStage.DataVerify)
        if (!controller.awaitReady(MASTERDNS_IDLE_TIMEOUT_MS, MASTERDNS_MAX_WAIT_MS)) {
            if (controller.stopped) return
            VpnManager.onError(masterDnsError(controller))
            stopEverything(); return
        }
        bridgeEngine(descriptor, port, tunMtu)
    }

    private fun startWhiteDns(
        configJson: String,
        descriptor: ParcelFileDescriptor?,
        tunMtu: Int,
        appSettings: AppSettings,
    ) {
        val profile = try {
            kotlinx.serialization.json.Json.decodeFromString(
                dev.valid7996.narcicgeteway.domain.config.WhiteDnsProfile.serializer(), configJson,
            ).normalized()
        } catch (e: Exception) {
            Log.e(TAG, "bad WhiteDNS config", e)
            VpnManager.onError(getString(R.string.engine_invalid_config_whitedns))
            stopEverything(); return
        }

        // Resolver order: the app-wide DNS override, then the connection's own list, then the WhiteDNS list
        // from its settings page, and last the list that ships with the app.
        val entries = when {
            appSettings.dnsGlobalResolverEnabled && appSettings.dnsGlobalResolvers.isNotBlank() ->
                dev.valid7996.narcicgeteway.domain.config.MasterDnsProfile.splitResolvers(appSettings.dnsGlobalResolvers)
            profile.resolverList().isNotEmpty() -> profile.resolverList()
            else -> dev.valid7996.narcicgeteway.domain.config.MasterDnsProfile.splitResolvers(appSettings.whiteDns.resolvers)
        }.filter { dev.valid7996.narcicgeteway.domain.config.MasterDnsProfile.isNumericResolver(it) }
            .let { list ->
                if (profile.isSoar) {
                    // Soar takes single addresses only. With none configured it gets a few public resolvers
                    // up front (it tries the first eight at start-up, and the built-in list's first entries
                    // alone were not enough on some networks), then the whole built-in list.
                    val ips = list.filter { '/' !in it }
                    val use = ips.ifEmpty {
                        (listOf("8.8.8.8", "1.1.1.1", "9.9.9.9") + bundledWhiteDnsResolvers().filter { '/' !in it }).distinct()
                    }
                    use.take(if (profile.soar.discovery) 8192 else 128)
                } else {
                    list.ifEmpty { bundledWhiteDnsResolvers() }
                }
            }

        val controller = WhiteDnsController(
            context = this,
            profile = profile,
            settings = appSettings.whiteDns,
            resolvers = entries,
            listenPort = LocalPorts.WHITE_DNS,
            maxListenPort = LocalPorts.WHITE_DNS_MAX,
            systemResolvers = if (profile.isSoar) underlyingDnsServers() else emptyList(),
        )
        whiteDns = controller
        VpnManager.onStage(ConnectStage.Dial)
        val port = controller.start()
        if (port < 0) {
            if (controller.stopped) return
            VpnManager.onError(whiteDnsError(controller))
            stopEverything(); return
        }
        VpnManager.onStage(ConnectStage.DataVerify)
        if (!controller.awaitReady(WHITEDNS_IDLE_TIMEOUT_MS, WHITEDNS_MAX_WAIT_MS)) {
            if (controller.stopped) return
            VpnManager.onError(whiteDnsError(controller))
            stopEverything(); return
        }
        bridgeEngine(descriptor, port, tunMtu)
    }

    /** DNS servers of the phone's own networks (not the tunnel's), for engines that start from them. */
    private fun underlyingDnsServers(): List<String> = runCatching {
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        cm.allNetworks.flatMap { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@flatMap emptyList<String>()
            if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) ||
                !caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            ) {
                return@flatMap emptyList<String>()
            }
            cm.getLinkProperties(network)?.dnsServers.orEmpty()
                .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress && !it.isAnyLocalAddress }
                .mapNotNull { it.hostAddress?.substringBefore('%') }
        }.distinct().take(8)
    }.getOrDefault(emptyList())

    private fun bundledWhiteDnsResolvers(): List<String> = runCatching {
        assets.open("whitedns_default_resolvers.txt").bufferedReader().use { r ->
            r.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        }
    }.getOrDefault(emptyList())

    private fun whiteDnsError(c: WhiteDnsController): String = when (val f = c.failure) {
        is WhiteDnsController.Failure.NoUsableResolver ->
            getString(R.string.whitedns_no_resolver, f.tried)
        is WhiteDnsController.Failure.SessionRefused ->
            getString(R.string.whitedns_session_refused, f.usable, f.reason.ifBlank { "—" })
        is WhiteDnsController.Failure.Stalled ->
            getString(R.string.whitedns_stalled, f.checked, f.total, f.usable)
        is WhiteDnsController.Failure.Exited ->
            getString(R.string.whitedns_exited, f.code?.toString() ?: "?")
        is WhiteDnsController.Failure.Other ->
            getString(R.string.whitedns_failed_reason, f.reason.take(200))
        null -> getString(R.string.whitedns_failed)
    }

    private fun startMhrv(
        configJson: String,
        descriptor: ParcelFileDescriptor,
        tunMtu: Int,
        appSettings: AppSettings,
    ) {
        val rawProfile = try {
            kotlinx.serialization.json.Json.decodeFromString(
                dev.valid7996.narcicgeteway.domain.config.MhrvRelayProfile.serializer(), configJson,
            )
        } catch (e: Exception) {
            Log.e(TAG, "bad MHRV relay config", e)
            VpnManager.onError(getString(R.string.mhrv_invalid_config))
            stopEverything(); return
        }
        val profile = if (rawProfile.blockDoh) rawProfile.copy(blockDoh = false) else rawProfile
        val controller = MhrvRelayController(
            profile, filesDir,
            httpPort = LocalPorts.MHRV_HTTP,
            socksPort = LocalPorts.MHRV_SOCKS,
        )
        mhrv = controller
        VpnManager.onStage(ConnectStage.CoreStart)
        if (!controller.start()) {
            VpnManager.onError(
                if (controller.missingCredentials) getString(R.string.mhrv_missing_creds)
                else getString(R.string.mhrv_failed_reason, controller.failure.orEmpty().take(200)),
            )
            stopEverything(); return
        }
        VpnManager.onStage(ConnectStage.Listener)
        if (!controller.awaitReady(MHRV_READY_TIMEOUT_MS)) {
            VpnManager.onError(getString(R.string.mhrv_no_socks))
            stopEverything(); return
        }

        val dns = if (appSettings.remoteDnsMode == "custom") appSettings.remoteDnsPrimary.ifBlank { "8.8.8.8" } else "8.8.8.8"
        val shim = SocksTunBridge("127.0.0.1", SHIM_PORT, "127.0.0.1", controller.socksPort, dnsHost = dns, useDoh = true)
        socksShim = shim
        if (!shim.start() || !bridge(descriptor, SHIM_PORT, tunMtu, udpOverTcp = true)) {
            stopEverything(); return
        }

        // Non-blocking readiness check: port 80 plaintext may be censored or redirected on some networks,
        // so we log a warning instead of aborting the connection if the probe times out.
        if (profile.mode != dev.valid7996.narcicgeteway.domain.config.MhrvRelayProfile.MODE_DIRECT) {
            VpnManager.onStage(ConnectStage.Verify)
            val ready = TunnelReadiness.verify(SHIM_PORT, timeoutMs = 4_000, attempts = 1)
            if (!ready) {
                Log.w(TAG, "MHRV relay: HTTP probe timed out (likely port 80 filtered), proceeding with connection")
            }
        }
        finishConnected()
    }

    private fun masterDnsError(c: MasterDnsController): String = when (val f = c.failure) {
        is MasterDnsController.Failure.NoUsableResolver ->
            getString(R.string.masterdns_no_resolver, f.tried)
        is MasterDnsController.Failure.SessionRefused ->
            getString(R.string.masterdns_session_refused, f.usable, f.reason.ifBlank { "—" })
        is MasterDnsController.Failure.Stalled ->
            getString(R.string.masterdns_stalled, f.checked, f.total, f.usable)
        is MasterDnsController.Failure.Other ->
            getString(R.string.masterdns_failed_reason, f.reason.take(200))
        null -> getString(R.string.masterdns_failed)
    }

    private fun startOpenConnect(configJson: String, appSettings: AppSettings) {
        VpnManager.setActiveKind(kind)
        VpnManager.onStage(ConnectStage.Dial)
        val profile = try {
            kotlinx.serialization.json.Json.decodeFromString(
                dev.valid7996.narcicgeteway.domain.config.OpenConnectProfile.serializer(), configJson,
            )
        } catch (e: Exception) {
            Log.e(TAG, "bad OpenConnect config", e)
            VpnManager.onError(getString(R.string.engine_invalid_config_openconnect))
            stopEverything(); return
        }
        val controller = OpenConnectController(
            service = this,
            profile = profile,
            filesDir = filesDir,
            onLog = { level, msg -> Log.println(if (level <= 0) Log.ERROR else Log.INFO, TAG, msg) },

            configureBuilder = { b -> b.applyAppRules(appSettings, selfInTunnel = true) },

            fallbackDns = appSettings.vpnDns.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() },
            onUp = {
                VpnManager.onStage(ConnectStage.Tunnel)
                finishConnected()
            },
            onDown = { reason -> onTunnelFailed(reason) },
        )
        openConnect = controller
        if (!controller.start()) stopEverything()
    }

    private fun startSstp(configJson: String, appSettings: AppSettings) {
        VpnManager.setActiveKind(kind)
        advance(VpnNotifications.Stage.Engine)
        VpnManager.onStage(ConnectStage.Dial)
        val profile = try {
            kotlinx.serialization.json.Json.decodeFromString(
                dev.valid7996.narcicgeteway.domain.config.SstpProfile.serializer(), configJson,
            )
        } catch (e: Exception) {
            Log.e(TAG, "bad SSTP config", e)
            VpnManager.onError("Invalid SSTP config: ${e.message}")
            stopEverything(); return
        }
        val controller = dev.valid7996.narcicgeteway.core.sstp.SstpController(
            service = this,
            profile = profile,
            configureBuilder = { b -> b.applyAppRules(appSettings, selfInTunnel = true) },
            fallbackDns = appSettings.vpnDns.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() },
            onUp = {
                advance(VpnNotifications.Stage.Tunnel)
                VpnManager.onStage(ConnectStage.Tunnel)
                finishConnected()
            },
            onDown = { reason -> onTunnelFailed(reason) },
        )
        sstp = controller
        if (!controller.start()) stopEverything()
    }

    private fun startSoftEther(configJson: String, appSettings: AppSettings) {
        VpnManager.setActiveKind(kind)
        advance(VpnNotifications.Stage.Engine)
        VpnManager.onStage(ConnectStage.Dial)
        val profile = try {
            kotlinx.serialization.json.Json.decodeFromString(
                dev.valid7996.narcicgeteway.domain.softether.SoftEtherProfile.serializer(),
                configJson,
            )
        } catch (e: Exception) {
            Log.e(TAG, "bad SoftEther config", e)
            VpnManager.onError("Invalid SoftEther config: ${e.message}")
            stopEverything(); return
        }
        val controller = dev.valid7996.narcicgeteway.core.softether.SoftEtherController(
            service = this,
            profile = profile,
            configureBuilder = { b -> b.applyAppRules(appSettings, selfInTunnel = true) },
            fallbackDns = appSettings.vpnDns.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() },
            userMtu = appSettings.vpnMtu,
            onUp = {
                advance(VpnNotifications.Stage.Tunnel)
                VpnManager.onStage(ConnectStage.Tunnel)
                finishConnected()
            },
            onDown = { reason -> onTunnelFailed(reason) },
        )
        softEther = controller
        if (!controller.start()) stopEverything()
    }

    private fun startSingBox(configJson: String, appSettings: AppSettings) {
        VpnManager.setActiveKind(kind)
        advance(VpnNotifications.Stage.Engine)
        VpnManager.onStage(ConnectStage.CoreStart)
        val engine = SingBoxEngine(
            service = this,
            session = remark,
            settings = appSettings,
            onLog = { LogBus.append(it) },
            onStopped = { reason -> onTunnelFailed(reason) },
        )
        singBox = engine
        singBoxLastUp = 0L
        singBoxLastDown = 0L
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val securedJson = localAuth?.let { dev.valid7996.narcicgeteway.domain.config.LocalProxyAuth.secureSingBox(configJson, it) } ?: configJson
                engine.start(securedJson)
            } catch (e: Exception) {
                Log.e(TAG, "sing-box failed to start", e)
                VpnManager.onError(engineFailed(R.string.engine_singbox_failed, e.message))
                stopEverything()
                return@launch
            }
            VpnManager.activeSocksPort = runCatching {
                dev.valid7996.narcicgeteway.domain.config.SingBoxConfigs.prepareForDevice(configJson).socksPort
            }.getOrNull()
            advance(VpnNotifications.Stage.Tunnel)
            VpnManager.onStage(ConnectStage.Tunnel)
            finishConnected()
        }
    }

    private fun engineFailed(res: Int, reason: String?): String =
        reason?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { getString(R.string.engine_failed_with_reason, getString(res), it.take(240)) }
            ?: getString(res)

    private fun coreStartError(error: String? = XrayController.lastError): String {
        val raw = error ?: return getString(R.string.core_start_failed)

        Regex("failed to (?:check|load) code ([^ ]+) from ([^ :]+)").find(raw)?.let { m ->
            return getString(R.string.core_geo_code_missing, m.groupValues[1], m.groupValues[2])
        }

        Regex("failed to open (geoip[^ :]*\\.dat|geosite[^ :]*\\.dat)").find(raw)?.let { m ->
            return getString(R.string.core_geo_file_missing, m.groupValues[1])
        }
        return getString(R.string.core_start_failed_reason, raw.take(240))
    }

    
    /**
     * Narcic TG connect path: Telegram-only local gateway inside this
     * foreground service (background survival + notification), no TUN and
     * no VPN permission. Stages are the real steps: core start, local
     * ports bound, uplink handshake, real DC ping, gateway up.
     */
    private fun startNarcicTg(configJson: String) {
        killSwitchEnabled = false
        proxyOnly = true
        VpnManager.setActiveKind(kind)
        scope.launch {
            try {
                val profile = runCatching {
                    kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(
                        dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgProfile.serializer(),
                        configJson,
                    )
                }.getOrDefault(dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgProfile())
                val tg = dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTg
                LogBus.append(
                    "I/NARCIC-TG service start mode=${profile.mode} uplink=${profile.uplink} " +
                        "worker=${profile.workerHost.isNotBlank()}",
                )
                Log.i(TAG, "NARCIC-TG service start mode=${profile.mode} uplink=${profile.uplink}")
                dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgRuntime.tunnelSocksPort = null
                tg.configure(container.configRepository.keyValueStore)
                if (profile.workerHost.isNotBlank()) tg.setWorkerHost(profile.workerHost)
                tg.setUplink(profile.uplinkEnum)

                VpnManager.onStage(ConnectStage.CoreStart)
                advance(VpnNotifications.Stage.Engine)
                val started = tg.start()
                if (!started.running) {
                    VpnManager.onError(
                        trRuntime(
                            en = "Narcic TG could not bind a local port",
                            fa = "Narcic TG نتونست پورت محلی باز کنه",
                            ar = "تعذر على Narcic TG فتح منفذ محلي",
                            es = "Narcic TG no pudo abrir un puerto local",
                            ru = "Narcic TG не смог открыть локальный порт",
                            zh = "Narcic TG 无法打开本地端口",
                        ),
                    )
                    stopEverything()
                    return@launch
                }
                VpnManager.onStage(
                    ConnectStage.Listener,
                    label = trRuntime(
                        en = "MTProto 127.0.0.1:${started.mtprotoPort} · SOCKS5 127.0.0.1:${started.socksPort}",
                        fa = "MTProto روی 127.0.0.1:${started.mtprotoPort} · SOCKS5 روی 127.0.0.1:${started.socksPort}",
                        ar = "MTProto على 127.0.0.1:${started.mtprotoPort} · SOCKS5 على 127.0.0.1:${started.socksPort}",
                        es = "MTProto en 127.0.0.1:${started.mtprotoPort} · SOCKS5 en 127.0.0.1:${started.socksPort}",
                        ru = "MTProto на 127.0.0.1:${started.mtprotoPort} · SOCKS5 на 127.0.0.1:${started.socksPort}",
                        zh = "MTProto 127.0.0.1:${started.mtprotoPort} · SOCKS5 127.0.0.1:${started.socksPort}",
                    ),
                )
                VpnManager.onStage(ConnectStage.Dial)
                var uplinkMs = tg.validateUplink()
                if (uplinkMs == null) {
                    // Direct DC + WsPool are filtered/poisoned on this
                    // network (device log 2026-12-30). Bring up Lantern
                    // as an outer carrier (same mechanism as cross-chain)
                    // and dial the TG uplink through its SOCKS; it stays
                    // up for the whole TG session and stopEngines() stops
                    // it with the gateway.
                    val carrierPort = startLanternCarrierForTg()
                    if (carrierPort != null) {
                        dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgRuntime.tunnelSocksPort = carrierPort
                        LogBus.append("I/NARCIC-TG uplink via Lantern carrier socks=$carrierPort; revalidating")
                        uplinkMs = tg.validateUplink()
                    }
                }
                if (uplinkMs == null) {
                    LogBus.append("W/NARCIC-TG uplink not validated yet; gateway stays up, Telegram will retry")
                }
                VpnManager.onStage(ConnectStage.PingVerify)
                val ping = tg.pingDc()
                if (ping != null) {
                    container.configRepository.activeProfile()
                        ?.takeIf { it.isNarcicTg }
                        ?.let { container.configRepository.setPing(it.id, ping.toInt(), it.countryCode, persist = true) }
                }
                VpnManager.onStage(ConnectStage.Tunnel)
                VpnManager.activeSocksPort = started.socksPort
                LogBus.append(
                    "I/NARCIC-TG connected mode=${profile.mode} uplink=${profile.uplink} " +
                        "mtproto=${started.mtprotoPort} socks=${started.socksPort} ping=${ping ?: -1}ms",
                )
                Log.i(
                    TAG,
                    "NARCIC-TG connected mtproto=${started.mtprotoPort} " +
                        "socks=${started.socksPort} ping=${ping ?: -1}ms",
                )
                finishConnected()
            } catch (e: Exception) {
                LogBus.append("E/NARCIC-TG start failed: ${e.message}")
                VpnManager.onError(e.message ?: "Narcic TG failed")
                stopEverything()
            }
        }
    }

    /**
     * Start Lantern (free, no account, device-proven in Iran) as the
     * outer carrier for Narcic TG and wait for its mixed SOCKS port.
     * Returns null when no Lantern profile exists or it does not connect
     * in time; the gateway then stays on its direct/WsPool chain.
     */
    private suspend fun startLanternCarrierForTg(): Int? {
        val profile = container.configRepository.profiles.value.firstOrNull { it.isLantern }
        if (profile == null) {
            LogBus.append("W/NARCIC-TG carrier unavailable: no Lantern profile")
            return null
        }
        val plan = StartPlanner(this).plan(profile)
        if (plan !is StartPlanner.Plan.Start) {
            LogBus.append("W/NARCIC-TG carrier unavailable: Lantern plan $plan")
            return null
        }
        LogBus.append("I/NARCIC-TG starting Lantern carrier for uplink")
        val established = java.util.concurrent.atomic.AtomicInteger(-1)
        val c = LanternController(
            context = this,
            profileJson = plan.configJson,
            onEstablished = { port -> established.set(if (port > 0) port else -2) },
            onStopped = { reason ->
                LogBus.append("W/NARCIC-TG Lantern carrier stopped: $reason")
                dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgRuntime.tunnelSocksPort = null
            },
        )
        outerLantern = c
        if (!c.start()) {
            LogBus.append("W/NARCIC-TG Lantern carrier failed to start")
            outerLantern = null
            return null
        }
        val deadline = System.currentTimeMillis() + 90_000L
        while (System.currentTimeMillis() < deadline) {
            val port = established.get()
            if (port > 0) {
                LogBus.append("I/NARCIC-TG Lantern carrier up socks=$port")
                return port
            }
            if (port == -2) break
            delay(500L)
        }
        LogBus.append("W/NARCIC-TG Lantern carrier timed out")
        runCatching { c.stop() }
        if (outerLantern === c) outerLantern = null
        return null
    }

    private fun startEngineProxyOnly(configJson: String, settings: AppSettings) {
        killSwitchEnabled = false
        VpnManager.setActiveKind(kind)
        val dns = kind == VpnManager.KIND_DNS_TUNNEL || kind == VpnManager.KIND_MASTERDNS ||
            kind == VpnManager.KIND_WHITEDNS
        val mtu = if (dns) 1280 else settings.vpnMtu.coerceIn(1000, 9000)
        when (kind) {
            VpnManager.KIND_PSIPHON -> startPsiphon(configJson, null, mtu)
            VpnManager.KIND_DNS_TUNNEL -> startDnsTunnel(configJson, null, mtu, settings)
            VpnManager.KIND_MASTERDNS -> startMasterDns(configJson, null, mtu, settings)
            VpnManager.KIND_WHITEDNS -> startWhiteDns(configJson, null, mtu, settings)
            VpnManager.KIND_TOR -> startTor(settings, null, mtu)
            VpnManager.KIND_SSH -> startSsh(configJson, null, mtu, settings)
            VpnManager.KIND_NARCISSUS -> startNarcissus(configJson, null, mtu)
            VpnManager.KIND_URNW -> startUrnetworkCore(configJson, mtu, openTun = null)
            VpnManager.KIND_GEPH -> startGeph(configJson, null, mtu)
            VpnManager.KIND_LANTERN -> startLantern(configJson, null, mtu)
            VpnManager.KIND_WARP -> startWarp(configJson, null, mtu)
            VpnManager.KIND_GOLE_NARGES -> startGoleNarges(configJson, null, mtu)
            VpnManager.KIND_VEEPN -> startVeepn(configJson, null, mtu)
            VpnManager.KIND_MITM -> startMitm(configJson, null, mtu)
        }
    }

    private fun ported(json: String, port: Int): String {
        val moved = XrayJsonBuilder.withLocalPorts(json, LocalPorts.XRAY_SOCKS, port)
        return localAuth?.let { dev.valid7996.narcicgeteway.domain.config.LocalProxyAuth.secureXray(moved, it, port) } ?: moved
    }

    private fun freePairFor(preferred: Int): Int {
        val deadline = System.currentTimeMillis() + PORT_WAIT_MS
        while (true) {
            if (LocalPortPicker.isFree(preferred) && LocalPortPicker.isFree(preferred + 1)) return preferred
            if (System.currentTimeMillis() >= deadline) break
            Thread.sleep(PORT_RETRY_MS)
        }
        return LocalPortPicker.pickPair(preferred + 2).also {
            LogBus.append("W/Engine port $preferred is taken by another app; using $it")
        }
    }

    private fun startSeparatedXray(configJson: String): Boolean =
        XrayController.start(
            configJson = configJson,
            service = this,
            settings = SettingsRepository(this).settings.value,
        )

    private fun bridgeEngine(
        descriptor: ParcelFileDescriptor?,
        enginePort: Int,
        tunMtu: Int,
        onion: Boolean = false,
        unreachable: Int? = null,
    ) {
        if (enginePort <= 0) {
            VpnManager.onError(getString(R.string.crosschain_inner_failed))
            stopEverything(); return
        }
        VpnManager.onStage(ConnectStage.Front)
        val front = runCatching { StartPlanner(this).engineFront(enginePort, onion) }
            .onFailure { Log.e(TAG, "the routing front could not be built", it) }
            .getOrNull()
        val port = freePairFor(localProxyPort)
        if (front == null || !FrontCore.start(this, ported(front, port), service = this, settings = SettingsRepository(this).settings.value)) {
            VpnManager.onError(coreStartError(FrontCore.lastError))
            stopEverything(); return
        }
        if (descriptor != null) {
            if (!bridge(descriptor, port, tunMtu, pipeline = true)) return
        } else {
            advance(VpnNotifications.Stage.Engine)
        }
        if (unreachable != null) VpnManager.onStage(ConnectStage.Verify)
        if (unreachable != null && !TunnelReadiness.verify(port)) {
            VpnManager.onError(getString(unreachable))
            stopEverything(); return
        }
        VpnManager.activeSocksPort = port
        VpnManager.engineSocksPort = enginePort
        finishConnected()
    }

    private fun prepareTunnelBearRuntimeConfig(configJson: String): String {
        val tbPrepared = dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearSessionHelper.prepareSession(
            xrayConfigJson = configJson,
            protectSocket = { sock -> protect(sock) },
        )
        if (tbPrepared.relay != null) {
            runCatching { tunnelBearRelay?.close() }
            tunnelBearRelay = tbPrepared.relay
        }
        return tbPrepared.configJson
    }

    private fun prepareProtonRuntimeConfig(configJson: String, carrierPort: Int? = null): String? {
        VpnManager.onStage(ConnectStage.CoreStart)
        return try {
            val wrapper = JSONObject(configJson)
            val protonRaw = wrapper.getJSONObject("proton").toString()
            val xrayRaw = wrapper.getJSONObject("xray").toString()
            val profile = kotlinx.serialization.json.Json {
                ignoreUnknownKeys = true
                isLenient = true
            }.decodeFromString(
                dev.valid7996.narcicgeteway.domain.proton.ProtonProfile.serializer(),
                protonRaw,
            )
            runCatching { protonRelay?.close() }
            protonRelay = null
            val relay = dev.valid7996.narcicgeteway.domain.proton.ProtonStealthRelay(
                proton = profile,
                mode = dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime.settings.value.transportMode,
                socksProxyPort = carrierPort,
                carrierOnly = carrierPort != null,
                protectUdp = { sock -> protect(sock) },
                protectTcp = { sock -> protect(sock) },
            )
            protonRelay = relay
            val sentinel = "127.0.0.1:${StartPlanner.PROTON_RELAY_SENTINEL_PORT}"
            val replaced = xrayRaw.contains(sentinel)
            Log.i(TAG, "Proton relay udp=${relay.localUdpPort} carrier=${carrierPort ?: "direct"} sentinelReplaced=$replaced")
            xrayRaw.replace(sentinel, "127.0.0.1:${relay.localUdpPort}")
        } catch (e: Exception) {
            Log.e(TAG, "Proton Stealth relay startup failed", e)
            val internalErr = trRuntime(
                en = "internal error",
                fa = "خطای داخلی",
                ar = "خطأ داخلي",
                es = "error interno",
                ru = "внутренняя ошибка",
                zh = "内部错误",
            )
            VpnManager.onError(
                trRuntime(
                    en = "Failed to start Proton Stealth tunnel: ${e.message ?: internalErr}",
                    fa = "راه‌اندازی تونل Stealth Proton ناموفق بود: ${e.message ?: internalErr}",
                    ar = "فشل تشغيل نفق Stealth Proton: ${e.message ?: internalErr}",
                    es = "No se pudo iniciar el túnel Stealth de Proton: ${e.message ?: internalErr}",
                    ru = "Не удалось запустить туннель Proton Stealth: ${e.message ?: internalErr}",
                    zh = "启动 Proton Stealth 隧道失败：${e.message ?: internalErr}",
                ),
            )
            stopEverything()
            null
        }
    }

    private fun startArgoKeepaliveLoop(socksPort: Int) {
        argoKeepaliveJob?.cancel()
        argoKeepaliveJob = scope.launch {
            while (true) {
                kotlinx.coroutines.delay(10L * 60_000L)
                dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.sendKeepaliveAction?.invoke(socksPort)
            }
        }
    }

    private fun startProxyOnly(configJson: String, socksPort: Int) {
        killSwitchEnabled = false
        VpnManager.setActiveKind(kind)
        advance(VpnNotifications.Stage.Engine)
        VpnManager.onStage(ConnectStage.CoreStart)
        val effectiveConfig = prepareTunnelBearRuntimeConfig(ported(configJson, socksPort))
        if (!startSeparatedXray(effectiveConfig)) {
            VpnManager.onError(coreStartError())
            stopEverything()
            return
        }
        onXrayStarted()
        VpnManager.activeSocksPort = socksPort
        finishConnected()
    }

    private fun vpnDnsServers(value: String, ipv6: Boolean): List<String> =
        value.split(',', ' ', '\n', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() && XrayJsonBuilder.isIpLiteral(it) }
            .filter { ipv6 || !it.contains(':') }
            .distinct()

    private fun startXray(configJson: String, socksPort: Int, descriptor: ParcelFileDescriptor, tunMtu: Int) {
        // A profile that points at 127.0.0.1:40443 goes through the no-root SNI spoof engine, as in RstaNG: the engine is
        // started with the settings of the app before the core, and the profile itself is left as it is.
        val spoofTarget = SniSpoofConfig.outboundOf(configJson)
        var effectiveConfig = configJson
        if (spoofTarget != null && SniSpoofConfig.isRstaTarget(spoofTarget.first, spoofTarget.second)) {
            val appSettings = SettingsRepository(this).settings.value
            if (!RstaSpoofClient.acquire(this, appSettings)) {
                VpnManager.onError(getString(R.string.snispoof_noroot_failed))
                stopEverything()
                return
            }
            rstaHeld = true
            effectiveConfig = runCatching {
                val xrayObj = JSONObject(configJson)
                writeProxyOutbound(xrayObj, spoofTarget.first, spoofTarget.second, spoofTarget.first, appSettings.rstaSpoofFakeSni)
                xrayObj.toString()
            }.getOrDefault(configJson)
        }
        effectiveConfig = prepareTunnelBearRuntimeConfig(effectiveConfig)
        VpnManager.onStage(
            if (kind == VpnManager.KIND_PROTON) ConnectStage.Dial else ConnectStage.CoreStart,
        )
        // Separated Xray is a child process and cannot take the TUN fd;
        // TUN always goes through the hev/zeptun bridge to its SOCKS inbound.
        if (!startSeparatedXray(effectiveConfig)) {
            VpnManager.onError(coreStartError())
            stopEverything()
            return
        }
        onXrayStarted()

        if (!bridge(descriptor, socksPort, tunMtu, pipeline = true)) return
        VpnManager.activeSocksPort = socksPort
        finishConnected()
    }

    private fun onXrayStarted() {
        autoSelectSession = AutoSelect.activate()
        if (!autoSelectSession) return
        LogBus.append("I/Auto-select: started over ${AutoSelect.session.value?.memberProfiles?.size ?: 0} servers")
        watchNetworkChanges()
    }

    private fun pollAutoSelect() {
        val events = AutoSelect.poll()
        val session = AutoSelect.session.value ?: return
        val container = (application as dev.valid7996.narcicgeteway.NrgSecureApp).container
        val selectedId = session.selectedProfileId ?: return
        container.configRepository.rememberAutoSelectPick(session.profileId, selectedId)
        val name = container.configRepository.profile(selectedId)?.name ?: return
        val label = getString(R.string.auto_notif_remark, name)
        if (label != remark) {
            remark = label
            VpnManager.onConnected(remark)
        }
        events.forEach { e ->
            val from = session.memberProfiles[e.from]?.let { container.configRepository.profile(it)?.name } ?: e.from
            val to = session.memberProfiles[e.to]?.let { container.configRepository.profile(it)?.name } ?: e.to
            LogBus.append("I/Auto-select: ${e.reason} $from -> $to")
        }
    }

    private fun watchNetworkChanges() {
        if (networkWatch != null) return
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            private var current: android.net.Network? = null
            private var pending: Job? = null

            override fun onAvailable(network: android.net.Network) {
                val previous = current
                current = network

                if (previous == null || previous == network) return
                pending?.cancel()

                pending = scope.launch {
                    delay(if (isScreenAwake) NETWORK_SETTLE_MS else NETWORK_SETTLE_MS * 3)
                    LogBus.append("I/Auto-select: network changed, re-measuring every server")
                    AutoSelect.networkChanged()
                }
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(callback) }
            .onSuccess { networkWatch = callback }
            .onFailure { Log.w(TAG, "network watch unavailable", it) }
    }

    private fun stopAutoSelectSession() {
        networkWatch?.let { cb ->
            runCatching { getSystemService(android.net.ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) }
        }
        networkWatch = null
        if (autoSelectSession) AutoSelect.end()
        autoSelectSession = false
    }

    private fun startAether(configJson: String, descriptor: ParcelFileDescriptor, tunMtu: Int) {
        // With routing settings the planner sends {"aether": profile, "front": xray config}; without, the profile alone.
        val wrapper = runCatching { JSONObject(configJson) }.getOrNull()
        val profileJson = wrapper?.optJSONObject("aether")?.toString() ?: configJson
        val front = wrapper?.optString("front")?.takeIf { it.isNotBlank() }
        val profile = try {
            kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                .decodeFromString(AetherProfile.serializer(), profileJson)
        } catch (e: Exception) {
            Log.e(TAG, "aether config decode failed", e)
            VpnManager.onError(getString(R.string.config_invalid))
            stopEverything()
            return
        }
        // The routing front goes up first: it carries the exit the core dials out through, which the core
        // starts on its own only when it finds none.
        val dialPort = if (front != null) {
            VpnManager.onStage(ConnectStage.CoreStart)
            if (!startSeparatedXray(front)) {
                VpnManager.onError(coreStartError())
                stopEverything()
                return
            }
            AetherSupport.adoptExit()
            Log.i(TAG, "aether: routing front up on ${LocalPorts.XRAY_SOCKS}")
            LocalPorts.XRAY_SOCKS
        } else {
            LocalPorts.AETHER_SOCKS
        }
        val bridged = java.util.concurrent.atomic.AtomicBoolean(false)
        val controller = AetherController(
            context = this,
            profile = profile,
            socksPort = LocalPorts.AETHER_SOCKS,
            onEstablished = {
                // The tun dials the front when there is one (its rules decide what reaches the core), else the core.
                if (bridged.compareAndSet(false, true) && bridge(descriptor, dialPort, tunMtu, pipeline = front != null)) {
                    VpnManager.activeSocksPort = dialPort
                    finishConnected()
                }
            },
            onStopped = { reason ->
                onTunnelFailed(reason)
            },
        )
        aether = controller
        if (!controller.start()) stopEverything()
    }

    private fun startPsiphon(configJson: String, descriptor: ParcelFileDescriptor?, tunMtu: Int) {
        val socksPort = java.util.concurrent.atomic.AtomicInteger(0)
        val bridged = java.util.concurrent.atomic.AtomicBoolean(false)
        val controller = PsiphonController(
            service = this,
            configJson = configJson,
            onSocksPort = { port -> socksPort.set(port) },
            onEstablished = {
                if (bridged.compareAndSet(false, true)) bridgeEngine(descriptor, socksPort.get(), tunMtu)
            },
            onStopped = { reason ->
                onTunnelFailed(reason)
            },
        )
        psiphon = controller
        if (!controller.start()) stopEverything()
    }

    private fun startNarcissus(configJson: String, descriptor: ParcelFileDescriptor?, tunMtu: Int) {
        val bridged = java.util.concurrent.atomic.AtomicBoolean(false)
        val controller = NarcissusController(
            context = this,
            profileJson = configJson,
            onEstablished = { port ->
                if (bridged.compareAndSet(false, true)) {
                    bridgeEngine(descriptor, port, tunMtu)
                }
            },
            onStopped = { reason ->
                onTunnelFailed(reason)
            },
        )
        narcissus = controller
        if (!controller.start()) stopEverything()
    }

    private fun startGeph(configJson: String, descriptor: ParcelFileDescriptor?, tunMtu: Int) {
        val bridged = java.util.concurrent.atomic.AtomicBoolean(false)
        val controller = GephController(
            context = this,
            profileJson = configJson,
            onEstablished = { port ->
                if (bridged.compareAndSet(false, true)) {
                    bridgeEngine(descriptor, port, tunMtu)
                }
            },
            onStopped = { reason ->
                onTunnelFailed(reason)
            },
        )
        geph = controller
        if (!controller.start()) stopEverything()
    }

    private fun startLantern(configJson: String, descriptor: ParcelFileDescriptor?, tunMtu: Int) {
        val bridged = java.util.concurrent.atomic.AtomicBoolean(false)
        val controller = LanternController(
            context = this,
            profileJson = configJson,
            onEstablished = { port ->
                if (bridged.compareAndSet(false, true)) {
                    bridgeEngine(descriptor, port, tunMtu)
                }
            },
            onStopped = { reason ->
                onTunnelFailed(reason)
            },
        )
        lantern = controller
        if (!controller.start()) stopEverything()
    }

    private fun startWarp(configJson: String, descriptor: ParcelFileDescriptor?, tunMtu: Int) {
        val bridged = java.util.concurrent.atomic.AtomicBoolean(false)
        val controller = WarpController(
            service = this,
            profileJson = configJson,
            onEstablished = { port ->
                if (bridged.compareAndSet(false, true)) {
                    bridgeEngine(descriptor, port, tunMtu)
                }
            },
            onStopped = { reason ->
                onTunnelFailed(reason)
            },
        )
        warp = controller
        if (!controller.start()) stopEverything()
    }

    private fun startGoleNarges(configJson: String, descriptor: ParcelFileDescriptor?, tunMtu: Int) {
        val bridged = java.util.concurrent.atomic.AtomicBoolean(false)
        val controller = GoleNargesController(
            context = this,
            profileJson = configJson,
            onEstablished = { port ->
                if (bridged.compareAndSet(false, true)) {
                    bridgeEngine(descriptor, port, tunMtu)
                }
            },
            onStopped = { reason ->
                onTunnelFailed(reason)
            },
        )
        goleNarges = controller
        if (!controller.start()) stopEverything()
    }

    /**
     * Direct TUN -> engine SOCKS bridge with no Xray routing front, the
     * x-vpn path: the engine SOCKS owns virtual DNS (fake IPs), so names
     * are dialled by domain at the exit and no sniffing/DNS module sits
     * between the TUN and the proxy. Build #155 proved the Xray front
     * starved VeePN to zero traffic while its probes were alive.
     */
    private fun bridgeDirect(descriptor: ParcelFileDescriptor?, port: Int, tunMtu: Int) {
        if (port <= 0) {
            VpnManager.onError(getString(R.string.crosschain_inner_failed))
            stopEverything(); return
        }
        if (descriptor != null) {
            if (!bridge(descriptor, port, tunMtu, pipeline = true)) return
        } else {
            advance(VpnNotifications.Stage.Engine)
            VpnManager.onStage(ConnectStage.Tunnel)
        }
        VpnManager.activeSocksPort = port
        VpnManager.engineSocksPort = port
        finishConnected()
    }

    private fun startVeepn(configJson: String, descriptor: ParcelFileDescriptor?, tunMtu: Int) {
        val bridged = java.util.concurrent.atomic.AtomicBoolean(false)
        val controller = VeepnController(
            context = this,
            profileJson = configJson,
            onEstablished = { port ->
                if (bridged.compareAndSet(false, true)) {
                    bridgeDirect(descriptor, port, tunMtu)
                }
            },
            onStopped = { reason ->
                onTunnelFailed(reason)
            },
        )
        veepn = controller
        if (!controller.start()) stopEverything()
    }

    private fun startMitm(configJson: String, descriptor: ParcelFileDescriptor?, tunMtu: Int) {
        val bridged = java.util.concurrent.atomic.AtomicBoolean(false)
        val controller = MitmController(
            context = this,
            profileJson = configJson,
            onEstablished = { port ->
                if (bridged.compareAndSet(false, true)) {
                    bridgeDirect(descriptor, port, tunMtu)
                }
            },
            onStopped = { reason ->
                onTunnelFailed(reason)
            },
        )
        mitm = controller
        if (!controller.start()) stopEverything()
    }

    private fun buildTunDescriptor(
        configJson: String,
        settings: AppSettings,
        kind: String,
        tunMtu: Int,
        bypassLan: Boolean,
        spoofBypassIp: String? = null,
    ): ParcelFileDescriptor? {
        val iface = settings.vpnInterfaceAddress
        return try {
            Builder().apply {
                setSession(remark.ifBlank { "Narcic Getway" })
                setMtu(tunMtu)

                addAddress(iface.ipv4Router, 30)
                if (settings.enableIpv6) addAddress(iface.ipv6Router, 126)
                addLanAwareRoutes(bypassLan, settings.enableIpv6, excludeIp = spoofBypassIp)
                applyAppRules(settings)

                if (kind == VpnManager.KIND_XRAY) {
                    val vpnDns = if (settings.localDnsEnabled) emptyList()
                    else vpnDnsServers(settings.vpnDns, settings.enableIpv6)
                    if (vpnDns.isNotEmpty()) vpnDns.forEach { runCatching { addDnsServer(it) } }
                    else addDnsServersFrom(configJson)
                } else {
                    val primary = if (settings.remoteDnsMode == "custom") {
                        settings.remoteDnsPrimary.ifBlank { "8.8.8.8" }
                    } else "8.8.8.8"
                    val fallback = if (settings.remoteDnsMode == "custom") {
                        settings.remoteDnsFallback.ifBlank { "1.1.1.1" }
                    } else "1.1.1.1"
                    runCatching { addDnsServer(primary) }
                    runCatching { addDnsServer(fallback) }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) setMetered(false)
            }.establish()
        } catch (e: Exception) {
            Log.e(TAG, "establish failed", e)
            null
        }
    }

    private fun startUrnetworkBeforeTun(configJson: String, settings: AppSettings) {
        val tunMtu = settings.vpnMtu.coerceIn(1000, 9000)
        val bypassLan = shouldBypassLan(settings, configJson, VpnManager.KIND_URNW)
        VpnManager.setActiveKind(VpnManager.KIND_URNW)
        advance(VpnNotifications.Stage.Engine)
        VpnManager.onStage(ConnectStage.CoreStart)
        startUrnetworkCore(configJson, tunMtu) {
            if (userStop) null
            else buildTunDescriptor(configJson, settings, VpnManager.KIND_URNW, tunMtu, bypassLan)
        }
    }

    private fun startUrnetworkCore(
        configJson: String,
        tunMtu: Int,
        openTun: (() -> ParcelFileDescriptor?)?,
    ) {
        val bridged = java.util.concurrent.atomic.AtomicBoolean(false)
        val controller = UrnetworkController(
            context = this,
            profileJson = configJson,
            onEstablished = { port ->
                if (!bridged.compareAndSet(false, true)) return@UrnetworkController
                if (userStop) return@UrnetworkController
                val descriptor = if (openTun == null) {
                    null
                } else {
                    openTun().also {
                        if (it == null) {
                            if (!userStop) VpnManager.onError(getString(R.string.engine_no_interface))
                            stopEverything()
                            return@UrnetworkController
                        }
                        tun = it
                        advance(VpnNotifications.Stage.Interface)
                        VpnManager.onStage(ConnectStage.Interface)
                    }
                }
                bridgeEngine(descriptor, port, tunMtu)
            },
            onStopped = { reason ->
                onTunnelFailed(reason)
            },
        )
        urnetwork = controller
        if (!controller.start()) stopEverything()
    }

    private fun bridge(
        descriptor: ParcelFileDescriptor,
        socksPort: Int,
        tunMtu: Int,
        udpOverTcp: Boolean = false,
        pipeline: Boolean = false,
    ): Boolean {
        advance(VpnNotifications.Stage.Engine)
        VpnManager.onStage(ConnectStage.Tunnel)

        val startHev = {
            HevTunCore.start(
                context = this,
                tun = descriptor,
                socksPort = socksPort,
                mtu = tunMtu,
                ipv4 = hevIpv4,
                ipv6 = hevIpv6,
                preferIpv6 = hevIpv6 != null,
                socksUser = localAuth?.user,
                socksPass = localAuth?.pass,
                pipeline = pipeline,
                logLevel = hevLogLevel,
                rwTimeout = hevRwTimeout,
            )
        }
        var onZepTun = false
        val ok = if (useZepTun) {
            onZepTun = ZepTunCore.start(
                service = this,
                tun = descriptor,
                socksPort = socksPort,
                mtu = tunMtu,
                ipv4 = hevIpv4,
                ipv6 = hevIpv6,
                socksUser = localAuth?.user,
                socksPass = localAuth?.pass,
                pipeline = pipeline,
                logLevel = hevLogLevel,
                rwTimeout = hevRwTimeout,
            )
            if (onZepTun) {
                LogBus.append("I/tun zeptun ${ZepTunCore.version} carrying the tunnel")
                true
            } else {
                Log.w(TAG, "zeptun did not start; falling back to hev")
                LogBus.append("W/tun zeptun did not start, falling back to hev")
                startHev()
            }
        } else {
            startHev()
        }

        if (ok && onZepTun) {
            scope.launch {
                kotlinx.coroutines.delay(ZEPTUN_PROOF_MS)
                if (!ZepTunCore.carryingTraffic()) {
                    LogBus.append("W/tun zeptun carried nothing (${ZepTunCore.stats()}), switching to hev")
                    Log.w(TAG, "zeptun carried nothing (${ZepTunCore.stats()}); switching to hev")
                    ZepTunCore.stop()
                    if (!startHev()) {
                        VpnManager.onError(getString(R.string.engine_failed_tunnel))
                        stopEverything()
                    }
                }
            }
        }

        if (ok && udpOverTcp) VpnManager.activeSocksPort = socksPort
        if (!ok) {
            VpnManager.onError(getString(R.string.engine_failed_tunnel))
            stopEverything()
        } else {
            advance(VpnNotifications.Stage.Tunnel)
        }
        return ok
    }

    private fun advance(next: VpnNotifications.Stage) {
        if (connected) return
        stage = next
        runCatching { notify(connectingNotification()) }
        NrgWidgetProvider.refresh(this, force = true)
    }

    private fun connectingNotification(): android.app.Notification =
        notifications.build(
            server = remark,
            phase = VpnNotifications.Phase.Connecting(stage),
            protocolLabel = protocolLabel(),
            livePromotion = livePromotion,
        )

    private fun protocolLabel(): String = when (kind) {
        VpnManager.KIND_PSIPHON -> "Psiphon"
        VpnManager.KIND_AETHER -> "Aether"
        VpnManager.KIND_DNS_TUNNEL -> "DNS"
        VpnManager.KIND_MASTERDNS -> "MasterDNS"
        VpnManager.KIND_WHITEDNS -> "WhiteDNS"
        VpnManager.KIND_MHRV -> "MHRV Relay"
        VpnManager.KIND_TOR -> "Tor"
        VpnManager.KIND_SSH -> "SSH"
        VpnManager.KIND_OPENCONNECT -> "OpenConnect"
        VpnManager.KIND_SSTP -> "MS-SSTP"
        VpnManager.KIND_SOFTETHER -> "SoftEther"
        VpnManager.KIND_NARCISSUS -> "Firefox VPN"
        VpnManager.KIND_URNW -> "URnetwork"
        VpnManager.KIND_GEPH -> "Geph"
        VpnManager.KIND_LANTERN -> "Lantern"
        VpnManager.KIND_NARCIC_TG -> "Narcic TG"
        VpnManager.KIND_WARP -> "Cloudflare WARP"
        VpnManager.KIND_GOLE_NARGES -> "Daffodil"
        VpnManager.KIND_VEEPN -> "VeePN"
        VpnManager.KIND_MITM -> "MITM"
        VpnManager.KIND_SINGBOX -> "sing-box"
        VpnManager.KIND_IKEV2 -> "IKEv2"
        VpnManager.KIND_SNISPOOF -> "Xray · SNI"
        VpnManager.KIND_PROTON -> "Proton VPN"
        VpnManager.KIND_ARGO -> "Argo VPN"

        VpnManager.KIND_CROSS_CHAIN ->
            "${engineLabel(crossInnerKind)} → ${engineLabel(crossOuterKind)}"
        else -> if (proxyOnly) "Xray · Proxy" else "Xray"
    }

    private fun engineLabel(k: String?): String = when (k) {
        VpnManager.KIND_PSIPHON -> "Psiphon"
        VpnManager.KIND_DNS_TUNNEL -> "DNS"
        VpnManager.KIND_MASTERDNS -> "MasterDNS"
        VpnManager.KIND_WHITEDNS -> "WhiteDNS"
        VpnManager.KIND_MHRV -> "MHRV Relay"
        VpnManager.KIND_TOR -> "Tor"
        VpnManager.KIND_SSH -> "SSH"
        VpnManager.KIND_NARCISSUS -> "Firefox VPN"
        VpnManager.KIND_URNW -> "URnetwork"
        VpnManager.KIND_GEPH -> "Geph"
        VpnManager.KIND_LANTERN -> "Lantern"
        VpnManager.KIND_NARCIC_TG -> "Narcic TG"
        VpnManager.KIND_WARP -> "Cloudflare WARP"
        VpnManager.KIND_GOLE_NARGES -> "Daffodil"
        VpnManager.KIND_VEEPN -> "VeePN"
        VpnManager.KIND_MITM -> "MITM"
        VpnManager.KIND_SOFTETHER -> "SoftEther"
        VpnManager.KIND_PROTON -> "Proton VPN"
        VpnManager.KIND_ARGO -> "Argo VPN"
        else -> "Xray"
    }

    private fun finishConnected() {
        connected = true
        stage = VpnNotifications.Stage.Connected
        connectWhen = System.currentTimeMillis()
        VpnManager.onConnected(remark)
        notify(connectedNotification(0, 0, 0, 0))
        NrgWidgetProvider.refresh(this, force = true)
        registerScreenReceiver()
        startStatsLoop()
    }

    private fun connectedNotification(
        downBps: Long,
        upBps: Long,
        totalDown: Long,
        totalUp: Long,
    ): android.app.Notification = notifications.build(
        server = remark,
        phase = VpnNotifications.Phase.Connected,
        protocolLabel = protocolLabel(),
        downBps = downBps,
        upBps = upBps,
        totalDown = totalDown,
        totalUp = totalUp,
        connectedAt = connectWhen,
        showSpeed = showSpeed,
        livePromotion = livePromotion,
        chip = notifChip,
        autoBadge = autoBadge(),
    )

    /**
     * The notification's auto badge: the exit flag with the auto label, shown only while an
     * auto-select profile is active. The flag follows the member the auto engine has picked.
     */
    private fun autoBadge(): String? {
        val container = (application as dev.valid7996.narcicgeteway.NrgSecureApp).container
        val profile = container.configRepository.activeProfile() ?: return null
        if (!profile.isAutoSelect) return null
        val selectedId = dev.valid7996.narcicgeteway.core.AutoSelect.session.value?.selectedProfileId
        val code = selectedId?.let { container.configRepository.profile(it)?.countryCode }
        val flag = notifications.flagEmojiOf(code)
        return listOf(flag, getString(R.string.notif_auto)).filter { it.isNotBlank() }
            .joinToString(" ")
            .takeIf { it.isNotBlank() }
    }

    private var lastUidRx = -1L
    private var lastUidTx = -1L

    private fun uidTrafficDelta(): Pair<Long, Long> {
        val uid = android.os.Process.myUid()
        val rx = android.net.TrafficStats.getUidRxBytes(uid)
        val tx = android.net.TrafficStats.getUidTxBytes(uid)
        val unsupported = android.net.TrafficStats.UNSUPPORTED.toLong()
        if (rx == unsupported || tx == unsupported) return 0L to 0L
        val delta = if (lastUidRx < 0) {
            0L to 0L
        } else {
            (rx - lastUidRx).coerceAtLeast(0) to (tx - lastUidTx).coerceAtLeast(0)
        }
        lastUidRx = rx
        lastUidTx = tx
        return delta
    }

    private val powerManager by lazy { getSystemService(POWER_SERVICE) as android.os.PowerManager }
    @Volatile private var isScreenAwake = true
    private var screenReceiver: android.content.BroadcastReceiver? = null
    private val statsWake = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    private fun registerScreenReceiver() {
        if (screenReceiver != null) return
        isScreenAwake = runCatching { powerManager.isInteractive }.getOrDefault(true)
        dev.valid7996.narcicgeteway.domain.power.PowerPolicy.setScreenAwake(isScreenAwake)
        val powerSaveNow = runCatching { powerManager.isPowerSaveMode }.getOrDefault(false)
        dev.valid7996.narcicgeteway.domain.power.PowerPolicy.setPowerSaveMode(powerSaveNow)
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
                when (intent?.action) {
                    android.content.Intent.ACTION_SCREEN_ON,
                    android.content.Intent.ACTION_USER_PRESENT -> {
                        isScreenAwake = true
                        dev.valid7996.narcicgeteway.domain.power.PowerPolicy.setScreenAwake(true)
                        singBox?.setAwake(true)
                        statsWake.trySend(Unit)
                    }
                    android.content.Intent.ACTION_SCREEN_OFF -> {
                        isScreenAwake = false
                        dev.valid7996.narcicgeteway.domain.power.PowerPolicy.setScreenAwake(false)
                        singBox?.setAwake(false)
                    }
                    android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                        val ps = runCatching { powerManager.isPowerSaveMode }.getOrDefault(false)
                        dev.valid7996.narcicgeteway.domain.power.PowerPolicy.setPowerSaveMode(ps)
                        statsWake.trySend(Unit)
                    }
                }
            }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_SCREEN_ON)
            addAction(android.content.Intent.ACTION_SCREEN_OFF)
            addAction(android.content.Intent.ACTION_USER_PRESENT)
            addAction(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(
                this, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }.onSuccess { screenReceiver = receiver }
    }

    private fun unregisterScreenReceiver() {
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenReceiver = null
    }

    private fun startStatsLoop() {
        statsJob?.cancel()
        // The uid counters of an earlier session would show as one huge first tick.
        lastUidRx = -1L
        lastUidTx = -1L
        statsJob = scope.launch {
            val startedAt = android.os.SystemClock.elapsedRealtime()
            var lastSampleAt = startedAt
            var elapsed: Int
            var totalDown = 0L
            var totalUp = 0L

            var waitMs = dev.valid7996.narcicgeteway.domain.power.PowerPolicy.cadence(
                screenOn = isScreenAwake,
                appInForeground = dev.valid7996.narcicgeteway.domain.power.PowerPolicy.appInForeground.value,
                showSpeedNotification = showSpeed || NrgWidgetProvider.hasAnyWidgets(this@NrgVpnService),
                powerSaveMode = dev.valid7996.narcicgeteway.domain.power.PowerPolicy.powerSaveMode.value,
            ).tickMs
            var lastPollSec = 0
            var lastNotifySec = 0
            var wasAwake = true
            var shownKey: String? = null
            var engineDeadSince = -1L
            val wakeJob = launch {
                kotlinx.coroutines.flow.combine(
                    dev.valid7996.narcicgeteway.domain.power.PowerPolicy.appInForeground,
                    dev.valid7996.narcicgeteway.domain.power.PowerPolicy.powerSaveMode,
                ) { fg, ps -> fg to ps }.drop(1).collect { (fg, _) ->
                    if (fg) statsWake.trySend(Unit)
                }
            }
            try {
                while (isActive) {
                    kotlinx.coroutines.withTimeoutOrNull(waitMs) { statsWake.receive() }
                    val running = when (kind) {
                        VpnManager.KIND_PSIPHON -> psiphon?.isRunning == true
                        VpnManager.KIND_DNS_TUNNEL -> dnsTunnel?.isRunning == true
                        VpnManager.KIND_MASTERDNS -> masterDns?.isRunning == true
                        VpnManager.KIND_WHITEDNS -> whiteDns?.isRunning == true
                        VpnManager.KIND_MHRV -> mhrv?.isRunning == true
                        VpnManager.KIND_TOR -> tor?.isRunning == true
                        VpnManager.KIND_SSH -> ssh?.isRunning == true
                        VpnManager.KIND_OPENCONNECT -> openConnect?.isRunning == true
                        VpnManager.KIND_SSTP -> sstp?.isRunning == true
                        VpnManager.KIND_SOFTETHER -> softEther?.isRunning == true
                        VpnManager.KIND_SINGBOX -> singBox?.isRunning == true
                        // Aether had no branch here and fell through to Xray's: with the exit proxy down (or a command
                        // that dials out on its own) Xray never runs, so the tunnel was torn down at the first tick.
                        VpnManager.KIND_AETHER -> aether?.isRunning == true
                        VpnManager.KIND_NARCISSUS -> narcissus?.isRunning == true
                        VpnManager.KIND_URNW -> urnetwork?.isRunning == true
                        VpnManager.KIND_GEPH -> geph?.isRunning == true
                        VpnManager.KIND_LANTERN -> lantern?.isRunning == true
                        VpnManager.KIND_WARP -> warp?.isRunning == true
                        VpnManager.KIND_GOLE_NARGES -> goleNarges?.isRunning == true
                        VpnManager.KIND_VEEPN -> veepn?.isRunning == true
                        VpnManager.KIND_MITM -> mitm?.isRunning == true
                        // Narcic TG had no branch here and fell through to Xray's:
                        // Xray never runs for the TG gateway, so ~25s after the
                        // ports bound the watchdog declared narcic_tg dead and
                        // cancelled the FGS (device log 2026-12-30).
                        VpnManager.KIND_NARCIC_TG ->
                            dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTg.state().running

                        VpnManager.KIND_CROSS_CHAIN ->
                            engineAlive(crossInnerKind, outer = false) && engineAlive(crossOuterKind, outer = true)
                        else -> XrayController.isRunning
                    }
                    if (!running) {
                        // A single stray reading must not tear a working tunnel down: the core probe
                        // can briefly report not-running. Declare the engine lost only when it stays
                        // gone, and log once what the core had last said, for diagnoses.
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (engineDeadSince < 0) {
                            engineDeadSince = now
                            val coreError = XrayController.lastError ?: FrontCore.lastError
                            LogBus.append("W/engine $kind did not answer the alive check; confirming" +
                                (coreError?.let { " (core said: $it)" } ?: ""))
                            Log.w(TAG, "engine $kind not running; last core error: ${coreError ?: "none"}")
                        }
                        if (now - engineDeadSince >= ENGINE_LOST_AFTER_MS) {
                            LogBus.append("E/engine $kind stayed down; stopping the tunnel")
                            onTunnelFailed(null)
                            break
                        }
                        continue
                    }
                    engineDeadSince = -1L
                    val activeProfile = container.configRepository.activeProfile()
                    val exp = activeProfile?.expiresAt
                    if (activeProfile?.isLocked == true && exp != null && System.currentTimeMillis() >= exp) {
                        Log.i(TAG, "Active locked profile has expired; disconnecting VPN immediately")
                        userStop = true
                        stopEverything()
                        VpnManager.onError(getString(R.string.zsx_expired))
                        break
                    }
                    val now = android.os.SystemClock.elapsedRealtime()
                    elapsed = ((now - startedAt) / 1000).toInt()
                    val awake = isScreenAwake
                    val foreground = dev.valid7996.narcicgeteway.domain.power.PowerPolicy.appInForeground.value
                    val powerSave = dev.valid7996.narcicgeteway.domain.power.PowerPolicy.powerSaveMode.value
                    val hasWidgets = NrgWidgetProvider.hasAnyWidgets(this@NrgVpnService)
                    val cadence = dev.valid7996.narcicgeteway.domain.power.PowerPolicy.cadence(
                        screenOn = awake,
                        appInForeground = foreground,
                        showSpeedNotification = showSpeed || hasWidgets,
                        powerSaveMode = powerSave,
                    )
                    waitMs = cadence.tickMs

                    // Skip JNI stats, StatusMessage parsing, notifications, and widgets while screen is off.
                    if (!awake) {
                        wasAwake = false
                        continue
                    }

                    val woke = !wasAwake
                    wasAwake = true
                    val pollEvery = cadence.autoPollSeconds
                    if (autoSelectSession && (woke || elapsed - lastPollSec >= pollEvery)) {
                        lastPollSec = elapsed
                        pollAutoSelect()
                    }

                    val spanMs = (now - lastSampleAt).coerceAtLeast(1L)
                    lastSampleAt = now
                    val (down, up) = if (FrontCore.isRunning) FrontCore.readTrafficDelta() else when (kind) {
                        VpnManager.KIND_XRAY, VpnManager.KIND_SNISPOOF, VpnManager.KIND_PROTON, VpnManager.KIND_ARGO -> XrayController.readTrafficDelta()

                        // The core and its carriers are processes of this app, so their sockets are the tunnel's own traffic.
                        VpnManager.KIND_PSIPHON, VpnManager.KIND_AETHER, VpnManager.KIND_NARCISSUS, VpnManager.KIND_URNW, VpnManager.KIND_GEPH, VpnManager.KIND_LANTERN, VpnManager.KIND_WARP, VpnManager.KIND_GOLE_NARGES, VpnManager.KIND_VEEPN, VpnManager.KIND_MITM, VpnManager.KIND_NARCIC_TG -> uidTrafficDelta()
                        VpnManager.KIND_OPENCONNECT -> { openConnect?.pokeStats(); openConnect?.trafficDelta() ?: (0L to 0L) }
                        VpnManager.KIND_SSTP -> sstp?.trafficDelta() ?: (0L to 0L)
                        VpnManager.KIND_SOFTETHER -> softEther?.trafficDelta() ?: (0L to 0L)
                        VpnManager.KIND_MHRV -> socksShim?.readDelta() ?: (0L to 0L)

                        VpnManager.KIND_SINGBOX -> singBox?.let { engine ->
                            val down = (engine.downlinkTotal - singBoxLastDown).coerceAtLeast(0)
                            val up = (engine.uplinkTotal - singBoxLastUp).coerceAtLeast(0)
                            singBoxLastDown = engine.downlinkTotal
                            singBoxLastUp = engine.uplinkTotal
                            down to up
                        } ?: (0L to 0L)

                        else -> when (crossInnerKind) {
                            VpnManager.KIND_PSIPHON -> uidTrafficDelta()
                            VpnManager.KIND_DNS_TUNNEL, VpnManager.KIND_MASTERDNS, VpnManager.KIND_WHITEDNS,
                            VpnManager.KIND_TOR, VpnManager.KIND_SSH ->
                                socksShim?.readDelta() ?: (0L to 0L)
                            else -> XrayController.readTrafficDelta()
                        }
                    }
                    totalDown += down
                    totalUp += up

                    val downBps = down * 1000L / spanMs
                    val upBps = up * 1000L / spanMs
                    VpnManager.onMetrics(elapsed, downBps, upBps, totalDown, totalUp)
                    lastDownBps = downBps
                    lastUpBps = upBps
                    lastTotalDown = totalDown
                    lastTotalUp = totalUp

                    if (woke || (cadence.notifySeconds > 0 && elapsed - lastNotifySec >= cadence.notifySeconds)) {
                        lastNotifySec = elapsed
                        if (showSpeed) {
                            val key = notificationKey(downBps, upBps, totalDown, totalUp, elapsed)
                            if (woke || key != shownKey) {
                                shownKey = key
                                notify(connectedNotification(downBps, upBps, totalDown, totalUp))
                            }
                        }
                        if (hasWidgets) {
                            NrgWidgetProvider.refresh(this@NrgVpnService)
                        }
                    }
                }
            } finally {
                wakeJob.cancel()
            }
        }
    }

    private fun notify(notification: android.app.Notification) {
        getSystemService(NotificationManager::class.java)?.notify(VpnNotifications.NOTIFICATION_ID, notification)
    }

    private fun notificationKey(downBps: Long, upBps: Long, totalDown: Long, totalUp: Long, elapsed: Int): String =
        listOf(
            dev.valid7996.narcicgeteway.ui.format.formatRate(downBps), dev.valid7996.narcicgeteway.ui.format.formatRate(upBps),
            dev.valid7996.narcicgeteway.ui.format.formatBytes(totalDown), dev.valid7996.narcicgeteway.ui.format.formatBytes(totalUp),
            remark, engineName, elapsed / 60,
        ).joinToString("|")

    private fun VpnService.Builder.applyAppRules(settings: AppSettings, selfInTunnel: Boolean = false) {
        val self = packageName
        if (!settings.perAppProxyEnabled || settings.perAppPackages.isEmpty()) {
            if (!selfInTunnel) runCatching { addDisallowedApplication(self) }
            return
        }
        if (settings.perAppBypassMode) {
            (settings.perAppPackages + self).forEach { pkg ->
                runCatching { addDisallowedApplication(pkg) }
            }
        } else {
            settings.perAppPackages.forEach { pkg ->
                if (pkg == self && !selfInTunnel) return@forEach
                runCatching { addAllowedApplication(pkg) }
            }
            if (selfInTunnel && self !in settings.perAppPackages) {
                runCatching { addAllowedApplication(self) }
            }
        }
    }

    private fun sniSpoofEdgeIp(configJson: String): String? = sniSpoofEdgeIpOrNull(configJson).also {
        if (it == null) Log.w(TAG, "SNI-spoof: could not resolve the edge IP; it will NOT be excluded")
        else Log.i(TAG, "SNI-spoof edge resolved to $it")
    }

    private fun sniSpoofEdgeIpOrNull(configJson: String): String? = runCatching {
        val wrapper = JSONObject(configJson)
        val sni = wrapper.optJSONObject("sni")
        val clean = sni?.optString("cleanIp").orEmpty().trim().ifBlank {
            dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.defaultConnectIp
        }
        if (!clean.startsWith("127.") && clean != "localhost" && clean != "sni-spoof") {
            return java.net.InetAddress.getByName(clean).hostAddress
        }
        val xray = wrapper.optJSONObject("xray") ?: wrapper
        val host = readProxyOutbound(xray)?.first ?: return null
        if (!host.startsWith("127.") && host != "localhost" && host != "sni-spoof") {
            java.net.InetAddress.getByName(host).hostAddress
        } else {
            java.net.InetAddress.getByName(dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.defaultConnectIp).hostAddress
        }
    }.getOrNull()

    private fun VpnService.Builder.addLanAwareRoutes(
        bypassLan: Boolean,
        ipv6: Boolean,
        excludeIp: String? = null,
    ) {
        if (excludeIp != null && Build.VERSION.SDK_INT >= 33) {
            val excluded = runCatching {
                excludeRoute(android.net.IpPrefix(java.net.InetAddress.getByName(excludeIp), 32))
                true
            }.getOrDefault(false)
            if (excluded) {
                Log.i(TAG, "excludeRoute: SNI-spoof edge $excludeIp kept off the tunnel")
                if (bypassLan) {
                    LAN_BYPASS_ROUTES.forEach { cidr ->
                        val slash = cidr.indexOf('/')
                        runCatching { addRoute(cidr.substring(0, slash), cidr.substring(slash + 1).toInt()) }
                    }
                } else {
                    addRoute("0.0.0.0", 0)
                }
                if (ipv6) runCatching { addRoute("::", 0) }
                return
            }
        }

        if (!bypassLan && excludeIp != null) {
            val split = RouteSplit.defaultExcluding(excludeIp)
            if (split.isNotEmpty()) {
                Log.i(TAG, "routing around SNI-spoof edge $excludeIp (${split.size} routes)")
                split.forEach { (addr, prefix) -> runCatching { addRoute(addr, prefix) } }
                if (ipv6) runCatching { addRoute("::", 0) }
                return
            }
        }
        if (bypassLan) {
            LAN_BYPASS_ROUTES.forEach { cidr ->
                val slash = cidr.indexOf('/')
                runCatching { addRoute(cidr.substring(0, slash), cidr.substring(slash + 1).toInt()) }
            }
        } else {
            addRoute("0.0.0.0", 0)
        }
        if (!ipv6) return
        if (bypassLan) {
            addRoute("2000::", 3)
            addRoute("fc00::", 18)
        } else {
            addRoute("::", 0)
        }
    }

    private fun shouldBypassLan(settings: AppSettings, configJson: String, kind: String): Boolean =
        when (settings.vpnBypassLan) {
            VpnBypassLan.Bypass -> true
            VpnBypassLan.NotBypass -> false
            VpnBypassLan.FollowConfig ->
                if (kind == VpnManager.KIND_XRAY || kind == VpnManager.KIND_SNISPOOF || kind == VpnManager.KIND_PROTON || kind == VpnManager.KIND_ARGO) {
                    configRoutesPrivateDirect(configJson)
                } else {
                    RoutingMigration.effectiveRulesets(settings).any { rule ->
                        rule.enabled && rule.outboundTag == RulesetItem.OUTBOUND_DIRECT &&
                            (rule.domain.any(::isPrivateMatcher) || rule.ip.any(::isPrivateMatcher))
                    }
                }
        }

    private fun configRoutesPrivateDirect(configJson: String): Boolean = runCatching {
        val root = JSONObject(configJson)

        val xray = root.optJSONObject("xray") ?: root
        val rules = xray.optJSONObject("routing")?.optJSONArray("rules") ?: return false
        for (i in 0 until rules.length()) {
            val rule = rules.optJSONObject(i) ?: continue
            if (rule.optString("outboundTag") != "direct") continue
            for (key in arrayOf("domain", "ip")) {
                val arr = rule.optJSONArray(key) ?: continue
                for (j in 0 until arr.length()) {
                    if (isPrivateMatcher(arr.optString(j))) return true
                }
            }
        }
        false
    }.getOrDefault(false)

    private fun isPrivateMatcher(entry: String): Boolean =
        entry == "geoip:private" || entry == "geosite:private" ||
            entry == "192.168.0.0/16" || entry == "10.0.0.0/8" || entry == "172.16.0.0/12"

    private fun VpnService.Builder.addDnsServersFrom(configJson: String) {
        var added = false
        runCatching {
            val dns = JSONObject(configJson).optJSONObject("dns") ?: return@runCatching
            val servers = dns.optJSONArray("servers") ?: return@runCatching
            for (i in 0 until servers.length()) {
                val entry = servers.opt(i)
                val addr = when (entry) {
                    is String -> entry
                    is JSONObject -> entry.optString("address").ifBlank { null }
                    else -> null
                }
                if (addr != null && !addr.startsWith("http")) {
                    runCatching { addDnsServer(addr); added = true }
                }
            }
        }
        if (!added) {
            runCatching { addDnsServer("1.1.1.1") }
            runCatching { addDnsServer("8.8.8.8") }
        }
    }

    private fun stopEngines() {
        statsJob?.cancel()
        stopAutoSelectSession()
        psiphon?.stop(); psiphon = null
        aether?.stop(); aether = null
        AetherSupport.releaseExit()
        dnsTunnel?.stop(); dnsTunnel = null
        masterDns?.stop(); masterDns = null
        whiteDns?.stop(); whiteDns = null
        tor?.stop(); tor = null
        ssh?.stop(); ssh = null
        if (rstaHeld) { RstaSpoofClient.release(this); rstaHeld = false } else RstaSpoofClient.stop(this)
        openConnect?.stop(); openConnect = null
        sstp?.stop(); sstp = null
        softEther?.stop(); softEther = null
        narcissus?.stop(); narcissus = null
        urnetwork?.stop(); urnetwork = null
        geph?.stop(); geph = null
        lantern?.stop(); lantern = null
        dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTg.stop()
        dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgRuntime.tunnelSocksPort = null
        warp?.stop(); warp = null
        goleNarges?.stop(); goleNarges = null
        veepn?.stop(); veepn = null
        mitm?.stop(); mitm = null
        runCatching { tunnelBearRelay?.close() }; tunnelBearRelay = null
        runCatching { protonRelay?.close() }; protonRelay = null
        argoKeepaliveJob?.cancel(); argoKeepaliveJob = null
        dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.setActiveSession(null)
        singBox?.stop(); singBox = null
        socksShim?.stop(); socksShim = null
        outerPsiphon?.stop(); outerPsiphon = null
        outerLantern?.stop(); outerLantern = null
        outerTor?.stop(); outerTor = null
        outerSsh?.stop(); outerSsh = null
        outerDnsTunnel?.stop(); outerDnsTunnel = null
        ZepTunCore.stop()
        HevTunCore.stop()
        FrontCore.stop()
        // After the TUN bridges: the native core must have no live connections when it is stopped.
        mhrv?.stop(); mhrv = null
        XrayController.stop()
    }

    private fun resetSessionState() {
        statsJob?.cancel()
        statsJob = null
        connected = false
        connectWhen = 0L
        crossInnerKind = null

        lastUidRx = -1L
        lastUidTx = -1L
    }

    private val tearingDown = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun stopEverything() {
        val tunToClose = tun
        tun = null
        connected = false
        VpnManager.onDisconnected()
        stopForeground(Service.STOP_FOREGROUND_REMOVE)
        NrgWidgetProvider.refresh(this, force = true)
        unregisterScreenReceiver()

        if (Looper.myLooper() != Looper.getMainLooper()) {
            stopEngines()
            runCatching { tunToClose?.close() }
            stopSelf()
            return
        }
        if (!tearingDown.compareAndSet(false, true)) return

        Thread({
            runCatching { stopEngines() }
            runCatching { tunToClose?.close() }
            tearingDown.set(false)
            stopSelf()
        }, "nrg-teardown").apply { isDaemon = false }.start()
    }

    private fun armTorBootstrapDeadline(bridged: java.util.concurrent.atomic.AtomicBoolean) {
        scope.launch {
            kotlinx.coroutines.delay(TOR_BOOTSTRAP_TIMEOUT_MS)
            if (!bridged.get() && VpnManager.status.value.state.isTransitioning) {
                LogBus.append("E/Tor bootstrap timed out after ${TOR_BOOTSTRAP_TIMEOUT_MS / 1000}s")
                onTunnelFailed(getString(R.string.tor_bootstrap_timeout))
            }
        }
    }

    private fun ensureKillSwitchTun(): Boolean {
        if (tun != null) return true
        return runCatching {
            val b = Builder()
                .setSession(getString(R.string.kill_switch))
                .setMtu(1400)
                .addAddress("10.111.222.1", 32)
                .addRoute("0.0.0.0", 0)
                .addRoute("::", 0)

            runCatching { b.addDisallowedApplication(packageName) }
            tun = b.establish()
            tun != null
        }.getOrElse {
            Log.w(TAG, "kill-switch tun failed", it)
            false
        }
    }

    private fun onTunnelFailed(reason: String?) {
        if (userStop || killSwitchActive) return
        if (killSwitchEnabled && connected && ensureKillSwitchTun()) {
            killSwitchActive = true
            stopEngines()
            VpnManager.onError(reason ?: getString(R.string.kill_switch))
            runCatching {
                notify(
                    notifications.build(
                        server = remark,
                        phase = VpnNotifications.Phase.Failed(
                            reason = getString(R.string.notif_kill_switch_body),
                        ),
                        protocolLabel = protocolLabel(),
                    ),
                )
            }
            NrgWidgetProvider.refresh(this, force = true)
        } else {
            if (reason != null) VpnManager.onError(reason)
            stopEverything()
        }
    }

    override fun onRevoke() {
        stopEverything()
    }

    override fun onDestroy() {
        XrayController.onCoreShutdown = null
        dev.valid7996.narcicgeteway.domain.softether.SoftEtherProbe.socketProtector = null
        unregisterScreenReceiver()
        scope.cancel()
        super.onDestroy()
    }

    override fun dump(fd: java.io.FileDescriptor, writer: java.io.PrintWriter, args: Array<out String>?) {
        writer.println("engine=$kind tun=${tun != null} core=${XrayController.isRunning}")
        writer.println("crypto=" + XrayController.cryptoAcceleration())
        writer.println(ZepTunCore.stats())
        writer.println()
        writer.println(XrayController.runtimeReport(if (args?.contains("all") == true) 40 else 12))
    }

    private fun startInForeground(notification: android.app.Notification) {
        runCatching { notifications.createChannel() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(VpnNotifications.NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(VpnNotifications.NOTIFICATION_ID, notification)
        }
    }

    private fun crossChainHasDnsTunnel(wrapper: String): Boolean = runCatching {
        val o = JSONObject(wrapper)
        val dns = setOf(VpnManager.KIND_DNS_TUNNEL, VpnManager.KIND_MASTERDNS)
        o.optString("innerKind") in dns || o.optString("outerKind") in dns
    }.getOrDefault(false)

    private fun engineAlive(k: String?, outer: Boolean): Boolean = when (k) {
        VpnManager.KIND_PSIPHON -> (if (outer) outerPsiphon else psiphon)?.isRunning == true
        VpnManager.KIND_LANTERN -> (if (outer) outerLantern else lantern)?.isRunning == true
        VpnManager.KIND_WARP -> warp?.isRunning == true
        VpnManager.KIND_DNS_TUNNEL -> (if (outer) outerDnsTunnel else dnsTunnel)?.isRunning == true
        VpnManager.KIND_MASTERDNS -> masterDns?.isRunning == true
        VpnManager.KIND_WHITEDNS -> whiteDns?.isRunning == true
        VpnManager.KIND_TOR -> (if (outer) outerTor else tor)?.isRunning == true
        VpnManager.KIND_SSH -> (if (outer) outerSsh else ssh)?.isRunning == true
        VpnManager.KIND_NARCIC_TG ->
            dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTg.state().running
        else -> XrayController.isRunning
    }

    private fun startCrossChain(
        wrapper: String,
        descriptor: ParcelFileDescriptor,
        tunMtu: Int,
        settings: AppSettings,
    ) {
        val parsed = runCatching { JSONObject(wrapper) }.getOrNull()
        if (parsed == null) {
            VpnManager.onError(getString(R.string.config_invalid)); stopEverything(); return
        }
        val innerKind = parsed.optString("innerKind")
        val outerKind = parsed.optString("outerKind")
        val innerConfig = parsed.optString("inner")
        val outerConfig = parsed.optString("outer")
        crossInnerKind = innerKind
        crossOuterKind = outerKind
        Log.i(TAG, "cross chain: $innerKind through $outerKind")
        VpnManager.onStage(
            ConnectStage.Dial,
            label = trRuntime(
                en = "Connecting the outer carrier (${engineLabel(outerKind)})…",
                fa = "اتصال حامل بیرونی (${engineLabel(outerKind)})…",
                ar = "جارٍ توصيل الحامل الخارجي (${engineLabel(outerKind)})…",
                es = "Conectando el portador externo (${engineLabel(outerKind)})…",
                ru = "Подключение внешнего носителя (${engineLabel(outerKind)})…",
                zh = "正在连接外层载体（${engineLabel(outerKind)}）…",
            ),
        )

        startCrossOuter(outerKind, outerConfig, settings) { carrierPort ->
            if (carrierPort <= 0) {
                VpnManager.onError(getString(R.string.crosschain_outer_failed))
                stopEverything()
            } else {
                Log.i(TAG, "cross chain: carrier up on $carrierPort")
                scope.launch {
                    val ok = TunnelReadiness.verifyAny(carrierPort, 5_000)
                    Log.i(TAG, "cross chain: carrier data probe ${if (ok) "ok" else "FAILED"} on $carrierPort")
                    LogBus.append("I/cross chain: carrier data probe ${if (ok) "ok" else "FAILED"} on $carrierPort")
                }
                startCrossInner(innerKind, innerConfig, carrierPort, descriptor, tunMtu, settings)
            }
        }
    }

    private fun startCrossOuter(
        outerKind: String,
        config: String,
        settings: AppSettings,
        onReady: (Int) -> Unit,
    ) {
        when (outerKind) {
            VpnManager.KIND_WARP -> {
                // Cloudflare WARP as the outer hop of an engine chain: it only needs to
                // expose its SOCKS listener, the exit Xray/relay bridges the tun.
                val c = WarpController(
                    service = this,
                    profileJson = config,
                    onEstablished = { port -> onReady(if (port > 0) port else -1) },
                    onStopped = { reason -> onTunnelFailed(reason) },
                )
                warp = c
                if (!c.start()) onReady(-1)
            }
            VpnManager.KIND_AETHER -> {
                // Aether is the replacement carrier: a profile runs its own MASQUE /
                // WireGuard tunnel and exposes the SOCKS listener the exit dials.
                val raw = org.json.JSONObject(config).optJSONObject("aether")?.toString() ?: config
                val p = runCatching {
                    kotlinx.serialization.json.Json.decodeFromString(
                        dev.valid7996.narcicgeteway.domain.config.AetherProfile.serializer(), raw,
                    )
                }.getOrNull()
                if (p == null) { onReady(-1); return }
                val c = AetherController(
                    context = this,
                    profile = p,
                    socksPort = dev.valid7996.narcicgeteway.domain.config.LocalPorts.AETHER_SOCKS,
                    onEstablished = { onReady(dev.valid7996.narcicgeteway.domain.config.LocalPorts.AETHER_SOCKS) },
                    onStopped = { reason -> onTunnelFailed(reason) },
                )
                aether = c
                if (!c.start()) onReady(-1)
            }
            VpnManager.KIND_NARCISSUS -> {
                // Firefox VPN as the carrier: its core exposes a local SOCKS listener.
                val p = runCatching {
                    kotlinx.serialization.json.Json.decodeFromString(
                        dev.valid7996.narcicgeteway.domain.config.NarcissusProfile.serializer(), config,
                    )
                }.getOrNull()
                if (p == null) { onReady(-1); return }
                val c = NarcissusController(
                    context = this,
                    profileJson = config,
                    onEstablished = { port -> onReady(if (port > 0) port else -1) },
                    onStopped = { reason -> onTunnelFailed(reason) },
                )
                narcissus = c
                if (!c.start()) onReady(-1)
            }
            VpnManager.KIND_PSIPHON -> {
                val bridged = java.util.concurrent.atomic.AtomicBoolean(false)
                val c = PsiphonController(
                    service = this,
                    configJson = config,
                    onSocksPort = { },

                    onEstablished = {
                        if (bridged.compareAndSet(false, true)) onReady(LocalPorts.PSIPHON_SOCKS)
                    },
                    onStopped = { reason -> onTunnelFailed(reason) },
                )
                outerPsiphon = c
                if (!c.start()) { onReady(-1) }
            }
            VpnManager.KIND_LANTERN -> {
                // Lantern as the carrier (outer hop): the novpn core only needs to
                // expose its mixed SOCKS listener, the inner engine dials through
                // it. Whether a Lantern profile may be picked as a carrier is
                // decided by canCarryChain in shared; this branch is the mechanism.
                val bridged = java.util.concurrent.atomic.AtomicBoolean(false)
                val c = LanternController(
                    context = this,
                    profileJson = config,
                    onEstablished = { port ->
                        if (bridged.compareAndSet(false, true)) onReady(if (port > 0) port else -1)
                    },
                    onStopped = { reason -> onTunnelFailed(reason) },
                )
                outerLantern = c
                if (!c.start()) { onReady(-1) }
            }
            VpnManager.KIND_TOR -> {
                val bridged = java.util.concurrent.atomic.AtomicBoolean(false)
                val c = dev.valid7996.narcicgeteway.core.tor.TorController(
                    context = this,
                    settings = settings,
                    onBootstrapped = {
                        if (bridged.compareAndSet(false, true)) {
                            onReady(dev.valid7996.narcicgeteway.domain.tor.TorEngineSettings.SOCKS_PORT)
                        }
                    },
                    onProgress = { pct -> LogBus.append("I/Tor bootstrap $pct%") },
                    onStopped = { reason -> onTunnelFailed(reason) },
                )
                outerTor = c
                if (!c.start()) onReady(-1) else armTorBootstrapDeadline(bridged)
            }
            VpnManager.KIND_SSH -> {
                val p = runCatching {
                    kotlinx.serialization.json.Json.decodeFromString(
                        dev.valid7996.narcicgeteway.domain.config.SshProfile.serializer(), config,
                    )
                }.getOrNull() ?: return onReady(-1)
                scope.launch {
                    val c = SshController(
                        profile = p,
                        cipher = settings.sshCipher,
                        compression = settings.sshCompression,
                        listenPort = LocalPorts.SSH,
                        maxListenPort = LocalPorts.SSH_MAX,
                    )
                    outerSsh = c
                    onReady(c.start())
                }
            }
            VpnManager.KIND_DNS_TUNNEL -> {
                val p = runCatching {
                    kotlinx.serialization.json.Json.decodeFromString(
                        dev.valid7996.narcicgeteway.domain.config.DnsTunnelProfile.serializer(), config,
                    )
                }.getOrNull() ?: return onReady(-1)
                scope.launch {
                    val c = DnsTunnelController(
                        p,
                        listenPort = LocalPorts.DNS_TUNNEL,
                        maxListenPort = LocalPorts.DNS_TUNNEL_MAX,
                        pool = dnsPoolOf(settings),
                        poolFullVerification = settings.dnsPoolFullVerification,
                    )
                    outerDnsTunnel = c
                    onReady(c.start())
                }
            }

            else -> {
                if (!startSeparatedXray(config)) {
                    VpnManager.onError(coreStartError())
                    onReady(-1)
                } else {
                    onReady(LocalPorts.XRAY_SOCKS)
                }
            }
        }
    }

    private fun startCrossInner(
        innerKind: String,
        config: String,
        carrierPort: Int,
        descriptor: ParcelFileDescriptor,
        tunMtu: Int,
        settings: AppSettings,
    ) {
        VpnManager.onStage(
            ConnectStage.Handshake,
            label = trRuntime(
                en = "Connecting the inner engine (${engineLabel(innerKind)}) through the carrier…",
                fa = "اتصال موتور داخلی (${engineLabel(innerKind)}) از روی حامل…",
                ar = "جارٍ توصيل المحرك الداخلي (${engineLabel(innerKind)}) عبر الحامل…",
                es = "Conectando el motor interno (${engineLabel(innerKind)}) vía el portador…",
                ru = "Подключение внутреннего движка (${engineLabel(innerKind)}) через носитель…",
                zh = "正在通过载体连接内层引擎（${engineLabel(innerKind)}）…",
            ),
        )
        val dns = if (settings.remoteDnsMode == "custom") {
            settings.remoteDnsPrimary.ifBlank { "8.8.8.8" }
        } else "8.8.8.8"

        fun bridgeThroughShim(upstreamPort: Int) {
            if (upstreamPort <= 0) {
                VpnManager.onError(getString(R.string.crosschain_inner_failed)); stopEverything(); return
            }
            val shim = SocksTunBridge("127.0.0.1", LocalPorts.SHIM, "127.0.0.1", upstreamPort, dnsHost = dns)
            socksShim = shim
            if (shim.start() && bridge(descriptor, LocalPorts.SHIM, tunMtu, udpOverTcp = true)) {
                finishConnected()
            } else {
                stopEverything()
            }
        }

        when (innerKind) {
            VpnManager.KIND_DNS_TUNNEL -> {
                val p = runCatching {
                    kotlinx.serialization.json.Json.decodeFromString(
                        dev.valid7996.narcicgeteway.domain.config.DnsTunnelProfile.serializer(), config,
                    )
                }.getOrNull()
                if (p == null) { VpnManager.onError(getString(R.string.config_invalid)); stopEverything(); return }
                scope.launch {
                    val c = DnsTunnelController(
                        p,
                        listenPort = LocalPorts.DNS_TUNNEL,
                        maxListenPort = LocalPorts.DNS_TUNNEL_MAX,
                        pool = dnsPoolOf(settings),
                        poolFullVerification = settings.dnsPoolFullVerification,
                        upstreamSocks = "127.0.0.1:$carrierPort",
                        upstreamSocksUser = "",
                        upstreamSocksPass = "",
                    )
                    dnsTunnel = c
                    bridgeThroughShim(c.start())
                }
            }
            VpnManager.KIND_SSH -> {
                val p = runCatching {
                    kotlinx.serialization.json.Json.decodeFromString(
                        dev.valid7996.narcicgeteway.domain.config.SshProfile.serializer(), config,
                    )
                }.getOrNull()
                if (p == null) { VpnManager.onError(getString(R.string.config_invalid)); stopEverything(); return }
                scope.launch {
                    val c = SshController(
                        profile = p,
                        cipher = settings.sshCipher,
                        compression = settings.sshCompression,
                        listenPort = LocalPorts.SSH_OVER_DNS,
                        maxListenPort = LocalPorts.SSH_OVER_DNS_MAX,
                        proxySocksHost = "127.0.0.1",
                        proxySocksPort = carrierPort,
                    )
                    ssh = c
                    bridgeThroughShim(c.start())
                }
            }
            VpnManager.KIND_TOR -> {
                val bridged = java.util.concurrent.atomic.AtomicBoolean(false)
                val c = dev.valid7996.narcicgeteway.core.tor.TorController(
                    context = this,
                    settings = settings,
                    onBootstrapped = {
                        if (bridged.compareAndSet(false, true)) {
                            bridgeThroughShim(dev.valid7996.narcicgeteway.domain.tor.TorEngineSettings.SOCKS_PORT)
                        }
                    },
                    onProgress = { pct -> LogBus.append("I/Tor bootstrap $pct%") },
                    onStopped = { reason -> onTunnelFailed(reason) },
                    upstreamSocksPort = carrierPort,
                )
                tor = c
                if (!c.start()) stopEverything() else armTorBootstrapDeadline(bridged)
            }
            VpnManager.KIND_AETHER -> {
                val raw = org.json.JSONObject(config).optJSONObject("aether")?.toString() ?: config
                val p = runCatching {
                    kotlinx.serialization.json.Json.decodeFromString(
                        dev.valid7996.narcicgeteway.domain.config.AetherProfile.serializer(), raw,
                    )
                }.getOrNull()
                if (p == null) { VpnManager.onError(getString(R.string.config_invalid)); stopEverything(); return }
                val c = AetherController(
                    context = this,
                    profile = p,
                    socksPort = dev.valid7996.narcicgeteway.domain.config.LocalPorts.AETHER_SOCKS,
                    upstreamSocksPort = carrierPort,
                    onEstablished = {
                        bridgeThroughShim(dev.valid7996.narcicgeteway.domain.config.LocalPorts.AETHER_SOCKS)
                    },
                    onStopped = { reason -> onTunnelFailed(reason) },
                )
                aether = c
                if (!c.start()) stopEverything()
            }
            VpnManager.KIND_NARCISSUS -> {
                val p = runCatching {
                    kotlinx.serialization.json.Json.decodeFromString(
                        dev.valid7996.narcicgeteway.domain.config.NarcissusProfile.serializer(), config,
                    )
                }.getOrNull()
                if (p == null) { VpnManager.onError(getString(R.string.config_invalid)); stopEverything(); return }
                val c = NarcissusController(
                    context = this,
                    profileJson = config,
                    upstreamProxy = "socks5://127.0.0.1:$carrierPort",
                    onEstablished = { port -> bridgeThroughShim(port) },
                    onStopped = { reason -> onTunnelFailed(reason) },
                )
                narcissus = c
                if (!c.start()) stopEverything()
            }
            VpnManager.KIND_PROTON -> {
                // Proton's WireGuard lives behind its local Stealth relay; starting it with
                // the carrier port makes every TLS lane dial through the WARP SOCKS.
                val prepared = prepareProtonRuntimeConfig(config, carrierPort) ?: return
                if (!startSeparatedXray(prepared)) {
                    VpnManager.onError(coreStartError()); stopEverything(); return
                }
                if (bridge(descriptor, LocalPorts.XRAY_SOCKS, tunMtu, pipeline = true)) {
                    VpnManager.activeSocksPort = LocalPorts.XRAY_SOCKS
                    finishConnected()
                } else {
                    stopEverything()
                }
            }
            VpnManager.KIND_PSIPHON -> {
                val patched = runCatching {
                    dev.valid7996.narcicgeteway.domain.config.PsiphonConfigBuilder
                        .withUpstreamProxy(config, carrierPort)
                }.getOrNull()
                if (patched == null) { VpnManager.onError(getString(R.string.config_invalid)); stopEverything(); return }
                val bridged = java.util.concurrent.atomic.AtomicBoolean(false)
                val c = PsiphonController(
                    service = this,
                    configJson = patched,
                    onSocksPort = { },
                    onEstablished = {
                        if (bridged.compareAndSet(false, true) &&
                            bridge(descriptor, LocalPorts.PSIPHON_SOCKS, tunMtu)
                        ) {
                            VpnManager.activeSocksPort = LocalPorts.PSIPHON_SOCKS
                            finishConnected()
                        }
                    },
                    onStopped = { reason -> onTunnelFailed(reason) },
                )
                psiphon = c
                if (!c.start()) stopEverything()
            }

            VpnManager.KIND_LANTERN -> {
                // Lantern is not an inner engine in v1: the Radiance core has no
                // supported upstream-proxy setting (only a QA env override), so it
                // cannot dial out through a carrier. Reject explicitly instead of
                // falling into the Xray branch below with a Lantern profile.
                // (As a carrier it is supported: see startCrossOuter.)
                LogBus.append("E/cross chain: Lantern cannot be the inner engine")
                VpnManager.onError(getString(R.string.config_invalid))
                stopEverything()
            }

            else -> {
                val patched = runCatching {
                    dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder
                        .withCarrierProxy(config, carrierPort)
                }.getOrNull()
                if (patched == null) {
                    VpnManager.onError(getString(R.string.config_invalid)); stopEverything(); return
                }
                if (!startSeparatedXray(patched)) {
                    VpnManager.onError(coreStartError()); stopEverything(); return
                }

                if (bridge(descriptor, LocalPorts.XRAY_SOCKS, tunMtu, pipeline = true)) {
                    VpnManager.activeSocksPort = LocalPorts.XRAY_SOCKS
                    finishConnected()
                } else {
                    stopEverything()
                }
            }
        }
    }

    private fun dnsPoolOf(settings: AppSettings): List<String> =
        if (settings.dnsPoolEnabled) {
            settings.dnsPoolText.split('\n', ',').map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
        } else emptyList()

    companion object {
        private const val TAG = "NrgVpnService"

        private const val ZEPTUN_PROOF_MS = 6_000L
        private const val PORT_WAIT_MS = 4_000L
        private const val PORT_RETRY_MS = 200L

        private const val NETWORK_SETTLE_MS = 1_500L

        private const val SHIM_PORT = LocalPorts.SHIM

        private const val MHRV_READY_TIMEOUT_MS = 20_000L
        private const val MHRV_PROBE_TIMEOUT_MS = 30_000
        private const val MASTERDNS_IDLE_TIMEOUT_MS = 90_000L

        private const val MASTERDNS_MAX_WAIT_MS = 300_000L

        private const val WHITEDNS_IDLE_TIMEOUT_MS = 120_000L

        private const val WHITEDNS_MAX_WAIT_MS = 600_000L

        private const val TOR_BOOTSTRAP_TIMEOUT_MS = 180_000L

        /** How long an unresponsive engine is tolerated before the tunnel is torn down. */
        private const val ENGINE_LOST_AFTER_MS = 5_000L

        private const val SNISPOOF_PORT = LocalPorts.SNI_SPOOF
        private const val MTU = 1500

        private val LAN_BYPASS_ROUTES = listOf(
            "0.0.0.0/5", "8.0.0.0/7", "11.0.0.0/8", "12.0.0.0/6", "16.0.0.0/4",
            "32.0.0.0/3", "64.0.0.0/2", "128.0.0.0/3", "160.0.0.0/5", "168.0.0.0/6",
            "172.0.0.0/12", "172.32.0.0/11", "172.64.0.0/10", "172.128.0.0/9", "173.0.0.0/8",
            "174.0.0.0/7", "176.0.0.0/4", "192.0.0.0/9", "192.128.0.0/11", "192.160.0.0/13",
            "192.169.0.0/16", "192.170.0.0/15", "192.172.0.0/14", "192.176.0.0/12",
            "192.192.0.0/10", "193.0.0.0/8", "194.0.0.0/7", "196.0.0.0/6", "200.0.0.0/5",
            "208.0.0.0/4", "240.0.0.0/4",
        )
    }
}
