package dev.valid7996.narcicgeteway.domain.geph

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket

class GephRpcException(message: String) : IOException(message)

data class GephConnInfo(val state: String, val sessions: List<GephSession>) {
    val connected: Boolean get() = state == "Connected" && sessions.isNotEmpty()

    companion object {
        fun parse(el: JsonElement?): GephConnInfo {
            val o = el as? JsonObject ?: return GephConnInfo("Disconnected", emptyList())
            val sessions = (o["sessions"] as? JsonArray)
                ?.mapNotNull { (it as? JsonObject)?.let(GephSession::parse) }
                .orEmpty()
            val state = (o["state"] as? JsonPrimitive)?.contentOrNull ?: "Disconnected"
            return GephConnInfo(state, sessions)
        }
    }
}

data class GephSession(
    val protocol: String,
    val country: String,
    val city: String,
    val exitAddress: String,
    val load: Double,
    val bridge: String?,
) {
    companion object {
        fun parse(o: JsonObject): GephSession {
            val exit = o["exit"] as? JsonObject
            val proto = (o["protocol"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val country = (exit?.get("country") as? JsonPrimitive)?.contentOrNull?.trim()?.uppercase().orEmpty()
            val city = (exit?.get("city") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val b2e = (exit?.get("b2e_listen") as? JsonPrimitive)?.contentOrNull.orEmpty()
            val load = (exit?.get("load") as? JsonPrimitive)?.doubleOrNull ?: 0.0
            val bridge = (o["bridge"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
            return GephSession(
                protocol = proto,
                country = country,
                city = city,
                exitAddress = b2e.substringBeforeLast(':'),
                load = load,
                bridge = bridge,
            )
        }
    }
}

/**
 * Newline-delimited JSON-RPC 2.0 client matching Blackdey's `GephControl`, working transparently over
 * Android AF_UNIX sockets (via host lambda) and Desktop TCP loopback sockets.
 */
class GephControlClient(
    val endpoint: GephControlEndpoint,
    private val unixExchange: ((socketPath: String, payload: ByteArray, timeoutMs: Int) -> String?)? = null,
    private val unixReachable: ((socketPath: String) -> Boolean)? = null,
) {
    private val json = Json { ignoreUnknownKeys = true }

    @Throws(IOException::class)
    fun call(method: String, params: JsonArray = JsonArray(emptyList()), timeoutMs: Int = 10_000): JsonElement? {
        val reqObj = buildJsonObject {
            put("jsonrpc", "2.0")
            put("method", method)
            put("params", params)
            put("id", 1)
        }
        val payload = (json.encodeToString(JsonObject.serializer(), reqObj) + "\n").toByteArray(Charsets.UTF_8)
        val responseLine = when (endpoint) {
            is GephControlEndpoint.Tcp -> exchangeTcp(endpoint.host, endpoint.port, payload, timeoutMs)
            is GephControlEndpoint.UnixSocket -> {
                val fn = unixExchange ?: throw IOException("unix control socket adapter unavailable")
                fn(endpoint.path, payload, timeoutMs)
            }
        } ?: throw IOException("the engine closed the control connection")

        val answer = json.parseToJsonElement(responseLine).jsonObject
        val err = answer["error"] as? JsonObject
        if (err != null) {
            val msg = (err["message"] as? JsonPrimitive)?.contentOrNull ?: "error"
            throw GephRpcException(msg)
        }
        val result = answer["result"] ?: return null
        return if (result is JsonNull) null else result
    }

    private fun exchangeTcp(host: String, port: Int, payload: ByteArray, timeoutMs: Int): String? {
        Socket(Proxy.NO_PROXY).use { sock ->
            sock.soTimeout = timeoutMs
            sock.connect(InetSocketAddress(host, port), timeoutMs.coerceAtMost(3_000))
            sock.getOutputStream().write(payload)
            sock.getOutputStream().flush()
            return BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8)).readLine()
        }
    }

    fun reachable(): Boolean = when (val ep = endpoint) {
        is GephControlEndpoint.Tcp -> runCatching {
            Socket(Proxy.NO_PROXY).use { sock ->
                sock.connect(InetSocketAddress(ep.host, ep.port), 400)
            }
        }.isSuccess
        is GephControlEndpoint.UnixSocket -> unixReachable?.invoke(ep.path) == true
    }

    fun connInfo(timeoutMs: Int = 4_000): GephConnInfo = GephConnInfo.parse(call("conn_info", timeoutMs = timeoutMs))

    fun statNum(name: String, timeoutMs: Int = 3_000): Double =
        (call("stat_num", buildJsonArray { add(name) }, timeoutMs) as? JsonPrimitive)?.doubleOrNull ?: 0.0

    fun netStatus(timeoutMs: Int = 15_000): JsonObject? =
        unwrapOk(call("net_status", timeoutMs = timeoutMs)) as? JsonObject

    fun startRegistration(): Int =
        (unwrapOk(call("start_registration", timeoutMs = 30_000)) as? JsonPrimitive)?.intOrNull
            ?: throw IOException("no registration index")

    fun pollRegistration(index: Int): Pair<Double, String?> =
        parseRegistration(unwrapOk(call("poll_registration", buildJsonArray { add(index) }, 10_000)))

    fun brokerRpc(method: String, params: JsonArray, timeoutMs: Int = 20_000): JsonElement? =
        unwrapOk(
            call(
                "broker_rpc",
                buildJsonArray {
                    add(method)
                    add(params)
                },
                timeoutMs,
            ),
        )

    fun stop() {
        runCatching { call("stop", timeoutMs = 2_000) }
    }

    companion object {
        fun parseRegistration(value: JsonElement?): Pair<Double, String?> {
            val o = value as? JsonObject ?: return 0.0 to null
            val secret = (o["secret"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull?.takeIf { it.isNotBlank() }
            val progress = (o["progress"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
            return progress to secret
        }

        fun unwrapOk(value: JsonElement?): JsonElement? {
            if (value is JsonObject && value.size == 1 && value.containsKey("Ok")) {
                val ok = value["Ok"]
                return if (ok == null || ok is JsonNull) null else ok
            }
            if (value is JsonObject && value.size == 1 && value.containsKey("Err")) {
                throw GephRpcException(value["Err"].toString())
            }
            return value
        }

        fun parseUserInfo(el: JsonElement?): GephAccountInfo? {
            val o = el as? JsonObject ?: return null
            if (!o.containsKey("user_id")) return null
            val userId = (o["user_id"] as? JsonPrimitive)?.longOrNull ?: 0L
            val plusExp = (o["plus_expires_unix"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.longOrNull?.takeIf { it > 0 }
            val recurring = (o["recurring"] as? JsonPrimitive)?.booleanOrNull ?: false
            val bw = o["bw_consumption"] as? JsonObject
            val bwUsed = (bw?.get("mb_used") as? JsonPrimitive)?.intOrNull
            val bwLimit = (bw?.get("mb_limit") as? JsonPrimitive)?.intOrNull
            return GephAccountInfo(
                userId = userId,
                plusExpiresUnix = plusExp,
                recurring = recurring,
                bwUsedMb = bwUsed,
                bwLimitMb = bwLimit,
            )
        }

        fun parseSecretStatus(el: JsonElement?): GephSecretStatus {
            val prim = el as? JsonPrimitive
            if (prim != null && prim.isString && prim.content.equals("retired", ignoreCase = true)) {
                return GephSecretStatus.Retired
            }
            val o = el as? JsonObject ?: return GephSecretStatus.Invalid
            val current = (o["current"] ?: o["Current"]) as? JsonObject
            if (current != null) {
                val uid = (current["user_id"] as? JsonPrimitive)?.longOrNull ?: 0L
                return GephSecretStatus.Current(uid)
            }
            return GephSecretStatus.Invalid
        }
    }
}
