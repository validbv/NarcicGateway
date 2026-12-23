package dev.valid7996.narcicgeteway.domain.tgproxy

import dev.valid7996.narcicgeteway.domain.cloud.CloudAccount
import dev.valid7996.narcicgeteway.domain.cloud.CloudAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class TgApiException(
    val kind: Kind,
    val http: Int,
    val cf: Int?,
    val until: Long = 0L,
) : Exception("cloudflare ${kind.name} http=$http code=${cf ?: 0}") {
    enum class Kind {
        AUTH,
        PERMISSION,
        RATE_LIMIT,
        NOT_FOUND,
        CONFLICT,
        INVALID,
        NETWORK,
        SERVER,
        OTHER,
    }
}

/**
 * Cloudflare v4 REST + Multipart client + Workers/Pages/Domain API operations for Telegram Proxy Builder.
 * No sensitive credentials or request bodies ever enter exceptions or logs.
 */
class TgCfApiClient(
    private val socksPortProvider: () -> Int?,
    private val baseUrl: String = "https://api.cloudflare.com/client/v4",
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val blocked = ConcurrentHashMap<String, Long>()

    data class Reply(val http: Int, val json: JsonObject)

    data class MultipartPart(
        val fieldName: String,
        val fileName: String?,
        val contentType: String?,
        val content: ByteArray,
    )

    fun blockedUntil(account: CloudAccount): Long = blocked[account.id]?.takeIf { it > now() } ?: 0L

    suspend fun sendJson(
        account: CloudAccount,
        method: String,
        path: String,
        jsonBody: String? = null,
        retries: Int = if (method == "POST") 0 else 2,
    ): Reply = sendRaw(
        account = account,
        method = method,
        path = path,
        contentType = "application/json",
        bodyBytes = jsonBody?.toByteArray(Charsets.UTF_8)
            ?: if (method in setOf("POST", "PUT", "PATCH")) ByteArray(0) else null,
        retries = retries,
    )

    suspend fun sendMultipart(
        account: CloudAccount,
        method: String,
        path: String,
        parts: List<MultipartPart>,
        retries: Int = if (method == "POST") 0 else 2,
    ): Reply {
        val boundary = "----NrgCfBoundary${UUID.randomUUID().toString().replace("-", "")}"
        val out = ByteArrayOutputStream()
        for (p in parts) {
            out.write("--$boundary\r\n".toByteArray(Charsets.US_ASCII))
            val fnPart = p.fileName?.let { "; filename=\"$it\"" }.orEmpty()
            out.write("Content-Disposition: form-data; name=\"${p.fieldName}\"$fnPart\r\n".toByteArray(Charsets.UTF_8))
            p.contentType?.let { out.write("Content-Type: $it\r\n".toByteArray(Charsets.US_ASCII)) }
            out.write("\r\n".toByteArray(Charsets.US_ASCII))
            out.write(p.content)
            out.write("\r\n".toByteArray(Charsets.US_ASCII))
        }
        out.write("--$boundary--\r\n".toByteArray(Charsets.US_ASCII))
        return sendRaw(
            account = account,
            method = method,
            path = path,
            contentType = "multipart/form-data; boundary=$boundary",
            bodyBytes = out.toByteArray(),
            retries = retries,
        )
    }

    private suspend fun sendRaw(
        account: CloudAccount,
        method: String,
        path: String,
        contentType: String,
        bodyBytes: ByteArray?,
        retries: Int,
    ): Reply = withContext(Dispatchers.IO) {
        var attempt = 0
        while (true) {
            val until = blockedUntil(account)
            if (until > 0) throw TgApiException(TgApiException.Kind.RATE_LIMIT, 429, null, until)

            val proxy = socksPortProvider()?.let {
                Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved("127.0.0.1", it))
            }
            val outcome = executeOnce(proxy, account, method, path, contentType, bodyBytes)
            when {
                outcome.http == 429 -> {
                    val wait = if (outcome.retryAfterMs > 0) outcome.retryAfterMs.coerceAtMost(3_600_000L) else DEFAULT_BLOCK_MS
                    val resumeAt = now() + wait
                    blocked[account.id] = resumeAt
                    throw TgApiException(TgApiException.Kind.RATE_LIMIT, 429, cfCode(outcome.json), resumeAt)
                }
                outcome.http in 200..299 -> {
                    val obj = outcome.json ?: JsonObject(emptyMap())
                    val hasSuccess = "success" in obj
                    val isSuccess = obj["success"]?.jsonPrimitive?.booleanOrNull != false
                    if (hasSuccess && !isSuccess) {
                        val cf = cfCode(obj)
                        val k = classify(outcome.http, cf).takeIf { it != TgApiException.Kind.OTHER } ?: TgApiException.Kind.INVALID
                        throw TgApiException(k, outcome.http, cf)
                    }
                    return@withContext Reply(outcome.http, obj)
                }
                outcome.http == 0 || outcome.http in 500..599 -> {
                    if (attempt >= retries) {
                        throw TgApiException(
                            if (outcome.http == 0) TgApiException.Kind.NETWORK else TgApiException.Kind.SERVER,
                            outcome.http,
                            cfCode(outcome.json),
                        )
                    }
                    delay(PAUSES[attempt.coerceAtMost(PAUSES.lastIndex)])
                    attempt++
                }
                else -> {
                    val cf = cfCode(outcome.json)
                    throw TgApiException(classify(outcome.http, cf), outcome.http, cf)
                }
            }
        }
        @Suppress("UNREACHABLE_CODE")
        throw IllegalStateException()
    }

    private data class Outcome(val http: Int, val json: JsonObject?, val retryAfterMs: Long)

    private fun executeOnce(
        proxy: Proxy?,
        account: CloudAccount,
        method: String,
        path: String,
        contentType: String,
        bodyBytes: ByteArray?,
    ): Outcome {
        val url = URL(baseUrl + path)
        val conn = (if (proxy != null) url.openConnection(proxy) else url.openConnection()) as HttpURLConnection
        return try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.useCaches = false
            CloudAuth.authHeaders(account).forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.setRequestProperty("Content-Type", contentType)
            if (bodyBytes != null && method in setOf("POST", "PUT", "PATCH", "DELETE")) {
                conn.doOutput = true
                conn.outputStream.use { it.write(bodyBytes) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            val retryMs = conn.getHeaderField("Retry-After")?.trim()?.toLongOrNull()?.let { it * 1000L } ?: 0L
            Outcome(code, obj, retryMs)
        } catch (_: IOException) {
            Outcome(0, null, 0L)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private val PAUSES = longArrayOf(1_000L, 3_000L)
        const val DEFAULT_BLOCK_MS = 5 * 60_000L
        private val AUTH_CODES = setOf(9109, 6003, 6111, 9106, 9103, 1000)
        private val CONFLICT_CODES = setOf(8000002)

        fun cfCode(obj: JsonObject?): Int? {
            val errs = obj?.get("errors") as? JsonArray ?: return null
            val first = errs.firstOrNull() as? JsonObject ?: return null
            return (first["code"] as? JsonPrimitive)?.intOrNull?.takeIf { it != 0 }
        }

        fun classify(http: Int, cf: Int?): TgApiException.Kind = when {
            http == 429 -> TgApiException.Kind.RATE_LIMIT
            http == 401 -> TgApiException.Kind.AUTH
            http == 403 -> if (cf in AUTH_CODES) TgApiException.Kind.AUTH else TgApiException.Kind.PERMISSION
            http == 404 -> TgApiException.Kind.NOT_FOUND
            http == 409 || cf in CONFLICT_CODES -> TgApiException.Kind.CONFLICT
            http in 500..599 -> TgApiException.Kind.SERVER
            http in 400..499 -> TgApiException.Kind.INVALID
            else -> TgApiException.Kind.OTHER
        }
    }
}
