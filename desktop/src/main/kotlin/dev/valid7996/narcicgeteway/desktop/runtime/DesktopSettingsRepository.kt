package dev.valid7996.narcicgeteway.desktop.runtime

import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.RunMode
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

class DesktopSettingsRepository(private val store: KeyValueStore) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val KEY = "app_settings_v2"

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun defaultDesktopSettings() = AppSettings(
        themeProfileId = "noir",
        runMode = RunMode.SystemProxy,
        useHevTun = true,
        useZepTun = false,
        enableIpv6 = false,
        onboardingVersion = 1,
    )

    private fun load(): AppSettings {
        val raw = store.getString(KEY) ?: return defaultDesktopSettings()
        return runCatching {
            json.decodeFromString(AppSettings.serializer(), raw)
        }.getOrElse { defaultDesktopSettings() }
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val updated = synchronized(this) {
            val next = transform(_settings.value)
            _settings.value = next
            store.putString(KEY, json.encodeToString(AppSettings.serializer(), next))
            next
        }
        // Keep _settings synchronized cleanly
        _settings.value = updated
    }
}
