package dev.valid7996.narcicgeteway.domain.outline

import dev.valid7996.narcicgeteway.domain.config.ConfigParser
import dev.valid7996.narcicgeteway.domain.config.Protocol
import dev.valid7996.narcicgeteway.domain.config.SecurityConfig
import dev.valid7996.narcicgeteway.domain.config.ServerConfig
import dev.valid7996.narcicgeteway.domain.config.TransportConfig
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Shared persistent settings and Xray config synthesis for Outline (straight `ss://` and
 * Cloudflare WARP `dialerProxy` carrier mode).
 */
object OutlineRuntime {
    private const val STORE_KEY = "outline_settings_v1"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

    @kotlin.concurrent.Volatile
    private var kvStore: KeyValueStore? = null

    private val _settings = MutableStateFlow(OutlineSettings())
    val settings: StateFlow<OutlineSettings> = _settings.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    @kotlin.concurrent.Volatile
    var syncAction: (suspend (force: Boolean) -> Result<OutlineSyncOutcome>)? = null

    @kotlin.concurrent.Volatile
    var ensureCarrierAction: (suspend () -> OutlineWarpCarrierConfig?)? = null

    @kotlin.concurrent.Volatile
    var importKeysAction: (suspend (rawText: String) -> Result<OutlineImportOutcome>)? = null

    @kotlin.concurrent.Volatile
    var viaCfUpdater: ((profileId: String, viaCf: Boolean, latencyMs: Int?) -> Unit)? = null

    data class OutlineImportOutcome(
        val addedCount: Int,
        val addedProfileIds: List<String>,
    )

    fun install(store: KeyValueStore) {
        kvStore = store
        val decoded = store.getString(STORE_KEY)?.let { raw ->
            runCatching { json.decodeFromString(OutlineSettings.serializer(), raw) }.getOrNull()
        }
        _settings.value = decoded ?: OutlineSettings()
    }

    fun updateSettings(transform: (OutlineSettings) -> OutlineSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        kvStore?.putString(STORE_KEY, json.encodeToString(OutlineSettings.serializer(), next))
    }

    fun setSyncing(value: Boolean) {
        _syncing.value = value
    }

    fun addTombstones(serverIds: Collection<String>, now: Long = System.currentTimeMillis()) {
        if (serverIds.isEmpty()) return
        updateSettings { cur ->
            val pruned = cur.tombstones.filterValues { now - it < OutlineBuiltInServers.TOMBSTONE_MS }
            val extra = serverIds.associateWith { now }
            cur.copy(tombstones = pruned + extra)
        }
    }

    fun removeTombstones(serverIds: Collection<String>) {
        if (serverIds.isEmpty()) return
        val drop = serverIds.toSet()
        updateSettings { cur ->
            cur.copy(tombstones = cur.tombstones.filterKeys { it !in drop })
        }
    }

    fun shouldUseCarrier(outline: OutlineProfile): Boolean = when (_settings.value.carrierMode) {
        OutlineCarrierMode.ALWAYS_WARP -> true
        OutlineCarrierMode.DIRECT_ONLY -> false
        OutlineCarrierMode.AUTO -> outline.viaCf
    }

    fun buildXrayConfigJson(
        outline: OutlineProfile,
        options: XrayJsonBuilder.BuildOptions = XrayJsonBuilder.BuildOptions(),
        forSpeedtest: Boolean = false,
        forceCarrier: Boolean = false,
    ): String {
        val ssServer = ConfigParser.parse(outline.uri)
        val useCarrier = forceCarrier || shouldUseCarrier(outline)
        if (!useCarrier) {
            return XrayJsonBuilder.build(ssServer, options = options, forSpeedtest = forSpeedtest)
        }
        val carrier = _settings.value.cachedCarrier?.toServerConfig()
            ?: return XrayJsonBuilder.build(ssServer, options = options, forSpeedtest = forSpeedtest)
        return XrayJsonBuilder.buildChainHops(
            hops = listOf(
                XrayJsonBuilder.ChainHop.Xray(carrier),
                XrayJsonBuilder.ChainHop.Xray(ssServer),
            ),
            options = options,
            forSpeedtest = forSpeedtest,
        )
    }

    fun carrierServerConfig(): ServerConfig? = _settings.value.cachedCarrier?.toServerConfig()

    private fun OutlineWarpCarrierConfig.toServerConfig(): ServerConfig {
        val isMasque = protocol.equals(Protocol.MASQUE.name, ignoreCase = true) ||
            protocol.equals("masque", ignoreCase = true)
        val localList = listOfNotNull(
            ipv4Address.takeIf { it.isNotBlank() },
            ipv6Address?.takeIf { it.isNotBlank() },
        ).ifEmpty { listOf("172.16.0.2/32") }
        return if (isMasque) {
            ServerConfig(
                protocol = Protocol.MASQUE,
                remark = "Outline WARP Carrier",
                address = address,
                port = port,
                peerPublicKey = publicKey,
                secretKey = privateKey,
                localAddresses = localList,
                wireguardMtu = mtu,
                transport = TransportConfig(network = "masque"),
                tls = SecurityConfig(security = "tls", sni = XrayJsonBuilder.WARP_MASQUE_SNI, alpn = "h3"),
            )
        } else {
            ServerConfig(
                protocol = Protocol.WIREGUARD,
                remark = "Outline WARP Carrier",
                address = address,
                port = port,
                peerPublicKey = publicKey,
                secretKey = privateKey,
                localAddresses = localList,
                reserved = reservedHex,
                wireguardMtu = mtu,
                transport = TransportConfig(network = "wireguard"),
            )
        }
    }
}
