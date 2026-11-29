package dev.valid7996.narcicgeteway.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import android.util.Base64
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
            return out.error?.let { readable(it) } ?: "حساب ساخته نشد."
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
        if (words.isBlank()) return "عبارت بازیابی خالی است."
        val out = runOnce(context, listOf("-restore"), stdin = words, timeoutS = 100)
        val token = runCatching { accountFile(context).readText().trim() }.getOrDefault("")
        if (out.code != 0 || token.isEmpty() || out.error != null) {
            return out.error?.let { readable(it) } ?: "این عبارت بازیابی پذیرفته نشد."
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
            if (r.code != 0 || !out.isFile) return ApiResult.Failed(r.error?.let { readable(it) } ?: "پاسخی نیامد.")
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
        if (!isBinaryAvailable(context)) return Once(-1, emptyList(), "هستهٔ URnetwork در این نسخهٔ برنامه نیست.")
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
                return Once(-1, lines, "URnetwork در زمان مقرر جواب نداد.")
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

    /** The core's own words for a failure, put in the user's language where they are known. */
    fun readable(error: String): String {
        val e = error.lowercase()
        return when {
            e.contains("no account") -> "حساب URnetwork روی این گوشی نیست."
            e.startsWith("auth") || e.contains("401") || e.contains("403") ->
                "URnetwork ورود این حساب را دیگر نمی‌پذیرد؛ با عبارت بازیابی دوباره وارد شوید."
            e.contains("client_limit") -> "حساب به سقف تعداد دستگاه‌های هم‌زمان رسیده است."
            e.contains("upgrade_required") -> "طرح رایگان این حساب اجازهٔ دستگاه دیگری نمی‌دهد."
            e.contains("insufficient") || e.contains("no_permission") ->
                "موجودی دادهٔ حساب URnetwork تمام شده است؛ با شروع دورهٔ بعد دوباره پر می‌شود."
            e.contains("no answer") || e.contains("timeout") || e.contains("deadline") ->
                "سرور URnetwork از اینترنت شما جواب نداد."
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
