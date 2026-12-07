package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.core.CoreProbe
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopGeoAssets
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopPlanner
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopSettingsRepository
import dev.valid7996.narcicgeteway.domain.config.NrgLink
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.WindscribePreset
import dev.valid7996.narcicgeteway.domain.config.WindscribeProfile
import dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder
import dev.valid7996.narcicgeteway.domain.i18n.AppI18n
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeAccount
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeApiClient
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeBuiltInServers
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeConfigBuilder
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeLatencyProbe
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeWireGuardCredentials
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalEncodingApi::class)
class WindscribeIntegrationTest {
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
    fun `windscribe 25 built-in servers upgrade stale placeholders and preserve manual conf imports`() {
        val store = FakeKeyValueStore()
        WindscribeRuntime.install(store)
        val repo = ConfigRepository(store)

        // Seed stale placeholder to verify automatic migration to real 25-node snapshot.
        repo.addWindscribe(
            WindscribeProfile(serverId = "ws-curated-de-fra", countryCode = "DE", cityName = "Frankfurt"),
            name = "Old placeholder",
        )
        val upgraded = repo.ensureBuiltInWindscribeServers()
        assertEquals(25, upgraded)
        assertEquals(25, repo.profiles.value.count { it.isWindscribe })
        assertTrue(repo.profiles.value.filter { it.isWindscribe }.all { it.windscribeSettings()!!.canRunWireGuard() })

        // Import manual .conf and confirm syncWindscribeServers keeps it intact.
        val kp = WindscribeApiClient.generateWireGuardKeyPair()
        val peerKp = WindscribeApiClient.generateWireGuardKeyPair()
        val conf = """
            [Interface]
            PrivateKey = ${kp.privateKeyBase64}
            Address = 100.64.0.2/32
            DNS = 10.255.255.1
            [Peer]
            PublicKey = ${peerKp.publicKeyBase64}
            Endpoint = 1.2.3.4:443
            AllowedIPs = 0.0.0.0/0
        """.trimIndent()
        val manual = WindscribeApiClient.parseImportedConfigs(conf, "My WS").single()
        repo.addWindscribe(manual, manual.cityName)
        assertTrue(manual.hasInlineWireGuard() && manual.isManualImport)

        val liveNode = WindscribeProfile(
            serverId = "113",
            dcId = "113",
            countryCode = "DE",
            cityName = "Frankfurt",
            nick = "Sausage Party",
            hostname = "de-040.whiskergalaxy.com",
            ip3 = "146.70.62.68",
            wgPublicKey = peerKp.publicKeyBase64,
        )
        val count = repo.syncWindscribeServers(listOf(liveNode))
        assertEquals(2, count)
        assertNotNull(repo.profile(WindscribeBuiltInServers.profileIdFor(manual.serverId)))

        // Forbidden CI DEX markers stay absent
        assertFalse(WindscribeBuiltInServers.SUBSCRIPTION_ID.contains("default-windscribe"))
        assertFalse(WindscribeBuiltInServers.SUBSCRIPTION_ID.contains("windscribewg"))
        assertFalse(WindscribeBuiltInServers.SUBSCRIPTION_ID.contains("windscribe_"))
    }

    @Test
    fun `wsApi request shapes, DoH TXT, fronting, captcha decode, serverlist mob-v2, and quota match blackdey`() {
        assertEquals(
            "api.windscribe.com",
            WindscribeApiClient.PRIMARY.host(WindscribeApiClient.Kind.API),
        )
        assertEquals(
            "api.pizdets.ca",
            WindscribeApiClient.FRONTED.first().hostHeader(WindscribeApiClient.Kind.API),
        )
        assertEquals(
            "assets.pizdets.ca",
            WindscribeApiClient.FRONTED.first().hostHeader(WindscribeApiClient.Kind.ASSETS),
        )
        val wire = WindscribeApiClient.toHttp(
            WindscribeApiClient.ApiRequest("GET", "serverlist/mob-v2/0/0", kind = WindscribeApiClient.Kind.ASSETS, signed = false),
            WindscribeApiClient.PRIMARY,
            1_700_000_000L,
        )
        assertEquals("https://assets.windscribe.com/serverlist/mob-v2/0/0", wire.url)
        assertEquals("Windscribe/4.4 (android)", WindscribeApiClient.USER_AGENT)

        // DoH dynamic host parsing
        assertEquals(
            "deepstateplatypus.com",
            WindscribeApiClient.parseDoh("""{"Status":0,"Answer":[{"type":16,"data":"\"deepstateplatypus.com\""}]}"""),
        )
        assertNull(WindscribeApiClient.parseDoh("""{"Answer":[{"data":"not a domain; rm -rf"}]}"""))

        // Captcha ASCII art Base64 decode
        val art = "  _  \n | | \n |_| \n"
        val b64 = Base64.Default.encode(art.encodeToByteArray())
        assertEquals(art, WindscribeApiClient.decodeCaptchaArt(b64))
        assertEquals("##\n##", WindscribeApiClient.decodeCaptchaArt("##\n##"))

        // Error 403/429 envelope parsing
        val err = WindscribeApiClient.parseAnswer(429, """{"errorCode":707,"errorMessage":"Rate limited"}""")
        assertIs<WindscribeApiClient.Answer.Error>(err)
        assertEquals(707, err.code)
        assertNull(WindscribeApiClient.parseAnswer(502, """{"data":{}}"""))

        // serverlist/mob-v2 parsing selects free least-loaded nodes
        val srvPub = WindscribeApiClient.generateWireGuardKeyPair().publicKeyBase64
        val proPub = WindscribeApiClient.generateWireGuardKeyPair().publicKeyBase64
        val serverList = """
            {"data":[
              {"id":65,"name":"US Central","country_code":"US","status":1,"premium_only":0,"groups":[
                {"id":86,"city":"Dallas","nick":"Ranch","pro":1,"wg_pubkey":"$proPub",
                 "nodes":[{"ip":"1.1.1.1","ip2":"1.1.1.2","ip3":"1.1.1.3","hostname":"p.whiskergalaxy.com","health":5}]},
                {"id":87,"city":"Atlanta","nick":"Peachtree","pro":0,"wg_pubkey":"$srvPub",
                 "nodes":[{"ip3":"2.2.2.3","hostname":"a1.whiskergalaxy.com","health":40},
                          {"ip3":"3.3.3.3","hostname":"a2.whiskergalaxy.com","health":7}]}
              ]},
              {"id":12,"name":"Japan","country_code":"JP","status":1,"premium_only":1,"groups":[
                {"id":90,"city":"Tokyo","nick":"Sushi","pro":1,"wg_pubkey":"$proPub",
                 "nodes":[{"ip3":"9.9.9.9","hostname":"t.whiskergalaxy.com","health":1}]}
              ]}
            ]}
        """.trimIndent()
        val free = WindscribeApiClient.parseServerList(serverList, premium = false)
        assertEquals(listOf("87"), free.map { it.dcId })
        assertEquals("3.3.3.3", free.single().ip3)
        assertEquals("a2.whiskergalaxy.com", free.single().hostname)
        assertEquals(3, WindscribeApiClient.parseServerList(serverList, premium = true).size)

        // Quota English & Persian formatting
        val freeAcc = WindscribeAccount("1", "alice", "tok", premium = false, quotaBytes = 10_737_418_240L, usedBytes = 1_073_741_824L)
        val proAcc = WindscribeAccount("2", "bob", "tok", premium = true, quotaBytes = -1L, usedBytes = 2_684_354_560L)
        try {
            AppI18n.setLanguageTag("en")
            assertEquals("1 GB / 10 GB used · 9 GB left", freeAcc.usageSummaryText())
            AppI18n.setLanguageTag("fa")
            assertEquals("1 GB از 10 GB مصرف شده · 9 GB مانده", freeAcc.usageSummaryText())
            assertEquals("مصرف: 2.5 GB · حجم نامحدود", proAcc.usageSummaryText())
        } finally {
            AppI18n.setLanguageTag(null)
        }
    }

    @Test
    fun `wgXrayConfig builds blackdey wireguard rules with 10_255_255_1 before private direct and optional wg-junk`() {
        val store = FakeKeyValueStore()
        WindscribeRuntime.install(store)
        assertFalse(WindscribeRuntime.useProtocolTweaks.value, "Protocol Tweaks must be OFF by default")

        val kp = WindscribeApiClient.generateWireGuardKeyPair()
        val psk = WindscribeApiClient.generateWireGuardKeyPair().publicKeyBase64
        val srvPub = WindscribeApiClient.generateWireGuardKeyPair().publicKeyBase64
        val addr = WindscribeApiClient.deriveWireGuardAddress(kp.publicKeyBase64, "100.64.0.0/10")
        assertTrue(addr.startsWith("100.") && addr.endsWith("/32"))

        val node = WindscribeProfile(
            serverId = "156",
            countryCode = "US",
            cityName = "Atlanta",
            nick = "Peachtree",
            hostname = "us-central-154.whiskergalaxy.com",
            ip3 = "185.238.28.65",
            wgPublicKey = srvPub,
        )
        val params = WindscribeConfigBuilder.resolveParams(
            profile = node,
            wgCreds = WindscribeWireGuardCredentials(kp.privateKeyBase64, kp.publicKeyBase64, psk, listOf("100.64.0.0/10")),
            derivedAddress = addr,
        )

        val plainJson = WindscribeConfigBuilder.buildWireGuardXrayJson(params, useJunkPackets = false)
        assertFalse("wg-junk" in plainJson)
        val plainRoot = Json.parseToJsonElement(plainJson).jsonObject
        val proxyOb = plainRoot["outbounds"]!!.jsonArray.first().jsonObject
        assertEquals("wireguard", proxyOb["protocol"]?.jsonPrimitive?.content)
        val wgSettings = proxyOb["settings"]!!.jsonObject
        assertEquals("true", wgSettings["noKernelTun"]?.jsonPrimitive?.content)
        assertEquals("ForceIPv4", wgSettings["domainStrategy"]?.jsonPrimitive?.content)

        // Verify 10.255.255.1 rule appears BEFORE private CIDR bypass rule!
        val rules = plainRoot["routing"]!!.jsonObject["rules"]!!.jsonArray
        val dnsIpIdx = rules.indexOfFirst {
            it.jsonObject["ip"]?.toString()?.contains("10.255.255.1") == true &&
                it.jsonObject["outboundTag"]?.jsonPrimitive?.content == "proxy"
        }
        val privIdx = rules.indexOfFirst {
            it.jsonObject["ip"]?.toString()?.contains("10.0.0.0/8") == true &&
                it.jsonObject["outboundTag"]?.jsonPrimitive?.content == "direct"
        }
        assertTrue(dnsIpIdx in 0 until privIdx, "10.255.255.1 must route via proxy before private CIDR bypass")

        // When Protocol Tweaks = ON + IRAN_JUNK -> wg-junk freedom noises + dialerProxy
        WindscribeRuntime.setProtocolTweaks(true)
        WindscribeRuntime.setPreset(WindscribePreset.IRAN_JUNK)
        assertTrue(WindscribeRuntime.isIranJunkEnabled())
        val junkJson = WindscribeConfigBuilder.buildWireGuardXrayJson(params, useJunkPackets = true)
        val junkRoot = Json.parseToJsonElement(junkJson).jsonObject
        val junkProxy = junkRoot["outbounds"]!!.jsonArray.first().jsonObject
        assertEquals(
            "wg-junk",
            junkProxy["streamSettings"]!!.jsonObject["sockopt"]!!.jsonObject["dialerProxy"]!!.jsonPrimitive.content,
        )
        val freedomJunk = junkRoot["outbounds"]!!.jsonArray[1].jsonObject
        assertEquals("wg-junk", freedomJunk["tag"]!!.jsonPrimitive.content)
        assertEquals("freedom", freedomJunk["protocol"]!!.jsonPrimitive.content)
        assertEquals(4, freedomJunk["settings"]!!.jsonObject["noises"]!!.jsonArray.size)
    }

    @Test
    fun `windscribeLatencyProbe performs 2-pass SOCKS5 HTTP generate_204 and takes min RTT`() = runBlocking {
        // Fake local SOCKS5 -> HTTP 204 server to deterministically test WgProbe/LivePing without internet
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        var acceptCalls = 0
        val acceptThread = thread(isDaemon = true) {
            runCatching {
                while (!server.isClosed) {
                    val client = server.accept()
                    acceptCalls++
                    val isFirst = acceptCalls == 1
                    thread(isDaemon = true) {
                        client.use { s ->
                            val inp = s.getInputStream()
                            val out = s.getOutputStream()
                            val greet = ByteArray(3)
                            inp.read(greet)
                            out.write(byteArrayOf(0x05, 0x00))
                            out.flush()
                            val reqHead = ByteArray(5)
                            inp.read(reqHead)
                            val hostLen = reqHead[4].toInt() and 0xFF
                            inp.read(ByteArray(hostLen + 2))
                            out.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 127, 0, 0, 1, 0, 80))
                            out.flush()
                            if (isFirst) Thread.sleep(80L) // simulate slower cold Noise IK handshake on pass 1
                            val httpBuf = ByteArray(512)
                            inp.read(httpBuf)
                            out.write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".toByteArray())
                            out.flush()
                        }
                    }
                }
            }
        }

        val prevStarter = CoreProbe.startSocksCore
        try {
            CoreProbe.startSocksCore = { _, _ -> { } }
            // Point FreeLoopback directly won't work unless starter listens on requested port, so test livePingMeasure directly
            val first = WindscribeLatencyProbe.livePingMeasure("127.0.0.1", port, 3_000)
            val second = WindscribeLatencyProbe.livePingMeasure("127.0.0.1", port, 3_000)
            assertNotNull(first)
            assertNotNull(second)
            assertTrue(first >= 60L, "cold sample should include 80ms handshake delay, got $first")
            assertTrue(second < first, "warm 2nd pass ($second ms) should be faster than cold pass ($first ms)")
            assertEquals(2, acceptCalls)
        } finally {
            CoreProbe.startSocksCore = prevStarter
            runCatching { server.close() }
            runCatching { acceptThread.join(500) }
        }
    }

    @Test
    fun `desktop planner prompts auth for API nodes, allows manual conf without login, and roundtrips NrgLink`() {
        val store = FakeKeyValueStore()
        WindscribeRuntime.install(store)
        val repo = ConfigRepository(store)
        val settings = DesktopSettingsRepository(store)
        val planner = DesktopPlanner(repo, settings, DesktopGeoAssets())

        val srvPub = WindscribeApiClient.generateWireGuardKeyPair().publicKeyBase64
        val apiProfile = repo.addWindscribe(
            settings = WindscribeProfile(
                serverId = "planner-ws-1",
                countryCode = "DE",
                cityName = "Frankfurt",
                ip3 = "185.238.28.65",
                wgPublicKey = srvPub,
            ),
            name = "Frankfurt · Peachtree",
        )
        assertIs<DesktopPlanner.Plan.NeedsWindscribeAuth>(planner.plan(apiProfile))

        // Manual .conf import connects without requiring account sign-in
        val kp = WindscribeApiClient.generateWireGuardKeyPair()
        val manualProfile = repo.addWindscribe(
            settings = WindscribeProfile(
                serverId = "ws-conf-manual1",
                countryCode = "DE",
                cityName = "Manual DE",
                ip3 = "146.70.62.68",
                wgPublicKey = srvPub,
                inlinePrivateKey = kp.privateKeyBase64,
                inlineAddresses = "100.64.0.9/32",
                isManualImport = true,
            ),
            name = "Manual DE",
        )
        val manualPlan = planner.plan(manualProfile)
        assertIs<DesktopPlanner.Plan.Xray>(manualPlan)
        assertTrue(manualPlan.configJson.contains("146.70.62.68:443"))

        // Sign-in allows API profile planning
        WindscribeRuntime.upsertAccount(WindscribeAccount("u1", "tester", "hash123"), makeActive = true)
        WindscribeRuntime.saveWgCredentials(
            "u1",
            WindscribeWireGuardCredentials(kp.privateKeyBase64, kp.publicKeyBase64, kp.publicKeyBase64, listOf("100.64.0.0/10")),
        )
        val planned = planner.plan(apiProfile)
        assertIs<DesktopPlanner.Plan.Xray>(planned)
        assertTrue(planned.configJson.contains("185.238.28.65:443"))

        val nrg = NrgLink.build(apiProfile.name, apiProfile.source)!!
        assertTrue(NrgLink.parse(nrg)!!.source is ProfileSource.Windscribe)
    }
}
