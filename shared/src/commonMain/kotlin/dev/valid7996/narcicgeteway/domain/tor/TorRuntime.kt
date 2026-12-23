package dev.valid7996.narcicgeteway.domain.tor

import dev.valid7996.narcicgeteway.shared.resources.Res
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.concurrent.Volatile

data class TorBinaryStatus(
    val torReady: Boolean = true,
    val webtunnelReady: Boolean = true,
)

/**
 * Platform-neutral Tor + WebTunnel state & action bridge consumed by shared Compose UI
 * and implemented by Android (`AppContainer`/`TorController`) and Desktop (`DesktopConnectionManager`/`TorDriver`).
 */
object TorRuntime {
    private val _settings = MutableStateFlow(TorEngineSettings.DEFAULT)
    val settings: StateFlow<TorEngineSettings> = _settings.asStateFlow()

    private val _lastConnect = MutableStateFlow(TorLastConnect())
    val lastConnect: StateFlow<TorLastConnect> = _lastConnect.asStateFlow()

    private val _refreshedBridges = MutableStateFlow<List<WebTunnelBridge>>(emptyList())
    val refreshedBridges: StateFlow<List<WebTunnelBridge>> = _refreshedBridges.asStateFlow()

    private val _binaryStatus = MutableStateFlow(TorBinaryStatus())
    val binaryStatus: StateFlow<TorBinaryStatus> = _binaryStatus.asStateFlow()

    @Volatile
    var updateSettingsAction: (((TorEngineSettings) -> TorEngineSettings) -> Unit)? = null

    @Volatile
    var applyLiveExitAction: (suspend (TorEngineSettings) -> Boolean)? = null

    @Volatile
    var scanBridgesAction: (suspend (List<WebTunnelBridge>) -> Map<WebTunnelBridge, Int>)? = null

    fun setSettings(next: TorEngineSettings) {
        _settings.value = next.validated()
    }

    fun updateSettings(transform: (TorEngineSettings) -> TorEngineSettings) {
        val cb = updateSettingsAction
        if (cb != null) {
            cb(transform)
        } else {
            _settings.value = transform(_settings.value).validated()
        }
    }

    fun setLastConnect(last: TorLastConnect) {
        _lastConnect.value = last
    }

    fun setRefreshedBridges(bridges: List<WebTunnelBridge>) {
        _refreshedBridges.value = bridges
    }

    fun setBinaryStatus(status: TorBinaryStatus) {
        _binaryStatus.value = status
    }

    suspend fun loadBundledBridges(): List<WebTunnelBridge> {
        val text = runCatching { Res.readBytes("files/tor/bridges-webtunnel.txt").decodeToString() }
            .getOrDefault("")
        return WebTunnelBridgeParser.parseAll(text)
    }

    suspend fun scanBridges(bridges: List<WebTunnelBridge>): Map<WebTunnelBridge, Int> =
        scanBridgesAction?.invoke(bridges).orEmpty()

    suspend fun applyLiveExit(settings: TorEngineSettings): Boolean =
        applyLiveExitAction?.invoke(settings) ?: false
}
