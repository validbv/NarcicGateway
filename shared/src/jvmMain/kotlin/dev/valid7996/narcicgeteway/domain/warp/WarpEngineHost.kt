package dev.valid7996.narcicgeteway.domain.warp

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.domain.config.WarpProfile
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Shared JVM process & identity host for Blackdey's Cloudflare WARP core (`tools/warp-core`,
 * compiled as `libwarp.so` on Android and `warp(.exe)` on Desktop).
 */
object WarpEngineHost {
    val MSG_MISSING_BINARY: String
        get() = trRuntime(
            "Cloudflare WARP engine is missing from this build; build via the native workflow.",
            "موتور Cloudflare WARP در این بیلد موجود نیست؛ از Workflow مربوطه بیلد بگیرید.",
            "محرك Cloudflare WARP غير متوفر في هذا الإصدار؛ قم بالبناء عبر سير العمل المخصص.",
            "El motor Cloudflare WARP falta en esta compilación; compila con el workflow nativo.",
            "Движок Cloudflare WARP отсутствует в этой сборке; соберите через нативный workflow.",
            "此版本缺少 Cloudflare WARP 引擎；请通过原生构建工作流编译。",
        )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val prepareLock = Mutex()
    private val probeLock = Mutex()

    @Volatile
    private var binaryProvider: () -> File? = { null }
    private var commandProvider: (File, List<String>) -> List<String> =
        { bin, args -> listOf(bin.absolutePath) + args }

    @Volatile
    private var workDirProvider: () -> File = {
        File(System.getProperty("java.io.tmpdir"), "narcicgeteway-warp")
    }

    @Volatile
    private var carrierClassProvider: () -> String = { "other" }

    @Volatile
    private var oobFetcher: ((File) -> Boolean)? = null

    @Volatile
    private var envProvider: () -> Map<String, String> = { emptyMap() }

    class RunningSession internal constructor(
        val process: Process,
        val socksPort: Int,
        val protocol: String,
        val transport: String,
        private val tempFile: File,
        private val closed: AtomicBoolean = AtomicBoolean(false),
    ) {
        val peerRef = AtomicReference<String>("")
        val exitIpRef = AtomicReference<String>("")

        fun isAlive(): Boolean = !closed.get() && process.isAlive

        fun stop() {
            if (!closed.compareAndSet(false, true)) return
            runCatching {
                if (process.isAlive) {
                    process.destroy()
                    if (!process.waitFor(1_500L, TimeUnit.MILLISECONDS)) {
                        process.destroyForcibly()
                    }
                }
            }
            runCatching { tempFile.delete() }
        }
    }

    fun install(
        binaryProvider: () -> File?,
        workDirProvider: () -> File,
        carrierClassProvider: () -> String = { "other" },
        oobFetcher: ((File) -> Boolean)? = null,
        envProvider: () -> Map<String, String> = { emptyMap() },
        commandProvider: (File, List<String>) -> List<String> =
            { bin, args -> listOf(bin.absolutePath) + args },
    ) {
        this.binaryProvider = binaryProvider
        this.workDirProvider = workDirProvider
        this.carrierClassProvider = carrierClassProvider
        this.oobFetcher = oobFetcher
        this.envProvider = envProvider
        this.commandProvider = commandProvider
        refreshSnapshots()
    }

    fun workDir(): File = workDirProvider().apply { mkdirs() }

    fun binaryFile(): File? = binaryProvider()?.takeIf { it.isFile }

    fun isBinaryAvailable(): Boolean {
        val f = binaryFile() ?: return false
        return f.isFile
    }

    fun refreshSnapshots() {
        val dir = workDir()
        WarpRuntime.setCoreAvailable(isBinaryAvailable())
        WarpRuntime.setIdentity(WarpCoreConfig.readIdentityStatus(dir))
        WarpRuntime.setLearnedPath(WarpCoreConfig.readLearnedPath(dir, WarpRuntime.rememberedOuter.value))
    }

    fun forgetIdentity(): Boolean {
        val ok = WarpCoreConfig.forgetIdentity(workDir())
        refreshSnapshots()
        return ok
    }

    fun forgetPathMemory(): Int {
        val count = WarpCoreConfig.forgetPathMemory(workDir())
        WarpRuntime.setRememberedOuter(null)
        refreshSnapshots()
        return count
    }

    suspend fun prepareIdentity(
        settings: WarpProfile = WarpRuntime.settings.value,
        renewCert: Boolean = false,
    ): Result<WarpIdentityStatus> = withContext(Dispatchers.IO) {
        prepareLock.withLock {
            val dir = workDir()
            val clean = settings.validated()
            val identityFile = WarpCoreConfig.identityFile(dir)

            // On Android, try Java SslSocket + MSG_OOB urgent-byte registration before native BoringSSL OOB.
            val tryJavaOob = (clean.keyFetch == WarpProfile.KEY_AUTO || clean.keyFetch == WarpProfile.KEY_OOB) &&
                (!identityFile.isFile || renewCert)
            if (tryJavaOob && !renewCert) {
                oobFetcher?.let { fetch ->
                    WarpRuntime.setStatusDetail(
                        trRuntime(
                            "Fetching WARP key via OOB…",
                            "در حال دریافت کلید از مسیر OOB…",
                            "جارٍ جلب مفتاح WARP عبر OOB…",
                            "Obteniendo clave WARP vía OOB…",
                            "Получение ключа WARP через OOB…",
                            "正在通过 OOB 获取 WARP 密钥…",
                        ),
                    )
                    val fetched = runCatching { fetch(identityFile) }.getOrDefault(false)
                    if (fetched && identityFile.isFile) {
                        refreshSnapshots()
                        val st = WarpRuntime.identity.value
                        if (st.enrolled && st.masqueCertificate) {
                            WarpRuntime.setStatusDetail(null)
                            return@withContext Result.success(st)
                        }
                    }
                }
            }

            val bin = binaryFile()
                ?: return@withContext Result.failure(IllegalStateException(MSG_MISSING_BINARY))

            val plan = clean.outerPlan(carrierClassProvider())
            val protocol = plan.protocols.firstOrNull() ?: WarpProfile.PROTO_MASQUE
            val cfgJson = WarpCoreConfig.buildStartJson(
                workDir = dir,
                protocol = protocol,
                settings = clean,
                socksPort = allocateFreePort(),
                carrierClass = carrierClassProvider(),
                renewMasque = renewCert,
            )
            val tmpFile = File(dir, "prepare-${System.nanoTime()}.json")
            try {
                tmpFile.writeText(cfgJson)
                val pb = ProcessBuilder(commandProvider(bin, listOf("--prepare-json", tmpFile.absolutePath)))
                    .directory(dir)
                    .redirectErrorStream(true)
                envProvider().forEach { (k, v) -> pb.environment()[k] = v }
                applyMasqueSniEnv(pb, clean)
                val proc = pb.start()
                val lines = mutableListOf<String>()
                val reader = Thread({
                    runCatching {
                        proc.inputStream.bufferedReader().useLines { seq ->
                            seq.forEach { raw ->
                                lines += raw
                                handleRawLine(raw, null, null)
                            }
                        }
                    }
                }, "warp-prepare-reader").apply {
                    isDaemon = true
                    start()
                }
                val finished = proc.waitFor(75L, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    return@withContext Result.failure(
                        IllegalStateException(
                            trRuntime(
                                "Timed out fetching WARP key",
                                "زمان دریافت کلید WARP به پایان رسید",
                                "انتهت مهلة جلب مفتاح WARP",
                                "Tiempo agotado al obtener clave WARP",
                                "Превышено время ожидания ключа WARP",
                                "获取 WARP 密钥超时",
                            ),
                        ),
                    )
                }
                reader.join(2_000L)
                refreshSnapshots()
                val st = WarpRuntime.identity.value
                if (proc.exitValue() == 0 && (st.present || identityFile.isFile)) {
                    WarpRuntime.setStatusDetail(null)
                    Result.success(st)
                } else {
                    val err = lines.lastOrNull { it.isNotBlank() && !it.startsWith("NRG_EVENT:") }
                        ?: trRuntime(
                            "Failed to fetch Cloudflare WARP key",
                            "دریافت کلید Cloudflare WARP با خطا مواجه شد",
                            "تعذر جلب مفتاح Cloudflare WARP",
                            "Error al obtener la clave Cloudflare WARP",
                            "Ошибка получения ключа Cloudflare WARP",
                            "获取 Cloudflare WARP 密钥失败",
                        )
                    Result.failure(IllegalStateException(err))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Result.failure(
                    IllegalStateException(
                        t.message ?: trRuntime(
                            "Error preparing WARP",
                            "خطا در آماده‌سازی WARP",
                            "خطأ في تجهيز WARP",
                            "Error al preparar WARP",
                            "Ошибка подготовки WARP",
                            "准备 WARP 时出错",
                        ),
                        t,
                    ),
                )
            } finally {
                runCatching { tmpFile.delete() }
                WarpRuntime.setStatusDetail(null)
            }
        }
    }

    suspend fun startSession(
        profileSettings: WarpProfile,
        socksPort: Int,
        throughPsiphon: Boolean = false,
        stopSignal: () -> Boolean = { false },
    ): Result<RunningSession> = withContext(Dispatchers.IO) {
        val bin = binaryFile()
            ?: return@withContext Result.failure(IllegalStateException(MSG_MISSING_BINARY))

        val dir = workDir()
        // A chain carrier brings its own recipe and scan mode; only the WARP
        // engine's ordinary profiles are completed from the global settings.
        val effective = if (profileSettings.carrierOnly) {
            profileSettings.validated()
        } else {
            WarpRuntime.effectiveProfile(profileSettings)
        }
        val carrier = carrierClassProvider()
        val plan = effective.outerPlan(carrier)
        val remembered = WarpRuntime.rememberedOuter.value
        val ladder = if (plan.fixedOrder || plan.protocols.size <= 1) {
            plan.protocols
        } else {
            buildList {
                plan.protocols.firstOrNull()?.let { add(it) }
                if (remembered != null && remembered in plan.protocols && remembered !in this) add(remembered)
                plan.protocols.filterNot { it in this }.forEach { add(it) }
            }
        }

        WarpCoreConfig.expireStalePathMemory(dir)
        val identityFile = WarpCoreConfig.identityFile(dir)
        if (!identityFile.isFile && (effective.keyFetch == WarpProfile.KEY_AUTO || effective.keyFetch == WarpProfile.KEY_OOB)) {
            oobFetcher?.let { fetch ->
                WarpRuntime.setStatusDetail(
                    trRuntime(
                        "Fetching initial WARP key…",
                        "در حال دریافت کلید اولیه WARP…",
                        "جارٍ جلب مفتاح WARP الأولي…",
                        "Obteniendo clave inicial WARP…",
                        "Получение начального ключа WARP…",
                        "正在获取初始 WARP 密钥…",
                    ),
                )
                runCatching { fetch(identityFile) }
                refreshSnapshots()
            }
        }

        var lastError = trRuntime(
            "Cloudflare WARP could not connect",
            "Cloudflare WARP متصل نشد",
            "تعذر اتصال Cloudflare WARP",
            "No se pudo conectar Cloudflare WARP",
            "Cloudflare WARP не подключился",
            "Cloudflare WARP 无法连接",
        )
        val attempts = buildList<Pair<String, String?>> {
            ladder.forEach { protocol ->
                if (protocol == WarpProfile.PROTO_MASQUE) {
                    val snis = WarpProfile.masqueSniCandidates(effective.masqueSni)
                    if (snis.isEmpty()) {
                        add(protocol to null)
                    } else {
                        snis.forEach { sni -> add(protocol to sni) }
                    }
                } else {
                    add(protocol to null)
                }
            }
        }
        val masqueAttempts = attempts.count { it.first == WarpProfile.PROTO_MASQUE && it.second != null }
        for ((idx, attempt) in attempts.withIndex()) {
            val protocol = attempt.first
            val sni = attempt.second
            if (stopSignal()) {
                return@withContext Result.failure(CancellationException("cancelled"))
            }
            val label = WarpProfile.outerLabel(protocol)
            val sniSuffix = if (protocol == WarpProfile.PROTO_MASQUE && sni != null && masqueAttempts > 1) {
                " SNI $sni"
            } else {
                ""
            }
            val transport = if (protocol == WarpProfile.PROTO_MASQUE) plan.masqueTransport else ""
            WarpRuntime.setStatusDetail(
                trRuntime(
                    "Attempt ${idx + 1}/${attempts.size}: connecting $label$sniSuffix…",
                    "تلاش ${idx + 1}/${attempts.size}: اتصال $label$sniSuffix…",
                    "المحاولة ${idx + 1}/${attempts.size}: اتصال $label$sniSuffix…",
                    "Intento ${idx + 1}/${attempts.size}: conectando $label$sniSuffix…",
                    "Попытка ${idx + 1}/${attempts.size}: подключение $label$sniSuffix…",
                    "尝试 ${idx + 1}/${attempts.size}: 正在连接 $label$sniSuffix…",
                ),
            )

            val startJson = WarpCoreConfig.buildStartJson(
                workDir = dir,
                protocol = protocol,
                settings = effective,
                socksPort = socksPort,
                carrierClass = carrier,
            )
            val cfgFile = File(dir, "start-$protocol-${System.nanoTime()}.json")
            cfgFile.writeText(startJson)

            val pb = ProcessBuilder(commandProvider(bin, listOf("--start-json", cfgFile.absolutePath)))
                .directory(dir)
                .redirectErrorStream(true)
            envProvider().forEach { (k, v) -> pb.environment()[k] = v }
            if (protocol == WarpProfile.PROTO_MASQUE) {
                applyMasqueSniEnv(pb, effective, sni)
            }

            val process = pb.start()
            val session = RunningSession(process, socksPort, protocol, transport, cfgFile)
            val coreReady = AtomicBoolean(false)
            val recentLines = ArrayDeque<String>(24)

            val reader = Thread({
                runCatching {
                    process.inputStream.bufferedReader().useLines { seq ->
                        seq.forEach { raw ->
                            synchronized(recentLines) {
                                if (recentLines.size >= 24) recentLines.removeFirst()
                                recentLines.addLast(raw)
                            }
                            if (handleRawLine(raw, session, coreReady)) {
                                coreReady.set(true)
                            }
                        }
                    }
                }
            }, "warp-stdout-$protocol").apply {
                isDaemon = true
                start()
            }

            val baseBudget = WarpProfile.outerBudgetMs(protocol, effective.scanMode)
            val budgetMs = if (protocol == WarpProfile.PROTO_MASQUE && sni != null && masqueAttempts > 1) {
                (baseBudget / masqueAttempts).coerceIn(12_000L, 20_000L)
            } else {
                baseBudget
            }
            val deadline = System.currentTimeMillis() + budgetMs
            var connected = false
            while (System.currentTimeMillis() < deadline && !stopSignal()) {
                if (!process.isAlive) break
                if (coreReady.get() && tcpOpen("127.0.0.1", socksPort)) {
                    connected = true
                    break
                }
                Thread.sleep(250L)
            }

            if (connected) {
                refreshSnapshots()
                WarpRuntime.recordLastConnect(
                    WarpLastConnect(
                        protocol = protocol,
                        transport = transport,
                        ip = effective.ipScanFor(plan, protocol),
                        peer = session.peerRef.get(),
                        exitIp = session.exitIpRef.get(),
                        throughPsiphon = throughPsiphon,
                    ),
                )
                WarpRuntime.setStatusDetail(null)
                return@withContext Result.success(session)
            }

            session.stop()
            val tail = synchronized(recentLines) {
                recentLines.lastOrNull { !it.startsWith("NRG_EVENT:") }
            }
            if (!tail.isNullOrBlank()) {
                lastError = "$label${if (sni != null) " ($sni)" else ""}: $tail"
            }
        }

        WarpRuntime.setStatusDetail(lastError)
        Result.failure(IllegalStateException(lastError))
    }

    suspend fun measureDelay(profileSettings: WarpProfile): Long = withContext(Dispatchers.IO) {
        if (!isBinaryAvailable()) return@withContext -1L
        probeLock.withLock {
            val port = allocateFreePort()
            val stopFlag = AtomicBoolean(false)
            val res = startSession(
                profileSettings = profileSettings.copy(exitMode = WarpProfile.EXIT_WARP),
                socksPort = port,
                throughPsiphon = false,
                stopSignal = { stopFlag.get() },
            )
            val session = res.getOrNull() ?: return@withContext -1L
            try {
                httpOverSocksDelay(port)
            } finally {
                stopFlag.set(true)
                session.stop()
            }
        }
    }

    /**
     * The core reads the MASQUE SNI from `AETHER_MASQUE_SNI`; it is a process
     * environment variable, so it has to be set on the child, not in the JSON.
     */
    private fun applyMasqueSniEnv(
        builder: ProcessBuilder,
        profile: WarpProfile,
        override: String? = null,
    ) {
        val sni = WarpProfile.normalizeMasqueSni(override ?: profile.masqueSni)
        // The core's built-in name is chatgpt.com; skip the override for it so its
        // endpoint pinning stays enabled.
        if (sni.isNotEmpty() && sni != WarpProfile.CORE_DEFAULT_MASQUE_SNI) {
            builder.environment()["AETHER_MASQUE_SNI"] = sni
        }
    }

    private fun handleRawLine(raw: String,
        session: RunningSession?,
        coreReady: AtomicBoolean?,
    ): Boolean {
        if (raw.startsWith("NRG_EVENT:")) {
            val payload = raw.removePrefix("NRG_EVENT:").trim()
            val obj = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: return false
            val type = obj["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
            return when (type) {
                "status" -> {
                    val status = obj["status"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (status == "connected") {
                        coreReady?.set(true)
                        true
                    } else {
                        false
                    }
                }
                "exit_ip" -> {
                    val ip = obj["ip"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (ip.isNotBlank()) session?.exitIpRef?.set(ip)
                    false
                }
                "log" -> {
                    val msg = obj["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (msg.isNotBlank()) recordLogLine(msg, session)
                    false
                }
                else -> false
            }
        }
        recordLogLine(raw, session)
        // A SOCKS listener says nothing about the carrier: MASQUE starts it before the HTTP/2
        // or QUIC tunnel exists. Reporting ready on that line made the chain start the exit
        // engine against a carrier that could not pass a single packet yet. Only the core's
        // explicit connected event — or a real tunnel-ready line — counts as readiness.
        return raw.contains("tunnel established", ignoreCase = true) ||
            raw.contains("H2 tunnel ready", ignoreCase = true)
    }

    private val peerRegex = Regex("""(?:using peer|verified|connected to peer|gateway)\s+(\[?[0-9a-fA-F:.]+\]?:\d+)""", RegexOption.IGNORE_CASE)

    private fun recordLogLine(line: String, session: RunningSession?) {
        val clean = line.trim()
        if (clean.isEmpty()) return
        peerRegex.find(clean)?.groupValues?.getOrNull(1)?.let { peer ->
            session?.peerRef?.set(peer)
        }
        WarpRuntime.appendLog(clean)
        LogBus.append("I/warp $clean")
    }

    private fun tcpOpen(host: String, port: Int): Boolean = runCatching {
        Socket().use { s -> s.connect(InetSocketAddress(host, port), 450) }
        true
    }.getOrDefault(false)

    private fun allocateFreePort(): Int = ServerSocket(0).use { it.localPort }

    private fun httpOverSocksDelay(socksPort: Int): Long {
        return runCatching {
            val startNs = System.nanoTime()
            Socket().use { sock ->
                sock.soTimeout = 7_500
                sock.connect(InetSocketAddress("127.0.0.1", socksPort), 3_000)
                val out: OutputStream = sock.getOutputStream()
                val inp: InputStream = sock.getInputStream()
                // SOCKS5 greeting (no auth)
                out.write(byteArrayOf(0x05, 0x01, 0x00))
                out.flush()
                val greet = ByteArray(2)
                if (inp.read(greet) != 2 || greet[0].toInt() != 0x05 || greet[1].toInt() != 0x00) {
                    return -1L
                }
                val hostBytes = "www.gstatic.com".toByteArray(Charsets.US_ASCII)
                val req = ByteArray(4 + 1 + hostBytes.size + 2)
                req[0] = 0x05
                req[1] = 0x01
                req[2] = 0x00
                req[3] = 0x03
                req[4] = hostBytes.size.toByte()
                System.arraycopy(hostBytes, 0, req, 5, hostBytes.size)
                req[5 + hostBytes.size] = 0x00
                req[6 + hostBytes.size] = 0x50 // port 80
                out.write(req)
                out.flush()
                val resp = ByteArray(10)
                if (inp.read(resp) < 4 || resp[1].toInt() != 0x00) return -1L

                val httpReq = "GET /generate_204 HTTP/1.1\r\nHost: www.gstatic.com\r\nConnection: close\r\n\r\n"
                out.write(httpReq.toByteArray(Charsets.US_ASCII))
                out.flush()
                val headBuf = ByteArray(64)
                val n = inp.read(headBuf)
                if (n <= 0) return -1L
                val head = String(headBuf, 0, n, Charsets.US_ASCII)
                if (!head.contains("204") && !head.contains("200")) return -1L
                ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            }
        }.getOrDefault(-1L)
    }
}
