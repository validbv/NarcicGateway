package dev.valid7996.narcicgeteway.domain.mitm

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * MITM domain-fronting engine, independently rewritten from the observed
 * behaviour of the reference client (no code or profile copied; that repo
 * has no licence). A local SOCKS5 front terminates TLS with a locally
 * generated CA the user installs themselves, then connects upstream with a
 * benign SNI and a fragmented ClientHello while keeping the real HTTP Host.
 * Apps that do not trust the user CA fall back to a plain TCP tunnel.
 *
 * Security: the CA private key never leaves the device, is generated on
 * first use, and can be regenerated/deleted from the panel. Upstream
 * certificates are verified against the system trust store and must name
 * the real host, the benign SNI, or a name the route allows — the
 * reference client's no-verify upstream is deliberately not copied.
 */
@Serializable
data class MitmProfile(
    val name: String = "MITM",
)

@Serializable
data class MitmSettings(
    /** Terminate TLS with the local CA; off = plain tunnel for everything. */
    val terminateTls: Boolean = true,
    /** .ir and private/LAN names go direct, never fronted. */
    val bypassIr: Boolean = true,
    /** race | oob | fragA | fragB */
    val shape: String = "race",
    /** Opt-in TCP urgent byte (MSG_OOB) for the oob shape; off by default for compatibility (matches x-vpn). */
    val oobUrgent: Boolean = false,
    /** Benign SNI for unlisted sites (blank falls back to example.com at dial time). */
    val defaultSni: String = "example.com",
    /** doh | system */
    val dnsMode: String = "doh",
    /** Extra suffixes, one per line or comma separated. */
    val customDirect: String = "",
    val customBlock: String = "",
    val customFront: String = "",
    /** SNI used for customFront suffixes; empty = defaultSni. */
    val customFrontSni: String = "",
    val connectTimeoutMs: Int = 10_000,
    val handshakeTimeoutMs: Int = 15_000,
) {
    fun normalized(): MitmSettings = copy(
        shape = shape.takeIf { it in SHAPES } ?: "race",
        dnsMode = dnsMode.takeIf { it in listOf("doh", "system") } ?: "doh",
        defaultSni = defaultSni.trim(),
        connectTimeoutMs = connectTimeoutMs.coerceIn(2_000, 60_000),
        handshakeTimeoutMs = handshakeTimeoutMs.coerceIn(2_000, 60_000),
    )

    companion object {
        val SHAPES = listOf("race", "oob", "fragA", "fragB")
    }
}

data class MitmLiveStats(
    val running: Boolean = false,
    val winnerShape: String = "",
    val fronted: Long = 0L,
    val fallback: Long = 0L,
    val blocked: Long = 0L,
)

data class MitmCaStatus(
    val exists: Boolean = false,
    val installed: Boolean = false,
    val fingerprint: String = "",
    val subject: String = "",
)

object MitmBuiltIn {
    const val SUBSCRIPTION_ID = "builtin-mitm"
    const val SUBSCRIPTION_NAME = "MITM"
    const val ENTRY_ID = "builtin-mitm-front"

    fun toProfile(addedAt: Long, existing: VpnProfile? = null): VpnProfile =
        VpnProfile(
            id = ENTRY_ID,
            name = "MITM · Domain Fronting",
            protocol = "MITM",
            address = "mitm-local",
            port = 0,
            transportLabel = "MITM · local CA · benign SNI",
            source = dev.valid7996.narcicgeteway.domain.config.ProfileSource.Mitm(MitmProfile()),
            addedAt = existing?.addedAt ?: addedAt,
            subscriptionId = SUBSCRIPTION_ID,
            lastPingMs = existing?.lastPingMs,
            bytesDown = existing?.bytesDown ?: 0L,
            bytesUp = existing?.bytesUp ?: 0L,
            pinned = existing?.pinned ?: false,
        )
}

object MitmRuntime {
    private const val STORE_KEY = "mitm_settings_v1"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @kotlin.concurrent.Volatile
    private var kvStore: KeyValueStore? = null

    private val _settings = MutableStateFlow(MitmSettings())
    val settings: StateFlow<MitmSettings> = _settings.asStateFlow()

    private val _caStatus = MutableStateFlow(MitmCaStatus())
    val caStatus: StateFlow<MitmCaStatus> = _caStatus.asStateFlow()

    private val _liveStats = MutableStateFlow(MitmLiveStats())
    val liveStats: StateFlow<MitmLiveStats> = _liveStats.asStateFlow()

    /** Platform CA actions (Android): each returns a user-facing message. */
    @kotlin.concurrent.Volatile
    var refreshCaAction: (() -> MitmCaStatus)? = null

    @kotlin.concurrent.Volatile
    var installCaAction: (() -> Unit)? = null

    @kotlin.concurrent.Volatile
    var regenerateCaAction: (() -> Unit)? = null

    @kotlin.concurrent.Volatile
    var deleteCaAction: (() -> Unit)? = null

    @kotlin.concurrent.Volatile
    var exportCaAction: (() -> Unit)? = null

    fun install(store: KeyValueStore) {
        kvStore = store
        val raw = store.getString(STORE_KEY)
        _settings.value = raw?.let {
            runCatching { json.decodeFromString(MitmSettings.serializer(), it) }.getOrNull()
        }?.normalized() ?: MitmSettings()
        refreshCa()
    }

    fun update(transform: (MitmSettings) -> MitmSettings) {
        val next = transform(_settings.value).normalized()
        _settings.value = next
        kvStore?.putString(STORE_KEY, json.encodeToString(MitmSettings.serializer(), next))
    }

    fun reset() {
        val next = MitmSettings()
        _settings.value = next
        kvStore?.putString(STORE_KEY, json.encodeToString(MitmSettings.serializer(), next))
    }

    internal fun updateStats(transform: (MitmLiveStats) -> MitmLiveStats) {
        _liveStats.value = transform(_liveStats.value)
    }

    internal fun resetStats(running: Boolean) {
        _liveStats.value = MitmLiveStats(running = running)
    }

    fun refreshCa() {
        refreshCaAction?.let { action ->
            runCatching { _caStatus.value = action() }
        }
    }

    fun installCa() {
        runCatching { installCaAction?.invoke() }
        refreshCa()
    }

    fun exportCa() {
        runCatching { exportCaAction?.invoke() }
        refreshCa()
    }

    fun regenerateCa() {
        runCatching { regenerateCaAction?.invoke() }
        refreshCa()
    }

    fun deleteCa() {
        runCatching { deleteCaAction?.invoke() }
        refreshCa()
    }

    fun ensureProfile(repository: ConfigRepository) {
        repository.ensureBuiltInMitmServers()
    }
}
