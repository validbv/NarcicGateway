package dev.valid7996.narcicgeteway.domain.veepn

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * VeePN free guest engine, independently rewritten for NarcicGateway.
 *
 * One selectable profile per free location (region). The profile itself
 * carries no credentials: the guest token and the per-server proxy
 * credentials live only in [VeepnRuntime]'s encrypted store (Android
 * KeyStore AES-GCM on Android; never persisted in plain text, never
 * logged, never put in a share link).
 */
@Serializable
data class VeepnProfile(
    val region: String = "nl",
    val countryCode: String = "NL",
    val locationName: String = "Netherlands",
) {
    val isValid: Boolean get() = region.isNotBlank()
}

@Serializable
data class VeepnLocation(
    val region: String,
    val name: String,
    val countryCode: String,
)

/** One HTTPS CONNECT proxy endpoint of a region. Credentials stay in memory / encrypted cache only. */
@Serializable
data class VeepnServer(
    val address: String,
    val port: Int,
    val username: String,
    val password: String,
)

@Serializable
internal data class VeepnGuestState(
    val udid: String = "",
    val token: String = "",
    val tokenFetchedAt: Long = 0L,
    val lastSyncedAt: Long = 0L,
    val optimalRegion: String = "",
    /** region -> servers, with the fetch time in [serversFetchedAt]. */
    val serversByRegion: Map<String, List<VeepnServer>> = emptyMap(),
    val serversFetchedAt: Map<String, Long> = emptyMap(),
)

data class VeepnSyncOutcome(
    val locations: Int,
    val readyRegions: Int,
    val messageFa: String,
    val messageEn: String = "$locations free VeePN locations loaded ($readyRegions ready)",
)

object VeepnBuiltInServers {
    const val SUBSCRIPTION_ID = "builtin-veepn"
    const val SUBSCRIPTION_NAME = "VeePN"

    /** Known free locations; the live guest list replaces these on sync. */
    val defaultLocations: List<VeepnLocation> = listOf(
        VeepnLocation("nl", "Netherlands", "NL"),
        VeepnLocation("fr-prs", "France · Paris", "FR"),
        VeepnLocation("gb-lnd", "United Kingdom · London", "GB"),
        VeepnLocation("ru-spb", "Russia · Saint Petersburg", "RU"),
        VeepnLocation("sg", "Singapore", "SG"),
        VeepnLocation("us-va", "USA · Virginia", "US"),
        VeepnLocation("us-or", "USA · Oregon", "US"),
    )

    fun entryId(region: String): String = "builtin-veepn-$region"

    fun toProfile(location: VeepnLocation, addedAt: Long, existing: VpnProfile? = null): VpnProfile =
        VpnProfile(
            id = entryId(location.region),
            name = "VeePN · ${location.name}",
            protocol = "VEEPN",
            address = "veepn-guest",
            port = 0,
            transportLabel = "VeePN guest · HTTPS proxy",
            source = dev.valid7996.narcicgeteway.domain.config.ProfileSource.Veepn(
                VeepnProfile(
                    region = location.region,
                    countryCode = location.countryCode,
                    locationName = location.name,
                ),
            ),
            addedAt = existing?.addedAt ?: addedAt,
            subscriptionId = SUBSCRIPTION_ID,
            lastPingMs = existing?.lastPingMs,
            countryCode = location.countryCode.lowercase(),
            bytesDown = existing?.bytesDown ?: 0L,
            bytesUp = existing?.bytesUp ?: 0L,
            pinned = existing?.pinned ?: false,
        )

    fun defaultProfiles(addedAt: Long): List<VpnProfile> =
        defaultLocations.map { toProfile(it, addedAt) }
}

object VeepnRuntime {
    private const val STORE_KEY = "veepn_guest_v1"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @kotlin.concurrent.Volatile
    private var kvStore: KeyValueStore? = null

    /**
     * Platform cipher hooks (Android KeyStore AES-GCM). When absent the
     * guest state is kept in memory only and never written in plain text.
     */
    @kotlin.concurrent.Volatile
    var encryptAction: ((String) -> String?)? = null

    @kotlin.concurrent.Volatile
    var decryptAction: ((String) -> String?)? = null

    private val _state = MutableStateFlow(VeepnGuestState())
    internal val state: StateFlow<VeepnGuestState> = _state.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    val lastSyncedAt: Long get() = _state.value.lastSyncedAt
    val hasGuestToken: Boolean get() = _state.value.token.isNotBlank()
    val optimalRegion: String get() = _state.value.optimalRegion
    val cachedRegions: Set<String>
        get() = _state.value.serversByRegion.filterValues { it.isNotEmpty() }.keys

    fun hasCachedServers(region: String): Boolean =
        _state.value.serversByRegion[region].orEmpty().isNotEmpty()

    /** Guest ping/connect can only run once token + region credentials exist. */
    fun guestReady(region: String): Boolean = hasGuestToken && hasCachedServers(region)

    internal fun setLastError(message: String?) {
        _lastError.value = message
    }

    /** Cold-start bootstrap (Lantern proxy-only) for guest sync, same contract as Proton's. */
    class BootstrapHandle(val socksPort: Int, val release: () -> Unit)

    @kotlin.concurrent.Volatile
    var bootstrapTunnelAction: (suspend () -> BootstrapHandle?)? = null

    @kotlin.concurrent.Volatile
    var syncAction: (suspend () -> Result<VeepnSyncOutcome>)? = null

    fun install(store: KeyValueStore) {
        kvStore = store
        val raw = store.getString(STORE_KEY)
        val decoded = raw?.let { cipherText ->
            decryptAction?.invoke(cipherText)?.let { plain ->
                runCatching { json.decodeFromString(VeepnGuestState.serializer(), plain) }.getOrNull()
            }
        }
        _state.value = decoded ?: VeepnGuestState()
    }

    internal fun update(transform: (VeepnGuestState) -> VeepnGuestState) {
        val next = transform(_state.value)
        _state.value = next
        val store = kvStore ?: return
        val encrypt = encryptAction ?: return // never persist secrets unencrypted
        val cipherText = runCatching {
            encrypt(json.encodeToString(VeepnGuestState.serializer(), next))
        }.getOrNull() ?: return
        store.putString(STORE_KEY, cipherText)
    }

    internal fun udid(): String {
        val current = _state.value.udid
        if (current.isNotBlank()) return current
        val fresh = UUID.randomUUID().toString()
        update { it.copy(udid = fresh) }
        return fresh
    }

    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @kotlin.concurrent.Volatile
    private var syncJob: Job? = null

    private val ensureSyncMutex = Mutex()

    @kotlin.concurrent.Volatile
    private var lastEnsureSyncAttemptAt: Long = 0L

    @kotlin.concurrent.Volatile
    private var lastEnsureSyncSucceeded: Boolean = false

    /**
     * Coalesced automatic guest sync for ping: the first caller runs the
     * real sync (direct API first, Lantern proxy-only bootstrap when the
     * API/DNS path is filtered); concurrent ping-all callers wait on the
     * mutex and then reuse the outcome instead of each starting a sync.
     * A failed attempt is also reused for a minute so seven locations do
     * not each bootstrap Lantern. Returns true only when the guest state
     * is actually usable for [region] afterwards.
     */
    suspend fun ensureGuestSynced(region: String, force: Boolean = false): Boolean {
        if (!force && guestReady(region)) return true
        val sync = syncAction ?: return false
        return ensureSyncMutex.withLock {
            if (!force && guestReady(region)) return@withLock true
            // A manual Continue-as-guest sync may already be running.
            syncJob?.takeIf { it.isActive }?.join()
            if (!force && guestReady(region)) return@withLock true
            val now = System.currentTimeMillis()
            if (now - lastEnsureSyncAttemptAt < 60_000L) {
                return@withLock lastEnsureSyncSucceeded && guestReady(region)
            }
            lastEnsureSyncAttemptAt = now
            _syncing.value = true
            try {
                val result = try {
                    sync()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
                lastEnsureSyncSucceeded = result.isSuccess && guestReady(region)
                if (!lastEnsureSyncSucceeded) {
                    LogBus.append(
                        "W/VeepnGuestSync auto-sync for ping did not produce usable guest state " +
                            "region=$region error=${result.exceptionOrNull()?.javaClass?.simpleName}",
                    )
                }
                lastEnsureSyncSucceeded
            } finally {
                _syncing.value = false
            }
        }
    }

    /** Durable guest sync; returns false when already running or not installed. */
    fun launchGuestSync(onResult: (Result<VeepnSyncOutcome>) -> Unit): Boolean {
        val sync = syncAction ?: return false
        if (syncJob?.isActive == true) {
            LogBus.append("I/VeepnGuestSync already running; ignoring duplicate start")
            return false
        }
        _syncing.value = true
        syncJob = syncScope.launch {
            val result = runCatching { sync() }.getOrElse { Result.failure(it) }
            _syncing.value = false
            onResult(result)
        }
        return true
    }
}

/** Guest sync: locations (selectable profiles) + per-region server credentials cached encrypted. */
class VeepnActions(private val repository: ConfigRepository) {
    fun installHooks() {
        VeepnRuntime.syncAction = { syncGuest() }
    }

    suspend fun syncGuest(): Result<VeepnSyncOutcome> {
        // Direct first; on a censored network / dead tunnel DNS fall back
        // to a Lantern proxy-only bootstrap just for the API calls, then
        // restore state. The bootstrap must stay up for the credential
        // prefetch too: fetching locations through Lantern and then
        // credentials direct was exactly how locations arrived with no
        // usable servers and every ping showed Timeout.
        var bootstrap: VeepnRuntime.BootstrapHandle? = null
        try {
            val direct = runCatching { VeepnClient.syncLocations(socksPort = null) }
            val locations = direct.getOrNull() ?: run {
                val handle = VeepnRuntime.bootstrapTunnelAction?.invoke()
                    ?: return Result.failure(
                        direct.exceptionOrNull() ?: IllegalStateException("VeePN guest sync failed"),
                    )
                bootstrap = handle
                try {
                    VeepnClient.syncLocations(socksPort = handle.socksPort)
                } catch (e: Exception) {
                    return Result.failure(e)
                }
            }
            repository.syncVeepnServers(locations)
            // Prefetch credentials per region in parallel so connect/ping
            // work right away (and after an app restart, from the encrypted cache).
            val cachedRegions = prefetchRegionsParallel(locations, socksPort = bootstrap?.socksPort)
            if (cachedRegions.size < locations.size && bootstrap == null) {
                // Locations came direct but credential calls did not (API
                // filtered / tunnel DNS dead): retry only the missing
                // regions through a Lantern bootstrap.
                val handle = VeepnRuntime.bootstrapTunnelAction?.invoke()
                bootstrap = handle
                if (handle != null) {
                    val missing = locations.filter { it.region !in cachedRegions }
                    cachedRegions += prefetchRegionsParallel(missing, socksPort = handle.socksPort)
                }
            }
            LogBus.append(
                "I/VeepnGuestSync locations=${locations.size} credentialRegions=${cachedRegions.size}",
            )
            if (cachedRegions.isEmpty()) {
                val msg = "VeePN guest locations loaded but server credentials could not be fetched. " +
                    "Connect an engine first and continue as guest again."
                VeepnRuntime.setLastError(msg)
                return Result.failure(IllegalStateException(msg))
            }
            VeepnRuntime.setLastError(null)
            return Result.success(
                VeepnSyncOutcome(
                    locations = locations.size,
                    readyRegions = cachedRegions.size,
                    messageFa = "${locations.size} مکان رایگان مهمان VeePN بارگذاری شد (${cachedRegions.size} آماده)",
                    messageEn = "${locations.size} free VeePN locations loaded (${cachedRegions.size} ready)",
                ),
            )
        } catch (e: Exception) {
            VeepnRuntime.setLastError(e.message ?: e.javaClass.simpleName)
            throw e
        } finally {
            bootstrap?.release()
        }
    }

    private fun prefetchRegionsParallel(
        locations: List<VeepnLocation>,
        socksPort: Int?,
    ): MutableSet<String> {
        val ready = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        if (locations.isEmpty()) return ready
        val pool = java.util.concurrent.Executors.newFixedThreadPool(minOf(6, locations.size))
        try {
            val futures = locations.map { location ->
                pool.submit {
                    val ok = runCatching {
                        VeepnClient.ensureServers(
                            location.region,
                            socksPort = socksPort,
                            forceRefresh = true,
                        )
                    }.isSuccess
                    if (ok) ready += location.region
                }
            }
            for (future in futures) {
                runCatching { future.get(60, java.util.concurrent.TimeUnit.SECONDS) }
            }
        } finally {
            pool.shutdownNow()
        }
        return ready.toMutableSet()
    }
}
