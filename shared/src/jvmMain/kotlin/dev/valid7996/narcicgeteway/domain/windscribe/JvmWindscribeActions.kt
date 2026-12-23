package dev.valid7996.narcicgeteway.domain.windscribe

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.config.WindscribeProfile
import kotlinx.coroutines.CancellationException

/**
 * Shared JVM/Android implementation of [WindscribeActions] backed by [WindscribeSessionManager]
 * and [ConfigRepository]. Works identically on Android mobile and Desktop.
 */
class JvmWindscribeActions(
    private val configRepository: ConfigRepository,
) : WindscribeActions {
    private val syncLambda: suspend (List<WindscribeProfile>) -> Unit = { nodes ->
        configRepository.syncWindscribeServers(nodes)
    }

    override suspend fun login(username: String, password: String, twoFa: String): Result<WindscribeAccount> =
        try {
            Result.success(WindscribeSessionManager.login(username, password, twoFa, syncLambda))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }

    override suspend fun submitCaptcha(answer: String): Result<WindscribeAccount> =
        try {
            Result.success(WindscribeSessionManager.submitCaptcha(answer, syncLambda))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }

    override suspend fun refreshCaptcha(): Result<WindscribeLoginChallenge?> =
        try {
            Result.success(WindscribeSessionManager.refreshCaptcha())
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }

    override fun cancelChallenge() {
        WindscribeSessionManager.cancelChallenge()
    }

    override suspend fun refreshSessionOnly(): Result<WindscribeAccount?> =
        try {
            Result.success(WindscribeSessionManager.refreshSessionOnly())
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }

    override suspend fun refreshActiveAccountAndServers(): Result<Int> {
        val active = WindscribeRuntime.activeAccount()
            ?: return syncPublicFreeServers()
        WindscribeRuntime.setBusy(true)
        WindscribeRuntime.setError(null)
        return try {
            val (_, count) = WindscribeSessionManager.refreshAccountAndSync(active, syncLambda)
            Result.success(count)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            WindscribeRuntime.setError(t.message)
            Result.failure(t)
        } finally {
            WindscribeRuntime.setBusy(false)
        }
    }

    override suspend fun syncPublicFreeServers(): Result<Int> {
        WindscribeRuntime.setBusy(true)
        WindscribeRuntime.setError(null)
        return try {
            Result.success(WindscribeSessionManager.syncPublicFreeServers(syncLambda))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            WindscribeRuntime.setError(t.message)
            Result.failure(t)
        } finally {
            WindscribeRuntime.setBusy(false)
        }
    }

    override suspend fun switchAccount(accountId: String): Result<Unit> {
        WindscribeRuntime.selectAccount(accountId)
        val selected = WindscribeRuntime.activeAccount() ?: return Result.success(Unit)
        return if (selected.sessionValid && selected.sessionAuthHash.isNotBlank()) {
            refreshActiveAccountAndServers().map { Unit }
        } else {
            Result.success(Unit)
        }
    }

    override suspend fun logoutAccount(accountId: String): Result<Unit> =
        try {
            WindscribeSessionManager.logoutAccount(accountId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }

    override suspend fun resendVerificationEmail(): Result<Unit> {
        val active = WindscribeRuntime.activeAccount()
            ?: return Result.failure(
                WindscribeException(WindscribeError.AUTH, WindscribeErrorMessages.localized(WindscribeError.AUTH)),
            )
        return try {
            WindscribeApiClient.confirmEmail(active.sessionAuthHash)
            WindscribeRuntime.setEmailSent(true)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    override suspend fun addEmailAddress(email: String): Result<Unit> {
        val active = WindscribeRuntime.activeAccount()
            ?: return Result.failure(
                WindscribeException(WindscribeError.AUTH, WindscribeErrorMessages.localized(WindscribeError.AUTH)),
            )
        return try {
            WindscribeApiClient.addEmail(active.sessionAuthHash, email)
            val refreshed = WindscribeApiClient.session(active.sessionAuthHash)
            WindscribeRuntime.upsertAccount(refreshed, makeActive = true)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    override suspend fun importWireGuardConf(text: String, nameHint: String?): Result<Int> =
        try {
            val parsed = WindscribeApiClient.parseImportedConfigs(text, nameHint)
            var count = 0
            for (ws in parsed) {
                configRepository.addWindscribe(settings = ws, name = ws.cityName)
                count++
            }
            Result.success(count)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }

    override suspend fun pingServer(profileId: String): Result<Int> {
        val profile = configRepository.profile(profileId)
            ?: return Result.failure(IllegalArgumentException("Server not found"))
        val ms = WindscribeSessionManager.probeServer(profile)
        val msInt = if (ms > 0L) ms.toInt().coerceAtLeast(1) else -1
        configRepository.setPing(profile.id, msInt, profile.countryCode, persist = true)
        return Result.success(msInt)
    }

    override suspend fun pingAllServers(onProgress: (done: Int, total: Int) -> Unit): Result<Map<String, Int>> {
        val targets = configRepository.profiles.value.filter { it.isWindscribe }
        if (targets.isEmpty()) return Result.success(emptyMap())
        val map = WindscribeSessionManager.probeBatch(targets, onProgress)
        val out = LinkedHashMap<String, Int>(map.size)
        for ((id, ms) in map) {
            val msInt = if (ms > 0L) ms.toInt().coerceAtLeast(1) else -1
            out[id] = msInt
            val profile = configRepository.profile(id)
            configRepository.setPing(id, msInt, profile?.countryCode, persist = false)
        }
        configRepository.flushProfiles()
        return Result.success(out)
    }

    override fun refreshProtocolLabels() {
        val current = configRepository.profiles.value.filter { it.isWindscribe }.mapNotNull { it.windscribeSettings() }
        if (current.isNotEmpty()) {
            configRepository.syncWindscribeServers(current)
        }
    }
}
