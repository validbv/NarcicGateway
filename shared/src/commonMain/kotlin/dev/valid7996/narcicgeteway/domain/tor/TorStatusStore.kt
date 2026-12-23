package dev.valid7996.narcicgeteway.domain.tor

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class TorPhase {
    IDLE,
    STARTING,
    BOOTSTRAPPING,
    BRIDGING,
    CONNECTED,
    FAILED,
}

data class TorUiStatus(
    val phase: TorPhase = TorPhase.IDLE,
    val bootstrapPercent: Int = 0,
    val detail: String = "",
) {
    val isActive: Boolean get() = phase != TorPhase.IDLE

    companion object {
        val Idle = TorUiStatus()
    }
}

data class TorLastConnect(
    val atMillis: Long = 0L,
    val bridgeEndpoint: String = "",
    val bootstrapMs: Long = 0L,
    val fragment: Boolean = false,
    val warm: Boolean = false,
) {
    fun describe(): String = if (atMillis <= 0L) "" else buildString {
        append(bridgeEndpoint.ifBlank { "webtunnel" })
        append(" · ").append(bootstrapMs / 1000).append("s")
        if (warm) append(" · warm")
        if (fragment) append(" · frag")
    }
}

object TorStatusStore {
    private val mutableStatus = MutableStateFlow(TorUiStatus.Idle)
    val status: StateFlow<TorUiStatus> = mutableStatus.asStateFlow()

    fun update(phase: TorPhase, bootstrapPercent: Int = 0, detail: String = "") {
        mutableStatus.value = TorUiStatus(
            phase = phase,
            bootstrapPercent = bootstrapPercent.coerceIn(0, 100),
            detail = detail,
        )
    }

    fun reset() {
        mutableStatus.value = TorUiStatus.Idle
    }
}
