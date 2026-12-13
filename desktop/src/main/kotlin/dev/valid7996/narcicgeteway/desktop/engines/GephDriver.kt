package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.domain.config.GephProfile
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.geph.GephChildProcess
import dev.valid7996.narcicgeteway.domain.geph.GephConfig
import dev.valid7996.narcicgeteway.domain.geph.GephConnInfo
import dev.valid7996.narcicgeteway.domain.geph.GephControlClient
import dev.valid7996.narcicgeteway.domain.geph.GephControlEndpoint
import dev.valid7996.narcicgeteway.domain.geph.GephEngineHost
import dev.valid7996.narcicgeteway.domain.geph.GephExitChoice
import dev.valid7996.narcicgeteway.domain.geph.GephPlatformHooks
import dev.valid7996.narcicgeteway.domain.geph.GephRun
import dev.valid7996.narcicgeteway.domain.geph.GephRuntime
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeLatencyProbe
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.concurrent.Volatile

/**
 * Desktop driver for `geph5-client` (`geph` on Linux/macOS, `geph.exe` on Windows).
 * Shares account management, PoW registration, broker exits and LivePing logic via [GephEngineHost].
 */
class GephDriver {
    private val lock = Any()
    @Volatile private var process: GephChildProcess? = null
    @Volatile private var control: GephControlClient? = null
    @Volatile private var tunnelActive: Boolean = false
    @Volatile private var activeBypassHosts: Set<String> = emptySet()

    val dataDir: File by lazy { File(HostOs.dataDir(), "geph").apply { mkdirs() } }

    fun installHost() {
        val secretFile = File(dataDir, "geph-account.json")
        GephEngineHost.install(
            GephPlatformHooks(
                findBinary = { EngineWorkspace.extractBinary("geph") },
                dataDir = { dataDir },
                preferUnixControl = false,
                secretStoreRead = {
                    if (secretFile.isFile) runCatching { secretFile.readText(Charsets.UTF_8) }.getOrNull() else null
                },
                secretStoreWrite = { text ->
                    secretFile.parentFile?.mkdirs()
                    secretFile.writeText(text, Charsets.UTF_8)
                    if (HostOs.current != HostOs.WINDOWS) {
                        runCatching {
                            Files.setPosixFilePermissions(
                                secretFile.toPath(),
                                PosixFilePermissions.fromString("rw-------"),
                            )
                        }
                    }
                },
                secretStoreDelete = { runCatching { secretFile.delete() } },
                tempDir = { File(dataDir, "tmp").apply { mkdirs() } },
            ),
        )
    }

    fun isAvailable(): Boolean = EngineWorkspace.extractBinary("geph") != null

    fun isAlive(): Boolean = tunnelActive && process?.isAlive == true

    fun currentBypassHosts(): Set<String> = activeBypassHosts

    fun start(profile: GephProfile): Result<Int> = runCatching {
        stopTunnel()
        installHost()
        if (!isAvailable()) error(GephEngineHost.MSG_MISSING_BINARY)

        val cred = GephEngineHost.credential() ?: run {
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
            ).getOrThrow()
        }

        val attempts = if (!profile.isAuto) {
            listOf(GephExitChoice(profile.normalizedCountry(), profile.cityName.ifBlank { null }))
        } else {
            val fastest = GephRuntime.fastestMeasuredCountry()
            listOfNotNull(fastest?.let { GephExitChoice(it) }, GephExitChoice.AUTO)
        }

        var lastError: Throwable? = null
        for (exit in attempts) {
            val socksPort = PortAllocator.allocateTcp(LocalPorts.GEPH_SOCKS)
            val ctlPort = PortAllocator.allocateTcp(LocalPorts.GEPH_CONTROL, exclude = setOf(socksPort))
            val ep = GephControlEndpoint.Tcp("127.0.0.1", ctlPort)
            val run = GephRun(
                credential = cred,
                exit = exit,
                dryRun = false,
                controlEndpoint = ep,
                cacheFile = GephEngineHost.cacheFile(cred).absolutePath,
                socks5 = "127.0.0.1:$socksPort",
                allowDirect = profile.allowDirect && GephRuntime.allowDirect.value,
            )
            val cfgFile = File(dataDir, "config.json").apply { writeText(GephConfig.encode(run)) }

            val proc = GephEngineHost.startManagedProcess(
                name = "desktop",
                configFile = cfgFile,
                workDir = dataDir,
                onLine = { GephEngineHost.log(it) },
            )
            val ctrl = GephEngineHost.newControlClient(ep)
            synchronized(lock) {
                process = proc
                control = ctrl
            }

            val info = awaitSession(proc, ctrl, 90_000L)
            val latency = if (info != null) {
                WindscribeLatencyProbe.livePingMeasure("127.0.0.1", socksPort, 10_000)
                    ?: WindscribeLatencyProbe.livePingMeasure("127.0.0.1", socksPort, 10_000)
            } else {
                null
            }
            if (info != null && latency != null) {
                val country = info.sessions.firstOrNull()?.country.orEmpty()
                if (country.length == 2) GephRuntime.recordPing(country, true, latency)
                activeBypassHosts = info.sessions.flatMap { s ->
                    listOfNotNull(
                        s.exitAddress.takeIf { it.isNotBlank() && it != "0.0.0.0" },
                        s.bridge?.substringBeforeLast(':')?.takeIf { it.isNotBlank() && it != "0.0.0.0" },
                    )
                }.toSet()
                tunnelActive = true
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
                LogBus.append("I/GEPH desktop connected exit=$country ${latency}ms port=$socksPort")
                return@runCatching socksPort
            }

            lastError = IllegalStateException(
                when {
                    !proc.isAlive -> "Geph engine exited unexpectedly"
                    info == null -> "Geph did not open a session in time"
                    else -> "No HTTP response through Geph tunnel"
                },
            )
            exit.country?.let { GephRuntime.recordPing(it, false, null) }
            stopTunnel()
        }
        throw lastError ?: IllegalStateException("Geph connection failed")
    }

    private fun awaitSession(
        proc: GephChildProcess,
        ctrl: GephControlClient,
        budgetMs: Long,
    ): GephConnInfo? {
        val deadline = System.currentTimeMillis() + budgetMs
        while (System.currentTimeMillis() < deadline) {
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

    fun stopTunnel() {
        synchronized(lock) {
            tunnelActive = false
            activeBypassHosts = emptySet()
            if (GephEngineHost.liveControl === control) GephEngineHost.liveControl = null
            val p = process
            process = null
            val c = control
            control = null
            p?.stop(c)
            GephRuntime.setStatusDetail(null)
        }
    }

    fun shutdown() {
        stopTunnel()
        GephEngineHost.onAppBackground()
    }
}
