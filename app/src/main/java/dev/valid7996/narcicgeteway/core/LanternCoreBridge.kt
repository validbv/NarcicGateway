package dev.valid7996.narcicgeteway.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.system.Os
import dev.valid7996.narcicgeteway.core.AppLog as Log
import java.io.IOException
import kotlin.concurrent.Volatile
// ---------------------------------------------------------------------------
// Names verified against the pinned getlantern/lantern sources and upstream
// Android app (run #35): gomobile generates these only because
// tools/build-nrgcore.sh binds BOTH lantern-core/mobile and lantern-core/utils
// (utils alone was unresolved in run #35). libbox here is
// getlantern/sing-box-minimal, whose PlatformInterface has useProcFS and no
// AutoRedirect, unlike the newer sing-box this project pinned before.
// ---------------------------------------------------------------------------
import mobile.AndroidPlatformInterface
import mobile.Mobile
import utils.FlutterEvent
import utils.FlutterEventEmitter
import utils.Opts
import utils.PlatformInterface
import libbox.BridgeOptions
import libbox.BridgeSession
import libbox.ConnectionOwner
import libbox.InterfaceUpdateListener
import libbox.Libbox
import libbox.LocalDNSTransport
import libbox.NeighborUpdateListener
import libbox.NetworkInterfaceIterator
import libbox.Notification
import libbox.PlatformUser
import libbox.ShellSession
import libbox.StringIterator
import libbox.TunOptions
import libbox.WIFIState

/**
 * The only place that talks to the gomobile-generated Lantern bindings.
 *
 * [LanternController] uses the small, stable surface below; if the generated
 * Java/Kotlin names differ from the guesses here, this file is the only one
 * that changes. Never log a device id, user id, or token from here.
 */
internal object LanternCoreBridge {

    /** What the core needs back from Android, supplied by [LanternController]. */
    interface PlatformHooks {
        /** `VpnService.protect(fd)`; false makes the core fail that dial. */
        fun protect(fd: Int): Boolean
        fun restartService()
        fun postServiceClose()
    }

    data class SetupOptions(
        val context: Context,
        val dataDir: String,
        val logDir: String,
        val deviceId: String,
        val appVersion: String,
        val logLevel: String,
        val locale: String,
        val timeZone: String,
        val env: String,
        /** Mixed SOCKS/HTTP inbound for the `novpn` build, e.g. `127.0.0.1:10970`. */
        val socksAddress: String,
        val platform: PlatformHooks,
        val onEvent: (String) -> Unit,
    )

    private const val TAG = "Lantern"

    // The platform/emitter objects handed to the core are process-lifetime
    // singletons (setupRadiance is effectively once-per-process, see below), so
    // they delegate to whatever session is current instead of capturing one.
    @Volatile private var hooks: PlatformHooks? = null
    @Volatile private var onEvent: ((String) -> Unit)? = null
    @Volatile private var appContext: Context? = null

    private val setupLock = Any()
    @Volatile private var setupKey: String? = null

    /** Last requested mixed-inbound address, re-applied before every start. */
    @Volatile private var socksAddress: String? = null

    // Serializes start/stop so a stop issued during teardown cannot interleave
    // with the next session's start. isVPNConnected() stays lock-free for polling.
    private val coreLock = Any()

    fun initLogging(dataDir: String, logDir: String, logLevel: String) {
        // TODO(gomobile): Mobile.initLogging(dataDir, logDir, logLevel).
        // Upstream guards this with an atomic once-flag (first call wins), so
        // calling it on every session start should be a no-op after the first.
        Mobile.initLogging(dataDir, logDir, logLevel)
    }

    fun setupRadiance(options: SetupOptions) {
        synchronized(setupLock) {
            hooks = options.platform
            onEvent = options.onEvent
            appContext = options.context.applicationContext

            socksAddress = options.socksAddress

            // TODO(spike): confirm setupRadiance may be called again for a second
            // session in the same :vpn process. Until then, set up once per
            // (dataDir, logDir, env, socksAddress) and reuse; the delegating
            // platform/emitter above already point at the new session. Note the
            // device id is not part of the key: it only changes if app data was
            // cleared, which also kills this process in practice.
            val key = listOf(options.dataDir, options.logDir, options.env, options.socksAddress)
                .joinToString("|")
            if (setupKey == key) {
                Log.i(TAG, "radiance already set up in this process; reusing")
                applySocksAddress(options.socksAddress)
                return
            }

            // TODO(gomobile): utils.Opts field names (Go: LogDir, DataDir,
            // Deviceid, AppVersion, LogLevel, Locale, TimeZone, Env, Platform).
            val opts = Opts().apply {
                this.dataDir = options.dataDir
                this.logDir = options.logDir
                this.deviceid = options.deviceId
                this.appVersion = options.appVersion
                this.logLevel = options.logLevel
                this.locale = options.locale
                this.timeZone = options.timeZone
                this.env = options.env
                this.platform = platform
            }
            // On Android, SetupRadiance only creates a *remote* IPC client
            // (lantern-core/init_mobile.go: ipc.NewRemoteClient); the backend
            // and its lantern.sock IPC server are started separately by
            // StartAndroidIPCServer, exactly as upstream LanternVpnService
            // does (startAndroidIPCServer first, then setupRadiance).
            // Without this every setter/StartVPN/IsVPNConnected failed with
            // "IPC not running: dial unix .../lantern.sock: no such file"
            // (device log, run #38 APK). Repeated calls are no-ops once the
            // server is running, and stopVPN deliberately leaves it up so
            // settings/status keep working between sessions.
            Mobile.startAndroidIPCServer(androidPlatform, opts)
            Mobile.setupRadiance(opts, eventEmitter)
            setupKey = key
            applySocksAddress(options.socksAddress)
        }
    }

    /**
     * Point the `novpn` mixed SOCKS/HTTP inbound at [address].
     *
     * Radiance reads `RADIANCE_SOCKS_ADDRESS` via its env package
     * (vpn/boxoptions_novpn.go; default 127.0.0.1:1080) and `utils.Opts` has
     * no field for it. Setting it with `Os.setenv` from Kotlin does NOT work:
     * the Go runtime snapshots the process environment at startup, so the
     * core never saw it and listened on 1080 while the controller probed
     * 10970 — the tunnel connected, readiness timed out after 90s, and the
     * session was torn down (device log, run #41 APK).
     *
     * `Mobile.patchEnvVars` goes through the IPC `/env` endpoint into the
     * core's in-memory env map, which `env.Get` consults when the OS env has
     * no value; on mobile the IPC server runs without auth, so no admin peer
     * is needed. The inbound options are built at connect time, so applying
     * this after setup and again before every startVPN is in time.
     */
    private fun applySocksAddress(address: String) {
        // Address is ours ("127.0.0.1:<port>"), no JSON escaping needed.
        Mobile.patchEnvVars("""{"RADIANCE_SOCKS_ADDRESS":"$address"}""")
        Log.i(TAG, "RADIANCE_SOCKS_ADDRESS=$address applied via patchEnvVars")
    }

    fun setSmartRoutingEnabled(enabled: Boolean) {
        // TODO(gomobile): Mobile.setSmartRoutingEnabled(enabled)
        Mobile.setSmartRoutingEnabled(enabled)
    }

    fun setBlockAdsEnabled(enabled: Boolean) {
        // TODO(gomobile): Mobile.setBlockAdsEnabled(enabled)
        Mobile.setBlockAdsEnabled(enabled)
    }

    fun startVPN() {
        synchronized(coreLock) {
            // Re-apply before every connect: the box (and its inbound) is
            // built inside StartVPN, and this also covers a reused setup.
            socksAddress?.let { applySocksAddress(it) }
            // TODO(gomobile): Mobile.startVPN() — confirm it returns once the
            // tunnel is *starting* rather than blocking until connected; if it
            // blocks, stopVPN() below waits behind coreLock for its duration.
            Mobile.startVPN()
        }
    }

    fun stopVPN() {
        synchronized(coreLock) {
            // TODO(gomobile): Mobile.stopVPN(). Must stay safe to call when the
            // core was never started / already stopped; callers runCatching it.
            Mobile.stopVPN()
        }
    }

    fun isVPNConnected(): Boolean {
        // TODO(gomobile): Mobile.isVPNConnected(). TODO(spike): confirm this is
        // true in a novpn build once the box is up (no TUN exists to be "the VPN").
        return Mobile.isVPNConnected()
    }

    /**
     * Connects to one specific server tag, or switches to it live when the
     * tunnel is already up (upstream `vpn_tunnel.ConnectToServer`: connected
     * → SelectServer, otherwise ConnectVPN with the tag). The SOCKS address
     * is re-applied first for the not-yet-connected case, exactly like
     * [startVPN], because this path can be the one that builds the box.
     */
    fun connectToServer(tag: String) {
        synchronized(coreLock) {
            socksAddress?.let { applySocksAddress(it) }
            Mobile.connectToServer(tag)
        }
    }

    /**
     * Raw JSON array of the core's servers (`Mobile.getAvailableServers()`,
     * Radiance IPC `GET /servers`). Contains outbound options with server
     * credentials: callers must parse out only tag/type/location and never
     * log or persist the raw payload.
     */
    fun getAvailableServers(): String = Mobile.getAvailableServers().orEmpty()

    // TODO(gomobile): utils.FlutterEventEmitter shape. Guessed as a single
    // emitEvent(String) callback; the payload is forwarded untouched and
    // LanternController decides what is safe to log (event name only).
    private val eventEmitter = object : FlutterEventEmitter {
        override fun sendEvent(event: FlutterEvent?) {
            val type = event?.type
            if (!type.isNullOrBlank()) runCatching { onEvent?.invoke(type) }
        }
    }

    /**
     * `utils.PlatformInterface`: sing-box's `libbox.PlatformInterface` plus
     * `restartService()`/`postServiceClose()` (PLAN.md §2). The libbox half is
     * SingBoxEngine's implementation reduced to what a `novpn` core can reach:
     * socket protection, default-interface monitoring, and interface listing.
     * `openTun` must never be called (the core has no TUN in this build) and
     * throws if it is, rather than silently building a second TUN that would
     * fight NrgVpnService's.
     *
     * TODO(gomobile): confirm the generated interface really extends
     * libbox.PlatformInterface (vs. duplicating its methods with utils.* types),
     * and the exact restartService/postServiceClose signatures.
     */
    private val platform = object : PlatformInterface {
        override fun restartService() {
            runCatching { hooks?.restartService() }
        }

        override fun postServiceClose() {
            runCatching { hooks?.postServiceClose() }
        }

        override fun localDNSTransport(): LocalDNSTransport? = null

        override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

        override fun autoDetectInterfaceControl(fd: Int) {
            val protect = hooks?.protect(fd) ?: true
            if (!protect) throw IOException("protect($fd) failed")
        }

        override fun openTun(options: TunOptions): Int =
            throw IOException("Lantern core is built novpn and must not open a TUN")

        override fun findConnectionOwner(
            ipProtocol: Int,
            sourceAddress: String,
            sourcePort: Int,
            destinationAddress: String,
            destinationPort: Int,
        ): ConnectionOwner = throw UnsupportedOperationException("connection owner lookup not supported")

        override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) =
            startInterfaceMonitor(listener)

        override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) =
            stopInterfaceMonitor()

        override fun getInterfaces(): NetworkInterfaceIterator = networkInterfaces()

        override fun underNetworkExtension(): Boolean = false
        override fun includeAllNetworks(): Boolean = false

        override fun readWIFIState(): WIFIState? = null

        override fun clearDNSCache() = Unit

        // The core has no business posting its own notifications; NrgVpnService
        // owns the foreground notification. Drop them.
        override fun sendNotification(notification: Notification) = Unit
        override fun cancelNotification(identifier: String, typeID: Int) = Unit

        override fun startNeighborMonitor(listener: NeighborUpdateListener?) = Unit
        override fun closeNeighborMonitor(listener: NeighborUpdateListener?) = Unit
        override fun registerMyInterface(name: String) = Unit

        override fun usePlatformShell(): Boolean = false
        override fun checkPlatformShell() = throw UnsupportedOperationException("no shell on this platform")
        override fun openShellSession(
            user: PlatformUser?,
            command: String?,
            environ: StringIterator?,
            term: String?,
            rows: Int,
            cols: Int,
        ): ShellSession = throw UnsupportedOperationException("no shell on this platform")

        override fun lookupUser(username: String?): PlatformUser =
            throw UnsupportedOperationException("no users")
        override fun lookupSFTPServer(): String = throw UnsupportedOperationException("no SFTP server")
        override fun readSystemSSHHostKey(): String = throw UnsupportedOperationException("no SSH host key")

        override fun tailscaleHostname(): String = Build.MODEL.orEmpty().ifBlank { "android" }

        override fun usePlatformBridge(): Boolean = false
        override fun createBridge(options: BridgeOptions?): BridgeSession =
            throw UnsupportedOperationException("bridges need root")

        // sing-box-minimal's PlatformInterface has no AutoRedirect (that was
        // the newer project sing-box) and instead requires useProcFS:
        // /proc/net is readable only before Android 10, same as upstream
        // Lantern/sing-box-android.
        override fun useProcFS(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
    }

    /**
     * `mobile.AndroidPlatformInterface` for [Mobile.startAndroidIPCServer]:
     * same libbox half as [platform], but `restartService` returns Boolean
     * (false is reserved for "Stop took over" upstream; our hook is
     * log-only, so always report true).
     */
    private val androidPlatform = object :
        AndroidPlatformInterface,
        libbox.PlatformInterface by platform {
        override fun restartService(): Boolean {
            runCatching { hooks?.restartService() }
            return true
        }

        override fun postServiceClose() {
            runCatching { hooks?.postServiceClose() }
        }
    }

    @Volatile private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var reportedNetwork: Network? = null

    /**
     * Reports the *physical* default interface to the core, never a VPN's.
     *
     * Since Android P, `registerDefaultNetworkCallback` reports the VPN's own
     * tun as the default network to the VPN app itself. NrgVpnService
     * establishes its TUN before starting Lantern, so the old monitor fed
     * sing-box that tun as its default interface while [networkInterfaces]
     * excludes VPN transports — leaving the core with "no available network
     * interface" for every outbound dial (run #41 log: direct DNS and
     * samizdat dials failing that way while the tunnel reported connected,
     * and no site opening through it). Upstream Lantern's
     * DefaultNetworkListener documents exactly this trap.
     *
     * The request keeps the builder's default NOT_VPN + TRUSTED capabilities,
     * so both registration paths exclude VPNs: best-matching on API 31+,
     * requestNetwork on 28–30 (held while the monitor runs, like upstream).
     * Below 28 there is no such path, so the default callback is used and
     * VPN networks are filtered in [report] instead.
     */
    private fun startInterfaceMonitor(listener: InterfaceUpdateListener) {
        val context = appContext ?: return
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        stopInterfaceMonitor()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = report(cm, network, listener)
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
                report(cm, network, listener)

            override fun onLinkPropertiesChanged(
                network: Network,
                lp: android.net.LinkProperties,
            ) = report(cm, network, listener)

            override fun onLost(network: Network) {
                if (reportedNetwork == network) {
                    reportedNetwork = null
                    listener.updateDefaultInterface("", -1, false, false)
                }
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
            .build()
        val handler = Handler(Looper.getMainLooper())
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                cm.registerBestMatchingNetworkCallback(request, callback, handler)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ->
                cm.requestNetwork(request, callback, handler)
            else -> cm.registerDefaultNetworkCallback(callback)
        }
        networkCallback = callback
        // Seed immediately with the current physical network so the box can
        // dial before the first callback lands.
        physicalDefaultNetwork(cm)?.let { report(cm, it, listener) }
    }

    private fun physicalDefaultNetwork(cm: ConnectivityManager): Network? {
        fun isPhysical(network: Network): Boolean {
            val caps = cm.getNetworkCapabilities(network) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        cm.activeNetwork?.takeIf(::isPhysical)?.let { return it }
        @Suppress("DEPRECATION")
        return cm.allNetworks.firstOrNull(::isPhysical)
    }

    private fun report(cm: ConnectivityManager, network: Network, listener: InterfaceUpdateListener) {
        val caps = cm.getNetworkCapabilities(network) ?: return
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return
        val lp = cm.getLinkProperties(network) ?: return
        val name = lp.interfaceName ?: return
        val index = interfaceIndex(name)
        if (index <= 0) return
        val expensive = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        if (reportedNetwork != network) {
            Log.i(TAG, "default interface $name (index $index)")
            LogBus.append("I/LANTERN default interface $name")
        }
        reportedNetwork = network
        listener.updateDefaultInterface(name, index, expensive, false)
    }

    /**
     * `NetworkInterface.getByName` relies on the interface-enumeration
     * syscall, restricted on some Android versions/ROMs; `Os.if_nametoindex`
     * recovers the index there (upstream DefaultNetworkMonitor does the same,
     * otherwise every outbound fails to bind).
     */
    private fun interfaceIndex(name: String): Int {
        runCatching { java.net.NetworkInterface.getByName(name)?.index }
            .getOrNull()?.let { return it }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { Os.if_nametoindex(name) }.getOrDefault(0)
        } else {
            0
        }
    }

    private fun stopInterfaceMonitor() {
        val callback = networkCallback ?: return
        networkCallback = null
        reportedNetwork = null
        runCatching {
            appContext?.getSystemService(ConnectivityManager::class.java)
                ?.unregisterNetworkCallback(callback)
        }
    }

    @Suppress("DEPRECATION")
    private fun networkInterfaces(): NetworkInterfaceIterator {
        val cm = appContext?.getSystemService(ConnectivityManager::class.java)
        val result = mutableListOf<libbox.NetworkInterface>()
        cm?.allNetworks?.forEach { network ->
            val lp = cm.getLinkProperties(network) ?: return@forEach
            val caps = cm.getNetworkCapabilities(network) ?: return@forEach
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@forEach
            val name = lp.interfaceName ?: return@forEach
            // getByName can return null where interface enumeration is
            // restricted; dropping the entry then leaves sing-box with "no
            // available network interface" (upstream FD #176099). Build the
            // entry from ConnectivityManager + if_nametoindex instead.
            val ni = runCatching { java.net.NetworkInterface.getByName(name) }.getOrNull()
            val index = ni?.index ?: interfaceIndex(name)
            if (index <= 0) return@forEach
            result += libbox.NetworkInterface().apply {
                this.index = index
                mtu = lp.mtu.takeIf { it > 0 }
                    ?: ni?.let { runCatching { it.mtu }.getOrNull() } ?: 1500
                this.name = name
                addresses = strings(lp.linkAddresses.map { "${it.address.hostAddress?.substringBefore('%')}/${it.prefixLength}" })
                flags = if (ni != null) linkFlags(ni)
                else IFF_UP or IFF_RUNNING or IFF_MULTICAST
                type = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Libbox.InterfaceTypeWIFI
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Libbox.InterfaceTypeCellular
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Libbox.InterfaceTypeEthernet
                    else -> Libbox.InterfaceTypeOther
                }
                dnsServer = strings(lp.dnsServers.mapNotNull { it.hostAddress })
                gateway = strings(lp.routes.filter { it.isDefaultRoute }.mapNotNull { it.gateway?.hostAddress })
                metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            }
        }
        val iterator = result.iterator()
        return object : NetworkInterfaceIterator {
            override fun hasNext(): Boolean = iterator.hasNext()
            override fun next(): libbox.NetworkInterface = iterator.next()
        }
    }

    private fun linkFlags(ni: java.net.NetworkInterface): Int = runCatching {
        var flags = 0
        if (ni.isUp) flags = flags or IFF_UP or IFF_RUNNING
        if (ni.isLoopback) flags = flags or IFF_LOOPBACK
        if (ni.isPointToPoint) flags = flags or IFF_POINTOPOINT
        if (ni.supportsMulticast()) flags = flags or IFF_MULTICAST
        if (ni.interfaceAddresses.any { it.broadcast != null }) flags = flags or IFF_BROADCAST
        flags
    }.getOrDefault(0)

    private fun strings(values: List<String>): StringIterator {
        val iterator = values.iterator()
        return object : StringIterator {
            override fun hasNext(): Boolean = iterator.hasNext()
            override fun len(): Int = values.size
            override fun next(): String = iterator.next()
        }
    }

    private const val IFF_UP = 0x1
    private const val IFF_BROADCAST = 0x2
    private const val IFF_LOOPBACK = 0x8
    private const val IFF_POINTOPOINT = 0x10
    private const val IFF_RUNNING = 0x40
    private const val IFF_MULTICAST = 0x1000
}
