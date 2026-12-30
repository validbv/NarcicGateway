package dev.valid7996.narcicgeteway.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.UrnetworkProfile
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime
import kotlinx.serialization.json.Json
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.Volatile

/**
 * Owns the `liburnetwork.so` child process inside `:vpn` ([NrgVpnService]).
 *
 * Runs the core in SOCKS5 mode (`127.0.0.1:$socksPort`) with `-control`, monitors
 * URnetwork SDK window/provider/contract/limit/logout events, waits until at least
 * one provider joins and real traffic passes through SOCKS5 before reporting
 * [onEstablished], and forwards network/DNS/blocker control updates while connected.
 */
class UrnetworkController(
    private val context: Context,
    private val profileJson: String,
    private val onEstablished: (socksPort: Int) -> Unit,
    private val onStopped: (String?) -> Unit,
) {
    private val stopped = AtomicBoolean(false)
    private val stdinLock = Any()

    @Volatile private var process: Process? = null
    @Volatile private var stdinStream: OutputStream? = null
    @Volatile private var worker: Thread? = null
    @Volatile private var reader: Thread? = null
    @Volatile private var networkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile private var lastErrorLine: String? = null
    @Volatile private var refusedReason: String? = null
    @Volatile private var loggedOut = false
    @Volatile private var accountRefused = false
    @Volatile private var endedWithError = false

    @Volatile private var addedProviders = 0
    @Volatile private var connectedProviders = 0
    @Volatile private var evalFailedProviders = 0
    @Volatile private var windowStall = ""
    @Volatile private var contractBlocked = false
    @Volatile private var limitRetryAt = 0L

    val isRunning: Boolean
        get() = !stopped.get() && process?.isAlive == true

    fun start(): Boolean {
        val bin = UrnetworkSupport.binary(context)
        if (!bin.canExecute()) {
            LogBus.append("E/urnetwork liburnetwork.so is missing for this device ABI")
            val msg = trRuntime(
                "URnetwork core (liburnetwork.so) is missing from this build",
                "هسته URnetwork (liburnetwork.so) در این نسخه موجود نیست",
                "نواة URnetwork (liburnetwork.so) غير متوفرة في هذا الإصدار",
                "Falta el núcleo URnetwork (liburnetwork.so) en esta compilación",
                "Ядро URnetwork (liburnetwork.so) отсутствует в этой сборке",
                "此版本缺少 URnetwork 核心 (liburnetwork.so)",
            )
            UrnetworkRuntime.endSession(msg)
            onStopped(msg)
            return false
        }
        if (!UrnetworkSupport.hasAccount(context)) {
            val msg = trRuntime(
                "Create a URnetwork account first",
                "اول حساب URnetwork را بسازید",
                "أنشئ حساب URnetwork أولاً",
                "Crea una cuenta URnetwork primero",
                "Сначала создайте аккаунт URnetwork",
                "请先创建 URnetwork 账户",
            )
            UrnetworkRuntime.endSession(msg)
            onStopped(msg)
            return false
        }
        UrnetworkRuntime.setHasAccount(true)
        UrnetworkRuntime.beginSession()
        endedWithError = false
        stopped.set(false)
        activeController = this
        val t = Thread({ runSession() }, "urnetwork-vpn-worker").apply { isDaemon = true }
        worker = t
        t.start()
        return true
    }

    fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        if (activeController === this) activeController = null
        detachNetworkCallback()
        synchronized(stdinLock) {
            runCatching { stdinStream?.write("quit\n".toByteArray()); stdinStream?.flush() }
            runCatching { stdinStream?.close() }
            stdinStream = null
        }
        val proc = process
        process = null
        if (proc != null) {
            runCatching { proc.inputStream.close() }
            runCatching { proc.errorStream.close() }
            runCatching { proc.destroy() }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && proc.isAlive) {
                runCatching { proc.destroyForcibly() }
            }
        }
        runCatching { reader?.interrupt() }
        reader = null
        runCatching { worker?.interrupt() }
        if (!endedWithError) UrnetworkRuntime.endSession()
    }

    fun send(line: String) {
        val stream = stdinStream ?: return
        runCatching {
            synchronized(stdinLock) {
                stream.write((line + "\n").toByteArray())
                stream.flush()
            }
        }
    }

    private fun runSession() {
        val profile = runCatching {
            jsonParser.decodeFromString(UrnetworkProfile.serializer(), profileJson)
        }.getOrElse {
            val msg = trRuntime(
                "Invalid URnetwork profile",
                "پروفایل URnetwork نامعتبر است",
                "ملف URnetwork غير صالح",
                "Perfil de URnetwork inválido",
                "Неверный профиль URnetwork",
                "URnetwork 配置无效",
            )
            UrnetworkRuntime.endSession(msg)
            onStopped(msg)
            return
        }
        val socksPort = if (LocalPortPicker.isFree(LocalPorts.URNWORK_SOCKS)) {
            LocalPorts.URNWORK_SOCKS
        } else {
            LocalPortPicker.pickPair(LocalPorts.URNWORK_SOCKS + 2)
        }
        val roleDir = UrnetworkSupport.roleDir(context, "vpn")
        val accountFile = UrnetworkSupport.accountFile(context)

        // A refused sign-in is retried once after signing in again with the stored recovery phrase.
        for (attempt in 1..2) {
            if (stopped.get()) return
            resetAttemptState()
            when (runAttempt(profile, roleDir, accountFile, socksPort)) {
                AttemptResult.Established -> return
                AttemptResult.Stopped -> return
                AttemptResult.Failed -> {
                    val err = failureSummary()
                    endedWithError = true
                    UrnetworkRuntime.endSession(err)
                    if (!stopped.get()) onStopped(err)
                    return
                }
                AttemptResult.LoggedOut -> {
                    if (attempt == 1 && UrnetworkSupport.reauth(context)) {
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
                    UrnetworkRuntime.endSession(err)
                    if (!stopped.get()) onStopped(err)
                    return
                }
            }
        }
    }

    private fun resetAttemptState() {
        loggedOut = false
        accountRefused = false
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
        profile: UrnetworkProfile,
        roleDir: java.io.File,
        accountFile: java.io.File,
        socksPort: Int,
    ): AttemptResult {
        try {
            val blocker = profile.blockerEnabled || UrnetworkSupport.blocker(context)
            val dnsList = UrnetworkSupport.systemDns(context).joinToString(",")
            val country = UrnetworkSupport.networkCountry(context)
            val args = arrayListOf(
                "-state", roleDir.absolutePath,
                "-account", accountFile.absolutePath,
                "-socks", "127.0.0.1:$socksPort",
                "-memory", "48",
                "-desc", "NarcicGetway · ${android.os.Build.MODEL}".take(60),
                "-dns", dnsList,
                "-country", country,
                "-control",
            )
            profile.effectiveLocationJson().takeIf { it.isNotBlank() }?.let { args += listOf("-location", it) }
            if (blocker) args += "-blocker"

            val spawned = ProcessBuilder(EnginePacks.command(context, UrnetworkSupport.binary(context), args)).directory(roleDir).redirectErrorStream(true)
                .also { UrnetworkSupport.runEnv(it, context, roleDir) }.start()
            process = spawned
            stdinStream = spawned.outputStream

            val listening = AtomicBoolean(false)
            startReaderThread(spawned, listening)

            if (VpnManager.status.value.engineKind == VpnManager.KIND_URNW) {
                VpnManager.onStage(ConnectStage.CoreStart)
            }
            // 1. Wait for the local SOCKS5 listener.
            val sockDeadline = System.currentTimeMillis() + SOCKS_WAIT_MS
            var listeningReady = false
            while (!stopped.get() && System.currentTimeMillis() < sockDeadline) {
                if (!spawned.isAlive || loggedOut || refusedReason != null) break
                if (listening.get() && canConnectTcp("127.0.0.1", socksPort)) {
                    listeningReady = true
                    break
                }
                Thread.sleep(150)
            }
            if (stopped.get()) return AttemptResult.Stopped
            if (loggedOut) return AttemptResult.LoggedOut
            if (!listeningReady || !spawned.isAlive || refusedReason != null) {
                return AttemptResult.Failed
            }

            // 2. Wait for at least one provider to join the window before touching TUN.
            if (VpnManager.status.value.engineKind == VpnManager.KIND_URNW) {
                VpnManager.onStage(ConnectStage.Providers)
            }
            UrnetworkRuntime.updateLive { it.copy(phase = UrnetworkRuntime.Phase.FINDING) }
            val provDeadline = System.currentTimeMillis() + PROVIDER_WAIT_MS
            var sentProbeAt = 0L
            while (!stopped.get() && System.currentTimeMillis() < provDeadline) {
                if (!spawned.isAlive || loggedOut || contractBlocked || limitRetryAt > 0L || refusedReason != null) break
                if (addedProviders > 0 || connectedProviders > 0) break
                val elapsed = System.currentTimeMillis() - (provDeadline - PROVIDER_WAIT_MS)
                if (elapsed > 15_000L && sentProbeAt == 0L) {
                    sentProbeAt = elapsed
                    send("probe")
                }
                Thread.sleep(200)
            }
            if (stopped.get()) return AttemptResult.Stopped
            if (loggedOut) return AttemptResult.LoggedOut
            if (!spawned.isAlive || contractBlocked || limitRetryAt > 0L || refusedReason != null ||
                (addedProviders <= 0 && connectedProviders <= 0)
            ) {
                return AttemptResult.Failed
            }

            // 3. Prove end-to-end encrypted traffic flows through the SOCKS5 proxy.
            if (VpnManager.status.value.engineKind == VpnManager.KIND_URNW) {
                VpnManager.onStage(ConnectStage.DataVerify)
            }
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
            var verified = false
            var probedDuringVerify = false
            while (!stopped.get() && System.currentTimeMillis() < dataDeadline) {
                if (!spawned.isAlive || loggedOut || contractBlocked || refusedReason != null) break
                if (TunnelReadiness.verifyAny(socksPort, timeoutMs = 4_500)) {
                    verified = true
                    break
                }
                if (!probedDuringVerify && System.currentTimeMillis() > dataDeadline - DATA_VERIFY_MS / 2) {
                    probedDuringVerify = true
                    send("probe")
                }
                Thread.sleep(450)
            }
            if (stopped.get()) return AttemptResult.Stopped
            if (loggedOut) return AttemptResult.LoggedOut
            if (!verified) {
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

            UrnetworkRuntime.updateLive { it.copy(phase = UrnetworkRuntime.Phase.CONNECTED) }
            UrnetworkRuntime.appendLog(
                trRuntime(
                    "Data path established",
                    "مسیر داده برقرار شد",
                    "تم إنشاء مسار البيانات",
                    "Ruta de datos establecida",
                    "Канал передачи данных установлен",
                    "数据通道已建立",
                ),
            )
            attachNetworkCallback()
            onEstablished(socksPort)

            val exitCode = spawned.waitFor()
            if (stopped.get()) return AttemptResult.Stopped
            if (loggedOut) return AttemptResult.LoggedOut
            lastErrorLine = lastErrorLine ?: trRuntime(
                "URnetwork core stopped (code $exitCode)",
                "هسته URnetwork متوقف شد (کد $exitCode)",
                "توقف نواة URnetwork (رمز $exitCode)",
                "El núcleo URnetwork se detuvo (código $exitCode)",
                "Ядро URnetwork остановилось (код $exitCode)",
                "URnetwork 核心已停止 (代码 $exitCode)",
            )
            return AttemptResult.Failed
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
            if (activeController === this) activeController = null
            detachNetworkCallback()
            synchronized(stdinLock) {
                runCatching { stdinStream?.close() }
                stdinStream = null
            }
            runCatching { process?.destroy() }
            process = null
        }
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
                                lastErrorLine = UrnetworkSupport.readable(err)
                                LogBus.append("E/urnetwork $ev")
                                UrnetworkRuntime.appendLog(lastErrorLine!!)
                            }
                            ev.startsWith("ev ") -> handleEvent(ev.removePrefix("ev "))
                        }
                    }
                }
            }
        }, "urnetwork-vpn-log").apply { isDaemon = true }
        reader = logReader
        logReader.start()
    }

    private fun handleEvent(payload: String) {
        val json = runCatching { JSONObject(payload) }.getOrNull() ?: return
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
                    val loc = json.optJSONObject("location")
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
                val arr = json.optJSONArray("countries")
                val codes = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
                    val o = arr?.optJSONObject(i) ?: return@mapNotNull null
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
                    lastErrorLine = UrnetworkSupport.quotaExhaustedMessage()
                    UrnetworkRuntime.updateLive { it.copy(insufficient = true) }
                }
            }
            "limit" -> {
                val exceeded = json.optBoolean("exceeded")
                val retry = if (exceeded) json.optLong("retry") else 0L
                if (exceeded) {
                    limitRetryAt = if (retry > 0L) retry else System.currentTimeMillis() + 60_000L
                    lastErrorLine = trRuntime(
                        "Concurrent device limit reached; try again in a few minutes",
                        "سقف دستگاه‌های هم‌زمان حساب پر شده است؛ چند دقیقهٔ دیگر امتحان کنید",
                        "تم بلوغ الحد الأقصى للأجهزة المتزامنة؛ حاول بعد دقائق",
                        "Límite de dispositivos simultáneos alcanzado; intenta en minutos",
                        "Достигнут лимит одновременных устройств; повторите позже",
                        "同时在线设备数已达上限；请几分钟后重试",
                    )
                    UrnetworkRuntime.updateLive { it.copy(limitUntilMs = limitRetryAt) }
                } else {
                    limitRetryAt = 0L
                    UrnetworkRuntime.updateLive { it.copy(limitUntilMs = 0L) }
                }
            }
            "refused" -> {
                val why = UrnetworkSupport.readable(json.optString("why"))
                refusedReason = why
                lastErrorLine = why
                UrnetworkRuntime.appendLog(why)
            }
            "logout" -> {
                loggedOut = true
                accountRefused = json.optString("cause").startsWith("register")
            }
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
        contractBlocked -> UrnetworkSupport.quotaExhaustedMessage()
        limitRetryAt > System.currentTimeMillis() -> trRuntime(
            "URnetwork temporarily limited this device (concurrent device limit)",
            "سرور URnetwork این دستگاه را موقتاً محدود کرده (سقف دستگاه‌های حساب)",
            "قيّد URnetwork هذا الجهاز مؤقتًا (حد الأجهزة)",
            "URnetwork limitó temporalmente este dispositivo",
            "URnetwork временно ограничил это устройство (лимит устройств)",
            "URnetwork 暂时限制了此设备（设备数量上限）",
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

    private fun attachNetworkCallback() {
        val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            private var lastNetId: String? = null

            override fun onAvailable(network: Network) {
                val caps = cm.getNetworkCapabilities(network) ?: return
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return
                val id = network.toString()
                if (lastNetId == null) {
                    lastNetId = id
                    return
                }
                if (lastNetId != id) {
                    lastNetId = id
                    send("dns ${UrnetworkSupport.systemDns(context).joinToString(",")}")
                    send("country ${UrnetworkSupport.networkCountry(context)}")
                    send("network")
                }
            }
        }
        runCatching {
            cm.registerNetworkCallback(req, cb)
            networkCallback = cb
        }
    }

    private fun detachNetworkCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    private fun canConnectTcp(host: String, port: Int): Boolean = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), 350)
            true
        }
    }.getOrDefault(false)

    companion object {
        private const val SOCKS_WAIT_MS = 25_000L
        private const val PROVIDER_WAIT_MS = 45_000L
        private const val DATA_VERIFY_MS = 20_000L
        private val jsonParser = Json { ignoreUnknownKeys = true }

        @Volatile
        private var activeController: UrnetworkController? = null

        fun sendControl(command: String) {
            activeController?.send(command)
        }
    }
}

