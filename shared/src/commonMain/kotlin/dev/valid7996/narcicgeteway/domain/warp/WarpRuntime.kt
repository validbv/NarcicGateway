package dev.valid7996.narcicgeteway.domain.warp

import dev.valid7996.narcicgeteway.domain.config.WarpProfile
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Persisted cross-platform runtime state for Cloudflare WARP across Android & Desktop,
 * mirroring Blackdey's PoW settings, identity status, learned path memory, and live status.
 */
object WarpRuntime {
    private const val KEY_SETTINGS = "warp_settings_v1"
    private const val KEY_LAST_CONNECT = "warp_last_connect_v1"
    private const val KEY_REMEMBERED_OUTER = "warp_remembered_outer_v1"

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var store: KeyValueStore? = null

    private val _coreAvailable = MutableStateFlow(false)
    val coreAvailable: StateFlow<Boolean> = _coreAvailable.asStateFlow()

    private val _settings = MutableStateFlow(WarpProfile().validated())
    val settings: StateFlow<WarpProfile> = _settings.asStateFlow()

    private val _identity = MutableStateFlow(WarpIdentityStatus())
    val identity: StateFlow<WarpIdentityStatus> = _identity.asStateFlow()

    private val _lastConnect = MutableStateFlow(WarpLastConnect())
    val lastConnect: StateFlow<WarpLastConnect> = _lastConnect.asStateFlow()

    private val _learnedPath = MutableStateFlow(WarpLearnedPath())
    val learnedPath: StateFlow<WarpLearnedPath> = _learnedPath.asStateFlow()

    private val _rememberedOuter = MutableStateFlow<String?>(null)
    val rememberedOuter: StateFlow<String?> = _rememberedOuter.asStateFlow()

    private val _statusDetail = MutableStateFlow<String?>(null)
    val statusDetail: StateFlow<String?> = _statusDetail.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    fun attachStore(kv: KeyValueStore) {
        store = kv
        _settings.value = kv.getString(KEY_SETTINGS)?.let { raw ->
            runCatching { json.decodeFromString(WarpProfile.serializer(), raw).validated() }.getOrNull()
        } ?: WarpProfile().validated()
        _lastConnect.value = kv.getString(KEY_LAST_CONNECT)?.let { raw ->
            runCatching { json.decodeFromString(WarpLastConnect.serializer(), raw) }.getOrNull()
        } ?: WarpLastConnect()
        _rememberedOuter.value = kv.getString(KEY_REMEMBERED_OUTER)
            ?.trim()?.lowercase()?.takeIf { it in WarpProfile.OUTER_LADDER }
    }

    fun setCoreAvailable(available: Boolean) {
        _coreAvailable.value = available
    }

    fun updateSettings(transform: (WarpProfile) -> WarpProfile): WarpProfile {
        val updated = transform(_settings.value).validated()
        _settings.value = updated
        store?.putString(KEY_SETTINGS, json.encodeToString(WarpProfile.serializer(), updated))
        return updated
    }

    /** Combines global Cloudflare WARP transport/fingerprint settings with the selected profile's exit target. */
    fun effectiveProfile(profileSettings: WarpProfile): WarpProfile {
        val current = _settings.value.validated()
        return current.copy(
            exitMode = WarpProfile.normalizeExitMode(profileSettings.exitMode),
            exitCountryCode = WarpProfile.normalizeCountryCode(profileSettings.exitCountryCode),
        )
    }

    fun setIdentity(status: WarpIdentityStatus) {
        _identity.value = status
    }

    fun setLearnedPath(path: WarpLearnedPath) {
        _learnedPath.value = path
    }

    fun setRememberedOuter(protocol: String?) {
        val normalized = protocol?.trim()?.lowercase()?.takeIf { it in WarpProfile.OUTER_LADDER }
        _rememberedOuter.value = normalized
        if (normalized == null) {
            store?.remove(KEY_REMEMBERED_OUTER)
        } else {
            store?.putString(KEY_REMEMBERED_OUTER, normalized)
        }
    }

    fun recordLastConnect(connect: WarpLastConnect) {
        _lastConnect.value = connect
        store?.putString(KEY_LAST_CONNECT, json.encodeToString(WarpLastConnect.serializer(), connect))
        if (connect.protocol in WarpProfile.OUTER_LADDER) {
            setRememberedOuter(connect.protocol)
        }
    }

    fun setStatusDetail(detail: String?) {
        _statusDetail.value = detail?.takeIf { it.isNotBlank() }
    }

    fun setBusy(value: Boolean) {
        _busy.value = value
    }

    fun appendLog(line: String) {
        val clean = line.trim()
        if (clean.isEmpty()) return
        val next = (_logs.value + clean).takeLast(120)
        _logs.value = next
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }
}
