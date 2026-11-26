package dev.valid7996.narcicgeteway.domain.narcissus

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

    override suspend fun cancelSignIn(id: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            withClient().cancelSignIn(id)
        }

    override suspend fun activateAccount(id: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            withClient().activateAccount(id).also {
                if (it.isSuccess) refreshAccounts()
            }
        }

    override suspend fun setAccountEnabled(id: String, enabled: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            withClient().setAccountEnabled(id, enabled).also {
                if (it.isSuccess) refreshAccounts()
            }
        }

    override suspend fun refreshAccountUsage(id: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            withClient().refreshAccountUsage(id).also {
                if (it.isSuccess) refreshAccounts()
            }
        }

    override suspend fun removeAccount(id: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            withClient().removeAccount(id).also {
                if (it.isSuccess) refreshAccounts()
            }
        }

    override suspend fun openBrowserSignInProxy(): Result<String> =
        withContext(Dispatchers.IO) {
            withClient().openBrowserSignInProxy()
        }

    override suspend fun closeBrowserSignInProxy(): Result<Unit> =
        withContext(Dispatchers.IO) {
            withClient().closeBrowserSignInProxy()
        }

    override suspend fun loadNetworkSettings(): Result<NarcissusNetworkConfig> =
        withContext(Dispatchers.IO) {
            withClient().getSettings().map { it.network }
        }

    override suspend fun saveNetworkSettings(
        apiRelay: String,
        apiRelayEnabled: Boolean,
        sharedRelayEnabled: Boolean,
        transport: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val client = ensureDaemonStartedFn()
            val cur = client.getSettings().getOrThrow()
            val next = cur.copy(
                proxy = cur.proxy.copy(transport = transport.ifBlank { cur.proxy.transport }),
                network = cur.network.copy(
                    apiRelay = apiRelay.trim(),
                    apiRelayEnabled = apiRelayEnabled && apiRelay.isNotBlank(),
                    sharedRelayEnabled = sharedRelayEnabled,
                ),
            )
            client.putSettings(next).getOrThrow()
        }
    }

    override suspend fun applyLocationAndTransport(profile: NarcissusProfile): Result<Unit> =
        withContext(Dispatchers.IO) {
            withClient().applyLocationAndTransport(profile)
        }
}
