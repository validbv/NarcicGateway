package dev.valid7996.narcicgeteway.domain.geph

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Shared JVM implementation of [GephActions] wired into `ConfigRepository` for Android & Desktop.
 */
class JvmGephActions(
    private val configRepository: ConfigRepository,
) : GephActions {
    override fun isBinaryAvailable(): Boolean = GephEngineHost.isBinaryAvailable()

    override fun currentSecret(): String? =
        (GephEngineHost.credential() as? GephCredential.Secret)?.secret

    override suspend fun registerFreeAccount(onProgress: (Int) -> Unit): Result<GephAccountInfo?> =
        withContext(Dispatchers.IO) {
            GephRuntime.setBusy(true)
            try {
                val res = GephEngineHost.registerFree(onProgress = onProgress)
                if (res.isFailure) return@withContext Result.failure(res.exceptionOrNull()!!)
                val info = GephEngineHost.refreshInfo().getOrNull()
                syncExits()
                Result.success(info)
            } finally {
                GephRuntime.setBusy(false)
                GephRuntime.setRegistrationProgress(null)
            }
        }

    override suspend fun signInWithSecret(secretInput: String): Result<GephAccountInfo?> =
        withContext(Dispatchers.IO) {
            GephRuntime.setBusy(true)
            try {
                val res = GephEngineHost.signInWithSecret(secretInput)
                if (res.isSuccess) syncExits()
                res
            } finally {
                GephRuntime.setBusy(false)
            }
        }

    override suspend fun signInLegacy(username: String, password: String): Result<GephAccountInfo?> =
        withContext(Dispatchers.IO) {
            GephRuntime.setBusy(true)
            try {
                val res = GephEngineHost.signInLegacy(username, password)
                if (res.isSuccess) syncExits()
                res
            } finally {
                GephRuntime.setBusy(false)
            }
        }

    override suspend fun refreshAccountInfo(): Result<GephAccountInfo?> =
        withContext(Dispatchers.IO) {
            GephEngineHost.refreshInfo()
        }

    override suspend fun logoutAccount(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            GephEngineHost.forgetCredential()
            syncRepositoryFromCachedExits()
            Unit
        }
    }

    override suspend fun syncExits(): Result<Int> = withContext(Dispatchers.IO) {
        val fetched = GephEngineHost.refreshExits()
        if (fetched.isFailure) return@withContext Result.failure(fetched.exceptionOrNull()!!)
        Result.success(syncRepositoryFromCachedExits())
    }

    private fun syncRepositoryFromCachedExits(): Int {
        val exits = GephRuntime.exits.value
        val groups = GephBuiltInServers.countries(exits, GephRuntime.currentLevel())
        return configRepository.syncGephServers(groups)
    }

    override suspend fun pingCountry(countryCode: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val ms = GephEngineHost.measureCountry(countryCode)
            if (ms > 0L) ms.toInt() else -1
        }
    }

    override suspend fun pingAllCountries(
        onProgress: (done: Int, total: Int) -> Unit,
    ): Result<Map<String, Int>> = withContext(Dispatchers.IO) {
        runCatching {
            val level = GephRuntime.currentLevel()
            val countries = GephBuiltInServers.countries(GephRuntime.exits.value, level)
                .take(8)
                .map { it.code }
            val out = LinkedHashMap<String, Int>(countries.size)
            val profiles = configRepository.profiles.value.filter { it.isGeph }
            countries.forEachIndexed { idx, code ->
                val ms = GephEngineHost.measureCountry(code)
                if (ms > 0L) {
                    out[code] = ms.toInt()
                    profiles.firstOrNull {
                        it.gephSettings()?.countryCode.equals(code, ignoreCase = true)
                    }?.let { p ->
                        configRepository.setPing(p.id, ms.toInt(), p.countryCode, persist = false)
                    }
                } else {
                    profiles.firstOrNull {
                        it.gephSettings()?.countryCode.equals(code, ignoreCase = true)
                    }?.let { p ->
                        configRepository.setPing(p.id, -1, p.countryCode, persist = false)
                    }
                }
                onProgress(idx + 1, countries.size)
            }
            configRepository.flushProfiles()
            out
        }
    }
}
