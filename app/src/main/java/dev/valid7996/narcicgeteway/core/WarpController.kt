package dev.valid7996.narcicgeteway.core

import android.net.VpnService
import dev.valid7996.narcicgeteway.core.AppLog as Log
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.PsiphonConfigBuilder
import dev.valid7996.narcicgeteway.domain.config.PsiphonProfile
import dev.valid7996.narcicgeteway.domain.config.WarpProfile
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.warp.WarpEngineHost
import dev.valid7996.narcicgeteway.domain.warp.WarpRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class WarpController(
    private val service: VpnService,
    private val profileJson: String,
    private val onEstablished: (Int) -> Unit,
    private val onStopped: (String?) -> Unit,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stopping = AtomicBoolean(false)

    @Volatile
    private var session: WarpEngineHost.RunningSession? = null

    @Volatile
    private var psiphon: PsiphonController? = null

    @Volatile
    private var watchJob: Job? = null

    val isRunning: Boolean
        get() {
            val outerUp = session?.isAlive() == true
            val inner = psiphon
            return outerUp && (inner == null || inner.isRunning)
        }

    fun start(): Boolean {
        stopping.set(false)
        WarpSupport.install(service)
        WarpOobKeyFetch.bindVpn(service)

        val rawProfile = runCatching {
            json.decodeFromString(WarpProfile.serializer(), profileJson)
        }.getOrElse {
            Log.e(TAG, "invalid WARP profile JSON", it)
            onStopped(
                trRuntime(
                    "Invalid Cloudflare WARP configuration",
                    "تنظیمات Cloudflare WARP معتبر نیست",
                    "إعدادات Cloudflare WARP غير صالحة",
                    "Configuración de Cloudflare WARP inválida",
                    "Неверные настройки Cloudflare WARP",
                    "Cloudflare WARP 配置无效",
                ),
            )
            return false
        }
        val profile = if (rawProfile.carrierOnly) {
            rawProfile.validated()
        } else {
            WarpRuntime.effectiveProfile(rawProfile)
        }
        if (!WarpEngineHost.isBinaryAvailable()) {
            onStopped(WarpEngineHost.MSG_MISSING_BINARY)
            return false
        }

        // An engine-chain carrier is the outer hop, never the WARP -> Psiphon chain.
        val chain = profile.isChainExit && !profile.carrierOnly
        val warpPort = if (chain) LocalPorts.WARP_CHAIN_SOCKS else LocalPorts.WARP_SOCKS

        watchJob?.cancel()
        watchJob = scope.launch {
            WarpRuntime.setStatusDetail(
                trRuntime(
                    "Starting Cloudflare WARP…",
                    "در حال راه‌اندازی Cloudflare WARP…",
                    "جارٍ تشغيل Cloudflare WARP…",
                    "Iniciando Cloudflare WARP…",
                    "Запуск Cloudflare WARP…",
                    "正在启动 Cloudflare WARP…",
                ),
            )
            if (VpnManager.status.value.engineKind == VpnManager.KIND_WARP) {
                VpnManager.onStage(ConnectStage.Dial)
            }
            val started = WarpEngineHost.startSession(
                profileSettings = profile,
                socksPort = warpPort,
                throughPsiphon = chain,
                stopSignal = { stopping.get() },
            )
            val running = started.getOrElse { err ->
                if (!stopping.get()) {
                    Log.e(TAG, "WARP start failed", err)
                    onStopped(
                        err.message ?: trRuntime(
                            "Cloudflare WARP could not connect",
                            "Cloudflare WARP متصل نشد",
                            "تعذر اتصال Cloudflare WARP",
                            "No se pudo conectar Cloudflare WARP",
                            "Cloudflare WARP не подключился",
                            "Cloudflare WARP 无法连接",
                        ),
                    )
                }
                return@launch
            }
            session = running
            if (stopping.get()) {
                running.stop()
                return@launch
            }

            if (!chain) {
                Log.i(TAG, "Cloudflare WARP carrier ready on $warpPort (${running.protocol}, ${running.transport})")
                onEstablished(warpPort)
                monitorOuter(running)
                return@launch
            }

            // Chain: WARP outer -> Psiphon inner
            val dataDir = File(service.filesDir, "warp-psiphon-data").apply { mkdirs() }
            val psiphonProfile = PsiphonProfile(country = profile.normalizedCountry())
            val psiphonCfg = PsiphonConfigBuilder.withUpstreamProxy(
                PsiphonConfigBuilder.build(
                    profile = psiphonProfile,
                    dataDirPath = dataDir.absolutePath,
                    socksPort = LocalPorts.PSIPHON_SOCKS,
                    httpPort = LocalPorts.PSIPHON_HTTP,
                ),
                warpPort,
            )
            var socksPort = LocalPorts.PSIPHON_SOCKS
            val established = AtomicBoolean(false)
            val psi = PsiphonController(
                service = service,
                configJson = psiphonCfg,
                onSocksPort = { port -> socksPort = port },
                onEstablished = {
                    if (established.compareAndSet(false, true)) {
                        Log.i(TAG, "WARP -> Psiphon ready on $socksPort")
                        WarpRuntime.setStatusDetail(null)
                        onEstablished(socksPort)
                    }
                },
                onStopped = { reason ->
                    if (!stopping.get()) {
                        onStopped(
                            reason ?: trRuntime(
                                "Psiphon over WARP stopped",
                                "Psiphon روی WARP متوقف شد",
                                "توقف Psiphon عبر WARP",
                                "Psiphon sobre WARP detenido",
                                "Psiphon через WARP остановлен",
                                "WARP 上的 Psiphon 已停止",
                            ),
                        )
                    }
                },
            )
            psiphon = psi
            WarpRuntime.setStatusDetail(
                trRuntime(
                    "Connecting Psiphon through WARP…",
                    "در حال اتصال Psiphon از روی WARP…",
                    "جارٍ توصيل Psiphon عبر WARP…",
                    "Conectando Psiphon vía WARP…",
                    "Подключение Psiphon через WARP…",
                    "正在通过 WARP 连接 Psiphon…",
                ),
            )
            if (VpnManager.status.value.engineKind == VpnManager.KIND_WARP) {
                VpnManager.onStage(ConnectStage.Handshake)
            }
            if (!psi.start()) {
                return@launch
            }
            monitorOuter(running)
        }
        return true
    }

    private fun monitorOuter(running: WarpEngineHost.RunningSession) {
        val code = runCatching { running.process.waitFor() }.getOrDefault(-1)
        if (!stopping.get()) {
            Log.w(TAG, "WARP process exited ($code)")
            WarpRuntime.setStatusDetail(
                trRuntime(
                    "WARP tunnel stopped",
                    "تونل WARP متوقف شد",
                    "توقف نفق WARP",
                    "Túnel WARP detenido",
                    "Туннель WARP остановлен",
                    "WARP 隧道已停止",
                ),
            )
            psiphon?.stop()
            onStopped(
                trRuntime(
                    "Cloudflare WARP disconnected ($code)",
                    "اتصال Cloudflare WARP قطع شد ($code)",
                    "انقطع اتصال Cloudflare WARP ($code)",
                    "Cloudflare WARP desconectado ($code)",
                    "Cloudflare WARP отключился ($code)",
                    "Cloudflare WARP 已断开 ($code)",
                ),
            )
        }
    }

    fun stop() {
        stopping.set(true)
        WarpOobKeyFetch.bindVpn(null)
        watchJob?.cancel()
        watchJob = null
        psiphon?.stop()
        psiphon = null
        session?.stop()
        session = null
        WarpRuntime.setStatusDetail(null)
        scope.cancel()
    }

    companion object {
        private const val TAG = "WarpController"
    }
}
