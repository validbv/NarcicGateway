package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopGeoAssets
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopPlanner
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopSettingsRepository
import dev.valid7996.narcicgeteway.domain.config.GephProfile
import dev.valid7996.narcicgeteway.domain.config.NrgLink
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers
import dev.valid7996.narcicgeteway.domain.geph.GephConfig
import dev.valid7996.narcicgeteway.domain.geph.GephConnInfo
import dev.valid7996.narcicgeteway.domain.geph.GephControlClient
import dev.valid7996.narcicgeteway.domain.geph.GephControlEndpoint
import dev.valid7996.narcicgeteway.domain.geph.GephCredential
import dev.valid7996.narcicgeteway.domain.geph.GephExitChoice
import dev.valid7996.narcicgeteway.domain.geph.GephExitPing
import dev.valid7996.narcicgeteway.domain.geph.GephLevel
import dev.valid7996.narcicgeteway.domain.geph.GephRun
import dev.valid7996.narcicgeteway.domain.geph.GephRuntime
import dev.valid7996.narcicgeteway.domain.geph.GephSecretStatus
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GephIntegrationTest {
    private class FakeKeyValueStore : KeyValueStore {
        private val strings = mutableMapOf<String, String>()
        private val ints = mutableMapOf<String, Int>()
        private val bools = mutableMapOf<String, Boolean>()
        override fun getString(key: String): String? = strings[key]
        override fun putString(key: String, value: String?) {
            if (value == null) strings.remove(key) else strings[key] = value
        }
        override fun getInt(key: String, default: Int): Int = ints[key] ?: default
        override fun putInt(key: String, value: Int) { ints[key] = value }
        override fun getBoolean(key: String, default: Boolean): Boolean = bools[key] ?: default
        override fun putBoolean(key: String, value: Boolean) { bools[key] = value }
        override fun remove(key: String) {
            strings.remove(key); ints.remove(key); bools.remove(key)
        }
    }

    @Test
    fun `config writes exact deny_unknown_fields schema, broker race, and credentials`() {
        val run = GephRun(
            credential = GephCredential.Secret("123456789012345678901234"),
            exit = GephExitChoice.AUTO,
            dryRun = false,
            controlEndpoint = GephControlEndpoint.Tcp("127.0.0.1", 10941),
            cacheFile = "/tmp/geph/cache/db-x",
            socks5 = "127.0.0.1:10940",
            allowDirect = true,
        )
        val cfg = GephConfig.build(run)
        assertEquals(GephConfig.KEYS.toSet(), cfg.keys)
        assertEquals("123456789012345678901234", cfg["credentials"]!!.jsonObject["secret"]!!.jsonPrimitive.content)
        assertEquals("127.0.0.1:10940", cfg["socks5_listen"]!!.jsonPrimitive.content)
        assertEquals("127.0.0.1:10941", cfg["control_listen"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, cfg["control_listen_unix"])
        assertEquals(JsonNull, cfg["http_proxy_listen"])
        assertEquals(JsonNull, cfg["pac_listen"])
        assertEquals(JsonNull, cfg["task_limit"])
        assertTrue(cfg["allow_direct"]!!.jsonPrimitive.boolean)
        assertFalse(cfg["dry_run"]!!.jsonPrimitive.boolean)
        assertFalse(cfg["passthrough_china"]!!.jsonPrimitive.boolean)

        // Legacy Geph 4 credential shape
        val legacyCfg = GephConfig.build(run.copy(credential = GephCredential.Legacy("ali", "pw")))
        val legacy = legacyCfg["credentials"]!!.jsonObject["legacy_username_password"]!!.jsonObject
        assertEquals("ali", legacy["username"]!!.jsonPrimitive.content)
        assertEquals("pw", legacy["password"]!!.jsonPrimitive.content)

        // Query engine shape
        val queryCfg = GephConfig.build(
            run.copy(
                credential = null,
                dryRun = true,
                socks5 = null,
                controlEndpoint = GephControlEndpoint.UnixSocket("/data/geph/query.sock"),
            ),
        )
        assertEquals("", queryCfg["credentials"]!!.jsonObject["secret"]!!.jsonPrimitive.content)
        assertTrue(queryCfg["dry_run"]!!.jsonPrimitive.boolean)
        assertEquals(JsonNull, queryCfg["socks5_listen"])
        assertEquals(JsonNull, queryCfg["control_listen"])
        assertEquals("/data/geph/query.sock", queryCfg["control_listen_unix"]!!.jsonPrimitive.content)
        assertFalse(queryCfg["allow_direct"]!!.jsonPrimitive.boolean)

        // Exit constraint & broker race routes
        assertEquals("auto", GephConfig.exitConstraint(GephExitChoice.AUTO).jsonPrimitive.content)
        assertEquals("DE", GephConfig.exitConstraint(GephExitChoice("de")).jsonObject["country"]!!.jsonPrimitive.content)
        val cityArr = GephConfig.exitConstraint(GephExitChoice("ca", "Toronto")).jsonObject["country_city"]!!.jsonArray
        assertEquals("CA", cityArr[0].jsonPrimitive.content)
        assertEquals("Toronto", cityArr[1].jsonPrimitive.content)

        val race = GephConfig.broker()["priority_race"]!!.jsonObject
        assertEquals(setOf("0", "500", "1000", "1500"), race.keys)
        assertTrue(race["1500"]!!.jsonObject.containsKey("aws_lambda"))
        assertEquals(
            setOf("master", "mizaru_free", "mizaru_plus", "mizaru_bw"),
            GephConfig.brokerKeys().keys,
        )
    }

    @Test
    fun `account codes, user info, net_status free filtering, and fastest ping selection match blackdey`() {
        assertEquals("123456789012345678901234", GephBuiltInServers.normalizeSecret("1234 5678-9012 3456 7890 1234"))
        assertEquals("123456789012345678901234", GephBuiltInServers.normalizeSecret("۱۲۳۴۵۶۷۸۹۰۱۲۳۴۵۶۷۸۹۰۱۲۳۴"))
        assertNull(GephBuiltInServers.normalizeSecret("1234"))
        assertEquals("1234 5678 9012", GephBuiltInServers.formatSecret("123456789012"))

        val now = 1_800_000_000L
        val freeInfo = GephControlClient.parseUserInfo(
            buildJsonObject {
                put("user_id", 42)
                put("plus_expires_unix", JsonNull)
                put("recurring", false)
            },
        )!!
        assertEquals(GephLevel.FREE, freeInfo.level(now))

        val plusInfo = GephControlClient.parseUserInfo(
            buildJsonObject {
                put("user_id", 7)
                put("plus_expires_unix", now + 3600)
                put("recurring", true)
                putJsonObject("bw_consumption") {
                    put("mb_used", 120)
                    put("mb_limit", 5000)
                }
            },
        )!!
        assertEquals(GephLevel.PLUS, plusInfo.level(now))
        assertEquals("120 از 5000 مگابایت", plusInfo.usageSummaryText())

        assertEquals(
            GephSecretStatus.Current(9),
            GephControlClient.parseSecretStatus(buildJsonObject { putJsonObject("current") { put("user_id", 9) } }),
        )
        assertEquals(GephSecretStatus.Retired, GephControlClient.parseSecretStatus(JsonPrimitive("retired")))
        assertEquals(GephSecretStatus.Invalid, GephControlClient.parseSecretStatus(JsonNull))

        fun exitTuple(country: String, city: String, load: Double, levels: List<String>, cat: String = "core") =
            buildJsonArray {
                add("pubkey")
                addJsonObject {
                    put("country", country)
                    put("city", city)
                    put("load", load)
                    put("b2e_listen", "1.1.1.1:1")
                }
                addJsonObject {
                    putJsonArray("allowed_levels") { levels.forEach(::add) }
                    put("category", cat)
                }
            }

        val netStatus = buildJsonObject {
            putJsonObject("exits") {
                put("a", exitTuple("NL", "Amsterdam", 0.4, listOf("Free", "Plus")))
                put("b", exitTuple("DE", "Frankfurt", 0.2, listOf("Plus")))
                put("c", exitTuple("NL", "Rotterdam", 0.1, listOf("Free", "Plus")))
                put("d", exitTuple("US", "NYC", 0.5, listOf("Plus"), "streaming"))
                put("bad", exitTuple("", "", 0.1, listOf("Free")))
            }
        }
        val exits = GephBuiltInServers.parseNetStatus(netStatus)
        assertEquals(4, exits.size)
        val freeCountries = GephBuiltInServers.countries(exits, GephLevel.FREE)
        assertEquals(listOf("NL"), freeCountries.map { it.code })
        assertEquals(listOf("Rotterdam", "Amsterdam"), freeCountries.single().cities)
        val plusCountries = GephBuiltInServers.countries(exits, GephLevel.PLUS)
        assertEquals(setOf("NL", "DE", "US"), plusCountries.map { it.code }.toSet())

        val nowMs = 10_000_000_000L
        val pings = mapOf(
            "NL" to GephExitPing(true, 180L, nowMs - 1_000L),
            "DE" to GephExitPing(true, 90L, nowMs - 1_000L),
            "US" to GephExitPing(false, null, nowMs - 1_000L),
            "FI" to GephExitPing(true, 40L, nowMs - 10L * 24 * 3600 * 1000L),
        )
        assertEquals("DE", GephBuiltInServers.fastestMeasured(pings, null, nowMs))
        assertEquals("NL", GephBuiltInServers.fastestMeasured(pings, setOf("NL"), nowMs))
    }

    @Test
    fun `repository seeds syncs hides from regular servers and planner builds Plan Geph`() {
        val store = FakeKeyValueStore()
        GephRuntime.attachStore(store, actualHasCredential = false)
        val repo = ConfigRepository(store)
        val settingsRepo = DesktopSettingsRepository(store)
        val planner = DesktopPlanner(repo, settingsRepo, DesktopGeoAssets(), gephAvailable = { true })

        repo.ensureBuiltInGephServers()
        val auto = repo.profiles.value.firstOrNull { it.id == GephBuiltInServers.AUTO_PROFILE_ID }
        assertNotNull(auto)
        assertTrue(auto.isGeph)
        assertTrue(ConfigRepository.isEngineProfile(auto))

        val nlGroup = GephBuiltInServers.countries(
            listOf(
                dev.valid7996.narcicgeteway.domain.geph.GephExit("k1", "NL", "Amsterdam", 0.15, "core", setOf("Free", "Plus")),
                dev.valid7996.narcicgeteway.domain.geph.GephExit("k2", "DE", "Frankfurt", 0.25, "core", setOf("Free", "Plus")),
            ),
            GephLevel.FREE,
        )
        val syncedCount = repo.syncGephServers(nlGroup)
        assertEquals(3, syncedCount) // Auto + NL + DE
        assertTrue(repo.profiles.value.filter { it.isGeph }.all { ConfigRepository.isEngineProfile(it) })

        val deProfile = repo.profiles.value.first { it.id == "geph-de" }
        val plan = planner.plan(deProfile)
        val gephPlan = assertIs<DesktopPlanner.Plan.Geph>(plan)
        assertEquals("DE", gephPlan.profile.normalizedCountry())

        // Share link round-trip
        val nrg = NrgLink.build(deProfile.name, deProfile.source)!!
        assertTrue(NrgLink.parse(nrg)!!.source is ProfileSource.Geph)
    }

    @Test
    fun `json-rpc control client parses conn_info and registration over loopback tcp`() {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val t = thread(isDaemon = true) {
            repeat(2) {
                server.accept().use { sock ->
                    val line = BufferedReader(InputStreamReader(sock.getInputStream())).readLine()
                    val req = Json.parseToJsonElement(line).jsonObject
                    val method = req["method"]!!.jsonPrimitive.content
                    val resp = when (method) {
                        "conn_info" -> buildJsonObject {
                            put("jsonrpc", "2.0")
                            put("id", 1)
                            putJsonObject("result") {
                                put("state", "Connected")
                                putJsonArray("sessions") {
                                    addJsonObject {
                                        put("protocol", "sosistab3")
                                        put("bridge", JsonNull)
                                        putJsonObject("exit") {
                                            put("country", "nl")
                                            put("city", "Amsterdam")
                                            put("b2e_listen", "1.2.3.4:28080")
                                            put("load", 0.25)
                                        }
                                    }
                                }
                            }
                        }
                        else -> buildJsonObject {
                            put("jsonrpc", "2.0")
                            put("id", 1)
                            putJsonObject("result") {
                                putJsonObject("Ok") {
                                    put("progress", 1.0)
                                    put("secret", "1234567890123456")
                                }
                            }
                        }
                    }
                    sock.getOutputStream().write((Json.encodeToString(JsonObject.serializer(), resp) + "\n").toByteArray())
                    sock.getOutputStream().flush()
                }
            }
        }
        try {
            val client = GephControlClient(GephControlEndpoint.Tcp("127.0.0.1", server.localPort))
            val info: GephConnInfo = client.connInfo()
            assertTrue(info.connected)
            assertEquals("NL", info.sessions.single().country)
            val (_, secret) = client.pollRegistration(0)
            assertEquals("1234567890123456", secret)
        } finally {
            server.close()
            t.join(1_000L)
        }
    }
}
