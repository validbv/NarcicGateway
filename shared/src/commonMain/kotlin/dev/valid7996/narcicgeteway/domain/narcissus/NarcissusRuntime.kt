package dev.valid7996.narcicgeteway.domain.narcissus

import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Coordinates the built-in Firefox VPN (Narcissus) account state and interactive sign-in
 * trigger across Android and Desktop when a user tries to connect without an account.
 */
object NarcissusRuntime {
    data class AuthPromptRequest(
        val profileId: String,
        val serverName: String,
        val autoConnectAfterAuth: Boolean = true,
        val reason: String? = null,
    )

    private val _accounts = MutableStateFlow<List<NarcissusAccount>>(emptyList())
    val accounts: StateFlow<List<NarcissusAccount>> = _accounts.asStateFlow()

    private val _activeAccount = MutableStateFlow<NarcissusAccount?>(null)
    val activeAccount: StateFlow<NarcissusAccount?> = _activeAccount.asStateFlow()

    private val _status = MutableStateFlow<NarcissusStatusView?>(null)
    val status: StateFlow<NarcissusStatusView?> = _status.asStateFlow()

    private val _coreAvailable = MutableStateFlow(false)
    val coreAvailable: StateFlow<Boolean> = _coreAvailable.asStateFlow()

    private val _authPrompts = MutableSharedFlow<AuthPromptRequest>(extraBufferCapacity = 4)
    val authPrompts: SharedFlow<AuthPromptRequest> = _authPrompts.asSharedFlow()

    private val _browserSignInOpen = MutableStateFlow(false)
    val browserSignInOpen: StateFlow<Boolean> = _browserSignInOpen.asStateFlow()

    private val _browserSignInResult = MutableSharedFlow<NarcissusSignInState>(extraBufferCapacity = 4)
    val browserSignInResult: SharedFlow<NarcissusSignInState> = _browserSignInResult.asSharedFlow()

    fun setCoreAvailable(available: Boolean) {
        _coreAvailable.value = available
    }

    fun openBrowserSignIn() {
        _browserSignInOpen.value = true
    }

    fun closeBrowserSignIn() {
        _browserSignInOpen.value = false
    }

    fun emitBrowserSignInStarted(state: NarcissusSignInState) {
        _browserSignInResult.tryEmit(state)
    }

    fun updateAccounts(list: List<NarcissusAccount>) {
        _accounts.value = list
        _activeAccount.value = list.firstOrNull { it.active } ?: list.firstOrNull { it.isReady } ?: list.firstOrNull()
    }

    fun updateStatus(status: NarcissusStatusView?) {
        _status.value = status
        status?.activeAccount?.let { active ->
            if (_activeAccount.value?.id != active.id || _activeAccount.value?.usedPercent != active.usedPercent) {
                _activeAccount.value = active
            }
        }
    }

    fun hasReadyAccount(): Boolean = _accounts.value.any { it.isReady }

    fun hasAnyAccount(): Boolean = _accounts.value.isNotEmpty()

    fun needsAuthentication(): Boolean {
        val list = _accounts.value
        if (list.isEmpty()) return true
        return list.none { it.enabled && (it.status == NarcissusAccount.STATUS_READY || it.status.isBlank()) }
    }

    fun requestAuth(
        profileId: String = "",
        serverName: String = "Firefox VPN",
        autoConnectAfterAuth: Boolean = true,
        reason: String? = null,
    ) {
        _authPrompts.tryEmit(AuthPromptRequest(profileId, serverName, autoConnectAfterAuth, reason))
    }
}

/**
 * UI-facing contract exposed through [LocalNarcissusActions] for Firefox VPN account
 * creation, sign-in, WebView/browser handoff, quota refresh, and transport settings.
 */
interface NarcissusActions {
    val supportsEmbeddedBrowserSignIn: Boolean

    fun isCoreAvailable(): Boolean

    suspend fun refreshAccounts(): Result<List<NarcissusAccount>>

    suspend fun startEmailSignIn(email: String, password: String): Result<NarcissusSignInState>

    suspend fun reauthAccount(accountId: String): Result<NarcissusSignInState>

    suspend fun startBrowserSignIn(email: String, sessionToken: String): Result<NarcissusSignInState>

    suspend fun pollSignIn(id: String): Result<NarcissusSignInState>

    suspend fun submitSignInInput(id: String, value: String): Result<NarcissusSignInState>

    suspend fun cancelSignIn(id: String): Result<Unit>

    suspend fun activateAccount(id: String): Result<Unit>

    suspend fun setAccountEnabled(id: String, enabled: Boolean): Result<Unit>

    suspend fun refreshAccountUsage(id: String): Result<Unit>

    suspend fun removeAccount(id: String): Result<Unit>

    suspend fun openBrowserSignInProxy(): Result<String>

    suspend fun closeBrowserSignInProxy(): Result<Unit>

    suspend fun loadNetworkSettings(): Result<NarcissusNetworkConfig>

    suspend fun loadCoreSettings(): Result<NarcissusCoreConfig> =
        loadNetworkSettings().map { NarcissusCoreConfig(network = it) }

    suspend fun saveNetworkSettings(
        apiRelay: String,
        apiRelayEnabled: Boolean,
        sharedRelayEnabled: Boolean,
        transport: String = NarcissusProfile.TRANSPORT_H2,
    ): Result<Unit>

    suspend fun saveCoreSettings(update: NarcissusCoreSettingsUpdate): Result<Unit> =
        saveNetworkSettings(
            apiRelay = update.apiRelay,
            apiRelayEnabled = update.apiRelayEnabled,
            sharedRelayEnabled = update.sharedRelayEnabled,
            transport = update.transport,
        )

    suspend fun applyLocationAndTransport(profile: NarcissusProfile): Result<Unit>

    /**
     * Runs Narcissus's own end-to-end HTTPS connection test (`POST /api/test`) through the active proxy.
     */
    suspend fun testConnection(): Result<NarcissusConnectionTestResult> =
        Result.failure(UnsupportedOperationException("Firefox VPN connection test is not supported here"))

    /**
     * Measures real end-to-end HTTPS CONNECT latencies through Firefox VPN (`POST /api/locations/ping`).
     * Empty [codes] measures all reachable locations; keys are uppercase country codes (or `"REC"` for recommended)
     * with positive ms for reachable servers and `-1L` for unreachable/errored servers.
     */
    suspend fun pingLocations(codes: List<String> = emptyList()): Result<Map<String, Long>> =
        Result.success(emptyMap())
}
