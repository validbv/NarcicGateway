package dev.valid7996.narcicgeteway.domain.enginepack

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Downloadable engine packs (stage 1).
 *
 * Owner decision 2026-12-30: keep ONLY Xray and sing-box in the main
 * APK; separate every other engine. Separate packs live in the
 * validbv/NarcicEngines repository releases; the app downloads a pack
 * only when the user picks that engine.
 * Pack-separated standalone native binaries: Geph, URnetwork, Firefox
 * VPN, Opera/Daffodil, WARP and Tor (+WebTunnel plugin).
 * Still blocked: Lantern, Psiphon and the DNS tunnels live inside the
 * combined nrgcore gomobile AAR with Xray/sing-box, so they cannot
 * leave until that bind is split into per-engine AAR packs.
 * Windscribe, TunnelBear, Outline, Argo and SoftEther are Kotlin/config
 * engines on shared cores with no separate native binary. Owner asked
 * to separate them too (2026-12-30): they are config/catalog packs
 * (catalog.json marker zip, same download/badge/delete flow). Their
 * Kotlin code stays in the APK, so size saving is negligible; the pack
 * gates selection until downloaded. Narcic TG and Proton remain
 * in-APK (TG is the top row; Proton guest needs Lantern bootstrap).
 * See docs/ENGINE_MODULES.md.
 */
data class EnginePackInfo(
    val id: String,
    val choiceId: String,
    val libName: String,
    /** Extra binaries in the same pack zip (e.g. Tor WebTunnel plugin). */
    val extraLibNames: List<String> = emptyList(),
    /** Config/catalog pack: libName is catalog.json, no native binary. */
    val configPack: Boolean = false,
) {
    val libNames: List<String> get() = listOf(libName) + extraLibNames
}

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
        EnginePackInfo("warp", "warp", "libwarp.so"),
        EnginePackInfo("tor", "tor", "libtor.so", listOf("libwebtunnel.so")),
        EnginePackInfo("windscribe", "windscribe", "catalog.json", configPack = true),
        EnginePackInfo("tunnelbear", "tunnelbear", "catalog.json", configPack = true),
        EnginePackInfo("outline", "outline", "catalog.json", configPack = true),
        EnginePackInfo("argo", "argo", "catalog.json", configPack = true),
        EnginePackInfo("softether", "softether", "catalog.json", configPack = true),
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
