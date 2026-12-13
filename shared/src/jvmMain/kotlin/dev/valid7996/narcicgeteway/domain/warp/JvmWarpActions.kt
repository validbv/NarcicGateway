package dev.valid7996.narcicgeteway.domain.warp

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.config.WarpProfile

class JvmWarpActions(
    private val configRepository: ConfigRepository,
) : WarpActions {
    override fun isBinaryAvailable(): Boolean = WarpEngineHost.isBinaryAvailable()

    override suspend fun refreshState() {
        WarpEngineHost.refreshSnapshots()
    }

    override suspend fun prepareIdentity(renewCert: Boolean): Result<WarpIdentityStatus> {
        WarpRuntime.setBusy(true)
        return try {
            WarpEngineHost.prepareIdentity(
                settings = WarpRuntime.settings.value,
                renewCert = renewCert,
            )
        } finally {
            WarpRuntime.setBusy(false)
        }
    }

    override suspend fun forgetIdentity(): Result<Unit> = runCatching {
        WarpEngineHost.forgetIdentity()
    }

    override suspend fun forgetPathMemory(): Result<Int> = runCatching {
        WarpEngineHost.forgetPathMemory()
    }

    override fun updateSettings(transform: (WarpProfile) -> WarpProfile) {
        val updated = WarpRuntime.updateSettings(transform)
        configRepository.syncWarpServers(updated)
    }
}
