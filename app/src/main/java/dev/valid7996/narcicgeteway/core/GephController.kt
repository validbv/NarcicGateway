package dev.valid7996.narcicgeteway.core

import android.content.Context
import android.os.SystemClock
import dev.valid7996.narcicgeteway.domain.config.GephProfile
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers
import dev.valid7996.narcicgeteway.domain.geph.GephChildProcess
import dev.valid7996.narcicgeteway.domain.geph.GephConfig
import dev.valid7996.narcicgeteway.domain.geph.GephConnInfo
import dev.valid7996.narcicgeteway.domain.geph.GephControlClient
import dev.valid7996.narcicgeteway.domain.geph.GephCredential
import dev.valid7996.narcicgeteway.domain.geph.GephEngineHost
import dev.valid7996.narcicgeteway.domain.geph.GephExitChoice
import dev.valid7996.narcicgeteway.domain.geph.GephRun
import dev.valid7996.narcicgeteway.domain.geph.GephRuntime
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeLatencyProbe
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.Volatile

/**
 * Owns the `libgeph.so` (`geph5-client v0.5.5`) child process inside `:vpn` (`NrgVpnService`).
 * Exposes a local SOCKS5 listener bridged by `FrontCore` + `HevTunCore`/`ZepTunCore` while
 * `NrgVpnService` excludes the app itself from TUN so Geph's own sockets bypass the VPN.
 */
class GephController(
    private val context: Context,
    private val profileJson: String,
    private val onEstablished: (socksPort: Int) -> Unit,
    private val onStopped: (String?) -> Unit,
) {
    private val stopped = AtomicBoolean(false)
    @Volatile private var process: GephChildProcess? = null
    @Volatile private var control: GephControlClient? = null
    @Volatile private var worker: Thread? = null

    val isRunning: Boolean
        get() = !stopped.get() && process?.isAlive == true

    fun start(): Boolean {
        GephSupport.install(context)
        if (!GephSupport.isBinaryAvailable(context)) {
            LogBus.append("E/geph libgeph.so is missing for this device ABI")
            onStopped(GephEngineHost.MSG_MISSING_BINARY)
            return false
        }
        val profile = runCatching {
            json.decodeFromString(GephProfile.serializer(), profileJson)
        }.getOrElse {
            onStopped("Invalid Geph profile")
            return false
        }
        stopped.set(false)
        val t = Thread({ runSession(profile) }, "geph-vpn-worker").apply { isDaemon = true }
        worker = t
        t.start()
        return true
    }

    fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        stopEngine()
        GephRuntime.setStatusDetail(null)
        runCatching { worker?.interrupt() }
    }

    private fun stopEngine() {
        if (GephEngineHost.liveControl === control) GephEngineHost.liveControl = null
        val p = process
        process = null
        val c = control
        control = null
        p?.stop(c)
    }

    private fun runSession(profile: GephProfile) {
        try {
            val cred = GephEngineHost.credential() ?: run {
                if (VpnManager.status.value.engineKind == VpnManager.KIND_GEPH) {
                    VpnManager.onStage(ConnectStage.Account)
                }
                GephRuntime.setStatusDetail(
                    trRuntime(
                        "Creating free Geph account (first time only)...",
                        "در حال ساخت حساب رایگان Geph (فقط بار اول)...",
                        "جارٍ إنشاء حساب Geph مجاني (للمرة الأولى فقط)...",
                        "Creando cuenta gratuita de Geph (solo la primera vez)...",
                        "Создание бесплатного аккаунта Geph (только первый раз)...",
                        "正在创建免费 Geph 账户 (仅首次)...",
                    ),
                )
                GephEngineHost.registerFree(
                    onProgress = { pct ->
                        if (VpnManager.status.value.engineKind == VpnManager.KIND_GEPH) {
                            VpnManager.onStageDetail(subPercent = pct)
                        }
                        GephRuntime.setStatusDetail(
                            trRuntime(
                                "Creating free Geph account... $pct%",
                                "در حال ساخت حساب رایگان Geph... $pct٪",
                                "جارٍ إنشاء حساب Geph مجاني... $pct%",
                                "Creando cuenta gratuita de Geph... $pct%",
                                "Создание аккаунта Geph... $pct%",
                                "正在创建免费 Geph 账户... $pct%",
                            ),
                        )
                    },
                    cancelled = { stopped.get() },
                ).getOrElse { err ->
                    if (!stopped.get()) {
                        onStopped(
                            trRuntime(
                                "Failed to create Geph account: ${err.message}",
                                "ساخت حساب Geph ناموفق بود: ${err.message}",
                                "تعذر إنشاء حساب Geph: ${err.message}",
                                "Error al crear cuenta Geph: ${err.message}",
                                "Не удалось создать аккаунт Geph: ${err.message}",
                                "创建 Geph 账户失败: ${err.message}",
                            ),
                        )
                    }
                    return
                }
            }
            if (stopped.get()) return

            val attempts = planAttempts(profile)
            var lastError: String? = null
            for (exit in attempts) {
                if (stopped.get()) return
                val label = exit.country ?: trRuntime("Auto", "خودکار", "تلقائي", "Auto", "Авто", "自动")
                if (VpnManager.status.value.engineKind == VpnManager.KIND_GEPH) {
                    VpnManager.onStage(
                        ConnectStage.Dial,
                        label = trRuntime(
                            "Connecting to Geph exit · $label…",
                            "اتصال Geph به خروجی · $label…",
                            "جارٍ الاتصال بمخرج Geph · $label…",
                            "Conectando a la salida Geph · $label…",
                            "Подключение к выходу Geph · $label…",
                            "正在连接 Geph 出口 · $label…",
                        ),
                    )
                }
                GephRuntime.setStatusDetail(
                    trRuntime(
                        "Connecting to Geph · $label",
                        "اتصال به Geph · $label",
                        "جارٍ الاتصال بـ Geph · $label",
                        "Conectando a Geph · $label",
                        "Подключение к Geph · $label",
                        "正在连接 Geph · $label",
                    ),
                )
                val socksPort = if (LocalPortPicker.isFree(LocalPorts.GEPH_SOCKS)) {
                    LocalPorts.GEPH_SOCKS
                } else {
                    LocalPortPicker.pickPair(LocalPorts.GEPH_SOCKS + 2)
                }

                val ep = GephEngineHost.endpointFor("ctl")
                val run = GephRun(
                    credential = cred,
                    exit = exit,
                    dryRun = false,
                    controlEndpoint = ep,
                    cacheFile = GephEngineHost.cacheFile(cred).absolutePath,
                    socks5 = "127.0.0.1:$socksPort",
                    allowDirect = profile.allowDirect && GephRuntime.allowDirect.value,
                )
                val cfgFile = File(GephEngineHost.dir(), "config.json").apply {
                    writeText(GephConfig.encode(run))
                }
                val proc = GephEngineHost.startManagedProcess(
                    name = "main",
                    configFile = cfgFile,
                    workDir = GephEngineHost.dir(),
                    onLine = { GephEngineHost.log(it) },
                    onExit = { code ->
                        if (!stopped.get()) {
                            LogBus.append("W/Geph process exited ($code)")
                        }
                    },
                )
                val ctrl = GephEngineHost.newControlClient(ep)
                process = proc
                control = ctrl

                val info = awaitSession(proc, ctrl, CONNECT_BUDGET_MS)
                if (info != null && VpnManager.status.value.engineKind == VpnManager.KIND_GEPH) {
                    VpnManager.onStage(ConnectStage.PingVerify)
                }
                val latency = if (info != null && !stopped.get()) {
                    WindscribeLatencyProbe.livePingMeasure("127.0.0.1", socksPort, PROBE_TIMEOUT_MS)
                        ?: WindscribeLatencyProbe.livePingMeasure("127.0.0.1", socksPort, PROBE_TIMEOUT_MS)
                } else {
                    null
                }
                if (info != null && latency != null && !stopped.get()) {
                    val country = info.sessions.firstOrNull()?.country.orEmpty()
                    if (country.length == 2) GephRuntime.recordPing(country, true, latency)
                    GephEngineHost.liveControl = ctrl
                    GephRuntime.setStatusDetail(
                        trRuntime(
                            "Connected to Geph · ${country.ifBlank { "auto" }} (${latency}ms)",
                            "متصل به Geph · ${country.ifBlank { "auto" }} (${latency}ms)",
                            "متصل بـ Geph · ${country.ifBlank { "auto" }} (${latency}ms)",
                            "Conectado a Geph · ${country.ifBlank { "auto" }} (${latency}ms)",
                            "Подключено к Geph · ${country.ifBlank { "auto" }} (${latency}мс)",
                            "已连接 Geph · ${country.ifBlank { "auto" }} (${latency}ms)",
                        ),
                    )
                    LogBus.append("I/GEPH connected exit=$country ${latency}ms port=$socksPort")
                    onEstablished(socksPort)
                    return
                }
                lastError = when {
                    stopped.get() -> return
                    !proc.isAlive -> trRuntime("Geph engine stopped", "موتور Geph بسته شد", "توقف محرك Geph", "El motor Geph se cerró", "Движок Geph остановлен", "Geph 引擎已退出")
                    info == null -> trRuntime("Geph did not connect to exit in time", "Geph در زمان مقرر به خروجی متصل نشد", "لم يتصل Geph بالمخرج في الوقت المحدد", "Geph no se conectó a tiempo", "Geph не подключился к выходу вовремя", "Geph 未能在超时前连接出口")
                    else -> trRuntime("No traffic passed through Geph tunnel", "ترافیک از تونل Geph عبور نکرد", "لم تمر حركة المرور عبر نفق Geph", "No pasó tráfico por el túnel Geph", "Трафик не пошёл через туннель Geph", "流量未通过 Geph 隧道")
                }
                exit.country?.let { GephRuntime.recordPing(it, false, null) }
                stopEngine()
            }
            if (!stopped.get()) {
                val failedMsg = trRuntime("Geph failed to connect", "Geph متصل نشد", "تعذر اتصال Geph", "Geph no pudo conectarse", "Geph не подключился", "Geph 连接失败")
                GephRuntime.setStatusDetail(failedMsg)
                onStopped(lastError ?: failedMsg)
            }
        } catch (t: Throwable) {
            if (!stopped.get()) {
                LogBus.append("E/Geph session error: ${t.message}")
                GephRuntime.setStatusDetail(null)
                onStopped(
                    t.message ?: trRuntime(
                        "Error running Geph",
                        "خطا در اجرای Geph",
                        "خطأ في تشغيل Geph",
                        "Error al ejecutar Geph",
                        "Ошибка запуска Geph",
                        "运行 Geph 出错",
                    ),
                )
            }
        }
    }

    private fun planAttempts(profile: GephProfile): List<GephExitChoice> {
        if (!profile.isAuto) {
            return listOf(GephExitChoice(profile.normalizedCountry(), profile.cityName.ifBlank { null }))
        }
        val fastest = GephRuntime.fastestMeasuredCountry()
        return listOfNotNull(fastest?.let { GephExitChoice(it) }, GephExitChoice.AUTO)
    }

    private fun awaitSession(
        proc: GephChildProcess,
        ctrl: GephControlClient,
        budgetMs: Long,
    ): GephConnInfo? {
        val deadline = SystemClock.elapsedRealtime() + budgetMs
        while (SystemClock.elapsedRealtime() < deadline && !stopped.get()) {
            if (!proc.isAlive) return null
            val info = runCatching { ctrl.connInfo(3_000) }.getOrNull()
            if (info?.connected == true) return info
            try {
                Thread.sleep(400L)
            } catch (_: InterruptedException) {
                return null
            }
        }
        return null
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private const val CONNECT_BUDGET_MS = 90_000L
        private const val PROBE_TIMEOUT_MS = 10_000
    }
}
