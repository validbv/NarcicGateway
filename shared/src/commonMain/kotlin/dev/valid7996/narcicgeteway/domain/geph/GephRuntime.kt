package dev.valid7996.narcicgeteway.domain.geph

import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Persisted cross-platform runtime state for Geph5 across Android & Desktop.
 * Mirrors Blackdey's `GephStore` + `GephStatusStore` + `GephAccount` metadata/pings cache.
 */
object GephRuntime {
    private const val KEY_ALLOW_DIRECT = "geph_allow_direct"
    private const val KEY_ACCOUNT_INFO = "geph_account_info"
    private const val KEY_EXITS = "geph_exits"
    private const val KEY_PINGS = "geph_pings"
    private const val KEY_HAS_ACCOUNT = "geph_has_account"

    data class AuthPromptRequest(
        val profileId: String,
        val serverName: String,
        val autoConnectAfterAuth: Boolean = true,
        val reason: String? = null,
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var store: KeyValueStore? = null

    private val _allowDirect = MutableStateFlow(true)
    val allowDirect: StateFlow<Boolean> = _allowDirect.asStateFlow()

    private val _hasAccount = MutableStateFlow(false)
    val hasAccount: StateFlow<Boolean> = _hasAccount.asStateFlow()

    private val _accountInfo = MutableStateFlow<GephAccountInfo?>(null)
    val accountInfo: StateFlow<GephAccountInfo?> = _accountInfo.asStateFlow()

    private val _exits = MutableStateFlow<List<GephExit>>(emptyList())
    val exits: StateFlow<List<GephExit>> = _exits.asStateFlow()

    private val _pings = MutableStateFlow<Map<String, GephExitPing>>(emptyMap())
    val pings: StateFlow<Map<String, GephExitPing>> = _pings.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _registrationProgress = MutableStateFlow<Int?>(null)
    val registrationProgress: StateFlow<Int?> = _registrationProgress.asStateFlow()

    private val _statusDetail = MutableStateFlow<String?>(null)
    val statusDetail: StateFlow<String?> = _statusDetail.asStateFlow()

    private val _authRequests = MutableSharedFlow<AuthPromptRequest>(extraBufferCapacity = 8)
    val authRequests: SharedFlow<AuthPromptRequest> = _authRequests.asSharedFlow()

    fun attachStore(kv: KeyValueStore, actualHasCredential: Boolean? = null) {
        store = kv
        _allowDirect.value = kv.getBoolean(KEY_ALLOW_DIRECT, true)
        _hasAccount.value = actualHasCredential ?: kv.getBoolean(KEY_HAS_ACCOUNT, false)
        _accountInfo.value = kv.getString(KEY_ACCOUNT_INFO)?.let { raw ->
            runCatching { json.decodeFromString(GephAccountInfo.serializer(), raw) }.getOrNull()
        }
        _exits.value = kv.getString(KEY_EXITS)?.let { raw ->
            runCatching { json.decodeFromString<List<GephExit>>(raw) }.getOrNull()
        }.orEmpty()
        _pings.value = kv.getString(KEY_PINGS)?.let { raw ->
            runCatching { json.decodeFromString<Map<String, GephExitPing>>(raw) }.getOrNull()
        }.orEmpty()
    }

    fun setHasAccount(present: Boolean) {
        _hasAccount.value = present
        store?.putBoolean(KEY_HAS_ACCOUNT, present)
        if (!present) {
            setAccountInfo(null)
        }
    }

    fun setAccountInfo(info: GephAccountInfo?) {
        _accountInfo.value = info
        if (info == null) {
            store?.remove(KEY_ACCOUNT_INFO)
        } else {
            store?.putString(KEY_ACCOUNT_INFO, json.encodeToString(GephAccountInfo.serializer(), info))
        }
    }

    fun setAllowDirect(enabled: Boolean) {
        _allowDirect.value = enabled
        store?.putBoolean(KEY_ALLOW_DIRECT, enabled)
    }

    fun setExits(list: List<GephExit>) {
        if (list.isEmpty()) return
        _exits.value = list
        store?.putString(KEY_EXITS, json.encodeToString(list))
    }

    fun recordPing(countryCode: String, ok: Boolean, ms: Long?) {
        val code = countryCode.trim().uppercase().takeIf { it.length == 2 } ?: return
        val next = _pings.value + (code to GephExitPing(
            ok = ok,
            ms = ms,
            atMs = dev.valid7996.narcicgeteway.platform.currentTimeMillis(),
        ))
        _pings.value = next
        store?.putString(KEY_PINGS, json.encodeToString(next))
    }

    fun currentLevel(): GephLevel = _accountInfo.value?.level() ?: GephLevel.FREE

    fun allowedCountriesForCurrentLevel(): Set<String>? {
        val currentExits = _exits.value
        if (currentExits.isEmpty()) return null
        return GephBuiltInServers.countries(currentExits, currentLevel()).map { it.code }.toSet()
    }

    fun fastestMeasuredCountry(): String? =
        GephBuiltInServers.fastestMeasured(_pings.value, allowedCountriesForCurrentLevel())

    fun setBusy(value: Boolean) {
        _busy.value = value
    }

    fun setRegistrationProgress(percent: Int?) {
        _registrationProgress.value = percent?.coerceIn(0, 100)
    }

    fun setStatusDetail(message: String?) {
        _statusDetail.value = message?.takeIf { it.isNotBlank() }
    }

    fun requestAuth(
        profileId: String,
        serverName: String,
        autoConnectAfterAuth: Boolean = true,
        reason: String? = null,
    ) {
        _authRequests.tryEmit(
            AuthPromptRequest(
                profileId = profileId,
                serverName = serverName,
                autoConnectAfterAuth = autoConnectAfterAuth,
                reason = reason,
            ),
        )
    }
}
