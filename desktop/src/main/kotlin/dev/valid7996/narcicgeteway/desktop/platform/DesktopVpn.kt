package dev.valid7996.narcicgeteway.desktop.platform

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.SocksTunBridge
import dev.valid7996.narcicgeteway.core.SshController
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.desktop.core.DesktopAether
import dev.valid7996.narcicgeteway.desktop.core.DesktopLog
import dev.valid7996.narcicgeteway.desktop.core.DesktopDnsTunnel
import dev.valid7996.narcicgeteway.desktop.core.DesktopIkev2
import dev.valid7996.narcicgeteway.desktop.core.DesktopPsiphon
import dev.valid7996.narcicgeteway.desktop.core.DesktopSstp
import dev.valid7996.narcicgeteway.desktop.core.DesktopTor
import dev.valid7996.narcicgeteway.desktop.core.DesktopTun
import dev.valid7996.narcicgeteway.desktop.core.PhysicalInterface
import dev.valid7996.narcicgeteway.desktop.core.LocalPortPicker
import dev.valid7996.narcicgeteway.desktop.core.SystemProxy
import dev.valid7996.narcicgeteway.desktop.core.Os
import dev.valid7996.narcicgeteway.desktop.core.TunMode
import dev.valid7996.narcicgeteway.desktop.core.XrayCore
import dev.valid7996.narcicgeteway.domain.config.DnsTunnelProfile
import dev.valid7996.narcicgeteway.domain.config.Ikev2Profile
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.LocalProxy
import dev.valid7996.narcicgeteway.domain.config.MasterDnsProfile
import dev.valid7996.narcicgeteway.domain.config.MhrvRelayProfile
import dev.valid7996.narcicgeteway.domain.config.OvpnConfig
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.PsiphonProfile
import dev.valid7996.narcicgeteway.domain.config.SingBoxConfigs
import dev.valid7996.narcicgeteway.domain.config.SingBoxJson
import dev.valid7996.narcicgeteway.domain.config.SshProfile
import dev.valid7996.narcicgeteway.domain.config.autoSelectTuning
import dev.valid7996.narcicgeteway.domain.config.toBuildOptions
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.RunMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.net.InetAddress
import dev.valid7996.narcicgeteway.domain.config.AetherCommands
import dev.valid7996.narcicgeteway.domain.config.AetherProfile
import kotlin.concurrent.thread

object DesktopVpn {
    private const val METRICS_PORT = LocalPorts.DESKTOP_METRICS
    private const val SHIM_PORT = LocalPorts.SHIM
    private const val SSH_PORT = LocalPorts.SSH
    private const val DNS_PORT = LocalPorts.DNS_TUNNEL

    /** How long a core gets to open its local port before the connection is called failed. */
    private const val CORE_READY_MS = 20_000L

    private val work = File(System.getProperty("java.io.tmpdir"), "narcicgeteway").apply { mkdirs() }
    private var xray: XrayCore? = null
    private var aether: DesktopAether? = null
    private var innerXray: XrayCore? = null
    private var tun: DesktopTun? = null
    private var stats: DesktopStats? = null
    private var singBoxStats: DesktopSingBoxStats? = null
    private var shim: SocksTunBridge? = null
    private var ssh: SshController? = null
    private var dnsTunnel: DesktopDnsTunnel? = null
    @Volatile private var tor: DesktopTor? = null
    @Volatile private var psiphon: DesktopPsiphon? = null
    @Volatile private var ikev2: DesktopIkev2? = null
    @Volatile private var sstp: DesktopSstp? = null
    private var meter: DesktopMeter? = null
    private var usedSystemProxy = false
    @Volatile private var lastToggleMillis = 0L
    @Volatile private var transitionStartMillis = 0L

    @Volatile var runMode: RunMode = RunMode.SystemProxy

    @Volatile var settingsProvider: () -> AppSettings = { AppSettings() }

    @Volatile
    var chainConfigProvider: (dev.valid7996.narcicgeteway.domain.config.VpnProfile, dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder.BuildOptions) -> String? =
        { _, _ -> null }

    var ruleOutboundsProvider: (List<dev.valid7996.narcicgeteway.domain.model.RulesetItem>) -> Map<String, dev.valid7996.narcicgeteway.domain.config.ServerConfig> =
        { emptyMap() }

    private fun geoAssetsAvailable(): Boolean =
        File(work, "geoip.dat").let { it.isFile && it.length() > 0 } &&
            File(work, "geosite.dat").let { it.isFile && it.length() > 0 }

    fun toggle(config: ConfigRepository) {
        val now = System.currentTimeMillis()
        if (now - lastToggleMillis < 500L) {
            return
        }
        lastToggleMillis = now

        val state = VpnManager.status.value.state
        if (state.isActive) {
            stop()
            return
        }
        if (state.isTransitioning) {
            if (now - transitionStartMillis < 1200L) {
                return
            }
            stop()
            return
        }
        transitionStartMillis = now

        val profile = config.activeProfile() ?: run { VpnManager.onError("Select a config first"); return }
        val exp = profile.expiresAt
        if (profile.isLocked && exp != null && System.currentTimeMillis() >= exp) {
            VpnManager.onError("این کانفیگ قفل‌شده منقضی شده است")
            return
        }

        runMode = settingsProvider().runMode

        when {
            profile.ikev2Settings() != null -> startIkev2(profile.name, profile.ikev2Settings()!!)
            profile.sstpSettings() != null -> startSstp(profile.name, profile.sstpSettings()!!)
            profile.isCrossChain -> startCrossChain(profile.name, profile, config)
            profile.psiphonSettings() != null -> startPsiphon(profile.name, profile.psiphonSettings()!!)
            profile.isTor -> startTor(profile.name)
            profile.masterDnsSettings() != null -> startMasterDns(profile.name, profile.masterDnsSettings()!!)
            profile.whiteDnsSettings() != null ->
                VpnManager.onError("WhiteDNS runs on Android only; its engines have no desktop build")
            profile.dnsTunnelSettings() != null -> startDns(profile.name, profile.dnsTunnelSettings()!!)
            profile.mhrvRelaySettings() != null -> startMhrv(profile.name, profile.mhrvRelaySettings()!!, config)
            profile.sshSettings() != null -> startSsh(profile.name, profile.sshSettings()!!)
            profile.aetherSettings() != null -> {
                val aetherBin = dev.valid7996.narcicgeteway.desktop.core.BundledBinary.extract(File(work, "aether"), "aether", "aether.exe")
                if (aetherBin != null && aetherBin.canExecute()) {
                    startAether(profile.name, profile.aetherSettings()!!)
                } else {
                    startSingBox(profile.name, profile)
                }
            }
            profile.isSingBoxConfig || profile.isSingBox || profile.isOpenVpn ||
                profile.openConnectSettings() != null ->
                startSingBox(profile.name, profile)
            else -> startXray(profile.name, profile, config)
        }
    }

    private fun startMasterDns(name: String, masterProfile: MasterDnsProfile) {
        VpnManager.setActiveKind(VpnManager.KIND_MASTERDNS)
        val dnsProfile = DnsTunnelProfile(
            domain = masterProfile.domains.split(',', '\n', ' ').map { it.trim().trimEnd('.') }.firstOrNull { it.isNotBlank() } ?: masterProfile.domains,
            publicKey = masterProfile.encryptionKey,
            resolvers = masterProfile.resolvers,
            engine = "masterdns",
        )
        startDns(name, dnsProfile)
    }

    private fun startMhrv(name: String, mhrv: MhrvRelayProfile, config: ConfigRepository) {
        VpnManager.setActiveKind(VpnManager.KIND_MHRV)
        val ip = mhrv.googleIp.trim().ifEmpty { MhrvRelayProfile.DEFAULT_GOOGLE_IP }
        val sni = mhrv.sniList().firstOrNull()?.trim()?.ifEmpty { null }
            ?: mhrv.frontDomain.trim().ifEmpty { MhrvRelayProfile.DEFAULT_FRONT_DOMAIN }
        val fakeProfile = dev.valid7996.narcicgeteway.domain.config.VpnProfile(
            id = java.util.UUID.randomUUID().toString(),
            name = name,
            protocol = "VLESS",
            address = ip,
            port = 443,
            transportLabel = "TCP · TLS",
            source = ProfileSource.Link("vless://00000000-0000-0000-0000-000000000000@$ip:443?encryption=none&security=tls&sni=$sni&type=tcp#$name"),
            addedAt = System.currentTimeMillis(),
        )
        startXray(name, fakeProfile, config)
    }

    private fun startDns(name: String, dnsProfile: DnsTunnelProfile) {
        if (VpnManager.activeKind.value != VpnManager.KIND_MASTERDNS) {
            VpnManager.setActiveKind(VpnManager.KIND_DNS_TUNNEL)
        }
        VpnManager.onStarting(name)
        thread(name = "desktop-dns") {
            val dns = DesktopDnsTunnel(dnsProfile, work, listenPort = DNS_PORT)
            dnsTunnel = dns
            val port = dns.start()
            if (port < 0) { VpnManager.onError("DNS tunnel failed to start"); return@thread }

            val upstreamPort = if (dnsProfile.sshEnabled) {
                val directSsh = dnsProfile.sshHost.isBlank() ||
                    dnsProfile.sshHost == "127.0.0.1" ||
                    dnsProfile.sshHost == "localhost" ||
                    dnsProfile.sshHost.equals(dnsProfile.domain.trim(), ignoreCase = true)

                val sshProfile = SshProfile(
                    host = if (directSsh) "127.0.0.1" else dnsProfile.sshHost,
                    port = if (directSsh) port else dnsProfile.sshPort,
                    username = dnsProfile.sshUsername,
                    authType = dnsProfile.sshAuthType,
                    password = dnsProfile.sshPassword,
                    privateKey = dnsProfile.sshPrivateKey,
                    keyPassphrase = dnsProfile.sshKeyPassphrase,
                )
                val controller = SshController(
                    profile = sshProfile,
                    cipher = "auto",
                    compression = false,
                    listenPort = SSH_PORT,
                    proxySocksHost = if (directSsh) null else "127.0.0.1",
                    proxySocksPort = if (directSsh) 0 else port,
                    proxySocksUser = if (directSsh) "" else dnsProfile.socksUser,
                    proxySocksPass = if (directSsh) "" else dnsProfile.socksPass,
                )
                ssh = controller
                val sshPort = controller.start()
                if (sshPort < 0) {
                    dns.stop(); ssh = null
                    VpnManager.onError("SSH-over-DNS failed to connect: ${controller.lastError}")
                    return@thread
                }
                sshPort
            } else port

            val shimPort = localPort(SHIM_PORT, setOf(port, upstreamPort))
            val bridge = SocksTunBridge("127.0.0.1", shimPort, "127.0.0.1", upstreamPort, dnsHost = "8.8.8.8")
            shim = bridge
            if (!bridge.start()) { stop(); VpnManager.onError("Shim failed to start"); return@thread }

            val bypass = resolveHosts(dnsResolverHosts(dnsProfile) + listOfNotNull(dnsProfile.sshHost.takeIf { it.isNotBlank() }))
            if (!route(shimPort, bypass, udpOverTcp = true)) {
                stop(); VpnManager.onError("Could not route traffic (TUN + system proxy failed)"); return@thread
            }
            VpnManager.activeSocksPort = shimPort
            startShimStats(bridge)
            VpnManager.onConnected(name)
        }
    }

    private fun startTor(name: String) {
        VpnManager.setActiveKind(VpnManager.KIND_TOR)
        VpnManager.onStarting(name)
        thread(name = "desktop-tor") {
            val engine = DesktopTor(settingsProvider(), work)
            tor = engine
            var reported = -1
            val started = engine.start(onProgress = { pct ->
                if (pct > reported) {
                    reported = pct
                    LogBus.append("I/Tor bootstrapped $pct%")
                }
            })
            if (tor !== engine) return@thread
            started.exceptionOrNull()?.let { e ->
                tor = null
                VpnManager.onError(e.message ?: "Tor failed to start")
                return@thread
            }
            if (!connectThrough(engine.socksPort, "Tor")) {
                engine.stop()
                tor = null
                return@thread
            }
            VpnManager.onConnected(name)
        }
    }

    private fun startPsiphon(name: String, profile: PsiphonProfile) {
        VpnManager.setActiveKind(VpnManager.KIND_PSIPHON)
        VpnManager.onStarting(name)
        thread(name = "desktop-psiphon") {
            val socksPort = localPort(LocalPorts.PSIPHON_SOCKS)
            val httpPort = localPort(LocalPorts.PSIPHON_HTTP, setOf(socksPort))
            val engine = DesktopPsiphon(profile, work, socksPort, httpPort)
            psiphon = engine
            val started = engine.start(onNotice = { notice ->
                if (notice.type == "ConnectedServerRegion") {
                    LogBus.append("I/Psiphon exit region ${notice.string("region").orEmpty()}")
                }
            })
            if (psiphon !== engine) return@thread
            started.exceptionOrNull()?.let { e ->
                psiphon = null
                VpnManager.onError(e.message ?: "Psiphon failed to start")
                return@thread
            }
            if (!connectThrough(engine.socksPort, "Psiphon")) {
                engine.stop()
                psiphon = null
                return@thread
            }
            VpnManager.onConnected(name)
        }
    }

    private fun readSystemInterfaceTotals(): Pair<Long, Long>? = runCatching {
        if (Os.current == Os.WINDOWS) {
            val p = Runtime.getRuntime().exec("netstat -e")
            val text = p.inputStream.bufferedReader().use { it.readText() }
            p.waitFor()
            val match = Regex("""Bytes\s+(\d+)\s+(\d+)""").find(text)
            if (match != null) {
                val rx = match.groupValues[1].toLong()
                val tx = match.groupValues[2].toLong()
                rx to tx
            } else null
        } else null
    }.getOrNull()

    private fun startSstp(name: String, profile: dev.valid7996.narcicgeteway.domain.config.SstpProfile) {
        VpnManager.setActiveKind(VpnManager.KIND_SSTP)
        VpnManager.onStarting(name)
        thread(name = "desktop-sstp") {
            val engine = DesktopSstp(profile, work)
            sstp = engine
            val connected = engine.connect()
            if (sstp !== engine) {
                if (connected.isSuccess) engine.disconnect()
                return@thread
            }
            connected.exceptionOrNull()?.let { e ->
                sstp = null
                VpnManager.onError(e.message ?: "SSTP failed to connect")
                return@thread
            }
            LogBus.append("I/SSTP the system VPN '${DesktopSstp.NAME}' carries all traffic")
            VpnManager.onConnected(name)
            meter = DesktopMeter(totals = ::readSystemInterfaceTotals).also { it.start() }
            while (sstp === engine) {
                Thread.sleep(15_000)
                if (sstp === engine && !engine.isUp()) {
                    sstp = null
                    VpnManager.onError("SSTP disconnected")
                    break
                }
            }
        }
    }

    private fun startCrossChain(
        name: String,
        profile: dev.valid7996.narcicgeteway.domain.config.VpnProfile,
        config: ConfigRepository,
    ) {
        VpnManager.setActiveKind(VpnManager.KIND_CROSS_CHAIN)
        VpnManager.onStarting(name)
        thread(name = "desktop-crosschain") {
            val members = try {
                config.crossChainMembers(profile)
            } catch (e: Exception) {
                VpnManager.onError(e.message ?: "Cross-chain members invalid")
                return@thread
            }
            val (inner, outer) = members
            val carrierPort = localPort(10808)
            LogBus.append("I/CrossChain starting outer carrier (${outer.name}) on SOCKS port $carrierPort")

            var carrierOk = false
            when {
                outer.psiphonSettings() != null -> {
                    val pEngine = DesktopPsiphon(outer.psiphonSettings()!!, work, carrierPort, localPort(carrierPort + 1))
                    psiphon = pEngine
                    carrierOk = pEngine.start().isSuccess
                }
                outer.isTor -> {
                    val tEngine = DesktopTor(settingsProvider(), work)
                    tor = tEngine
                    carrierOk = tEngine.start().isSuccess
                }
                outer.dnsTunnelSettings() != null -> {
                    val dEngine = DesktopDnsTunnel(outer.dnsTunnelSettings()!!, work, listenPort = carrierPort)
                    dnsTunnel = dEngine
                    carrierOk = dEngine.start() > 0
                }
                else -> {
                    val settings = settingsProvider()
                    val options = settings.toBuildOptions(geoAssetsAvailable = geoAssetsAvailable(), carrier = true)
                    val carrierJson = outer.toXrayConfigJson(options)
                    val ported = DesktopXray.withSocksPort(carrierJson, LocalProxy.SOCKS_PORT, carrierPort)
                    val core = XrayCore(File(work, "carrier").apply { mkdirs() })
                    if (core.start(ported)) {
                        xray = core
                        carrierOk = true
                    }
                }
            }

            if (!carrierOk) {
                VpnManager.onError("Cross-chain outer engine failed to start")
                teardown()
                return@thread
            }

            LogBus.append("I/CrossChain carrier active; starting inner (${inner.name}) through $carrierPort")

            val settings = settingsProvider()
            val options = settings.toBuildOptions(geoAssetsAvailable = geoAssetsAvailable())
            val baseInnerJson = inner.toXrayConfigJson(options)
            val chainedJson = DesktopXray.withUpstreamSocks(baseInnerJson, carrierPort)

            val socksPort = localPort(LocalProxy.SOCKS_PORT, setOf(carrierPort))
            val httpPort = localPort(LocalProxy.SOCKS_PORT + 1, setOf(socksPort, carrierPort))
            val metricsPort = localPort(METRICS_PORT, setOf(socksPort, httpPort, carrierPort))
            val finalJson = DesktopXray.augmentWithMetrics(
                DesktopXray.withInboundPorts(chainedJson, LocalProxy.SOCKS_PORT, socksPort, httpPort),
                metricsPort,
            )

            val core2 = XrayCore(File(work, "inner").apply { mkdirs() })
            innerXray = core2
            if (!core2.start(finalJson)) {
                VpnManager.onError("Cross-chain inner engine failed to start")
                teardown()
                return@thread
            }

            val bypass = resolveHosts(DesktopXray.extractServerHosts(finalJson))
            if (!route(socksPort, bypass, udpOverTcp = false, httpPort = httpInboundPort(finalJson))) {
                core2.stop()
                teardown()
                VpnManager.onError("Could not route traffic")
                return@thread
            }

            VpnManager.activeSocksPort = socksPort
            DesktopStats(metricsPort).also { stats = it; it.start() }
            VpnManager.onConnected(name)
        }
    }

    private fun startIkev2(name: String, profile: Ikev2Profile) {
        VpnManager.setActiveKind(VpnManager.KIND_IKEV2)
        VpnManager.onStarting(name)
        thread(name = "desktop-ikev2") {
            LogBus.append("I/IKEv2 starting IKEv2 connection for $name (${profile.server})...")
            DesktopLog.i("IKEv2", "starting IKEv2 connection for $name (${profile.server})...")
            val engine = DesktopIkev2(profile, work)
            ikev2 = engine
            val connected = engine.connect()
            if (ikev2 !== engine) {
                if (connected.isSuccess) engine.disconnect()
                return@thread
            }
            connected.exceptionOrNull()?.let { e ->
                ikev2 = null
                DesktopLog.e("IKEv2", "failed to connect: ${e.message}")
                LogBus.append("E/IKEv2 failed to connect: ${e.message}")
                VpnManager.onError(e.message ?: "IKEv2 failed to connect")
                return@thread
            }
            LogBus.append("I/IKEv2 the system VPN '${DesktopIkev2.NAME}' is connected and carries all traffic")
            DesktopLog.i("IKEv2", "the system VPN '${DesktopIkev2.NAME}' is connected and carries all traffic")
            VpnManager.onConnected(name)
            meter = DesktopMeter(totals = ::readSystemInterfaceTotals).also { it.start() }
            while (ikev2 === engine) {
                Thread.sleep(15_000)
                if (ikev2 === engine && !engine.isUp()) {
                    ikev2 = null
                    DesktopLog.w("IKEv2", "connection dropped")
                    LogBus.append("W/IKEv2 connection dropped")
                    VpnManager.onError("IKEv2 disconnected")
                    break
                }
            }
        }
    }

    private fun connectThrough(upstreamPort: Int, engine: String): Boolean {
        LogBus.append("I/Desktop routing $engine through local proxy...")
        val socksPort = localPort(LocalProxy.SOCKS_PORT, setOf(upstreamPort))
        val httpPort = localPort(LocalProxy.SOCKS_PORT + 1, setOf(socksPort, upstreamPort))
        val metricsPort = localPort(METRICS_PORT, setOf(socksPort, httpPort, upstreamPort))
        val json = DesktopXray.augmentWithMetrics(DesktopXray.frontConfig(socksPort, upstreamPort, httpPort), metricsPort)
        val core = XrayCore(work)
        if (!core.start(json)) {
            val why = core.lastOutput.lines().lastOrNull { it.isNotBlank() }.orEmpty()
            LogBus.append("E/Desktop front core failed to start: $why")
            VpnManager.onError("Core failed to start. $why")
            return false
        }
        xray = core
        if (!core.awaitSocks(socksPort, CORE_READY_MS)) {
            val why = core.lastOutput.lines().lastOrNull { it.isNotBlank() }.orEmpty()
            core.stop(); xray = null
            LogBus.append("E/Desktop front core did not open port $socksPort: $why")
            VpnManager.onError("The core did not open its local port. $why".trim())
            return false
        }
        if (!route(socksPort, emptyList(), udpOverTcp = true, tunCarries = engine, httpPort = httpPort)) {
            core.stop()
            xray = null
            LogBus.append("E/Desktop routing traffic failed for $engine")
            VpnManager.onError("Could not route traffic (system proxy failed)")
            return false
        }
        VpnManager.activeSocksPort = socksPort
        DesktopStats(metricsPort).also { stats = it; it.start() }
        LogBus.append("I/Desktop $engine connected successfully on port $socksPort")
        return true
    }

    private fun dnsResolverHosts(p: DnsTunnelProfile): List<String> =
        if (p.dnsTransport == DnsTunnelProfile.TRANSPORT_DOH) {
            runCatching { java.net.URI(p.dohUrl.trim()).host }.getOrNull()?.let { listOf(it) } ?: emptyList()
        } else {
            p.resolvers.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.map { hp ->
                if (hp.startsWith("[")) hp.substringAfter('[').substringBefore(']')
                else hp.substringBefore(':')
            }
        }

    private fun startXray(
        name: String,
        profile: dev.valid7996.narcicgeteway.domain.config.VpnProfile,
        config: ConfigRepository,
    ) {
        val settings = settingsProvider()
        val baseOptions = settings.toBuildOptions(
            geoAssetsAvailable = geoAssetsAvailable(),
            ruleOutbounds = ruleOutboundsProvider(
                dev.valid7996.narcicgeteway.domain.config.RoutingMigration.effectiveRulesets(settings),
            ),
        )
        val options = if (baseOptions.logLevel == "warning") baseOptions.copy(logLevel = "info") else baseOptions

        dev.valid7996.narcicgeteway.core.AutoSelect.clearPrepared()
        val baseJson = runCatching {
            if (profile.isAutoSelect) {
                val build = config.buildAutoSelectConfig(
                    profile,
                    options,
                    settings.autoSelectTuning(),
                )
                dev.valid7996.narcicgeteway.core.AutoSelect.prepare(profile.id, build.memberProfiles)
                build.json
            } else if (profile.isProxyChain) {
                chainConfigProvider(profile, options)
                    ?: error("Proxy chain members are unavailable")
            } else {
                profile.toXrayConfigJson(options)
            }
        }.getOrElse {
            VpnManager.onError(it.message ?: "This config type isn't supported on desktop yet"); return
        }
        val socksPort = localPort(LocalProxy.SOCKS_PORT)
        val httpPort = localPort(LocalProxy.SOCKS_PORT + 1, setOf(socksPort))
        val metricsPort = localPort(METRICS_PORT, setOf(socksPort, httpPort))
        val ported = DesktopXray.augmentWithMetrics(
            DesktopXray.withInboundPorts(baseJson, LocalProxy.SOCKS_PORT, socksPort, httpPort),
            metricsPort,
        )
        VpnManager.setActiveKind(VpnManager.KIND_XRAY)
        VpnManager.onStarting(name)
        thread(name = "desktop-xray") {
            LogBus.append("I/Xray starting Xray-core for $name...")
            val json = if (runMode == RunMode.Vpn && TunMode.supported() && TunMode.usesZeptun()) {
                val iface = PhysicalInterface.detect()
                if (iface != null) {
                    LogBus.append("I/Desktop the core's own connections leave through $iface, outside the tunnel")
                    DesktopXray.bindOutbounds(ported, iface, pinServerAddresses(DesktopXray.extractServerHosts(ported)))
                } else {
                    LogBus.append("W/Desktop could not find the network adapter; only the servers are kept outside the tunnel")
                    ported
                }
            } else {
                ported
            }
            val core = XrayCore(work)
            if (!core.start(json)) {
                val why = core.lastOutput.lines().lastOrNull { it.isNotBlank() }.orEmpty()
                LogBus.append("E/Xray failed to start: $why")
                VpnManager.onError("Core failed to start. $why")
                return@thread
            }
            xray = core
            LogBus.append("I/Xray waiting for local port $socksPort...")
            // Alive is not connected: the core has to be listening before anything is pointed at it.
            if (!core.awaitSocks(socksPort, CORE_READY_MS)) {
                val why = core.lastOutput.lines().lastOrNull { it.isNotBlank() }.orEmpty()
                core.stop(); xray = null
                LogBus.append("E/Xray did not open port $socksPort: $why")
                VpnManager.onError("The core did not open its local port. $why".trim()); return@thread
            }
            dev.valid7996.narcicgeteway.core.AutoSelect.activate()
            LogBus.append("I/Xray local port $socksPort is open; routing traffic...")
            val bypass = resolveHosts(DesktopXray.extractServerHosts(json))
            if (!route(socksPort, bypass, udpOverTcp = false, httpPort = httpInboundPort(json))) {
                core.stop(); xray = null
                LogBus.append("E/Xray routing traffic failed")
                VpnManager.onError("Could not route traffic (TUN + system proxy failed)"); return@thread
            }
            VpnManager.activeSocksPort = socksPort
            DesktopStats(metricsPort).also { stats = it; it.start() }
            LogBus.append("I/Xray connected successfully ($name)")
            VpnManager.onConnected(name)
            core.onExit { code -> engineDied("Xray", code, core.lastOutput) }
        }
    }

    private fun buildStandaloneSingBox(
        profile: dev.valid7996.narcicgeteway.domain.config.VpnProfile,
        socksPort: Int,
        clashApiPort: Int,
    ): Pair<String, List<String>> {
        val effective = profile.resolveUnsealed() ?: profile
        val aether = effective.aetherSettings()
        val oc = effective.openConnectSettings()
        val singBoxSrc = effective.source as? ProfileSource.SingBox
        val singBoxCfg = effective.source as? ProfileSource.SingBoxConfig

        val bypassHosts = mutableListOf<String>()

        val fullConfigJson: String = when {
            singBoxCfg != null -> singBoxCfg.json
            aether != null -> {
                val aetherWork = File(System.getProperty("java.io.tmpdir"), "narcicgeteway/aether")
                val wgFile = File(aetherWork, "wireguard.json")
                val keyObj = if (wgFile.exists()) {
                    runCatching {
                        Json { ignoreUnknownKeys = true }
                            .parseToJsonElement(wgFile.readText()).jsonObject
                    }.getOrNull()
                } else null

                val endpoint = aether.endpointText() ?: "engage.cloudflareclient.com:2408"
                val host = endpoint.substringBeforeLast(':').removeSurrounding("[", "]")
                val port = endpoint.substringAfterLast(':').toIntOrNull() ?: 2408
                bypassHosts += host

                val privKey = keyObj?.get("private_key")?.jsonPrimitive?.contentOrNull
                    ?: "aGVsY29tZXRveHJheWNvcmV3aXJlZ3VhcmRzZWNyZXQ="
                val pubKey = keyObj?.get("peer_public_key")?.jsonPrimitive?.contentOrNull
                    ?: "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="
                val ipv4 = keyObj?.get("ipv4")?.jsonPrimitive?.contentOrNull ?: "172.16.0.2/32"
                val ipv6 = keyObj?.get("ipv6")?.jsonPrimitive?.contentOrNull
                    ?: "2606:4700:110:8f86:31df:ec01:b241:1dc5/128"
                val reservedJson = keyObj?.get("reserved")

                val outbound = buildJsonObject {
                    put("type", "wireguard")
                    put("tag", "proxy")
                    put("server", host)
                    put("server_port", port)
                    putJsonArray("local_address") {
                        add(JsonPrimitive(ipv4))
                        add(JsonPrimitive(ipv6))
                    }
                    put("private_key", privKey)
                    put("peer_public_key", pubKey)
                    if (reservedJson != null) put("reserved", reservedJson)
                }
                wrapOutboundToFullSingBox(outbound.toString(), "proxy", socksPort, clashApiPort)
            }
            oc != null -> {
                val host = oc.serverUrl().removePrefix("https://").removePrefix("http://").substringBefore('/').substringBefore(':')
                bypassHosts += host
                val outbound = buildJsonObject {
                    put("type", "openconnect")
                    put("tag", "proxy")
                    put("server", host)
                    put("server_port", oc.serverPort())
                    if (oc.username.isNotBlank()) put("username", oc.username)
                    if (oc.password.isNotBlank()) put("password", oc.password)
                    if (oc.authgroup.isNotBlank()) put("authgroup", oc.authgroup)
                    if (oc.disableDtls) put("disable_dtls", true)
                }
                wrapOutboundToFullSingBox(outbound.toString(), "proxy", socksPort, clashApiPort)
            }
            singBoxSrc != null -> {
                val raw = singBoxSrc.json
                val servers = SingBoxJson.servers(raw)
                servers.forEach { s -> s.address?.let { bypassHosts += it } }
                val tag = servers.firstOrNull()?.tag ?: "proxy"
                if (SingBoxJson.shapeOf(raw) == SingBoxJson.Shape.FullConfig) {
                    raw
                } else {
                    wrapOutboundToFullSingBox(raw, tag, socksPort, clashApiPort)
                }
            }
            effective.isOpenVpn -> {
                val payload = effective.rawPayload() ?: ""
                val frag = if (OvpnConfig.looksLikeOvpn(payload)) {
                    OvpnConfig.toSingBoxFragment(payload)
                } else {
                    payload
                }
                val retyped = SingBoxJson.retypeOpenVpn(frag) ?: frag
                val servers = SingBoxJson.servers(retyped)
                servers.forEach { s -> s.address?.let { bypassHosts += it } }
                val tag = servers.firstOrNull()?.tag ?: "proxy"
                wrapOutboundToFullSingBox(retyped, tag, socksPort, clashApiPort)
            }
            else -> error("Not a supported sing-box profile")
        }

        if (bypassHosts.isEmpty() && effective.address.isNotBlank() && effective.address != "-") {
            bypassHosts += effective.address
        }

        val prepared = SingBoxConfigs.prepareForDesktop(
            fullConfigJson,
            socksPort = socksPort,
            clashApiPort = clashApiPort,
        )
        return prepared.json to bypassHosts
    }

    private fun wrapOutboundToFullSingBox(
        fragmentOrOutbound: String,
        targetTag: String,
        socksPort: Int,
        clashApiPort: Int,
    ): String {
        val root = runCatching {
            Json { ignoreUnknownKeys = true; isLenient = true }
                .parseToJsonElement(fragmentOrOutbound)
        }.getOrNull()

        val parsedObj = root as? JsonObject

        val parsedType = parsedObj?.get("type")?.jsonPrimitive?.contentOrNull

        val outbounds = buildJsonArray {
            if (parsedObj != null) {
                if (parsedObj.containsKey("outbounds")) {
                    val list = parsedObj["outbounds"] as? JsonArray
                    list?.forEach { add(it) }
                } else if (parsedType != null && parsedType !in SingBoxJson.ENDPOINT_TYPES) {
                    add(parsedObj)
                }
            }
            addJsonObject {
                put("type", "direct")
                put("tag", "direct")
            }
        }

        val rawEndpoints = buildList {
            if (parsedObj != null) {
                if (parsedObj.containsKey("endpoints")) {
                    (parsedObj["endpoints"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.let { addAll(it) }
                } else if (parsedType != null && parsedType in SingBoxJson.ENDPOINT_TYPES) {
                    add(parsedObj)
                }
            }
        }

        val endpoints = rawEndpoints.map { ep ->
            if (!ep.containsKey("domain_resolver")) {
                JsonObject(ep + ("domain_resolver" to JsonPrimitive("dns-direct")))
            } else {
                ep
            }
        }

        return buildJsonObject {
            putJsonObject("log") { put("level", "info") }
            putJsonArray("inbounds") {
                addJsonObject {
                    put("type", "mixed")
                    put("tag", "mixed-in")
                    put("listen", "127.0.0.1")
                    put("listen_port", socksPort)
                }
            }
            put("outbounds", outbounds)
            if (endpoints.isNotEmpty()) {
                putJsonArray("endpoints") {
                    endpoints.forEach { add(it) }
                }
            }
            putJsonObject("route") {
                put("default_domain_resolver", "dns-remote")
                putJsonArray("rules") {
                    addJsonObject {
                        put("protocol", "dns")
                        put("action", "hijack-dns")
                    }
                    addJsonObject {
                        put("action", "sniff")
                    }
                }
                put("final", targetTag)
            }
            putJsonObject("dns") {
                putJsonArray("servers") {
                    addJsonObject {
                        put("tag", "dns-remote")
                        put("type", "tcp")
                        put("server", "8.8.8.8")
                        put("detour", targetTag)
                    }
                    addJsonObject {
                        put("tag", "dns-direct")
                        put("type", "local")
                    }
                }
                putJsonArray("rules") {
                    addJsonObject {
                        putJsonArray("query_type") { add(JsonPrimitive("AAAA")) }
                        put("action", "reject")
                    }
                }
                put("strategy", "ipv4_only")
            }
            putJsonObject("experimental") {
                putJsonObject("clash_api") {
                    put("external_controller", "127.0.0.1:$clashApiPort")
                }
            }
        }.toString()
    }

    private fun startSingBox(name: String, profile: dev.valid7996.narcicgeteway.domain.config.VpnProfile) {
        val socksPort = localPort(LocalProxy.SOCKS_PORT)
        val clashApiPort = localPort(METRICS_PORT, setOf(socksPort))
        val (finalJson, bypassHosts) = runCatching {
            buildStandaloneSingBox(profile, socksPort, clashApiPort)
        }.getOrElse {
            VpnManager.onError(it.message ?: "Failed to build sing-box config")
            return
        }

        VpnManager.setActiveKind(VpnManager.KIND_SINGBOX)
        VpnManager.onStarting(name)
        thread(name = "desktop-singbox") {
            LogBus.append("I/SingBox starting sing-box engine for $name...")
            val core = XrayCore(work)
            if (!core.startSingBox(finalJson)) {
                val why = core.lastOutput.lines().lastOrNull { it.isNotBlank() }.orEmpty()
                LogBus.append("E/SingBox failed to start: $why")
                VpnManager.onError("sing-box failed to start. $why")
                return@thread
            }
            xray = core
            LogBus.append("I/SingBox waiting for local port $socksPort...")
            if (!core.awaitSocks(socksPort, CORE_READY_MS)) {
                val why = core.lastOutput.lines().lastOrNull { it.isNotBlank() }.orEmpty()
                core.stop(); xray = null
                LogBus.append("E/SingBox did not open port $socksPort: $why")
                VpnManager.onError("sing-box did not open its local port. $why".trim())
                return@thread
            }

            LogBus.append("I/SingBox local port $socksPort is open; routing traffic...")
            val bypass = resolveHosts(bypassHosts)
            // The sing-box inbound is a "mixed" one: SOCKS and HTTP on the same port.
            if (!route(socksPort, bypass, udpOverTcp = false, httpPort = socksPort)) {
                core.stop()
                xray = null
                LogBus.append("E/SingBox routing traffic failed")
                VpnManager.onError("Could not route traffic (TUN + system proxy failed)")
                return@thread
            }
            VpnManager.activeSocksPort = socksPort
            DesktopSingBoxStats("127.0.0.1:$clashApiPort", null).also { singBoxStats = it; it.start() }
            LogBus.append("I/SingBox connected successfully ($name)")
            VpnManager.onConnected(name)
            core.onExit { code -> engineDied("sing-box", code, core.lastOutput) }
        }
    }

    private fun startAether(name: String, settings: AetherProfile) {
        AetherCommands.problemOf(settings)?.let {
            VpnManager.onError("This Aether profile cannot run: ${it.name.lowercase().replace('_', ' ')}")
            return
        }
        val exit = LocalPorts.AETHER_EXIT
        val socksPort = localPort(LocalPorts.AETHER_SOCKS, setOf(LocalPorts.AETHER_SOCKS + 1, LocalPorts.AETHER_SOCKS + 2, exit))
        VpnManager.setActiveKind(VpnManager.KIND_AETHER)
        VpnManager.onStarting(name)
        thread(name = "desktop-aether") {
            val core = DesktopAether(settings, File(work, "aether"), socksPort)
            aether = core
            val failure = core.start()
            if (failure != null) {
                if (!core.stopped) {
                    core.stop()
                    aether = null
                    DesktopLog.e("Aether", failure)
                    VpnManager.onError(failure)
                }
                return@thread
            }
            val endpoint = settings.endpointText()
            val bypass = resolveHosts(listOfNotNull(endpoint?.substringBeforeLast(':')?.trim('[', ']')))
            // The core's listener answers SOCKS only. Without an endpoint of its own the core picks and scans servers
            // itself, so there is no short list to keep outside a tunnel: that case uses the system proxy.
            if (!route(socksPort, bypass, udpOverTcp = false, tunCarries = if (endpoint == null) "Aether" else null)) {
                core.stop(); aether = null
                VpnManager.onError("Could not route traffic (TUN + system proxy failed)")
                return@thread
            }
            VpnManager.activeSocksPort = socksPort
            VpnManager.onConnected(name)
            core.onExit { code -> engineDied("Aether", code, core.lastOutput) }
        }
    }

    private fun startSsh(name: String, sshProfile: dev.valid7996.narcicgeteway.domain.config.SshProfile) {
        VpnManager.setActiveKind(VpnManager.KIND_SSH)
        VpnManager.onStarting(name)
        thread(name = "desktop-ssh") {
            val controller = SshController(
                profile = sshProfile,
                cipher = "auto",
                compression = false,
                listenPort = SSH_PORT,
            )
            ssh = controller
            val sshPort = controller.start()
            if (sshPort < 0) { VpnManager.onError("SSH failed to connect"); return@thread }

            val shimPort = localPort(SHIM_PORT, setOf(sshPort))
            val bridge = SocksTunBridge("127.0.0.1", shimPort, "127.0.0.1", sshPort, dnsHost = "8.8.8.8")
            shim = bridge
            if (!bridge.start()) { controller.stop(); ssh = null; VpnManager.onError("Shim failed"); return@thread }
            val bypass = resolveHosts(listOf(sshProfile.host))
            if (!route(shimPort, bypass, udpOverTcp = true)) {
                bridge.stop(); controller.stop(); ssh = null
                VpnManager.onError("Could not route traffic"); return@thread
            }
            VpnManager.activeSocksPort = shimPort
            startShimStats(bridge)
            VpnManager.onConnected(name)
        }
    }

    private fun localPort(preferred: Int, taken: Set<Int> = emptySet()): Int =
        LocalPortPicker.pick(preferred, taken).also { port ->
            if (port != preferred) {
                LogBus.append("W/Desktop port $preferred is in use by another program; using $port instead")
            }
        }

    private fun route(
        socksPort: Int,
        bypassIps: List<String>,
        udpOverTcp: Boolean,
        tunCarries: String? = null,
        httpPort: Int? = null,
    ): Boolean {
        if (runMode == RunMode.ProxyOnly) {
            LogBus.append(
                "I/Desktop SOCKS proxy on 127.0.0.1:$socksPort" + (httpPort?.let { ", HTTP proxy on 127.0.0.1:$it" } ?: "") +
                    "; the system proxy is left alone",
            )
            return true
        }
        if (runMode == RunMode.Vpn && tunCarries != null) {
            LogBus.append("W/Desktop $tunCarries reaches too many servers to route around a tunnel; using the system proxy")
        }
        val useTun = runMode == RunMode.Vpn && tunCarries == null
        if (useTun && !TunMode.supported()) {
            LogBus.append("W/Desktop VPN mode is not available on ${Os.current} yet; using the system proxy")
        }
        if (useTun && TunMode.supported()) {
            LogBus.append("I/Desktop TUN bypass: ${bypassIps.joinToString().ifEmpty { "(none)" }}")
            val engine = TunMode.Factory.create(
                work, socksPort, bypassIps, udpOverTcp, settingsProvider().vpnDns, AdminPassword::ask,
            )
            if (engine != null && engine.start()) { tun = engine; return true }
            LogBus.append("W/Desktop TUN unavailable — falling back to system proxy")
        }
        return if (SystemProxy.set("127.0.0.1", socksPort, httpPort)) { usedSystemProxy = true; true } else false
    }

    /** The port of the HTTP inbound a core config really has, or null: a SOCKS-only port must not be given out as HTTP. */
    private fun httpInboundPort(configJson: String): Int? = runCatching {
        Json.parseToJsonElement(configJson).jsonObject["inbounds"]?.let { it as? JsonArray }
            ?.map { it.jsonObject }
            ?.firstOrNull { it["protocol"]?.jsonPrimitive?.contentOrNull == "http" }
            ?.get("port")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
    }.getOrNull()

    /**
     * An engine ended while the connection was up. Nothing is left running that the rest of the app thinks works: the
     * system proxy is put back (otherwise it points at a dead port and the internet seems gone), and the error shows.
     */
    private fun engineDied(label: String, code: Int, tail: String) {
        val reason = tail.lines().lastOrNull { it.isNotBlank() }.orEmpty()
        DesktopLog.e("Desktop", "$label stopped unexpectedly (exit code $code) $reason".trim())
        thread(name = "desktop-engine-died") {
            teardown()
            VpnManager.onError("$label stopped unexpectedly (exit code $code). $reason".trim())
        }
    }

    private fun startShimStats(bridge: SocksTunBridge) {
        var totalDown = 0L
        var totalUp = 0L
        meter = DesktopMeter(totals = {
            val (down, up) = bridge.readDelta()
            totalDown += down
            totalUp += up
            totalDown to totalUp
        }).also { it.start() }
    }

    private fun pinServerAddresses(hosts: List<String>): Map<String, List<String>> =
        hosts.filter { host -> host.any { it.isLetter() } && ':' !in host }.associateWith { host ->
            val all = runCatching { InetAddress.getAllByName(host).toList() }.getOrDefault(emptyList())
            all.filterIsInstance<java.net.Inet4Address>().ifEmpty { all }.mapNotNull { it.hostAddress }.distinct()
        }.filterValues { it.isNotEmpty() }

    private fun resolveHosts(hosts: List<String>): List<String> = hosts.flatMap { host ->
        runCatching { InetAddress.getAllByName(host).map { it.hostAddress } }.getOrDefault(emptyList())
    }.distinct()

    fun stop() {
        if (!VpnManager.onStopping()) return
        thread(name = "desktop-vpn-stop") {
            teardown()
            VpnManager.onDisconnected()
        }
    }

    fun shutdown() = teardown()

    @Synchronized
    private fun teardown() {
        meter?.stop(); meter = null
        stats?.stop(); stats = null
        singBoxStats?.stop(); singBoxStats = null
        tun?.stop(); tun = null
        tor?.let { tor = null; it.stop() }
        ikev2?.let { ikev2 = null; it.disconnect() }
        sstp?.let { sstp = null; it.disconnect() }
        psiphon?.let { psiphon = null; it.stop() }
        shim?.stop(); shim = null
        ssh?.stop(); ssh = null
        dnsTunnel?.stop(); dnsTunnel = null
        if (usedSystemProxy) { runCatching { SystemProxy.clear() }; usedSystemProxy = false }
        aether?.let { aether = null; it.stop() }
        xray?.stop(); xray = null
        innerXray?.stop(); innerXray = null
        VpnManager.setActiveKind(null)
        dev.valid7996.narcicgeteway.core.AutoSelect.end()
    }
}
