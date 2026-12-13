package dev.valid7996.narcicgeteway.domain.urnetwork

import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Process-wide URnetwork core/account readiness, live session telemetry, and on-demand
 * onboarding prompt bus (mirroring [dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime]).
 */
object UrnetworkRuntime {
    enum class Phase {
        IDLE,
        STARTING,
        REGISTERING,
        FINDING,
        TESTING,
        CONNECTED,
        RECOVERING,
        FAILED,
    }

    data class LiveStatus(
        val phase: Phase = Phase.IDLE,
        val target: Int = 0,
        val added: Int = 0,
        val evaluating: Int = 0,
        val evalFailed: Int = 0,
        val providers: Int = 0,
        val countries: List<String> = emptyList(),
        val insufficient: Boolean = false,
        val limitUntilMs: Long = 0L,
        val stall: String = "",
        val error: String? = null,
        val log: List<String> = emptyList(),
    )

    data class AuthPromptRequest(
        val profileId: String,
        val serverName: String,
        val autoConnectAfterAuth: Boolean = true,
        val reason: String? = null,
    )

    private val _coreAvailable = MutableStateFlow(true)
    val coreAvailable: StateFlow<Boolean> = _coreAvailable.asStateFlow()

    private val _hasAccount = MutableStateFlow(false)
    val hasAccount: StateFlow<Boolean> = _hasAccount.asStateFlow()

    private val _live = MutableStateFlow(LiveStatus())
    val live: StateFlow<LiveStatus> = _live.asStateFlow()

    private val _authPrompts = MutableSharedFlow<AuthPromptRequest>(extraBufferCapacity = 4)
    val authPrompts: SharedFlow<AuthPromptRequest> = _authPrompts.asSharedFlow()

    fun setCoreAvailable(available: Boolean) {
        _coreAvailable.value = available
    }

    fun setHasAccount(present: Boolean) {
        _hasAccount.value = present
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

    fun beginSession() {
        _live.value = LiveStatus(
            phase = Phase.STARTING,
            log = listOf(
                trRuntime(
                    "Starting URnetwork core",
                    "راه‌اندازی هسته URnetwork",
                    "تشغيل نواة URnetwork",
                    "Iniciando núcleo URnetwork",
                    "Запуск ядра URnetwork",
                    "正在启动 URnetwork 核心",
                ),
            ),
        )
    }

    fun updateLive(transform: (LiveStatus) -> LiveStatus) {
        _live.update(transform)
    }

    fun appendLog(line: String) {
        if (line.isBlank()) return
        _live.update { it.copy(log = (it.log + line).takeLast(30)) }
    }

    fun endSession(error: String? = null) {
        _live.update { cur ->
            if (error == null) {
                LiveStatus()
            } else {
                cur.copy(
                    phase = Phase.FAILED,
                    error = error,
                    log = (cur.log + error).takeLast(30),
                )
            }
        }
    }
}
