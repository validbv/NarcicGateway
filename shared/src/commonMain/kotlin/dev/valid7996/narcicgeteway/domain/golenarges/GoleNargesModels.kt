package dev.valid7996.narcicgeteway.domain.golenarges

import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

/**
 * Daffodil is Opera's free "VPN" (a SurfEasy HTTP/SOCKS proxy) driven by the
 * `opera-proxy` core. The engine takes a region, never a per-server config, so the
 * three regions are the selectable entries in Servers.
 */
@Serializable
enum class GoleNargesRegion(val cliValue: String) {
    Europe("eu"),
    Americas("us"),
    Asia("as"),
    Auto("auto"),
    ;

    fun label(): String = when (this) {
        Europe -> trRuntime("Europe", "اروپا", "أوروبا", "Europa", "Европа", "欧洲")
        Americas -> trRuntime("Americas", "آمریکا", "الأمريكتان", "América", "Америка", "美洲")
        Asia -> trRuntime("Asia", " آسیا", "آسيا", "Asia", "Азия", "亚洲")
        Auto -> trRuntime("Auto (Fastest)", "خودکار (سریع‌ترین)", "تلقائي (الأسرع)", "Auto (Más rápido)", "Авто (Быстрейший)", "自动 (最快)")
    }

    fun detail(): String = when (this) {
        Europe -> "EU"
        Americas -> "AM"
        Asia -> "AS"
        Auto -> trRuntime("Fastest exit", "سریع‌ترین خروجی", "أسرع خروج", "Salida más rápida", "Быстрейший выход", "最快出口")
    }

    /** Region code expected by desktop `opera-proxy` (`AM` rather than `us`); null lets Auto use its default. */
    fun desktopCountry(): String? = when (this) {
        Europe -> "EU"
        Americas -> "AM"
        Asia -> "AS"
        Auto -> null
    }

    companion object {
        fun of(value: String?): GoleNargesRegion =
            entries.firstOrNull { it.cliValue.equals(value?.trim(), ignoreCase = true) }
                ?: entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) }
                ?: Europe
    }
}

@Serializable
data class GoleNargesProfile(
    val region: GoleNargesRegion = GoleNargesRegion.Europe,
    /** Optional upstream SOCKS so the engine can bootstrap on a censored network. */
    val upstreamSocksPort: Int? = null,
) {
    val isValid: Boolean get() = true
}

/** Bridges the UI to whichever platform can actually run the core. */
object GoleNargesRuntime {
    private val _coreAvailable = MutableStateFlow(false)
    val coreAvailable: StateFlow<Boolean> = _coreAvailable.asStateFlow()

    private val _region = MutableStateFlow(GoleNargesRegion.Europe)
    val region: StateFlow<GoleNargesRegion> = _region.asStateFlow()

    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status.asStateFlow()

    fun setCoreAvailable(available: Boolean) {
        _coreAvailable.value = available
    }

    fun isCoreAvailable(): Boolean = _coreAvailable.value

    fun selectRegion(region: GoleNargesRegion) {
        _region.value = region
    }

    fun setStatus(message: String?) {
        _status.value = message
    }

    fun profile(): GoleNargesProfile = GoleNargesProfile(region = _region.value)

    /** Cookie/link name so a saved entry reads "Daffodil · Europe". */
    fun displayName(region: GoleNargesRegion = _region.value): String =
        "Daffodil · ${region.label()}"
}
