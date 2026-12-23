package dev.valid7996.narcicgeteway.domain.geph

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.security.MessageDigest

/**
 * A Geph account credential in the two shapes `geph5-client` accepts.
 */
sealed class GephCredential {
    data class Secret(val secret: String) : GephCredential()
    data class Legacy(val username: String, val password: String) : GephCredential()

    fun toJsonObject(): JsonObject = when (this) {
        is Secret -> buildJsonObject { put("secret", secret) }
        is Legacy -> buildJsonObject {
            putJsonObject("legacy_username_password") {
                put("username", username)
                put("password", password)
            }
        }
    }

    fun toJsonString(): String = Json.encodeToString(JsonObject.serializer(), toJsonObject())

    /**
     * Names this account's SQLite cache file (`db-<sha256[:32]>`): two accounts never share one,
     * keeping auth/connect tokens separated across logins and probe copies.
     */
    fun tag(): String = GephConfig.sha256Hex(toJsonString()).take(32)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun fromJsonString(raw: String?): GephCredential? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            val obj = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return null
            return fromJsonObject(obj)
        }

        fun fromJsonObject(o: JsonObject?): GephCredential? {
            if (o == null) return null
            o["secret"]?.jsonPrimitive?.contentOrNull?.let { s ->
                return GephBuiltInServers.normalizeSecret(s)?.let(::Secret)
            }
            val legacy = o["legacy_username_password"] as? JsonObject ?: return null
            val user = legacy["username"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val pass = legacy["password"]?.jsonPrimitive?.contentOrNull.orEmpty()
            return if (user.isNotEmpty() && pass.isNotEmpty()) Legacy(user, pass) else null
        }
    }
}

data class GephExitChoice(val country: String?, val city: String? = null) {
    val isAuto: Boolean get() = country.isNullOrBlank()

    companion object {
        val AUTO = GephExitChoice(null, null)
    }
}

data class GephForward(val listen: String, val connect: String)

/**
 * Control transport for `geph5-client`:
 * - Android uses a private AF_UNIX socket inside `noBackupFilesDir/geph/`.
 * - Desktop (Windows/macOS/Linux) uses a loopback TCP port (`127.0.0.1:<port>`).
 */
sealed interface GephControlEndpoint {
    data class UnixSocket(val path: String) : GephControlEndpoint
    data class Tcp(val host: String = "127.0.0.1", val port: Int) : GephControlEndpoint {
        val address: String get() = "$host:$port"
    }
}

data class GephRun(
    val credential: GephCredential?,
    val exit: GephExitChoice,
    val dryRun: Boolean,
    val controlEndpoint: GephControlEndpoint,
    val cacheFile: String,
    val socks5: String? = null,
    val allowDirect: Boolean = true,
    val allowLan: Boolean = true,
    val forwards: List<GephForward> = emptyList(),
)

/**
 * Exact `geph5-client` config builder ported from Blackdey `GephConfig` (`geph5-client-v0.5.5`,
 * `#[serde(deny_unknown_fields)]`). Every key written here matches upstream `client_config::Config`.
 */
object GephConfig {
    private val json = Json { prettyPrint = false }

    val KEYS = listOf(
        "socks5_listen",
        "http_proxy_listen",
        "pac_listen",
        "control_listen",
        "control_listen_unix",
        "exit_constraint",
        "allow_direct",
        "cache",
        "broker",
        "tunneled_broker",
        "broker_keys",
        "port_forward",
        "spoof_dns",
        "passthrough_china",
        "allow_lan",
        "dry_run",
        "credentials",
        "sess_metadata",
        "task_limit",
    )

    fun build(run: GephRun): JsonObject = buildJsonObject {
        put("socks5_listen", run.socks5?.let(::JsonPrimitive) ?: JsonNull)
        put("http_proxy_listen", JsonNull)
        put("pac_listen", JsonNull)
        when (val ep = run.controlEndpoint) {
            is GephControlEndpoint.Tcp -> {
                put("control_listen", ep.address)
                put("control_listen_unix", JsonNull)
            }
            is GephControlEndpoint.UnixSocket -> {
                put("control_listen", JsonNull)
                put("control_listen_unix", ep.path)
            }
        }
        put("exit_constraint", exitConstraint(run.exit))
        put("allow_direct", run.allowDirect && !run.dryRun)
        put("cache", run.cacheFile)
        put("broker", broker())
        putJsonObject("tunneled_broker") {
            put("direct", "https://broker.geph.io")
        }
        put("broker_keys", brokerKeys())
        putJsonArray("port_forward") {
            run.forwards.forEach { fw ->
                addJsonObject {
                    put("listen", fw.listen)
                    put("connect", fw.connect)
                }
            }
        }
        put("spoof_dns", false)
        put("passthrough_china", false)
        put("allow_lan", run.allowLan)
        put("dry_run", run.dryRun)
        put("credentials", run.credential?.toJsonObject() ?: buildJsonObject { put("secret", "") })
        putJsonObject("sess_metadata") {
            putJsonObject("filter") {
                put("nsfw", false)
                put("ads", false)
            }
        }
        put("task_limit", JsonNull)
    }

    fun encode(run: GephRun): String = json.encodeToString(JsonObject.serializer(), build(run))

    fun exitConstraint(exit: GephExitChoice): JsonElement = when {
        exit.country.isNullOrBlank() -> JsonPrimitive("auto")
        exit.city.isNullOrBlank() -> buildJsonObject {
            put("country", exit.country.trim().uppercase())
        }
        else -> buildJsonObject {
            putJsonArray("country_city") {
                add(exit.country.trim().uppercase())
                add(exit.city.trim())
            }
        }
    }

    /**
     * Exact broker `priority_race` routes from upstream `geph5-client-v0.5.5`
     * `binaries/geph5-app/default-config.yaml`.
     */
    fun broker(): JsonObject = buildJsonObject {
        putJsonObject("priority_race") {
            putJsonObject("1500") {
                putJsonObject("aws_lambda") {
                    put("function_name", "geph-lambda-bouncer")
                    put("region", "us-east-1")
                    put(
                        "obfs_key",
                        "855MJGAMB58MCPJBB97NADJ36D64WM2T:C4TN2M1H68VNMRVCCH57GDV2C5VN6V3RB8QMWP235D0P4RT2ACV7GVTRCHX3EC37",
                    )
                }
            }
            put("1000", fronted("https://gcore.com/", "broker-gcore.geph.io"))
            put("0", fronted("https://fonts.bunny.net/", "geph-broker-d5ff98b7.b-cdn.net"))
            put("500", fronted("https://www.cdn77.com/", "1826209743.rsc.cdn77.org"))
        }
    }

    private fun fronted(front: String, host: String): JsonObject = buildJsonObject {
        putJsonObject("fronted") {
            put("front", front)
            put("host", host)
        }
    }

    /** Broker verification public keys from upstream `geph5-client-v0.5.5`. */
    fun brokerKeys(): JsonObject = buildJsonObject {
        put("master", "88c1d2d4197bed815b01a22cadfc6c35aa246dddb553682037a118aebfaa3954")
        put("mizaru_free", "0558216cbab7a9c46f298f4c26e171add9af87d0694988b8a8fe52ee932aa754")
        put("mizaru_plus", "cf6f58868c6d9459b3a63bc2bd86165631b3e916bad7f62b578cd9614e0bcb3b")
        put(
            "mizaru_bw",
            "3082010a0282010100d0ae53a794ea37bf2e100cb3a872177ec6c11e8375fdcbf92960ce0293465674eb1426a1841b7622a58979a5ff3f8aa2301a621545e9b90bb39d1a6bfda19d6ca1aae74a3192ddfd2b9558eb652c3c2c22f42bdde272852fb67d93cae5846213512c474bf799844aee019bf718f6fa64223be06364459fc8dec66796b141d450d730c4fffe1cac7df8f05591560afa44bcf274f6c0e2303b39c21ab09d19b459ee594512b8341f3d407c026e2509f42c6d89f82f6a3a36fd5c05ad423cd99ad39089403eb9122ea60ef6648afff65438e8e26ce41fa55b9b18741965c77a627bae947bd38fc345e9adab42d6c458f6e194e4232cfd3f04924d5a5e932fe769610203010001",
        )
    }

    internal fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
