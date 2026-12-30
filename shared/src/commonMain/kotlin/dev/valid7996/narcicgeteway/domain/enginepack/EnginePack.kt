package dev.valid7996.narcicgeteway.domain.enginepack

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Downloadable engine packs (stage 1).
 *
 * Kept in the main APK: Xray, sing-box, Lantern, WARP, Narcic TG, Tor.
 * Separate packs live in the validbv/NarcicEngines repository releases;
 * the app downloads a pack only when the user picks that engine.
 * Stage 1 packs are the standalone native binaries: Geph, URnetwork,
 * Firefox VPN (libnarcissus) and Opera/Daffodil (libopera).
 * Psiphon is still inside the combined nrgcore gomobile AAR and the
 * remaining engines (Windscribe, TunnelBear, Outline, Proton, SoftEther,
 * Argo) are config/Kotlin engines on shared cores, so they carry no
 * separate native binary to remove yet; see docs/ENGINE_MODULES.md.
 */
data class EnginePackInfo(
    val id: String,
    val choiceId: String,
    val libName: String,
)

data class EnginePackState(
    val installed: Boolean = false,
    val downloading: Boolean = false,
    val progressPercent: Int = 0,
    val error: String? = null,
)

object EnginePacksShared {
    /**
     * NarcicEngines is private: the app lists the latest release through
     * the GitHub API and downloads manifest.json + pack zips from the
     * release asset endpoint with its read-only token (see EnginePacks).
     */
    const val LATEST_RELEASE_API_URL =
        "https://api.github.com/repos/validbv/NarcicEngines/releases/latest"

    /** CI also uploads packs with the NarcicGateway release assets. */
    const val FALLBACK_RELEASE_API_URL =
        "https://api.github.com/repos/validbv/NarcicGateway/releases/latest"

    val catalog: List<EnginePackInfo> = listOf(
        EnginePackInfo("geph", "geph", "libgeph.so"),
        EnginePackInfo("urnetwork", "urnetwork", "liburnetwork.so"),
        EnginePackInfo("firefox", "firefox", "libnarcissus.so"),
        EnginePackInfo("opera", "golenarges", "libopera.so"),
    )

    fun packForChoice(choiceId: String): EnginePackInfo? =
        catalog.firstOrNull { it.choiceId == choiceId }

    private val _states = MutableStateFlow<Map<String, EnginePackState>>(emptyMap())
    val states: StateFlow<Map<String, EnginePackState>> = _states

    /** Installed by the Android app; downloads + verifies + installs a pack by id. */
    var installer: ((String) -> Unit)? = null

    /** Installed by the Android app; deletes a downloaded pack by id. */
    var deleter: ((String) -> Unit)? = null

    /** Installed by the Android app; re-reads which packs are on disk. */
    var refresher: (() -> Unit)? = null

    fun update(id: String, state: EnginePackState) {
        _states.value = _states.value + (id to state)
    }

    fun stateForChoice(choiceId: String): EnginePackState? =
        packForChoice(choiceId)?.let { _states.value[it.id] }

    /** True only when a pack engine is known to be missing on this device. */
    fun needsDownload(choiceId: String): Boolean {
        val pack = packForChoice(choiceId) ?: return false
        val state = _states.value[pack.id] ?: return false
        return !state.installed
    }
}
