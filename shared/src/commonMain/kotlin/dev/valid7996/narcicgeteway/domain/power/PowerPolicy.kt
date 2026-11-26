package dev.valid7996.narcicgeteway.domain.power

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object PowerPolicy {
    data class Cadence(

        val tickMs: Long,

        val notifySeconds: Int,

        val autoPollSeconds: Int,
    )

    private val _screenAwake = MutableStateFlow(true)
    val screenAwake: StateFlow<Boolean> = _screenAwake.asStateFlow()

    private val _appInForeground = MutableStateFlow(true)
    val appInForeground: StateFlow<Boolean> = _appInForeground.asStateFlow()

    private val _powerSaveMode = MutableStateFlow(false)
    val powerSaveMode: StateFlow<Boolean> = _powerSaveMode.asStateFlow()

    fun setScreenAwake(awake: Boolean) {
        _screenAwake.value = awake
    }

    fun setAppForeground(foreground: Boolean) {
        _appInForeground.value = foreground
    }

    fun setPowerSaveMode(enabled: Boolean) {
        _powerSaveMode.value = enabled
    }

    fun cadence(screenOn: Boolean): Cadence =
        cadence(
            screenOn = screenOn,
            appInForeground = screenOn,
            showSpeedNotification = screenOn,
            powerSaveMode = false,
        )

    /**
     * Adaptive polling and UI notification cadence to minimize CPU, JNI/binder IPC, and radio wakeups:
     * - Screen off: 60s watchdog ticks, no notifications/widgets, calm 5m auto-select status checks.
     * - Power-save + background: 30s ticks with notifications suppressed.
     * - Power-save + foreground: 3s metrics, 6s notification updates.
     * - Foreground interactive: 1s metrics for live charts, 3s notification updates.
     * - Background with speed notification/widget active: 3s updates.
     * - Background without speed surfaces: 15s calm metrics.
     */
    fun cadence(
        screenOn: Boolean,
        appInForeground: Boolean,
        showSpeedNotification: Boolean,
        powerSaveMode: Boolean = false,
    ): Cadence = when {
        !screenOn -> Cadence(tickMs = 60_000L, notifySeconds = -1, autoPollSeconds = 300)
        powerSaveMode && !appInForeground -> Cadence(tickMs = 30_000L, notifySeconds = -1, autoPollSeconds = 120)
        powerSaveMode -> Cadence(tickMs = 3_000L, notifySeconds = 6, autoPollSeconds = 30)
        appInForeground -> Cadence(tickMs = 1_000L, notifySeconds = 3, autoPollSeconds = 5)
        showSpeedNotification -> Cadence(tickMs = 3_000L, notifySeconds = 3, autoPollSeconds = 15)
        else -> Cadence(tickMs = 15_000L, notifySeconds = 30, autoPollSeconds = 30)
    }
}
