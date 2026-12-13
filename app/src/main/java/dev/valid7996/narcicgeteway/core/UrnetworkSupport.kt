package dev.valid7996.narcicgeteway.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import android.util.Base64
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.Inet6Address
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/**
 * Helpers for the standalone `liburnetwork.so` binary: the core file, the account token
 * file the core reads, the phone's own resolvers for the few names the core resolves
 * itself, the small `urnetwork` preferences (blocker, chosen location), and the short
 * account jobs the same binary runs (`-create`, `-restore`, `-api`).
 *
 * The account is an instant URnetwork account made in the app (no email, no password):
 * the user accepts URnetwork's terms on the settings page, the core's `-create` writes
 * the token to [accountFile] and prints the recovery phrase, which is kept beside the
 * token so a refused sign-in can be retried with `-restore`. The token and the phrase
 * live as private files under `filesDir/urnetwork/` — the same exposure as the token
 * file the core itself must read as plain text.
 */
object UrnetworkSupport {
    const val BINARY_NAME = "liburnetwork.so"
    private const val PREFS_NAME = "urnetwork"

    /** The core's exit codes for a refused session, as its own `-create`/`-restore` report them. */
    const val EXIT_LOGGED_OUT = 4

    fun binary(context: Context): File = File(context.applicationInfo.nativeLibraryDir, BINARY_NAME)

    fun isBinaryAvailable(context: Context): Boolean = binary(context).canExecute()

    fun dataDir(context: Context): File = File(context.filesDir, "urnetwork").apply { mkdirs() }

    /** The account's network token, as the core reads it. */
    fun accountFile(context: Context): File = File(dataDir(context), "account/jwt")

    /** The recovery phrase URnetwork gave when the account was made. */
    fun seedFile(context: Context): File = File(dataDir(context), "account/seed")

    /** A job's own folder: its device sign-in and settings, kept by the SDK. */
    fun roleDir(context: Context, role: String): File = File(dataDir(context), role).apply { mkdirs() }

    fun hasAccount(context: Context): Boolean = accountFile(context).length() > 0L

    fun seedPhrase(context: Context): String? =
        runCatching { seedFile(context).readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** The account's name in URnetwork ("network name"), when the token carries it. */
    fun accountName(context: Context): String? =
        runCatching { accountFile(context).readText().trim() }.getOrNull()
            ?.let { claim(it, "network_name") }?.ifBlank { null }

    /** One claim of a token, unverified — only to read the name of a token this phone already holds. */
    private fun claim(token: String, name: String): String =
        runCatching {
            val part = token.split('.').getOrNull(1) ?: return ""
            val payload = JSONObject(
                String(Base64.decode(part, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP), Charsets.UTF_8),
            )
            payload.optString(name).orEmpty()
        }.getOrDefault("")

    // ── the account ────────────────────────────────────────────────────────────────────

    sealed class ApiResult {
        data class Ok(val json: JSONObject) : ApiResult()

        /** The account's sign-in was refused, and signing in again with the recovery phrase failed. */
        object SignedOut : ApiResult()

        data class Failed(val reason: String) : ApiResult()
    }

    private val accountLock = Any()

    private class Once(val code: Int, val lines: List<String>, val error: String?)

    /**
     * Makes the instant account. Call only after the user accepted URnetwork's terms on the
     * screen. Blocking (up to a minute and a half). Returns null on success, else the reason.
     */
    fun createAccount(context: Context): String? {
        val out = runOnce(context, listOf("-create"), stdin = null, timeoutS = 100)
        val token = runCatching { accountFile(context).readText().trim() }.getOrDefault("")
        if (token.isEmpty()) {
            LogBus.append("E/urnetwork account not made: exit ${out.code}, ${out.error}")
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
            ?.takeIf { it.isNotEmpty() }?.let { phrase ->
                runCatching {
                    seedFile(context).apply {
                        parentFile?.mkdirs()
                        writeText(phrase)
                    }
                }
            }
        UrnetworkRuntime.setHasAccount(true)
        LogBus.append("I/urnetwork account made")
        return null
    }

    /**
     * Signs in with the recovery phrase of an account made before, in place of the one on
     * this phone. The core writes the token file only on success.
     */
    fun restoreAccount(context: Context, phrase: String): String? {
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
        val out = runOnce(context, listOf("-restore"), stdin = words, timeoutS = 100)
        val token = runCatching { accountFile(context).readText().trim() }.getOrDefault("")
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
        runCatching {
            seedFile(context).apply {
                parentFile?.mkdirs()
                writeText(words)
            }
        }
        UrnetworkRuntime.setHasAccount(true)
        LogBus.append("I/urnetwork signed in with the recovery phrase")
        return null
    }

    /** Signs in again with the stored recovery phrase; false when there is none or it fails. */
    fun reauth(context: Context): Boolean {
        val words = seedPhrase(context) ?: return false
        val out = runOnce(context, listOf("-restore"), stdin = words, timeoutS = 100)
        val token = runCatching { accountFile(context).readText().trim() }.getOrDefault("")
        if (out.code != 0 || token.isEmpty() || out.error != null) {
            LogBus.append("E/urnetwork signing in again failed: exit ${out.code}, ${out.error}")
            return false
        }
        UrnetworkRuntime.setHasAccount(true)
        LogBus.append("I/urnetwork signed in again with the recovery phrase")
        return true
    }

    /** One read-only call with the account's token: "balance" or "locations". Blocking. */
    fun api(context: Context, what: String): ApiResult {
        if (!hasAccount(context)) return ApiResult.SignedOut
        return api(context, what, retried = false)
    }

    private fun api(context: Context, what: String, retried: Boolean): ApiResult {
        val out = File(context.cacheDir, "urnetwork-$what-${android.os.SystemClock.elapsedRealtimeNanos()}.json")
        try {
            val r = runOnce(context, listOf("-api", what, "-out", out.absolutePath), stdin = null, timeoutS = 75)
            if (r.code == EXIT_LOGGED_OUT) {
                return if (!retried && reauth(context)) api(context, what, retried = true) else ApiResult.SignedOut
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
            return ApiResult.Ok(JSONObject(out.readText()))
        } catch (e: Exception) {
            return ApiResult.Failed(e.message ?: e.javaClass.simpleName)
        } finally {
            out.delete()
        }
    }

    /** One short job of the core in the "api" folder: create, restore, a call. */
    private fun runOnce(context: Context, args: List<String>, stdin: String?, timeoutS: Long): Once {
        synchronized(accountLock) { return runOnceLocked(context, args, stdin, timeoutS) }
    }

    private fun runOnceLocked(context: Context, args: List<String>, stdin: String?, timeoutS: Long): Once {
        if (!isBinaryAvailable(context)) {
            return Once(
                -1,
                emptyList(),
                trRuntime(
                    "URnetwork core is missing from this build.",
                    "هستهٔ URnetwork در این نسخهٔ برنامه نیست.",
                    "نواة URnetwork غير موجودة في هذا الإصدار.",
                    "El núcleo URnetwork no está en esta compilación.",
                    "Ядро URnetwork отсутствует в этой сборке.",
                    "此版本缺少 URnetwork 核心。",
                ),
            )
        }
        val dir = roleDir(context, "api")
        val lines = ArrayList<String>()
        var error: String? = null
        return try {
            val process = ProcessBuilder(
                listOf(
                    binary(context).absolutePath,
                    "-state", dir.absolutePath,
                    "-account", accountFile(context).absolutePath,
                    "-dns", systemDns(context).joinToString(","),
                    "-country", networkCountry(context),
                ) + args,
            ).directory(dir).redirectErrorStream(true).also { runEnv(it, context, dir) }.start()
            process.outputStream.use { o ->
                if (stdin != null) {
                    o.write((stdin + "\n").toByteArray())
                    o.flush()
                }
            }
            val reader = Thread {
                runCatching {
                    BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).useLines { all ->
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
            if (!process.waitFor(timeoutS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return Once(
                    -1,
                    lines,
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
            reader.join(2_000)
            Once(process.exitValue(), synchronized(lines) { lines.toList() }, error)
        } catch (e: Exception) {
            Once(-1, lines, e.message ?: e.javaClass.simpleName)
        }
    }

    /** The environment a core child runs in: its own temp dir and home. */
    fun runEnv(pb: ProcessBuilder, context: Context, dir: File) {
        val tmp = File(context.cacheDir, "urnetwork-tmp").apply { mkdirs() }
        pb.environment().apply {
            put("TMPDIR", tmp.absolutePath)
            put("HOME", dir.absolutePath)
        }
    }

    /** The mobile network's country, as the official apps report it to the SDK: only on mobile data. */
    fun networkCountry(context: Context): String = runCatching {
        val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
            ?: return ""
        val physical = (listOfNotNull(cm.activeNetwork) + cm.allNetworks.toList()).distinct().firstOrNull { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@firstOrNull false
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } ?: return ""
        val caps = cm.getNetworkCapabilities(physical) ?: return ""
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return ""
        @Suppress("DEPRECATION")
        context.applicationContext.getSystemService(TelephonyManager::class.java)
            ?.networkCountryIso.orEmpty().lowercase()
    }.getOrDefault("")

    /**
     * The resolvers of the network the phone is really on — never a VPN's, which is what the
     * active network is while a tunnel is up. Link-local IPv6 resolvers need a zone Go cannot
     * be given, so they are left out; with nothing at all, two public ones, since a core with
     * no resolver at all asks 127.0.0.1:53 and every name fails.
     */
    fun systemDns(context: Context): List<String> {
        val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
            ?: return FALLBACK_DNS
        val networks = runCatching {
            (listOfNotNull(cm.activeNetwork) + cm.allNetworks.toList()).distinct().filter { network ->
                val caps = cm.getNetworkCapabilities(network) ?: return@filter false
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        }.getOrDefault(emptyList())
        val out = LinkedHashSet<String>()
        for (network in networks) {
            val props = runCatching { cm.getLinkProperties(network) }.getOrNull() ?: continue
            for (address in props.dnsServers) {
                when (address) {
                    is Inet4Address -> address.hostAddress?.let { out += it }
                    is Inet6Address -> if (!address.isLinkLocalAddress && address.scopeId == 0) {
                        address.hostAddress?.substringBefore('%')?.let { out += "[$it]:53" }
                    }
                }
            }
            if (out.isNotEmpty()) break
        }
        return out.toList().ifEmpty { FALLBACK_DNS }
    }

    private val FALLBACK_DNS = listOf("8.8.8.8", "1.1.1.1")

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
                "حساب URnetwork روی این گوشی نیست.",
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
                "Concurrent device limit reached for this account.",
                "حساب به سقف تعداد دستگاه‌های هم‌زمان رسیده است.",
                "وصل الحساب إلى الحد الأقصى للأجهزة المتزامنة.",
                "Límite de dispositivos simultáneos alcanzado.",
                "Достигнут лимит одновременных устройств.",
                "该账户已达到同时在线设备数量上限。",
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

    // ── preferences ──────────────────────────────────────────────────────────────────

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** URnetwork's own ad and tracker blocker. Off by default. */
    fun blocker(context: Context): Boolean = prefs(context).getBoolean("blocker", false)

    fun setBlocker(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("blocker", on).apply()
        UrnetworkController.sendControl("blocker ${if (on) 1 else 0}")
    }

    /** The chosen location as the core reads it (an sdk.ConnectLocation in JSON); "" = the best available. */
    fun locationJson(context: Context): String = prefs(context).getString("location", "").orEmpty()

    fun locationName(context: Context): String? = prefs(context).getString("location_name", null)?.ifBlank { null }

    fun locationCode(context: Context): String? = prefs(context).getString("location_cc", null)?.ifBlank { null }

    fun setLocation(context: Context, json: String, name: String, code: String) =
        prefs(context).edit().putString("location", json).putString("location_name", name)
            .putString("location_cc", code).apply()

    fun setBestLocation(context: Context) =
        prefs(context).edit().remove("location").remove("location_name").remove("location_cc").apply()
}
