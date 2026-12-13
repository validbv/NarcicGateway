package dev.valid7996.narcicgeteway.domain.windscribe

import dev.valid7996.narcicgeteway.domain.config.CarrierChainSettings
import dev.valid7996.narcicgeteway.domain.config.WindscribePreset
import dev.valid7996.narcicgeteway.domain.config.WindscribeProtocol
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import dev.valid7996.narcicgeteway.platform.currentTimeMillis
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Persisted cross-platform runtime and account store for Windscribe across Android & Desktop.
 * Mirrors Blackdey's Windscribe/WsSettings model: encrypted-at-rest store key values, API route
 * cache, per-account X25519 WireGuard key/PSK/HashedCIDR, and Protocol Tweaks (default OFF).
 */
object WindscribeRuntime {
    private const val KEY_ACCOUNTS = "ws_accounts"
    private const val KEY_ACTIVE_ID = "ws_active_id"
    private const val KEY_PROTOCOL = "ws_protocol"
    private const val KEY_TWEAKS = "ws_protocol_tweaks_v2"
    private const val KEY_PRESET = "ws_preset"
    private const val KEY_WG_PORT = "ws_wg_port"
    private const val KEY_API_RELAY = "ws_api_relay"
    private const val KEY_WORKING_ROUTE = "ws_working_route"
    private const val KEY_PORTS = "ws_ports"
    private const val KEY_WG_CREDS = "ws_wg_creds"
    private const val KEY_OVPN_CREDS = "ws_ovpn_creds"
    private const val KEY_INSTALL_ID = "ws_install_id"
    private const val KEY_CHAIN = "ws_carrier_chain_v1"

    data class AuthPromptRequest(
        val profileId: String,
        val serverName: String,
        val autoConnectAfterAuth: Boolean = true,
        val reason: String? = null,
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var store: KeyValueStore? = null

    private val _accounts = MutableStateFlow<List<WindscribeAccount>>(emptyList())
    val accounts: StateFlow<List<WindscribeAccount>> = _accounts.asStateFlow()

    private val _activeAccountId = MutableStateFlow<String?>(null)
    val activeAccountId: StateFlow<String?> = _activeAccountId.asStateFlow()

    private val _protocol = MutableStateFlow(WindscribeProtocol.WIREGUARD)
    val protocol: StateFlow<WindscribeProtocol> = _protocol.asStateFlow()

    /** Protocol Tweaks (Iran Junk Packets via Xray freedom noises); off by default like Blackdey. */
    private val _useProtocolTweaks = MutableStateFlow(false)
    val useProtocolTweaks: StateFlow<Boolean> = _useProtocolTweaks.asStateFlow()

    /** Backwards-compatible alias used by older call sites/tests. */
    val useAwgObfuscation: StateFlow<Boolean> get() = _useProtocolTweaks

    private val _preset = MutableStateFlow(WindscribePreset.IRAN_JUNK)
    val preset: StateFlow<WindscribePreset> = _preset.asStateFlow()

    private val _useSplitTcp = MutableStateFlow(false)
    val useSplitTcp: StateFlow<Boolean> = _useSplitTcp.asStateFlow()

    private val _preferredWgPort = MutableStateFlow(443)
    val preferredWgPort: StateFlow<Int> = _preferredWgPort.asStateFlow()

    /** Cloudflare WARP carrier chained in front of this Windscribe exit. */
    private val _chain = MutableStateFlow(CarrierChainSettings())
    val chain: StateFlow<CarrierChainSettings> = _chain.asStateFlow()

    private val _apiRelayUrl = MutableStateFlow("")
    val apiRelayUrl: StateFlow<String> = _apiRelayUrl.asStateFlow()

    private val _workingRoute = MutableStateFlow("")
    val workingRoute: StateFlow<String> = _workingRoute.asStateFlow()

    private val _portMap = MutableStateFlow(WindscribePortMap())
    val portMap: StateFlow<WindscribePortMap> = _portMap.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _challenge = MutableStateFlow<WindscribeLoginChallenge?>(null)
    val challenge: StateFlow<WindscribeLoginChallenge?> = _challenge.asStateFlow()

    private val _emailSent = MutableStateFlow(false)
    val emailSent: StateFlow<Boolean> = _emailSent.asStateFlow()

    private val _authPrompts = MutableSharedFlow<AuthPromptRequest>(extraBufferCapacity = 4)
    val authPrompts: SharedFlow<AuthPromptRequest> = _authPrompts.asSharedFlow()

    private var wgCredsByAccount = mutableMapOf<String, WindscribeWireGuardCredentials>()
    private var ovpnCredsByAccount = mutableMapOf<String, WindscribeOvpnCredentials>()

    @Synchronized
    fun install(keyValueStore: KeyValueStore) {
        store = keyValueStore
        val rawAccounts = keyValueStore.getString(KEY_ACCOUNTS)
        val loaded = if (rawAccounts.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching { json.decodeFromString<List<WindscribeAccount>>(rawAccounts) }.getOrDefault(emptyList())
        }
        _accounts.value = loaded
        val savedActive = keyValueStore.getString(KEY_ACTIVE_ID)
        _activeAccountId.value = savedActive?.takeIf { id -> loaded.any { it.id == id } } ?: loaded.firstOrNull()?.id

        val savedProto = keyValueStore.getString(KEY_PROTOCOL)
        _protocol.value = savedProto?.let { name -> runCatching { WindscribeProtocol.valueOf(name) }.getOrNull() }
            ?: WindscribeProtocol.WIREGUARD

        _useProtocolTweaks.value = keyValueStore.getBoolean(KEY_TWEAKS, false)
        _preset.value = keyValueStore.getString(KEY_PRESET)
            ?.let { id -> WindscribePreset.entries.firstOrNull { it.id == id || it.name == id } }
            ?: WindscribePreset.IRAN_JUNK
        _useSplitTcp.value = false
        _preferredWgPort.value = keyValueStore.getInt(KEY_WG_PORT, 443).takeIf { it in 1..65535 } ?: 443
        _chain.value = keyValueStore.getString(KEY_CHAIN)
            ?.let { raw -> runCatching { json.decodeFromString(CarrierChainSettings.serializer(), raw) }.getOrNull() }
            ?.normalized()
            ?: CarrierChainSettings()
        _apiRelayUrl.value = keyValueStore.getString(KEY_API_RELAY).orEmpty()
        _workingRoute.value = keyValueStore.getString(KEY_WORKING_ROUTE).orEmpty()

        val rawPorts = keyValueStore.getString(KEY_PORTS)
        if (!rawPorts.isNullOrBlank()) {
            runCatching { json.decodeFromString<WindscribePortMap>(rawPorts) }.getOrNull()?.let {
                _portMap.value = it
            }
        }

        val rawWg = keyValueStore.getString(KEY_WG_CREDS)
        wgCredsByAccount = if (rawWg.isNullOrBlank()) {
            mutableMapOf()
        } else {
            runCatching { json.decodeFromString<Map<String, WindscribeWireGuardCredentials>>(rawWg).toMutableMap() }
                .getOrDefault(mutableMapOf())
        }

        val rawOvpn = keyValueStore.getString(KEY_OVPN_CREDS)
        ovpnCredsByAccount = if (rawOvpn.isNullOrBlank()) {
            mutableMapOf()
        } else {
            runCatching { json.decodeFromString<Map<String, WindscribeOvpnCredentials>>(rawOvpn).toMutableMap() }
                .getOrDefault(mutableMapOf())
        }
    }

    fun activeAccount(): WindscribeAccount? {
        val list = _accounts.value
        if (list.isEmpty()) return null
        val selected = _activeAccountId.value
        return list.firstOrNull { it.id == selected } ?: list.first()
    }

    fun hasUsableAccount(): Boolean {
        val active = activeAccount() ?: return false
        return active.sessionValid && active.sessionAuthHash.isNotBlank()
    }

    fun deviceInstallId(): String {
        val existing = store?.getString(KEY_INSTALL_ID)?.takeIf { it.isNotBlank() }
        if (existing != null) return existing
        val generated = dev.valid7996.narcicgeteway.platform.secureRandomToken(16)
        store?.putString(KEY_INSTALL_ID, generated)
        return generated
    }

    @Synchronized
    fun upsertAccount(account: WindscribeAccount, makeActive: Boolean = true) {
        val existing = _accounts.value.firstOrNull { it.id == account.id }
        val merged = account.copy(
            wgPrivateKey = account.wgPrivateKey.ifBlank { existing?.wgPrivateKey.orEmpty() },
            workingRoute = account.workingRoute.ifBlank { existing?.workingRoute.orEmpty() },
            locHash = account.locHash.ifBlank { existing?.locHash.orEmpty() },
        )
        val current = _accounts.value.filterNot { it.id == merged.id } + merged
        _accounts.value = current
        persistAccounts(current)
        if (makeActive || _activeAccountId.value == null) {
            _activeAccountId.value = merged.id
            store?.putString(KEY_ACTIVE_ID, merged.id)
        }
        _error.value = null
    }

    @Synchronized
    fun invalidateAccount(accountId: String) {
        val updated = _accounts.value.map {
            if (it.id == accountId) it.copy(sessionValid = false, sessionAuthHash = "") else it
        }
        _accounts.value = updated
        persistAccounts(updated)
    }

    @Synchronized
    fun selectAccount(accountId: String) {
        if (_accounts.value.any { it.id == accountId }) {
            _activeAccountId.value = accountId
            store?.putString(KEY_ACTIVE_ID, accountId)
            _emailSent.value = false
        }
    }

    @Synchronized
    fun removeAccount(accountId: String) {
        val updated = _accounts.value.filterNot { it.id == accountId }
        _accounts.value = updated
        persistAccounts(updated)
        if (_activeAccountId.value == accountId) {
            val next = updated.firstOrNull()?.id
            _activeAccountId.value = next
            store?.putString(KEY_ACTIVE_ID, next)
        }
        if (wgCredsByAccount.remove(accountId) != null) persistWgCreds()
        if (ovpnCredsByAccount.remove(accountId) != null) persistOvpnCreds()
        _emailSent.value = false
    }

    @Synchronized
    fun setProtocol(protocol: WindscribeProtocol) {
        _protocol.value = protocol
        store?.putString(KEY_PROTOCOL, protocol.name)
    }

    @Synchronized
    fun setProtocolTweaks(enabled: Boolean) {
        _useProtocolTweaks.value = enabled
        store?.putBoolean(KEY_TWEAKS, enabled)
    }

    fun setUseAwgObfuscation(enabled: Boolean) = setProtocolTweaks(enabled)

    @Synchronized
    fun setPreset(preset: WindscribePreset) {
        _preset.value = preset
        store?.putString(KEY_PRESET, preset.id)
    }

    fun isIranJunkEnabled(): Boolean =
        _useProtocolTweaks.value && _preset.value == WindscribePreset.IRAN_JUNK

    @Synchronized
    fun setUseSplitTcp(enabled: Boolean) {
        _useSplitTcp.value = false
    }

    @Synchronized
    fun setPreferredWgPort(port: Int) {
        val valid = port.takeIf { it in 1..65535 } ?: 443
        _preferredWgPort.value = valid
        store?.putInt(KEY_WG_PORT, valid)
    }

    @Synchronized
    fun setChain(settings: CarrierChainSettings) {
        val clean = settings.normalized()
        _chain.value = clean
        runCatching { json.encodeToString(CarrierChainSettings.serializer(), clean) }.getOrNull()?.let {
            store?.putString(KEY_CHAIN, it)
        }
    }

    @Synchronized
    fun setApiRelayUrl(url: String) {
        val clean = url.trim().trimEnd('/')
        _apiRelayUrl.value = clean
        store?.putString(KEY_API_RELAY, clean.takeIf { it.isNotEmpty() })
    }

    @Synchronized
    fun setWorkingRoute(routeId: String) {
        val clean = routeId.trim()
        _workingRoute.value = clean
        store?.putString(KEY_WORKING_ROUTE, clean.takeIf { it.isNotEmpty() })
        val activeId = _activeAccountId.value ?: return
        val updated = _accounts.value.map {
            if (it.id == activeId) it.copy(workingRoute = clean) else it
        }
        _accounts.value = updated
        persistAccounts(updated)
    }

    @Synchronized
    fun updatePortMap(ports: WindscribePortMap) {
        _portMap.value = ports
        runCatching { json.encodeToString(ports) }.getOrNull()?.let { store?.putString(KEY_PORTS, it) }
    }

    @Synchronized
    fun wgCredentials(accountId: String): WindscribeWireGuardCredentials? = wgCredsByAccount[accountId]

    @Synchronized
    fun saveWgCredentials(accountId: String, creds: WindscribeWireGuardCredentials) {
        wgCredsByAccount[accountId] = creds
        persistWgCreds()
        val updated = _accounts.value.map {
            if (it.id == accountId) it.copy(wgPrivateKey = creds.privateKey) else it
        }
        if (updated != _accounts.value) {
            _accounts.value = updated
            persistAccounts(updated)
        }
    }

    @Synchronized
    fun ovpnCredentials(accountId: String): WindscribeOvpnCredentials? = ovpnCredsByAccount[accountId]

    @Synchronized
    fun saveOvpnCredentials(accountId: String, creds: WindscribeOvpnCredentials) {
        ovpnCredsByAccount[accountId] = creds
        persistOvpnCreds()
    }

    fun setBusy(busy: Boolean) {
        _busy.value = busy
    }

    fun setError(message: String?) {
        _error.value = message?.takeIf { it.isNotBlank() }
    }

    fun setChallenge(challenge: WindscribeLoginChallenge?) {
        _challenge.value = challenge
    }

    fun setEmailSent(sent: Boolean) {
        _emailSent.value = sent
    }

    fun requestAuth(
        profileId: String = "",
        serverName: String = "",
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

    private fun persistAccounts(accounts: List<WindscribeAccount>) {
        runCatching { json.encodeToString(accounts) }.getOrNull()?.let {
            store?.putString(KEY_ACCOUNTS, it)
        }
    }

    private fun persistWgCreds() {
        runCatching { json.encodeToString(wgCredsByAccount) }.getOrNull()?.let {
            store?.putString(KEY_WG_CREDS, it)
        }
    }

    private fun persistOvpnCreds() {
        runCatching { json.encodeToString(ovpnCredsByAccount) }.getOrNull()?.let {
            store?.putString(KEY_OVPN_CREDS, it)
        }
    }

    fun nowMillis(): Long = currentTimeMillis()
}
