package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopKeyValueStore
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.UrnetworkProfile
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeLatencyProbe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.Volatile

/**
 * Desktop driver for the URnetwork core (`urnetwork` / `urnetwork.exe`, built by
 * `tools/build-urnetwork-core.sh` from MLM VPN's GPLv3 wrapper around the MPL-2.0
 * URnetwork SDK — see NOTICE). The desktop port of Android's UrnetworkController +
 * UrnetworkSupport: the same child-process contract (`[ur] listening / ev {json} /
 * error <text>` on stdout, control commands on stdin), the same instant account
 * (`-create`, no email/password, recovery phrase kept beside the token), and the
 * core always in local SOCKS5 mode — TUN is carried by the desktop's own
 * hev/zeptun layer, never by the core.
 *
 * Provide is OFF: the wrapper sets `ProvideModeNone` and disables the provide
 * extender (the build script refuses to build otherwise), so this computer never
 * relays traffic for other URnetwork users. Nothing here can turn it on.
 *
 * The account's concurrent-device limit is the one sharp edge of sharing one
 * account between phone and desktop: when it is hit the core reports a `limit`
 * event and the user is told to disconnect the other device or wait.
 */
class UrnetworkDriver(
    private val store: DesktopKeyValueStore? = null,
    dataDirOverride: File? = null,
    private val binaryOverride: File? = null,
) {
    val dataDir: File = (dataDirOverride ?: File(HostOs.dataDir(), "urnetwork")).apply { mkdirs() }

    private val stopped = AtomicBoolean(true)
    private val stdinLock = Any()
    private val accountLock = Any()

    @Volatile private var process: Process? = null
    @Volatile private var stdinStream: OutputStream? = null
    @Volatile private var reader: Thread? = null
    @Volatile private var watcher: Thread? = null
    @Volatile private var established = false
    @Volatile private var endedWithError = false

    @Volatile private var lastErrorLine: String? = null
    @Volatile private var refusedReason: String? = null
    @Volatile private var loggedOut = false
    @Volatile private var addedProviders = 0
    @Volatile private var connectedProviders = 0
    @Volatile private var evalFailedProviders = 0
    @Volatile private var windowStall = ""
    @Volatile private var contractBlocked = false
    @Volatile private var limitRetryAt = 0L

    // ── files ────────────────────────────────────────────────────────────────

    fun binary(): File? = binaryOverride ?: EngineWorkspace.extractBinary("urnetwork")

    fun isAvailable(): Boolean = binary()?.canExecute() == true

    private fun accountFile(): File = File(dataDir, "account/jwt")
    private fun seedFile(): File = File(dataDir, "account/seed")
    private fun roleDir(role: String): File = File(dataDir, role).apply { mkdirs() }

    fun hasAccount(): Boolean = accountFile().length() > 0L

    fun seedPhrase(): String? =
        runCatching { seedFile().readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** The account's name in URnetwork ("network name"), when the token carries it. */
    fun accountName(): String? =
        runCatching { accountFile().readText().trim() }.getOrNull()
            ?.let { tokenClaim(it, "network_name") }?.ifBlank { null }

    // ── preferences (blocker + chosen location, like Android's prefs) ───────

    fun blockerEnabled(): Boolean = store?.getBoolean(KEY_BLOCKER, false) ?: false

    fun setBlocker(on: Boolean) {
        store?.putBoolean(KEY_BLOCKER, on)
        sendControl("blocker ${if (on) 1 else 0}")
    }

    fun savedLocationJson(): String = store?.getString(KEY_LOCATION).orEmpty()
    fun savedLocationName(): String? = store?.getString(KEY_LOCATION_NAME)?.ifBlank { null }
    fun savedLocationCode(): String? = store?.getString(KEY_LOCATION_CC)?.ifBlank { null }

    fun saveLocation(json: String, name: String, code: String) {
        store?.putString(KEY_LOCATION, json)
        store?.putString(KEY_LOCATION_NAME, name)
        store?.putString(KEY_LOCATION_CC, code)
    }

    fun clearLocation() {
        store?.remove(KEY_LOCATION)
        store?.remove(KEY_LOCATION_NAME)
        store?.remove(KEY_LOCATION_CC)
    }

    // ── account jobs (-create / -restore / -api) ─────────────────────────────

    sealed class ApiResult {
        data class Ok(val json: JsonObject) : ApiResult()
        object SignedOut : ApiResult()
        data class Failed(val reason: String) : ApiResult()
    }

    private class Once(val code: Int, val lines: List<String>, val error: String?)

    /**
     * Makes the instant account. Call only after the user accepted URnetwork's
     * terms on the screen. Blocking (up to a minute and a half). Null on success.
     */
    fun createAccount(): String? {
        val out = runOnce(listOf("-create"), stdin = null, timeoutS = 100)
        val token = runCatching { accountFile().readText().trim() }.getOrDefault("")
        if (token.isEmpty()) {
            LogBus.append("E/urnetwork account not made: exit ${out.code}")
            return out.error?.let { readable(it) } ?: trRuntime(
                "Account creation failed.",
                "حساب ساخته نشد.",
                "تعذر إنشاء الحساب.",
                "No se pudo crear la cuenta.",
                "Не удалось создать аккаунт.",
                "创建账户失败。",
            )
        }
        out.lines.firstOrNull { it.startsWith("seed ") }?.removePrefix("seed ")?.trim()
            ?.takeIf { it.isNotEmpty() }?.let { writeSeed(it) }
        restrictAccountFiles()
        UrnetworkRuntime.setHasAccount(true)
        LogBus.append("I/urnetwork account made")
        return null
    }

    /** Signs in with the recovery phrase of an account made before. Null on success. */
    fun restoreAccount(phrase: String): String? {
        val words = phrase.trim().split(Regex("\\s+")).joinToString(" ")
        if (words.isBlank()) {
            return trRuntime(
                "Recovery phrase is empty.",
                "عبارت بازیابی خالی است.",
                "عبارة الاسترداد فارغة.",
                "La frase de recuperación está vacía.",
                "Фраза восстановления пуста.",
                "恢复助记词为空。",
            )
        }
        val out = runOnce(listOf("-restore"), stdin = words, timeoutS = 100)
        val token = runCatching { accountFile().readText().trim() }.getOrDefault("")
        if (out.code != 0 || token.isEmpty() || out.error != null) {
            return out.error?.let { readable(it) } ?: trRuntime(
                "Recovery phrase rejected.",
                "این عبارت بازیابی پذیرفته نشد.",
                "تم رفض عبارة الاسترداد.",
                "Frase de recuperación rechazada.",
                "Фраза восстановления отклонена.",
                "该恢复助记词无效。",
            )
        }
        writeSeed(words)
        restrictAccountFiles()
        UrnetworkRuntime.setHasAccount(true)
        LogBus.append("I/urnetwork signed in with the recovery phrase")
        return null
    }

    /** Signs in again with the stored recovery phrase; false when there is none or it fails. */
    private fun reauth(): Boolean {
        val words = seedPhrase() ?: return false
        val out = runOnce(listOf("-restore"), stdin = words, timeoutS = 100)
        val token = runCatching { accountFile().readText().trim() }.getOrDefault("")
        if (out.code != 0 || token.isEmpty() || out.error != null) {
            LogBus.append("E/urnetwork signing in again failed: exit ${out.code}")
            return false
        }
        UrnetworkRuntime.setHasAccount(true)
        LogBus.append("I/urnetwork signed in again with the recovery phrase")
        return true
    }

    /** One read-only call with the account's token: "balance" or "locations". Blocking. */
    fun api(what: String): ApiResult {
        if (!hasAccount()) return ApiResult.SignedOut
        return api(what, retried = false)
    }

    private fun api(what: String, retried: Boolean): ApiResult {
        val out = File(roleDir("api"), "urnetwork-$what-${System.nanoTime()}.json")
        try {
            val r = runOnce(listOf("-api", what, "-out", out.absolutePath), stdin = null, timeoutS = 75)
            if (r.code == EXIT_LOGGED_OUT) {
                return if (!retried && reauth()) api(what, retried = true) else ApiResult.SignedOut
            }
            if (r.code != 0 || !out.isFile) {
                return ApiResult.Failed(
                    r.error?.let { readable(it) } ?: trRuntime(
                        "No response received.",
                        "پاسخی نیامد.",
                        "لم يصل أي رد.",
                        "No se recibió respuesta.",
                        "Ответ не получен.",
                        "未收到响应。",
                    ),
                )
            }
            val parsed = runCatching { jsonParser.parseToJsonElement(out.readText()).jsonObject }.getOrNull()
                ?: return ApiResult.Failed(readable("bad api answer"))
            return ApiResult.Ok(parsed)
        } catch (e: Exception) {
            return ApiResult.Failed(e.message ?: e.javaClass.simpleName)
        } finally {
            out.delete()
            File(out.absolutePath + ".tmp").delete()
        }
    }

    private fun writeSeed(phrase: String) {
        runCatching {
            seedFile().apply {
                parentFile?.mkdirs()
                writeText(phrase)
            }
        }
    }

    private fun restrictAccountFiles() {
        if (HostOs.current == HostOs.WINDOWS) return
        for (f in listOf(accountFile(), seedFile())) {
            if (f.exists()) {
                runCatching {
                    Files.setPosixFilePermissions(f.toPath(), PosixFilePermissions.fromString("rw-------"))
                }
            }
        }
        runCatching {
            Files.setPosixFilePermissions(
                File(dataDir, "account").toPath(),
                PosixFilePermissions.fromString("rwx------"),
            )
        }
    }

    /** One short job of the core in the "api" folder: create, restore, a call. */
    private fun runOnce(args: List<String>, stdin: String?, timeoutS: Long): Once {
        synchronized(accountLock) { return runOnceLocked(args, stdin, timeoutS) }
    }

    private fun runOnceLocked(args: List<String>, stdin: String?, timeoutS: Long): Once {
        val bin = binary()
        if (bin == null || !bin.canExecute()) {
            return Once(-1, emptyList(), MSG_MISSING_BINARY)
        }
        val dir = roleDir("api")
        val lines = ArrayList<String>()
        var error: String? = null
        return try {
            val proc = ProcessBuilder(
                listOf(
                    bin.absolutePath,
                    "-state", dir.absolutePath,
                    "-account", accountFile().absolutePath,
                    "-dns", systemDns(tunMode = false).joinToString(","),
                    "-country", "",
                ) + args,
            ).directory(dir).redirectErrorStream(true).also { runEnv(it, dir) }.start()
            proc.outputStream.use { o ->
                if (stdin != null) {
                    o.write((stdin + "\n").toByteArray())
                    o.flush()
                }
            }
            val readerThread = Thread {
                runCatching {
                    BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).useLines { all ->
                        all.forEach { raw ->
                            val line = raw.trim()
                            if (!line.startsWith("[ur] ")) return@forEach
                            val ev = line.removePrefix("[ur] ")
                            synchronized(lines) { lines += ev }
                            if (ev.startsWith("error ")) error = ev.removePrefix("error ")
                        }
                    }
                }
            }.apply { isDaemon = true; start() }
            if (!proc.waitFor(timeoutS, TimeUnit.SECONDS)) {
                proc.destroyForcibly()
                return Once(
                    -1,
                    synchronized(lines) { lines.toList() },
                    trRuntime(
                        "URnetwork timed out.",
                        "URnetwork در زمان مقرر جواب نداد.",
                        "انتهت مهلة URnetwork.",
                        "URnetwork superó el tiempo de espera.",
                        "URnetwork не ответил вовремя.",
                        "URnetwork 响应超时。",
                    ),
                )
            }
            readerThread.join(2_000)
            Once(proc.exitValue(), synchronized(lines) { lines.toList() }, error)
        } catch (e: Exception) {
            Once(-1, synchronized(lines) { lines.toList() }, e.message ?: e.javaClass.simpleName)
        }
    }

    private fun runEnv(pb: ProcessBuilder, dir: File) {
        val tmp = File(dataDir, "tmp").apply { mkdirs() }
        pb.environment().apply {
            put("TMPDIR", tmp.absolutePath)
            if (HostOs.current != HostOs.WINDOWS) put("HOME", dir.absolutePath)
        }
    }

    // ── the SOCKS session ────────────────────────────────────────────────────

    fun isAlive(): Boolean = established && !stopped.get() && process?.isAlive == true

    /**
     * Starts the core in SOCKS5 mode and blocks until a provider has joined and
     * real HTTP traffic passes through the SOCKS port (the same bar Android
     * sets before touching TUN). Returns the SOCKS port.
     *
     * [tunMode] only steers which resolvers the core itself is given: under TUN
     * the LAN/router resolver is unreachable through the tunnel, so private
     * resolvers are dropped there (see [filterResolvers]).
     */
    fun start(profile: UrnetworkProfile, preferredSocksPort: Int, tunMode: Boolean): Result<Int> {
        stop()
        val bin = binary()
        if (bin == null || !bin.canExecute()) {
            val msg = MSG_MISSING_BINARY
            UrnetworkRuntime.endSession(msg)
            return Result.failure(IllegalStateException(msg))
        }
        if (!hasAccount()) {
            val msg = trRuntime(
                "Create a URnetwork account first",
                "اول حساب URnetwork را بسازید",
                "أنشئ حساب URnetwork أولاً",
                "Crea una cuenta URnetwork primero",
                "Сначала создайте аккаунт URnetwork",
                "请先创建 URnetwork 账户",
            )
            UrnetworkRuntime.endSession(msg)
            return Result.failure(IllegalStateException(msg))
        }
        UrnetworkRuntime.setHasAccount(true)
        UrnetworkRuntime.beginSession()
        UrnetworkRuntime.appendLog(CONCURRENT_WARNING)
        endedWithError = false
        established = false
        stopped.set(false)

        val socksPort = PortAllocator.allocateTcp(
            preferred = if (preferredSocksPort > 1024) preferredSocksPort else LocalPorts.URNWORK_SOCKS,
        )

        // A refused sign-in is retried once after signing in again with the stored recovery phrase.
        for (attempt in 1..2) {
            if (stopped.get()) return Result.failure(IllegalStateException("URnetwork start cancelled"))
            resetAttemptState()
            when (runAttempt(bin, profile, socksPort, tunMode)) {
                AttemptResult.Established -> return Result.success(socksPort)
                AttemptResult.Stopped ->
                    return Result.failure(IllegalStateException("URnetwork start cancelled"))
                AttemptResult.Failed -> {
                    val err = failureSummary()
                    endedWithError = true
                    stopped.set(true)
                    UrnetworkRuntime.endSession(err)
                    return Result.failure(IllegalStateException(err))
                }
                AttemptResult.LoggedOut -> {
                    if (attempt == 1 && reauth()) {
                        LogBus.append("I/urnetwork signed in again, retrying the session")
                        UrnetworkRuntime.appendLog(
                            trRuntime(
                                "Auto-refreshing session and retrying...",
                                "تمدید خودکار نشست و تلاش مجدد...",
                                "جارٍ تجديد الجلسة تلقائيًا وإعادة المحاولة...",
                                "Renovando sesión y reintentando...",
                                "Автообновление сессии и повтор...",
                                "正在自动刷新会话并重试...",
                            ),
                        )
                        continue
                    }
                    val err = trRuntime(
                        "URnetwork no longer accepts this account; sign in again with your recovery phrase",
                        "URnetwork ورود این حساب را دیگر نمی‌پذیرد؛ با عبارت بازیابی دوباره وارد شوید",
                        "لم يعد URnetwork يقبل هذا الحساب؛ أعد الدخول بعبارة الاسترداد",
                        "URnetwork ya no acepta esta cuenta; entra con tu frase de recuperación",
                        "URnetwork больше не принимает этот аккаунт; войдите по фразе восстановления",
                        "URnetwork 不再接受此账户登录；请使用恢复助记词重新登录",
                    )
                    endedWithError = true
                    stopped.set(true)
                    UrnetworkRuntime.endSession(err)
                    return Result.failure(IllegalStateException(err))
                }
            }
        }
        return Result.failure(IllegalStateException(failureSummary()))
    }

    fun stop() {
        if (!stopped.compareAndSet(false, true)) {
            // Already stopped (or never started): still make sure nothing lingers.
            killProcess()
            return
        }
        established = false
        synchronized(stdinLock) {
            runCatching { stdinStream?.write("quit\n".toByteArray()); stdinStream?.flush() }
            runCatching { stdinStream?.close() }
            stdinStream = null
        }
        killProcess()
        runCatching { reader?.interrupt() }
        reader = null
        watcher = null
        if (!endedWithError) UrnetworkRuntime.endSession()
    }

    fun shutdown() = stop()

    private fun killProcess() {
        val proc = process
        process = null
        if (proc == null) return
        runCatching {
            if (!proc.waitFor(800, TimeUnit.MILLISECONDS) && proc.isAlive) {
                proc.destroy()
                if (!proc.waitFor(800, TimeUnit.MILLISECONDS) && proc.isAlive) {
                    proc.destroyForcibly()
                    proc.waitFor(1_000, TimeUnit.MILLISECONDS)
                }
            }
        }
        runCatching { proc.inputStream.close() }
        runCatching { proc.errorStream.close() }
    }

    fun sendControl(command: String) {
        val stream = stdinStream ?: return
        runCatching {
            synchronized(stdinLock) {
                stream.write((command + "\n").toByteArray())
                stream.flush()
            }
        }
    }

    private fun resetAttemptState() {
        loggedOut = false
        addedProviders = 0
        connectedProviders = 0
        evalFailedProviders = 0
        windowStall = ""
        contractBlocked = false
        limitRetryAt = 0L
        lastErrorLine = null
        refusedReason = null
    }

    private enum class AttemptResult { Established, Stopped, Failed, LoggedOut }

    private fun runAttempt(
        bin: File,
        profile: UrnetworkProfile,
        socksPort: Int,
        tunMode: Boolean,
    ): AttemptResult {
        var spawned: Process? = null
        try {
            val roleDir = roleDir("vpn")
            val args = buildRunArgs(
                binaryPath = bin.absolutePath,
                stateDir = roleDir.absolutePath,
                accountPath = accountFile().absolutePath,
                socksPort = socksPort,
                dnsList = systemDns(tunMode).joinToString(","),
                desc = deviceDescription(),
                locationJson = profile.effectiveLocationJson(),
                blocker = profile.blockerEnabled || blockerEnabled(),
            )
            val proc = ProcessBuilder(args).directory(roleDir).redirectErrorStream(true)
                .also { runEnv(it, roleDir) }.start()
            spawned = proc
            process = proc
            stdinStream = proc.outputStream

            val listening = AtomicBoolean(false)
            startReaderThread(proc, listening)

            // 1. Wait for the local SOCKS5 listener.
            val sockDeadline = System.currentTimeMillis() + SOCKS_WAIT_MS
            var listeningReady = false
            while (!stopped.get() && System.currentTimeMillis() < sockDeadline) {
                if (!proc.isAlive || loggedOut || refusedReason != null) break
                if (listening.get() && canConnectTcp("127.0.0.1", socksPort)) {
                    listeningReady = true
                    break
                }
                Thread.sleep(150)
            }
            if (stopped.get()) return AttemptResult.Stopped
            if (loggedOut) return AttemptResult.LoggedOut
            if (!listeningReady || !proc.isAlive || refusedReason != null) return AttemptResult.Failed

            // 2. Wait for at least one provider to join the window.
            UrnetworkRuntime.updateLive { it.copy(phase = UrnetworkRuntime.Phase.FINDING) }
            val provDeadline = System.currentTimeMillis() + PROVIDER_WAIT_MS
            var sentProbeAt = 0L
            while (!stopped.get() && System.currentTimeMillis() < provDeadline) {
                if (!proc.isAlive || loggedOut || contractBlocked || limitRetryAt > 0L || refusedReason != null) break
                if (addedProviders > 0 || connectedProviders > 0) break
                val elapsed = System.currentTimeMillis() - (provDeadline - PROVIDER_WAIT_MS)
                if (elapsed > 15_000L && sentProbeAt == 0L) {
                    sentProbeAt = elapsed
                    sendControl("probe")
                }
                Thread.sleep(200)
            }
            if (stopped.get()) return AttemptResult.Stopped
            if (loggedOut) return AttemptResult.LoggedOut
            if (!proc.isAlive || contractBlocked || limitRetryAt > 0L || refusedReason != null ||
                (addedProviders <= 0 && connectedProviders <= 0)
            ) {
                return AttemptResult.Failed
            }

            // 3. Prove end-to-end traffic flows through the SOCKS5 proxy. The
            // probe resolves hostnames through the providers (SOCKS domain
            // form), so a pass proves DNS + data, not just an open port.
            UrnetworkRuntime.updateLive { it.copy(phase = UrnetworkRuntime.Phase.TESTING) }
            UrnetworkRuntime.appendLog(
                trRuntime(
                    "Testing data path...",
                    "آزمایش مسیر انتقال داده...",
                    "جارٍ اختبار مسار البيانات...",
                    "Probando ruta de datos...",
                    "Проверка передачи данных...",
                    "正在测试数据通道...",
                ),
            )
            val dataDeadline = System.currentTimeMillis() + DATA_VERIFY_MS
            var verifiedMs: Long? = null
            var probedDuringVerify = false
            while (!stopped.get() && System.currentTimeMillis() < dataDeadline) {
                if (!proc.isAlive || loggedOut || contractBlocked || refusedReason != null) break
                verifiedMs = WindscribeLatencyProbe.livePingMeasure("127.0.0.1", socksPort, 4_500)
                if (verifiedMs != null) break
                if (!probedDuringVerify && System.currentTimeMillis() > dataDeadline - DATA_VERIFY_MS / 2) {
                    probedDuringVerify = true
                    sendControl("probe")
                }
                Thread.sleep(450)
            }
            if (stopped.get()) return AttemptResult.Stopped
            if (loggedOut) return AttemptResult.LoggedOut
            if (verifiedMs == null) {
                lastErrorLine = lastErrorLine ?: trRuntime(
                    "Providers connected but data failed to pass; try another server or country",
                    "ارائه‌دهنده‌ها متصل شدند اما مسیر داده باز نشد؛ سرور یا کشور دیگری را امتحان کنید",
                    "اتصل المزوّدون لكن تعذر مرور البيانات؛ جرّب خادمًا أو دولة أخرى",
                    "Los proveedores conectaron pero no pasó tráfico; prueba otro país",
                    "Провайдеры подключены, но данные не идут; попробуйте другую страну",
                    "已连接节点但无法传输数据；请尝试其他国家",
                )
                return AttemptResult.Failed
            }

            established = true
            UrnetworkRuntime.updateLive { it.copy(phase = UrnetworkRuntime.Phase.CONNECTED) }
            UrnetworkRuntime.appendLog(
                trRuntime(
                    "Data path established (${verifiedMs}ms)",
                    "مسیر داده برقرار شد (${verifiedMs}ms)",
                    "تم إنشاء مسار البيانات (${verifiedMs}ms)",
                    "Ruta de datos establecida (${verifiedMs}ms)",
                    "Канал передачи данных установлен (${verifiedMs}мс)",
                    "数据通道已建立 (${verifiedMs}ms)",
                ),
            )
            LogBus.append("I/urnetwork desktop connected socks=$socksPort ${verifiedMs}ms provide=off")
            startWatcherThread(proc)
            return AttemptResult.Established
        } catch (t: Throwable) {
            if (!stopped.get()) {
                LogBus.append("E/urnetwork ${t.message}")
                lastErrorLine = t.message ?: trRuntime(
                    "Failed to start URnetwork",
                    "خطا در راه‌اندازی URnetwork",
                    "فشل تشغيل URnetwork",
                    "Error al iniciar URnetwork",
                    "Ошибка запуска URnetwork",
                    "启动 URnetwork 失败",
                )
            }
            return if (stopped.get()) AttemptResult.Stopped else AttemptResult.Failed
        } finally {
            if (!established) {
                // Failed / stopped / logged-out attempt: no core process may linger.
                synchronized(stdinLock) {
                    runCatching { stdinStream?.close() }
                    stdinStream = null
                }
                if (process === spawned) process = null
                runCatching { spawned?.destroy() }
                runCatching {
                    if (spawned?.waitFor(800, TimeUnit.MILLISECONDS) == false && spawned.isAlive) {
                        spawned.destroyForcibly()
                    }
                }
            }
        }
    }

    /** Unexpected core exit after establishment: surface it; the connection manager tears down. */
    private fun startWatcherThread(proc: Process) {
        val t = Thread({
            val exitCode = runCatching { proc.waitFor() }.getOrDefault(-1)
            if (!stopped.get() && process === proc) {
                established = false
                endedWithError = true
                val msg = lastErrorLine ?: trRuntime(
                    "URnetwork core stopped (code $exitCode)",
                    "هسته URnetwork متوقف شد (کد $exitCode)",
                    "توقف نواة URnetwork (رمز $exitCode)",
                    "El núcleo URnetwork se detuvo (código $exitCode)",
                    "Ядро URnetwork остановилось (код $exitCode)",
                    "URnetwork 核心已停止 (代码 $exitCode)",
                )
                LogBus.append("E/urnetwork core exited code=$exitCode")
                UrnetworkRuntime.endSession(msg)
            }
        }, "urnetwork-desktop-watcher").apply { isDaemon = true }
        watcher = t
        t.start()
    }

    private fun startReaderThread(spawned: Process, listening: AtomicBoolean) {
        val logReader = Thread({
            runCatching {
                BufferedReader(InputStreamReader(spawned.inputStream, Charsets.UTF_8)).useLines { lines ->
                    lines.forEach { raw ->
                        val line = raw.trim()
                        if (!line.startsWith("[ur] ")) return@forEach
                        val ev = line.removePrefix("[ur] ")
                        when {
                            ev.startsWith("listening") -> listening.set(true)
                            ev.startsWith("error ") -> {
                                val err = ev.removePrefix("error ")
                                lastErrorLine = readable(err)
                                LogBus.append("E/urnetwork $ev")
                                UrnetworkRuntime.appendLog(lastErrorLine!!)
                            }
                            ev.startsWith("ev ") -> handleEvent(ev.removePrefix("ev "))
                        }
                    }
                }
            }
        }, "urnetwork-desktop-log").apply { isDaemon = true }
        reader = logReader
        logReader.start()
    }

    private fun handleEvent(payload: String) {
        val json = runCatching { jsonParser.parseToJsonElement(payload).jsonObject }.getOrNull() ?: return
        when (json.optString("t")) {
            "stage" -> when (json.optString("s")) {
                "register" -> {
                    UrnetworkRuntime.updateLive { it.copy(phase = UrnetworkRuntime.Phase.REGISTERING) }
                    UrnetworkRuntime.appendLog(
                        trRuntime(
                            "Registering device on URnetwork...",
                            "ثبت دستگاه در حساب URnetwork...",
                            "جارٍ تسجيل الجهاز في URnetwork...",
                            "Registrando dispositivo en URnetwork...",
                            "Регистрация устройства в URnetwork...",
                            "正在 URnetwork 注册设备...",
                        ),
                    )
                }
                "registered" -> UrnetworkRuntime.appendLog(
                    trRuntime("Device registered", "دستگاه در حساب ثبت شد", "تم تسجيل الجهاز", "Dispositivo registrado", "Устройство зарегистрировано", "设备已注册"),
                )
                "account-switch" -> UrnetworkRuntime.appendLog(
                    trRuntime("Account switched — re-registering", "تغییر حساب — ثبت مجدد دستگاه", "تبديل الحساب — إعادة التسجيل", "Cuenta cambiada — re-registrando", "Смена аккаунта — перерегистрация", "已切换账户 — 重新注册设备"),
                )
                "connect" -> {
                    val loc = json["location"] as? JsonObject
                    val name = if (loc == null || loc.optBoolean("best")) {
                        trRuntime("Best automatic route", "بهترین مسیر خودکار", "أفضل مسار تلقائي", "Mejor ruta automática", "Лучший автомаршрут", "最佳自动线路")
                    } else {
                        loc.optString("name").ifBlank { loc.optString("cc").uppercase() }
                    }
                    UrnetworkRuntime.updateLive { cur ->
                        cur.copy(
                            phase = if (cur.phase == UrnetworkRuntime.Phase.CONNECTED) {
                                UrnetworkRuntime.Phase.RECOVERING
                            } else {
                                UrnetworkRuntime.Phase.FINDING
                            },
                        )
                    }
                    UrnetworkRuntime.appendLog(
                        trRuntime(
                            "Finding providers in $name",
                            "جستجوی ارائه‌دهنده در $name",
                            "جارٍ البحث عن مزوّدين في $name",
                            "Buscando proveedores en $name",
                            "Поиск провайдеров в $name",
                            "正在查找 $name 的节点提供方",
                        ),
                    )
                }
            }
            "window" -> {
                val added = json.optInt("added")
                val target = json.optInt("target")
                val eval = json.optInt("eval")
                val evalFailed = json.optInt("evalFailed")
                val stall = json.optString("stall")
                val beforeAdded = addedProviders
                val beforeStall = windowStall
                addedProviders = added
                evalFailedProviders = evalFailed
                windowStall = stall
                UrnetworkRuntime.updateLive { cur ->
                    cur.copy(
                        target = target,
                        added = added,
                        evaluating = eval,
                        evalFailed = evalFailed,
                        stall = stall,
                    )
                }
                if (added > 0 && beforeAdded == 0) {
                    UrnetworkRuntime.appendLog(
                        trRuntime("First provider connected", "اولین ارائه‌دهنده متصل شد", "تم اتصال أول مزوّد", "Primer proveedor conectado", "Первый провайдер подключён", "首个节点提供方已连接"),
                    )
                }
                if (added == 0 && stall.isNotBlank() && stall != beforeStall && stall != "evaluating") {
                    stallText(stall)?.let { UrnetworkRuntime.appendLog(it) }
                }
            }
            "providers" -> {
                val total = json.optInt("n")
                val arr = json["countries"] as? JsonArray
                val codes = arr.orEmpty().mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val cc = o.optString("cc")
                    val n = o.optInt("n")
                    if (cc.isBlank() || cc == "?") null else "${cc.uppercase()}×$n"
                }
                connectedProviders = total
                UrnetworkRuntime.updateLive { it.copy(providers = total, countries = codes) }
            }
            "contract" -> {
                val insufficient = json.optBoolean("insufficient")
                val noPerm = json.optBoolean("noPermission")
                if (insufficient || noPerm) {
                    contractBlocked = true
                    lastErrorLine = quotaExhaustedMessage()
                    UrnetworkRuntime.updateLive { it.copy(insufficient = true) }
                }
            }
            "limit" -> {
                val exceeded = json.optBoolean("exceeded")
                val retry = if (exceeded) json.optLong("retry") else 0L
                if (exceeded) {
                    limitRetryAt = if (retry > 0L) retry else System.currentTimeMillis() + 60_000L
                    lastErrorLine = trRuntime(
                        "Concurrent device limit reached; disconnect URnetwork on the other device (phone/desktop) or try again in a few minutes",
                        "سقف دستگاه‌های هم‌زمان حساب پر شده است؛ URnetwork را روی دستگاه دیگر (گوشی/دسکتاپ) قطع کنید یا چند دقیقهٔ دیگر امتحان کنید",
                        "تم بلوغ الحد الأقصى للأجهزة المتزامنة؛ افصل URnetwork على الجهاز الآخر أو حاول بعد دقائق",
                        "Límite de dispositivos simultáneos alcanzado; desconecta URnetwork en el otro dispositivo o intenta en minutos",
                        "Достигнут лимит одновременных устройств; отключите URnetwork на другом устройстве или повторите позже",
                        "同时在线设备数已达上限；请断开另一台设备上的 URnetwork 或几分钟后重试",
                    )
                    UrnetworkRuntime.updateLive { it.copy(limitUntilMs = limitRetryAt) }
                    UrnetworkRuntime.appendLog(lastErrorLine!!)
                } else {
                    limitRetryAt = 0L
                    UrnetworkRuntime.updateLive { it.copy(limitUntilMs = 0L) }
                }
            }
            "refused" -> {
                val why = readable(json.optString("why"))
                refusedReason = why
                lastErrorLine = why
                UrnetworkRuntime.appendLog(why)
            }
            "logout" -> loggedOut = true
        }
    }

    private fun stallText(stall: String): String? = when (stall) {
        "platform-unreachable" -> trRuntime(
            "URnetwork server unreachable from your network",
            "سرور URnetwork از اینترنت شما در دسترس نیست",
            "خادم URnetwork غير قابل للوصول من شبكتك",
            "Servidor URnetwork inaccesible desde tu red",
            "Сервер URnetwork недоступен из вашей сети",
            "当前网络无法访问 URnetwork 服务器",
        )
        "providers-unresponsive" -> trRuntime(
            "Providers are not responding",
            "ارائه‌دهنده‌ها پاسخ نمی‌دهند",
            "المزوّدون لا يستجيبون",
            "Los proveedores no responden",
            "Провайдеры не отвечают",
            "节点提供方无响应",
        )
        "rate-limited" -> trRuntime(
            "URnetwork temporarily rate-limited requests",
            "سرور URnetwork موقتاً درخواست‌ها را محدود کرده است",
            "قيّد URnetwork الطلبات مؤقتًا",
            "URnetwork limitó temporalmente las solicitudes",
            "URnetwork временно ограничил запросы",
            "URnetwork 暂时限制了请求",
        )
        "auth-failing" -> trRuntime(
            "Account authentication rejected",
            "احراز هویت حساب پذیرفته نشد",
            "تم رفض مصادقة الحساب",
            "Autenticación de cuenta rechazada",
            "Авторизация аккаунта отклонена",
            "账户身份验证被拒绝",
        )
        else -> null
    }

    private fun failureSummary(): String = when {
        refusedReason != null -> refusedReason!!
        contractBlocked -> quotaExhaustedMessage()
        limitRetryAt > System.currentTimeMillis() -> trRuntime(
            "URnetwork temporarily limited this device (concurrent device limit); disconnect the other device or wait a few minutes",
            "سرور URnetwork این دستگاه را موقتاً محدود کرده (سقف دستگاه‌های هم‌زمان حساب)؛ دستگاه دیگر را قطع کنید یا چند دقیقه صبر کنید",
            "قيّد URnetwork هذا الجهاز مؤقتًا (حد الأجهزة المتزامنة)؛ افصل الجهاز الآخر أو انتظر دقائق",
            "URnetwork limitó temporalmente este dispositivo (límite simultáneo); desconecta el otro o espera minutos",
            "URnetwork временно ограничил это устройство (лимит одновременных устройств); отключите другое или подождите",
            "URnetwork 暂时限制了此设备（同时在线上限）；请断开另一台设备或稍等几分钟",
        )
        windowStall.isNotBlank() && windowStall != "evaluating" ->
            stallText(windowStall) ?: lastErrorLine ?: trRuntime(
                "URnetwork could not connect",
                "اتصال URnetwork برقرار نشد",
                "تعذر اتصال URnetwork",
                "No se pudo conectar URnetwork",
                "URnetwork не подключился",
                "URnetwork 无法连接",
            )
        lastErrorLine != null -> lastErrorLine!!
        evalFailedProviders > 0 -> trRuntime(
            "Checked $evalFailedProviders provider(s) but none connected",
            "$evalFailedProviders ارائه‌دهنده بررسی شد ولی هیچ‌کدام از اینترنت شما وصل نشد",
            "تم فحص $evalFailedProviders مزوّد ولم يتصل أي منها",
            "Se probaron $evalFailedProviders proveedores sin éxito",
            "Проверено провайдеров: $evalFailedProviders, ни один не подключился",
            "已检测 $evalFailedProviders 个提供方但均无法连接",
        )
        else -> trRuntime(
            "No reachable provider on your network",
            "هیچ ارائه‌دهنده‌ای از اینترنت شما وصل نشد",
            "لم يتصل أي مزوّد من شبكتك",
            "Ningún proveedor accesible desde tu red",
            "Нет доступных провайдеров в вашей сети",
            "当前网络没有可用的提供方",
        )
    }

    private fun canConnectTcp(host: String, port: Int): Boolean = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), 350)
            true
        }
    }.getOrDefault(false)

    private fun deviceDescription(): String {
        val os = System.getProperty("os.name").orEmpty().ifBlank { HostOs.current.name }
        return "NarcicGetway · $os".take(60)
    }

    // ── desktop system DNS ───────────────────────────────────────────────────

    /**
     * Resolvers for the few names the core resolves itself (the SDK resolves its
     * own servers over DoH; SOCKS destinations are resolved by the providers).
     */
    fun systemDns(tunMode: Boolean): List<String> {
        val found = when (HostOs.current) {
            HostOs.WINDOWS -> windowsDns()
            else -> runCatching {
                parseResolvConf(File("/etc/resolv.conf").readText())
            }.getOrDefault(emptyList())
        }
        return filterResolvers(found, tunMode)
    }

    private fun windowsDns(): List<String> = runCatching {
        val proc = ProcessBuilder("ipconfig", "/all").redirectErrorStream(true).start()
        val text = proc.inputStream.bufferedReader(Charsets.UTF_8).readText()
        proc.waitFor(5, TimeUnit.SECONDS)
        parseIpconfigDns(text)
    }.getOrDefault(emptyList())

    companion object {
        private const val SOCKS_WAIT_MS = 25_000L
        private const val PROVIDER_WAIT_MS = 45_000L
        private const val DATA_VERIFY_MS = 20_000L
        private const val EXIT_LOGGED_OUT = 4
        private const val KEY_BLOCKER = "urnetwork_blocker"
        private const val KEY_LOCATION = "urnetwork_location"
        private const val KEY_LOCATION_NAME = "urnetwork_location_name"
        private const val KEY_LOCATION_CC = "urnetwork_location_cc"
        private val jsonParser = Json { ignoreUnknownKeys = true }
        private val FALLBACK_DNS = listOf("8.8.8.8", "1.1.1.1")

        val MSG_MISSING_BINARY: String
            get() = trRuntime(
                "URnetwork core is not available in this desktop build",
                "هسته URnetwork در این نسخه دسکتاپ موجود نیست",
                "نواة URnetwork غير متوفرة في هذا الإصدار المكتبي",
                "El núcleo URnetwork no está disponible en esta versión de escritorio",
                "Ядро URnetwork недоступно в этой сборке для ПК",
                "此桌面版不包含 URnetwork 核心",
            )

        /** Shown at every start: one free account, a small concurrent-device cap. */
        val CONCURRENT_WARNING: String
            get() = trRuntime(
                "Note: the free URnetwork account limits concurrent devices — if the phone is connected with the same account, disconnect one side first.",
                "توجه: حساب رایگان URnetwork سقف دستگاه هم‌زمان دارد؛ اگر گوشی با همین حساب وصل است، اول یکی از دو طرف را قطع کنید.",
                "ملاحظة: حساب URnetwork المجاني يحدّ الأجهزة المتزامنة — إذا كان الهاتف متصلًا بنفس الحساب فافصل أحد الطرفين أولًا.",
                "Nota: la cuenta gratuita de URnetwork limita los dispositivos simultáneos; si el teléfono está conectado con la misma cuenta, desconecta un lado primero.",
                "Примечание: бесплатный аккаунт URnetwork ограничивает одновременные устройства — если телефон подключён с тем же аккаунтом, сначала отключите одну сторону.",
                "注意：URnetwork 免费账户限制同时在线设备数——若手机已用同一账户连接，请先断开一端。",
            )

        /**
         * The exact core command line. SOCKS only: no `-tun-sock`, and there is
         * no provide flag to pass — provide is off inside the wrapper
         * (ProvideModeNone, enforced by tools/build-urnetwork-core.sh).
         */
        internal fun buildRunArgs(
            binaryPath: String,
            stateDir: String,
            accountPath: String,
            socksPort: Int,
            dnsList: String,
            desc: String,
            locationJson: String,
            blocker: Boolean,
        ): List<String> {
            val args = arrayListOf(
                binaryPath,
                "-state", stateDir,
                "-account", accountPath,
                "-socks", "127.0.0.1:$socksPort",
                "-memory", "64",
                "-desc", desc,
                "-dns", dnsList,
                "-country", "",
                "-control",
            )
            locationJson.trim().takeIf { it.isNotBlank() }?.let { args += listOf("-location", it) }
            if (blocker) args += "-blocker"
            return args
        }

        internal fun parseResolvConf(text: String): List<String> =
            text.lineSequence()
                .map { it.substringBefore('#').substringBefore(';').trim() }
                .filter { it.startsWith("nameserver") }
                .mapNotNull { line ->
                    line.removePrefix("nameserver").trim().substringBefore('%')
                        .takeIf { it.isNotEmpty() }
                }
                .distinct()
                .toList()

        internal fun parseIpconfigDns(text: String): List<String> {
            val out = LinkedHashSet<String>()
            var inDns = false
            for (raw in text.lineSequence()) {
                val line = raw.trim()
                if (line.contains("DNS Servers", ignoreCase = true) && line.contains(':')) {
                    inDns = true
                    line.substringAfter(':').trim().substringBefore('%')
                        .takeIf { isIpLiteral(it) }?.let { out += it }
                    continue
                }
                if (inDns) {
                    val candidate = line.substringBefore('%')
                    if (isIpLiteral(candidate)) {
                        out += candidate
                    } else {
                        inDns = false
                    }
                }
            }
            return out.toList()
        }

        /**
         * Under TUN, private/loopback/link-local resolvers (the router, the
         * systemd stub) are unreachable through the providers and would only
         * stall the core's own lookups, so they are dropped; public system
         * resolvers are kept. With nothing usable, two public resolvers —
         * a core with no resolver asks 127.0.0.1:53 and every name fails.
         */
        internal fun filterResolvers(found: List<String>, tunMode: Boolean): List<String> {
            val clean = found.map { it.trim().substringBefore('%') }
                .filter { isIpLiteral(it) }
                .distinct()
            val usable = if (!tunMode) {
                clean
            } else {
                clean.filterNot { isPrivateOrLocal(it) }
            }
            return usable.ifEmpty { FALLBACK_DNS }
        }

        internal fun isIpLiteral(value: String): Boolean {
            val v = value.trim().removeSurrounding("[", "]")
            if (v.isEmpty()) return false
            val v4 = v.split('.')
            if (v4.size == 4 && v4.all { it.toIntOrNull()?.let { n -> n in 0..255 } == true }) return true
            return ':' in v && runCatching { InetAddress.getByName(v) is Inet6Address }.getOrDefault(false)
        }

        internal fun isPrivateOrLocal(value: String): Boolean {
            val addr = runCatching { InetAddress.getByName(value.removeSurrounding("[", "]")) }
                .getOrNull() ?: return true
            return addr.isLoopbackAddress || addr.isLinkLocalAddress ||
                addr.isSiteLocalAddress || addr.isAnyLocalAddress ||
                (addr is Inet4Address && addr.hostAddress?.startsWith("100.") == true &&
                    (addr.address[1].toInt() and 0xC0) == 0x40) // CGNAT 100.64/10
        }

        /** One claim of a token, unverified — only to read the name of a token this device already holds. */
        internal fun tokenClaim(token: String, name: String): String = runCatching {
            val part = token.split('.').getOrNull(1) ?: return ""
            val payload = jsonParser.parseToJsonElement(
                String(Base64.getUrlDecoder().decode(part), Charsets.UTF_8),
            ).jsonObject
            payload[name]?.jsonPrimitive?.contentOrNull.orEmpty()
        }.getOrDefault("")

        fun quotaExhaustedMessage(): String = trRuntime(
            "URnetwork account data quota exhausted; refills at next cycle.",
            "موجودی دادهٔ حساب URnetwork تمام شده است؛ با شروع دورهٔ بعد دوباره پر می‌شود.",
            "نفدت حصة بيانات حساب URnetwork؛ تتجدد في الدورة التالية.",
            "Cuota de datos de URnetwork agotada; se renueva en el próximo ciclo.",
            "Лимит трафика URnetwork исчерпан; обновится в следующем периоде.",
            "URnetwork 账户流量已用尽；将在下个周期刷新。",
        )

        /** The core's own words for a failure, put in the user's language where they are known. */
        fun readable(error: String): String {
            val e = error.lowercase()
            return when {
                e.contains("no account") -> trRuntime(
                    "No URnetwork account on this device.",
                    "حساب URnetwork روی این دستگاه نیست.",
                    "لا يوجد حساب URnetwork على هذا الجهاز.",
                    "No hay cuenta URnetwork en este dispositivo.",
                    "На этом устройстве нет аккаунта URnetwork.",
                    "此设备上没有 URnetwork 账户。",
                )
                e.startsWith("auth") || e.contains("401") || e.contains("403") -> trRuntime(
                    "URnetwork no longer accepts this sign-in; restore using your recovery phrase.",
                    "URnetwork ورود این حساب را دیگر نمی‌پذیرد؛ با عبارت بازیابی دوباره وارد شوید.",
                    "لم يعد URnetwork يقبل تسجيل الدخول؛ استعده بعبارة الاسترداد.",
                    "URnetwork rechazó la sesión; entra con tu frase de recuperación.",
                    "URnetwork отклонил вход; войдите по фразе восстановления.",
                    "URnetwork 已拒绝此登录；请用恢复助记词重新登录。",
                )
                e.contains("client_limit") -> trRuntime(
                    "Concurrent device limit reached for this account; disconnect the other device or wait.",
                    "حساب به سقف دستگاه‌های هم‌زمان رسیده است؛ دستگاه دیگر را قطع کنید یا صبر کنید.",
                    "وصل الحساب إلى الحد الأقصى للأجهزة المتزامنة؛ افصل الجهاز الآخر أو انتظر.",
                    "Límite de dispositivos simultáneos alcanzado; desconecta el otro o espera.",
                    "Достигнут лимит одновременных устройств; отключите другое устройство или подождите.",
                    "该账户已达到同时在线设备上限；请断开另一台设备或稍等。",
                )
                e.contains("upgrade_required") -> trRuntime(
                    "Free plan allows no more devices on this account.",
                    "طرح رایگان این حساب اجازهٔ دستگاه دیگری نمی‌دهد.",
                    "الخطة المجانية لا تسمح بأجهزة إضافية.",
                    "El plan gratuito no permite más dispositivos.",
                    "Бесплатный тариф не позволяет добавить устройство.",
                    "免费版账户无法添加更多设备。",
                )
                e.contains("insufficient") || e.contains("no_permission") -> quotaExhaustedMessage()
                e.contains("no answer") || e.contains("timeout") || e.contains("deadline") -> trRuntime(
                    "URnetwork server did not respond from your connection.",
                    "سرور URnetwork از اینترنت شما جواب نداد.",
                    "لم يستجب خادم URnetwork من اتصالك.",
                    "El servidor URnetwork no respondió desde tu red.",
                    "Сервер URnetwork не ответил.",
                    "URnetwork 服务器未响应您的连接。",
                )
                else -> error
            }
        }
    }
}

// ── small JsonObject opt* helpers (the desktop has no org.json) ─────────────

private fun JsonObject.optString(name: String): String =
    (this[name] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull.orEmpty()

private fun JsonObject.optInt(name: String): Int =
    (this[name] as? kotlinx.serialization.json.JsonPrimitive)?.intOrNull ?: 0

private fun JsonObject.optLong(name: String): Long =
    (this[name] as? kotlinx.serialization.json.JsonPrimitive)?.longOrNull ?: 0L

private fun JsonObject.optBoolean(name: String): Boolean =
    (this[name] as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull ?: false

private fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray(emptyList())

/** True when [element] is present and not JSON null (the Pro subscription marker). */
internal fun JsonElement?.isPresentNonNull(): Boolean = this != null && this !is JsonNull
