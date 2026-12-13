package dev.valid7996.narcicgeteway.domain.narcissus

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Shared JVM implementation of [NarcissusActions] backed by an ensured running
 * `narcissus -app` daemon and its loopback [NarcissusApiClient].
 */
class JvmNarcissusActions(
    override val supportsEmbeddedBrowserSignIn: Boolean,
    private val isAvailableFn: () -> Boolean,
    private val ensureDaemonStartedFn: suspend () -> NarcissusApiClient,
    private val hasUsableAccountFn: () -> Boolean = { true },
) : NarcissusActions {

    override fun isCoreAvailable(): Boolean = isAvailableFn()

    private suspend fun withClient(): NarcissusApiClient = withContext(Dispatchers.IO) {
        ensureDaemonStartedFn()
    }

    override suspend fun refreshAccounts(): Result<List<NarcissusAccount>> = withContext(Dispatchers.IO) {
        runCatching {
            val client = ensureDaemonStartedFn()
            val list = client.getAccounts().getOrThrow().accounts
            NarcissusRuntime.updateAccounts(list)
            list
        }
    }

    override suspend fun startEmailSignIn(email: String, password: String): Result<NarcissusSignInState> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureDaemonStartedFn().startSignIn(email, password).getOrThrow()
            }
        }

    override suspend fun reauthAccount(accountId: String): Result<NarcissusSignInState> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureDaemonStartedFn().reauthAccount(accountId).getOrThrow()
            }
        }

    override suspend fun startBrowserSignIn(email: String, sessionToken: String): Result<NarcissusSignInState> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureDaemonStartedFn().startBrowserSignIn(email, sessionToken).getOrThrow()
            }
        }

    override suspend fun pollSignIn(id: String): Result<NarcissusSignInState> =
        withContext(Dispatchers.IO) {
            runCatching {
                val st = withClient().getSignIn(id).getOrThrow()
                if (st.step == NarcissusSignInState.STEP_DONE) {
                    runCatching {
                        val list = withClient().getAccounts().getOrThrow().accounts
                        NarcissusRuntime.updateAccounts(list)
                    }
                }
                st
            }
        }

    override suspend fun submitSignInInput(id: String, value: String): Result<NarcissusSignInState> =
        withContext(Dispatchers.IO) {
            runCatching {
                withClient().submitSignInAnswer(id, value).getOrThrow()
            }
        }

    private suspend inline fun <T> runClientResult(
        crossinline block: suspend (NarcissusApiClient) -> Result<T>,
    ): Result<T> = withContext(Dispatchers.IO) {
        runCatching { block(ensureDaemonStartedFn()).getOrThrow() }
    }

    override suspend fun cancelSignIn(id: String): Result<Unit> =
        runClientResult { it.cancelSignIn(id) }

    override suspend fun activateAccount(id: String): Result<Unit> =
        runClientResult { client ->
            client.activateAccount(id).also { if (it.isSuccess) refreshAccounts() }
        }

    override suspend fun setAccountEnabled(id: String, enabled: Boolean): Result<Unit> =
        runClientResult { client ->
            client.setAccountEnabled(id, enabled).also { if (it.isSuccess) refreshAccounts() }
        }

    override suspend fun refreshAccountUsage(id: String): Result<Unit> =
        runClientResult { client ->
            client.refreshAccountUsage(id).also { if (it.isSuccess) refreshAccounts() }
        }

    override suspend fun removeAccount(id: String): Result<Unit> =
        runClientResult { client ->
            client.removeAccount(id).also { if (it.isSuccess) refreshAccounts() }
        }

    override suspend fun openBrowserSignInProxy(): Result<String> =
        runClientResult { it.openBrowserSignInProxy() }

    override suspend fun closeBrowserSignInProxy(): Result<Unit> =
        runClientResult { it.closeBrowserSignInProxy() }

    override suspend fun loadNetworkSettings(): Result<NarcissusNetworkConfig> =
        runClientResult { it.getSettings().map { cfg -> cfg.network } }

    override suspend fun loadCoreSettings(): Result<NarcissusCoreConfig> =
        runClientResult { it.getSettings() }

    override suspend fun saveNetworkSettings(
        apiRelay: String,
        apiRelayEnabled: Boolean,
        sharedRelayEnabled: Boolean,
        transport: String,
    ): Result<Unit> = runClientResult { client ->
        client.saveNetworkAndTransport(
            apiRelay = apiRelay,
            apiRelayEnabled = apiRelayEnabled,
            sharedRelayEnabled = sharedRelayEnabled,
            transport = transport,
        )
    }

    override suspend fun saveCoreSettings(update: NarcissusCoreSettingsUpdate): Result<Unit> =
        runClientResult { it.saveCoreSettings(update) }

    override suspend fun applyLocationAndTransport(profile: NarcissusProfile): Result<Unit> =
        runClientResult { it.applyLocationAndTransport(profile) }

    override suspend fun testConnection(): Result<NarcissusConnectionTestResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!isAvailableFn()) {
                    error("Firefox VPN core is unavailable")
                }
                if (!hasUsableAccountFn()) {
                    error("No ready Firefox VPN account is signed in")
                }
                withClient().runConnectionTest().getOrThrow()
            }.onFailure { err ->
                LogBus.append("W/Narcissus connection test failed: ${err.message}")
            }
        }

    override suspend fun pingLocations(codes: List<String>): Result<Map<String, Long>> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!isAvailableFn()) {
                    error("Firefox VPN core binary is unavailable")
                }
                if (!hasUsableAccountFn()) {
                    error("No ready Firefox VPN account is signed in")
                }
                withClient().pingLocations(codes, fresh = true).getOrThrow()
            }.onFailure { err ->
                LogBus.append("W/Narcissus location ping failed: ${err.message}")
            }
        }
}
