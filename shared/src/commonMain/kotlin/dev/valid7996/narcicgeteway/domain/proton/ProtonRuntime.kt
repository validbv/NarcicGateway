package dev.valid7996.narcicgeteway.domain.proton

import dev.valid7996.narcicgeteway.domain.config.Protocol
import dev.valid7996.narcicgeteway.domain.config.ServerConfig
import dev.valid7996.narcicgeteway.domain.config.TransportConfig
import dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import dev.valid7996.narcicgeteway.core.LogBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.Closeable

interface ProtonRelayHandle : Closeable {
    val localUdpPort: Int
    fun activeRouteLabel(): String?
}

data class ProtonTakeOutcome(
    val addedOrUpdated: Int,
    val totalCount: Int,
    val messageFa: String,
)

/**
 * Persistent state, WireGuard Xray builder, Stealth relay hook, and WebView/cookie auth bridge
 * for Proton VPN across Android and Desktop.
 */
object ProtonRuntime {
    private const val STORE_KEY = "proton_settings_v1"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

    @kotlin.concurrent.Volatile
    private var kvStore: KeyValueStore? = null

    private val _settings = MutableStateFlow(ProtonSettings())
    val settings: StateFlow<ProtonSettings> = _settings.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val _browserAuthOpen = MutableStateFlow(false)
    val browserAuthOpen: StateFlow<Boolean> = _browserAuthOpen.asStateFlow()

    @kotlin.concurrent.Volatile
    var takeFromCookiesAction: (
        suspend (uid: String?, cookieHeader: String, appVersion: String, userAgent: String) -> Result<ProtonTakeOutcome>
    )? = null

    /** Credentialless guest sync: creates/refreshes a guest session and loads Tier-0 servers. */
    @kotlin.concurrent.Volatile
    var takeAsGuestAction: (suspend () -> Result<ProtonTakeOutcome>)? = null

    /**
     * Cold-start bootstrap for guest sync: when nothing is connected,
     * direct DoH/system DNS to vpn-api.proton.me are filtered (device-proven
     * in Iran, 2026-12-29: all resolvers timed out), so the platform
     * starts a free no-account engine (Lantern, device-proven) proxy-only
     * just for the sync and returns its SOCKS port plus a release that
     * restores the user's previous state (disconnects the bootstrap
     * engine when the user had nothing connected). Returns null when an
     * engine is already active or bootstrap is unavailable.
     */
    class BootstrapHandle(val socksPort: Int, val release: () -> Unit)

    @kotlin.concurrent.Volatile
    var bootstrapTunnelAction: (suspend () -> BootstrapHandle?)? = null

    @kotlin.concurrent.Volatile
    var importConfAction: ((confText: String, fileName: String?) -> Result<ProtonProfile>)? = null

    @kotlin.concurrent.Volatile
    var signOutAction: (() -> Unit)? = null

    @kotlin.concurrent.Volatile
    var startRelayAction: ((ProtonProfile) -> ProtonRelayHandle)? = null

    fun install(store: KeyValueStore) {
        kvStore = store
        val decoded = store.getString(STORE_KEY)?.let { raw ->
            runCatching { json.decodeFromString(ProtonSettings.serializer(), raw) }.getOrNull()
        }
        _settings.value = decoded ?: ProtonSettings()
    }

    fun updateSettings(transform: (ProtonSettings) -> ProtonSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        kvStore?.putString(STORE_KEY, json.encodeToString(ProtonSettings.serializer(), next))
    }

    /**
     * Durable app-level scope for guest sync. Device-proven failure: the
     * panel launched sync from `rememberCoroutineScope`, so leaving the
     * composition killed it mid-flight (ForgottenCoroutineScopeException)
     * and no servers ever landed. UI only observes [syncing]/settings and
     * receives the result callback; the work itself outlives the panel.
     */
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @kotlin.concurrent.Volatile
    private var guestJob: Job? = null

    /**
     * Start guest sync on [syncScope]; [onResult] runs on an IO thread.
     * Returns false when a sync is already running (callback not invoked)
     * or the guest module is not installed yet.
     */
    fun launchGuestSync(onResult: (Result<ProtonTakeOutcome>) -> Unit): Boolean {
        val take = takeAsGuestAction ?: return false
        if (guestJob?.isActive == true) {
            LogBus.append("I/ProtonGuestSync already running; ignoring duplicate start")
            return false
        }
        guestJob = syncScope.launch {
                LogBus.append("I/ProtonGuestSync started (durable scope)")
                val result = take()
                result.onSuccess {
                    LogBus.append("I/ProtonGuestSync done addedOrUpdated=${it.addedOrUpdated} total=${it.totalCount}")
                }.onFailure {
                    LogBus.append("W/ProtonGuestSync failed: ${it.javaClass.simpleName}: ${it.message}")
                }
            runCatching { onResult(result) }
        }
        return true
    }

    fun setSyncing(value: Boolean) {
        _syncing.value = value
    }

    fun openBrowserAuth() {
        _browserAuthOpen.value = true
    }

    fun closeBrowserAuth() {
        _browserAuthOpen.value = false
    }

    fun buildWireGuardXrayJson(
        proton: ProtonProfile,
        endpointHost: String,
        endpointPort: Int,
        options: XrayJsonBuilder.BuildOptions = XrayJsonBuilder.BuildOptions(),
        forSpeedtest: Boolean = false,
    ): String {
        val server = ServerConfig(
            protocol = Protocol.WIREGUARD,
            remark = proton.logicalName.ifBlank { "Proton VPN" },
            address = endpointHost,
            port = endpointPort,
            secretKey = proton.privateKey,
            peerPublicKey = proton.wgPublicKey,
            localAddresses = listOf(proton.localAddress.ifBlank { "10.2.0.2/32" }),
            dnsServers = listOf(proton.dns.ifBlank { "10.2.0.1" }),
            wireguardKeepalive = 25,
            wireguardMtu = 1280,
            transport = TransportConfig(network = "wireguard"),
        )
        return XrayJsonBuilder.build(server, options = options, forSpeedtest = forSpeedtest)
    }
}
