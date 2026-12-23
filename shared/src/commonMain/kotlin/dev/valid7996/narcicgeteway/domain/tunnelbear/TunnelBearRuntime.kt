package dev.valid7996.narcicgeteway.domain.tunnelbear

import dev.valid7996.narcicgeteway.platform.KeyValueStore
import dev.valid7996.narcicgeteway.platform.currentTimeMillis
import dev.valid7996.narcicgeteway.platform.secureRandomToken
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

@Serializable
data class TunnelBearAccount(
    val id: String,
    val username: String,
    val password: String,
    val addedAt: Long = 0L,
    val lastError: String? = null,
)

/**
 * Shared runtime and credential store for TunnelBear OpenVPN profiles across Android and Desktop.
 */
object TunnelBearRuntime {
    private const val KEY_ACCOUNTS = "tb_accounts"
    private const val KEY_ACTIVE_ID = "tb_active_id"
    private const val KEY_SPLIT_TCP = "tb_split_tcp"
    private const val KEY_HEALTHY_IPS = "tb_healthy_ips"

    data class AuthPromptRequest(
        val profileId: String,
        val serverName: String,
        val autoConnectAfterAuth: Boolean = true,
        val reason: String? = null,
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private var store: KeyValueStore? = null

    private val _accounts = MutableStateFlow<List<TunnelBearAccount>>(emptyList())
    val accounts: StateFlow<List<TunnelBearAccount>> = _accounts.asStateFlow()

    private val _activeAccountId = MutableStateFlow<String?>(null)
    val activeAccountId: StateFlow<String?> = _activeAccountId.asStateFlow()

    private val _useSplitTcp = MutableStateFlow(true)
    val useSplitTcp: StateFlow<Boolean> = _useSplitTcp.asStateFlow()

    private val _authPrompts = MutableSharedFlow<AuthPromptRequest>(extraBufferCapacity = 4)
    val authPrompts: SharedFlow<AuthPromptRequest> = _authPrompts.asSharedFlow()

    private val _browserSignUpOpen = MutableStateFlow(false)
    val browserSignUpOpen: StateFlow<Boolean> = _browserSignUpOpen.asStateFlow()

    private val _capturedSignUp = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 4)
    val capturedSignUp: SharedFlow<Pair<String, String>> = _capturedSignUp.asSharedFlow()

    private val healthyIpsMap = LinkedHashMap<String, List<String>>()

    @Synchronized
    fun install(keyValueStore: KeyValueStore) {
        store = keyValueStore
        val rawAccounts = keyValueStore.getString(KEY_ACCOUNTS)
        val loaded = if (rawAccounts.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching { json.decodeFromString<List<TunnelBearAccount>>(rawAccounts) }.getOrDefault(emptyList())
        }
        _accounts.value = loaded
        val savedActive = keyValueStore.getString(KEY_ACTIVE_ID)
        _activeAccountId.value = savedActive?.takeIf { id -> loaded.any { it.id == id } } ?: loaded.firstOrNull()?.id
        _useSplitTcp.value = keyValueStore.getBoolean(KEY_SPLIT_TCP, true)

        healthyIpsMap.clear()
        val rawHealthy = keyValueStore.getString(KEY_HEALTHY_IPS)
        if (!rawHealthy.isNullOrBlank()) {
            runCatching {
                json.decodeFromString<Map<String, List<String>>>(rawHealthy)
            }.getOrNull()?.forEach { (host, ips) ->
                if (host.isNotBlank() && ips.isNotEmpty()) {
                    healthyIpsMap[host.lowercase()] = ips
                }
            }
        }
    }

    fun hasUsableAccount(): Boolean = activeAccount() != null

    fun activeAccount(): TunnelBearAccount? {
        val list = _accounts.value
        if (list.isEmpty()) return null
        val selectedId = _activeAccountId.value
        return list.firstOrNull { it.id == selectedId } ?: list.first()
    }

    @Synchronized
    fun saveAccount(
        username: String,
        password: String,
        editId: String? = null,
    ): TunnelBearAccount {
        val cleanUser = username.trim()
        require(cleanUser.isNotBlank() && cleanUser.length <= 320)
        require(password.isNotEmpty() && password.length <= 4096)
        require(!cleanUser.contains('\n') && !cleanUser.contains('\r') && !cleanUser.contains('\u0000'))
        require(!password.contains('\n') && !password.contains('\r') && !password.contains('\u0000'))

        val now = currentTimeMillis()
        val targetId = editId?.takeIf { id -> _accounts.value.any { it.id == id } } ?: "tb-${secureRandomToken(8)}"
        val updatedAccount = TunnelBearAccount(
            id = targetId,
            username = cleanUser,
            password = password,
            addedAt = _accounts.value.firstOrNull { it.id == targetId }?.addedAt ?: now,
            lastError = null,
        )
        val next = _accounts.value.filterNot { it.id == targetId } + updatedAccount
        _accounts.value = next
        _activeAccountId.value = targetId
        persistAccounts()
        return updatedAccount
    }

    @Synchronized
    fun selectAccount(id: String) {
        if (_accounts.value.none { it.id == id }) return
        _activeAccountId.value = id
        store?.putString(KEY_ACTIVE_ID, id)
    }

    @Synchronized
    fun removeAccount(id: String) {
        val next = _accounts.value.filterNot { it.id == id }
        _accounts.value = next
        if (_activeAccountId.value == id) {
            _activeAccountId.value = next.firstOrNull()?.id
        }
        persistAccounts()
    }

    @Synchronized
    fun setUseSplitTcp(enabled: Boolean) {
        _useSplitTcp.value = enabled
        store?.putBoolean(KEY_SPLIT_TCP, enabled)
    }

    @Synchronized
    fun recordHealthyIps(host: String, ips: List<String>) {
        val cleanHost = host.trim().lowercase()
        if (cleanHost.isEmpty()) return
        val cleanIps = ips.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(8)
        if (cleanIps.isEmpty()) {
            healthyIpsMap.remove(cleanHost)
        } else {
            healthyIpsMap[cleanHost] = cleanIps
        }
        store?.putString(KEY_HEALTHY_IPS, json.encodeToString<Map<String, List<String>>>(healthyIpsMap))
    }

    @Synchronized
    fun healthyIpsFor(host: String): List<String> =
        healthyIpsMap[host.trim().lowercase()].orEmpty()

    fun openBrowserSignUp() {
        _browserSignUpOpen.value = true
    }

    fun closeBrowserSignUp() {
        _browserSignUpOpen.value = false
    }

    fun emitCapturedSignUp(username: String, password: String) {
        val cleanUser = username.trim()
        if (cleanUser.isNotBlank() || password.isNotEmpty()) {
            _capturedSignUp.tryEmit(cleanUser to password)
        }
    }

    fun requestAuth(
        profileId: String,
        serverName: String,
        autoConnectAfterAuth: Boolean = true,
        reason: String? = null,
    ) {
        _authPrompts.tryEmit(
            AuthPromptRequest(
                profileId = profileId,
                serverName = serverName,
                autoConnectAfterAuth = autoConnectAfterAuth,
                reason = reason,
            ),
        )
    }

    private fun persistAccounts() {
        val s = store ?: return
        s.putString(KEY_ACCOUNTS, json.encodeToString(_accounts.value))
        val active = _activeAccountId.value
        if (active == null) s.remove(KEY_ACTIVE_ID) else s.putString(KEY_ACTIVE_ID, active)
    }
}
