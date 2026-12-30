package dev.valid7996.narcicgeteway.domain.geph

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeLatencyProbe
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.Volatile

data class GephPlatformHooks(
    val findBinary: () -> File?,
    val dataDir: () -> File,
    val preferUnixControl: Boolean = false,
    val unixExchange: ((socketPath: String, requestLine: ByteArray, timeoutMs: Int) -> String?)? = null,
    val unixReachable: ((socketPath: String) -> Boolean)? = null,
    val secretStoreRead: () -> String?,
    val secretStoreWrite: (String) -> Unit,
    val secretStoreDelete: () -> Unit,
    val linkerPath: () -> String? = { null },
    val tempDir: () -> File = { File(System.getProperty("java.io.tmpdir")) },
)

class GephChildProcess private constructor(
    val name: String,
    private val process: Process,
) {
    val isAlive: Boolean get() = runCatching { process.isAlive }.getOrDefault(false)

    fun stop(control: GephControlClient?) {
        if (!isAlive) return
        runCatching { control?.stop() }
        val gone = runCatching { process.waitFor(1_500, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        if (!gone) {
            runCatching { process.destroy() }
            if (!runCatching { process.waitFor(1_000, TimeUnit.MILLISECONDS) }.getOrDefault(false)) {
                runCatching { process.destroyForcibly() }
            }
        }
        runCatching { process.inputStream.close() }
        runCatching { process.outputStream.close() }
    }

    companion object {
        private val ANSI = Regex("\u001B\\[[0-9;]*[A-Za-z]")

        fun start(
            hooks: GephPlatformHooks,
            name: String,
            configFile: File,
            workDir: File,
            onLine: (String) -> Unit,
            onExit: (Int) -> Unit = {},
        ): GephChildProcess {
            val bin = hooks.findBinary()?.takeIf { it.isFile }
                ?: throw IllegalStateException(GephEngineHost.MSG_MISSING_BINARY)
            val baseArgs = listOf(bin.absolutePath, "--config", configFile.absolutePath)
            val attempts = buildList {
                // Linker first when provided (downloaded pack, W^X denies
                // direct exec); direct as fallback. Desktop passes null.
                hooks.linkerPath()?.takeIf { it.isNotBlank() }?.let { linker ->
                    add(listOf(linker, bin.absolutePath, "--config", configFile.absolutePath))
                }
                add(baseArgs)
            }
            var started: Process? = null
            var lastError: Throwable? = null
            for (argv in attempts) {
                val res = runCatching {
                    ProcessBuilder(argv).directory(workDir).redirectErrorStream(true).also { pb ->
                        pb.environment().apply {
                            put("RUST_LOG", "geph=info,geph5_client=info")
                            put("NO_COLOR", "1")
                            put("TERM", "dumb")
                            put("HOME", workDir.absolutePath)
                            put("TMPDIR", hooks.tempDir().apply { mkdirs() }.absolutePath)
                        }
                    }.start()
                }
                if (res.isSuccess) {
                    started = res.getOrThrow()
                    break
                }
                lastError = res.exceptionOrNull()
            }
            val process = started ?: throw IllegalStateException("Could not start Geph", lastError)
            val gp = GephChildProcess(name, process)
            Thread({
                runCatching {
                    BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).use { r ->
                        while (true) {
                            val line = r.readLine() ?: break
                            val clean = line.replace(ANSI, "").trim()
                            if (clean.isNotEmpty()) onLine(clean)
                        }
                    }
                }
                val code = runCatching { process.waitFor() }.getOrDefault(-1)
                LogBus.append("I/GEPH $name exited ($code)")
                onExit(code)
            }, "geph-$name").apply { isDaemon = true }.start()
            return gp
        }
    }
}

/**
 * Shared JVM/Android/Desktop Geph5 runtime host ported from Blackdey's `GephEngine` + `GephAccount` +
 * `GephProbe`:
 * - Query engine (`dryRun = true`, stops 20 s after idle) for PoW registration, sign-in & exit list.
 * - Reuses `liveControl` automatically when a VPN tunnel is already up.
 * - Real exit country latency probing via copied SQLite cache + 2-pass `LivePing`.
 */
object GephEngineHost {
    val MSG_BAD_CODE: String
        get() = trRuntime(
            "Geph account code must contain digits only (16–40 digits).",
            "کد حساب Geph باید فقط عدد باشد (۱۶ تا ۴۰ رقم).",
            "يجب أن يحتوي رمز حساب Geph على أرقام فقط (16 إلى 40 رقمًا).",
            "El código de cuenta Geph debe tener solo dígitos (16 a 40).",
            "Код аккаунта Geph должен содержать только цифры (16–40 цифр).",
            "Geph 账户代码必须仅包含数字（16–40 位）。",
        )
    val MSG_RETIRED: String
        get() = trRuntime(
            "This account code has been rotated; enter your new code from the Geph app.",
            "این کد حساب عوض شده است؛ کد جدید را از برنامه‌ی Geph وارد کنید.",
            "تم تغيير رمز الحساب هذا؛ أدخل الرمز الجديد من تطبيق Geph.",
            "Este código de cuenta fue reemplazado; introduce el nuevo desde Geph.",
            "Этот код аккаунта устарел; введите новый код из приложения Geph.",
            "此账户代码已更换；请从 Geph 应用输入新代码。",
        )
    val MSG_INVALID: String
        get() = trRuntime(
            "Geph did not recognize this account.",
            "Geph این حساب را نشناخت.",
            "لم يتعرف Geph على هذا الحساب.",
            "Geph no reconoció esta cuenta.",
            "Geph не распознал этот аккаунт.",
            "Geph 未识别此账户。",
        )
    val MSG_MISSING_BINARY: String
        get() = trRuntime(
            "Geph engine is missing from this build.",
            "موتور Geph در این بیلد موجود نیست.",
            "محرك Geph غير متوفر في هذا الإصدار.",
            "Falta el motor Geph en esta compilación.",
            "Движок Geph отсутствует в этой сборке.",
            "此版本缺少 Geph 引擎。",
        )
    private const val PROBE_SESSION_BUDGET_MS = 45_000L

    private val NOISE = Regex("dial stage failed|returning unexpired cached|calling broker through|DEBUG|TRACE", RegexOption.IGNORE_CASE)
    private val IMPORTANT = Regex("error|fail|connected|exit|auth|level|panic", RegexOption.IGNORE_CASE)
    @Volatile private var lastLogAt = 0L
    @Volatile private var burst = 0

    @Volatile private var hooks: GephPlatformHooks? = null
    @Volatile var liveControl: GephControlClient? = null

    @Volatile private var queryProc: GephChildProcess? = null
    @Volatile private var queryControl: GephControlClient? = null
    private val queryLock = Any()
    private var queryUsers = 0
    private var idleStop: ScheduledFuture<*>? = null
    private val timer = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "geph-query-timer").apply { isDaemon = true }
    }

    fun install(platformHooks: GephPlatformHooks) {
        hooks = platformHooks
    }

    fun isBinaryAvailable(): Boolean = runCatching {
        hooks?.findBinary()?.isFile == true
    }.getOrDefault(false)

    private fun requireHooks(): GephPlatformHooks =
        hooks ?: error("GephEngineHost is not installed")

    fun dir(): File = requireHooks().dataDir().apply { mkdirs() }
    private fun cacheDir(): File = File(dir(), "cache").apply { mkdirs() }
    fun cacheFile(cred: GephCredential): File = File(cacheDir(), "db-" + cred.tag())

    fun endpointFor(name: String, preferredPort: Int? = null): GephControlEndpoint {
        val h = requireHooks()
        return if (h.preferUnixControl && h.unixExchange != null && h.unixReachable != null) {
            val sock = File(dir(), "$name.sock")
            sock.delete()
            GephControlEndpoint.UnixSocket(sock.absolutePath)
        } else {
            val port = preferredPort ?: WindscribeLatencyProbe.freeLoopbackPort()
            GephControlEndpoint.Tcp("127.0.0.1", port)
        }
    }

    fun newControlClient(endpoint: GephControlEndpoint): GephControlClient {
        val h = requireHooks()
        return GephControlClient(
            endpoint = endpoint,
            unixExchange = h.unixExchange,
            unixReachable = h.unixReachable,
        )
    }

    fun startManagedProcess(
        name: String,
        configFile: File,
        workDir: File = dir(),
        onLine: (String) -> Unit = ::log,
        onExit: (Int) -> Unit = {},
    ): GephChildProcess = GephChildProcess.start(
        hooks = requireHooks(),
        name = name,
        configFile = configFile,
        workDir = workDir,
        onLine = onLine,
        onExit = onExit,
    )

    fun hasStoredCredential(): Boolean = credential() != null

    @Synchronized
    fun credential(): GephCredential? = runCatching {
        val h = hooks ?: return null
        GephCredential.fromJsonString(h.secretStoreRead())
    }.getOrNull()

    @Synchronized
    fun saveCredential(cred: GephCredential) {
        val h = requireHooks()
        h.secretStoreWrite(cred.toJsonString())
        GephRuntime.setHasAccount(true)
        GephRuntime.setAccountInfo(null)
    }

    @Synchronized
    fun forgetCredential() {
        val h = requireHooks()
        credential()?.let { cred ->
            val db = cacheFile(cred)
            listOf(db, File(db.path + "-wal"), File(db.path + "-shm")).forEach { it.delete() }
        }
        h.secretStoreDelete()
        GephRuntime.setHasAccount(false)
    }

    fun <T> withControl(block: (GephControlClient) -> T): T {
        liveControl?.let { return block(it) }
        val control = synchronized(queryLock) {
            queryUsers++
            idleStop?.cancel(false)
            idleStop = null
            try {
                ensureQueryLocked()
            } catch (t: Throwable) {
                queryUsers--
                throw t
            }
        }
        try {
            return block(control)
        } finally {
            synchronized(queryLock) {
                queryUsers--
                if (queryUsers == 0) {
                    idleStop = timer.schedule(
                        { synchronized(queryLock) { if (queryUsers == 0) stopQueryNow() } },
                        20,
                        TimeUnit.SECONDS,
                    )
                }
            }
        }
    }

    private fun ensureQueryLocked(): GephControlClient {
        queryControl?.takeIf { queryProc?.isAlive == true }?.let { return it }
        val h = requireHooks()
        val ep = endpointFor("query")
        val run = GephRun(
            credential = null,
            exit = GephExitChoice.AUTO,
            dryRun = true,
            controlEndpoint = ep,
            cacheFile = File(cacheDir(), "query-db").absolutePath,
        )
        val cfg = File(dir(), "config-query.json")
        cfg.writeText(GephConfig.encode(run))
        val proc = GephChildProcess.start(h, "query", cfg, dir(), onLine = ::log)
        val client = newControlClient(ep)
        val deadline = System.currentTimeMillis() + 20_000L
        while (System.currentTimeMillis() < deadline && proc.isAlive) {
            if (client.reachable()) {
                queryProc = proc
                queryControl = client
                return client
            }
            Thread.sleep(250L)
        }
        proc.stop(null)
        throw IllegalStateException("Geph did not start")
    }

    fun onAppBackground() {
        synchronized(queryLock) {
            if (queryUsers == 0) {
                idleStop?.cancel(false)
                idleStop = null
                stopQueryNow()
            }
        }
    }

    private fun stopQueryNow() {
        val proc = queryProc ?: return
        queryProc = null
        val ctrl = queryControl
        queryControl = null
        Thread({ proc.stop(ctrl) }, "geph-query-stop").start()
    }

    fun refreshInfo(): Result<GephAccountInfo?> = runCatching {
        val cred = credential() ?: return@runCatching null
        val answer = withControl { c ->
            c.brokerRpc("get_user_info_by_cred", buildJsonArray { add(cred.toJsonObject()) })
        }
        val info = GephControlClient.parseUserInfo(answer)?.copy(isLegacy = cred is GephCredential.Legacy)
        GephRuntime.setAccountInfo(info)
        info
    }

    fun secretStatus(secret: String): Result<GephSecretStatus> = runCatching {
        val answer = withControl { c ->
            c.brokerRpc("get_account_secret_status", buildJsonArray { add(secret) })
        }
        GephControlClient.parseSecretStatus(answer)
    }

    fun signInWithSecret(input: String): Result<GephAccountInfo?> = runCatching {
        val secret = GephBuiltInServers.normalizeSecret(input) ?: throw IllegalArgumentException(MSG_BAD_CODE)
        when (secretStatus(secret).getOrThrow()) {
            is GephSecretStatus.Current -> Unit
            GephSecretStatus.Retired -> throw IllegalArgumentException(MSG_RETIRED)
            GephSecretStatus.Invalid -> throw IllegalArgumentException(MSG_INVALID)
        }
        saveCredential(GephCredential.Secret(secret))
        refreshInfo().getOrNull()
    }

    fun signInLegacy(username: String, password: String): Result<GephAccountInfo?> = runCatching {
        val cred = GephCredential.Legacy(username.trim(), password)
        val answer = withControl { c ->
            c.brokerRpc("get_user_info_by_cred", buildJsonArray { add(cred.toJsonObject()) })
        }
        val info = GephControlClient.parseUserInfo(answer)?.copy(isLegacy = true)
            ?: throw IllegalArgumentException(MSG_INVALID)
        saveCredential(cred)
        GephRuntime.setAccountInfo(info)
        info
    }

    fun registerFree(
        onProgress: (Int) -> Unit = {},
        cancelled: () -> Boolean = { false },
    ): Result<GephCredential> = runCatching {
        withControl { c ->
            val index = c.startRegistration()
            val deadline = System.currentTimeMillis() + 15 * 60_000L
            while (System.currentTimeMillis() < deadline) {
                if (cancelled()) throw InterruptedException("cancelled")
                val (progress, secret) = c.pollRegistration(index)
                val pct = (progress.coerceIn(0.0, 1.0) * 100.0).toInt()
                GephRuntime.setRegistrationProgress(pct)
                onProgress(pct)
                if (secret != null) {
                    val code = GephBuiltInServers.normalizeSecret(secret)
                        ?: throw IllegalStateException("bad account code")
                    synchronized(this) {
                        credential()?.let { existing ->
                            GephRuntime.setRegistrationProgress(null)
                            return@withControl existing
                        }
                        val created = GephCredential.Secret(code)
                        saveCredential(created)
                        GephRuntime.setRegistrationProgress(null)
                        return@withControl created
                    }
                }
                Thread.sleep(1_500L)
            }
            GephRuntime.setRegistrationProgress(null)
            throw IllegalStateException("the free-account puzzle did not finish in 15 minutes")
        }
    }

    fun refreshExits(): Result<List<GephExit>> = runCatching {
        val obj = withControl { c -> c.netStatus() } ?: throw IllegalStateException("no answer from Geph broker")
        val list = GephBuiltInServers.parseNetStatus(obj)
        if (list.isNotEmpty()) GephRuntime.setExits(list)
        list
    }

    fun measureCountry(countryCode: String): Long {
        if (liveControl != null) return -1L
        val cred = credential() ?: return -1L
        val h = requireHooks()
        val probeDir = File(dir(), "probe").apply { deleteRecursively(); mkdirs() }
        val db = File(probeDir, "db")
        val mainDb = cacheFile(cred)
        listOf("", "-wal", "-shm").forEach { suffix ->
            val src = File(mainDb.path + suffix)
            if (src.isFile) runCatching { src.copyTo(File(db.path + suffix), overwrite = true) }
        }
        return try {
            probeOne(h, cred, countryCode.trim().uppercase(), db, probeDir)
        } finally {
            probeDir.deleteRecursively()
        }
    }

    private fun probeOne(
        h: GephPlatformHooks,
        cred: GephCredential,
        code: String,
        db: File,
        probeDir: File,
    ): Long {
        val socksPort = WindscribeLatencyProbe.freeLoopbackPort()
        val ep = if (h.preferUnixControl && h.unixExchange != null && h.unixReachable != null) {
            val sock = File(probeDir, "probe.sock").apply { delete() }
            GephControlEndpoint.UnixSocket(sock.absolutePath)
        } else {
            GephControlEndpoint.Tcp("127.0.0.1", WindscribeLatencyProbe.freeLoopbackPort())
        }
        val run = GephRun(
            credential = cred,
            exit = GephExitChoice(country = code.takeIf { it.isNotBlank() }),
            dryRun = false,
            controlEndpoint = ep,
            cacheFile = db.absolutePath,
            socks5 = "127.0.0.1:$socksPort",
            allowDirect = GephRuntime.allowDirect.value,
        )
        val cfg = File(probeDir, "config.json").apply { writeText(GephConfig.encode(run)) }
        val proc = GephChildProcess.start(h, "probe-$code", cfg, probeDir, onLine = {})
        val ctrl = newControlClient(ep)
        return try {
            val deadline = System.currentTimeMillis() + PROBE_SESSION_BUDGET_MS
            var connected = false
            while (System.currentTimeMillis() < deadline && proc.isAlive) {
                if (runCatching { ctrl.connInfo(3_000).connected }.getOrDefault(false)) {
                    connected = true
                    break
                }
                Thread.sleep(400L)
            }
            if (!connected) {
                if (code.length == 2) GephRuntime.recordPing(code, false, null)
                return -1L
            }
            // Blackdey LivePing: warm up the fresh tunnel session first, measure on second pass.
            WindscribeLatencyProbe.livePingMeasure("127.0.0.1", socksPort, 10_000)
            val ms = WindscribeLatencyProbe.livePingMeasure("127.0.0.1", socksPort, 10_000)
            if (code.length == 2) GephRuntime.recordPing(code, ms != null, ms)
            ms ?: -1L
        } catch (_: Exception) {
            if (code.length == 2) GephRuntime.recordPing(code, false, null)
            -1L
        } finally {
            proc.stop(ctrl)
        }
    }

    fun log(line: String) {
        if (NOISE.containsMatchIn(line)) return
        val now = System.currentTimeMillis()
        if (now - lastLogAt > 10_000L) {
            lastLogAt = now
            burst = 0
        }
        if (!IMPORTANT.containsMatchIn(line) && ++burst > 20) return
        LogBus.append("I/GEPH: ${line.take(300)}")
    }
}
