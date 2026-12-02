package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopGeoAssets
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopKeyValueStore
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopPlanner
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopSettingsRepository
import dev.valid7996.narcicgeteway.domain.config.ProfileCountry
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.tunnelbear.OpenVpnSplitRelay
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearConfig
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearRuntime
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearSessionHelper
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TunnelBearIntegrationTest {

    private fun tempStore(prefix: String = "tb-test"): Pair<ConfigRepository, DesktopKeyValueStore> {
        val tmp = Files.createTempDirectory(prefix).toFile().apply { deleteOnExit() }
        val store = DesktopKeyValueStore(tmp.resolve("store.json"))
        TunnelBearRuntime.install(store)
        return ConfigRepository(store) to store
    }

    @Test
    fun `ensureBuiltInTunnelBearServers seeds 47 sing-box OpenVPN profiles idempotently`() {
        val (repo, _) = tempStore("tb-seed")
        val inserted = repo.ensureBuiltInTunnelBearServers()
        assertEquals(47, inserted)

        val sub = repo.subscriptions.value.firstOrNull { it.id == TunnelBearBuiltInServers.SUBSCRIPTION_ID }
        assertNotNull(sub)
        assertEquals("TunnelBear", sub.name)
        assertEquals(47, sub.serverCount)

        val profiles = repo.profiles.value
        assertEquals(47, profiles.size)
        assertTrue(profiles.all { it.isOpenVpn && it.isTunnelBear })
        assertTrue(profiles.all { ConfigRepository.isDefaultSubscription(it.subscriptionId) })
        assertTrue(profiles.all { (ProfileCountry.of(it)?.length ?: 0) == 2 })

        val de = profiles.first { it.id == "tunnelbear-de" }
        assertEquals("DE", ProfileCountry.of(de))
        assertEquals("de.lazerpenguin.com", de.address)
        val raw = (de.source as ProfileSource.SingBox).json
        val ep = Json.parseToJsonElement(raw).jsonObject["endpoints"]!!.jsonArray.single().jsonObject
        assertEquals("openvpn-client", ep["type"]!!.jsonPrimitive.content)
        assertEquals("AES-256-CBC", ep["data_ciphers_fallback"]!!.jsonPrimitive.content)
        assertEquals("SHA256", ep["auth"]!!.jsonPrimitive.content)
        assertEquals("asym", ep["allow_compression"]!!.jsonPrimitive.content)
        assertEquals("true", ep["renegotiate_disabled"]!!.jsonPrimitive.content)
        assertTrue(ep["tls"]!!.jsonObject["certificate"]!!.jsonArray.isNotEmpty())

        repo.setPing(de.id, 77, "DE")
        assertEquals(0, repo.ensureBuiltInTunnelBearServers())
        val refreshedCount = runBlocking { repo.updateSubscription(TunnelBearBuiltInServers.SUBSCRIPTION_ID).getOrThrow() }
        assertEquals(47, refreshedCount)
        assertEquals(77, repo.profile(de.id)?.lastPingMs)
    }

    @Test
    fun `DesktopPlanner enforces auth dialog when no account saved and rewrites split TCP runtime config`() {
        val tmp = Files.createTempDirectory("tb-plan").toFile().apply { deleteOnExit() }
        val store = DesktopKeyValueStore(tmp.resolve("store.json"))
        TunnelBearRuntime.install(store)
        val repo = ConfigRepository(store)
        repo.ensureBuiltInTunnelBearServers()
        val de = repo.profile("tunnelbear-de")!!

        val settings = DesktopSettingsRepository(DesktopKeyValueStore(tmp.resolve("settings.json")))
        val planner = DesktopPlanner(repo, settings, DesktopGeoAssets(tmp.resolve("geo")))

        val needsAuth = planner.plan(de)
        assertTrue(needsAuth is DesktopPlanner.Plan.NeedsTunnelBearAuth)

        TunnelBearRuntime.saveAccount("user@example.com", "super-secret-pw")
        val plan = planner.plan(de)
        assertTrue(plan is DesktopPlanner.Plan.Xray)

        TunnelBearRuntime.setUseSplitTcp(true)
        val preparedTcp = TunnelBearSessionHelper.prepareSession((plan as DesktopPlanner.Plan.Xray).configJson)
        try {
            assertNotNull(preparedTcp.relay)
            assertTrue(preparedTcp.upstreamHosts.contains("de.lazerpenguin.com"))
            val info = TunnelBearConfig.inspectXrayConfig(
                preparedTcp.configJson.replace("127.0.0.1", "de.lazerpenguin.com"),
            )
            assertNotNull(info)
            val root = Json.parseToJsonElement(preparedTcp.configJson).jsonObject
            val ob = root["outbounds"]!!.jsonArray.first {
                it.jsonObject["protocol"]?.jsonPrimitive?.content == "singbox"
            }.jsonObject
            val ep = ob["settings"]!!.jsonObject["config"]!!.jsonObject["endpoints"]!!
                .jsonArray.single().jsonObject
            assertEquals("127.0.0.1", ep["server"]!!.jsonPrimitive.content)
            assertEquals(preparedTcp.relay!!.localPort.toString(), ep["server_port"]!!.jsonPrimitive.content)
            assertEquals("tcp", ep["network"]!!.jsonPrimitive.content)
            assertEquals("user@example.com", ep["username"]!!.jsonPrimitive.content)
            assertEquals("super-secret-pw", ep["password"]!!.jsonPrimitive.content)
            assertEquals("AES-256-CBC", ep["data_ciphers_fallback"]!!.jsonPrimitive.content)
            assertEquals("SHA256", ep["auth"]!!.jsonPrimitive.content)
            assertEquals("asym", ep["allow_compression"]!!.jsonPrimitive.content)
        } finally {
            preparedTcp.relay?.close()
        }

        TunnelBearRuntime.setUseSplitTcp(false)
        val preparedUdp = TunnelBearSessionHelper.prepareSession(plan.configJson)
        assertNull(preparedUdp.relay)
        val udpRoot = Json.parseToJsonElement(preparedUdp.configJson).jsonObject
        val udpEp = udpRoot["outbounds"]!!.jsonArray.first {
            it.jsonObject["protocol"]?.jsonPrimitive?.content == "singbox"
        }.jsonObject["settings"]!!.jsonObject["config"]!!.jsonObject["endpoints"]!!
            .jsonArray.single().jsonObject
        assertEquals("443", udpEp["server_port"]!!.jsonPrimitive.content)
        assertEquals("udp", udpEp["network"]!!.jsonPrimitive.content)
        assertEquals("user@example.com", udpEp["username"]!!.jsonPrimitive.content)
    }

    @Test
    fun `OpenVpnSplitRelay forwards reset packet intact and preserves byte stream across split segments`() {
        val upstreamServer = ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))
        val payloadAfterReset = ByteArray(1024) { ((it * 17 + 5) and 0xff).toByte() }
        val resetBody = ByteArray(14) { (0x30 + it).toByte() }
        val framedReset = byteArrayOf(0, resetBody.size.toByte()) + resetBody
        val expectedUp = framedReset + payloadAfterReset
        val receivedUp = ByteArrayOutputStream()
        val serverDone = CountDownLatch(1)

        val acceptThread = thread(isDaemon = true) {
            upstreamServer.accept().use { sock ->
                val inp = sock.getInputStream()
                val out = sock.getOutputStream()
                val buf = ByteArray(4096)
                while (receivedUp.size() < expectedUp.size) {
                    val n = inp.read(buf)
                    if (n < 0) break
                    receivedUp.write(buf, 0, n)
                }
                out.write(byteArrayOf(0x40, 0x01, 0x02, 0x03))
                out.flush()
                serverDone.countDown()
            }
        }

        val relay = OpenVpnSplitRelay(hosts = listOf("127.0.0.1"), port = upstreamServer.localPort)
        try {
            relay.start()
            Socket("127.0.0.1", relay.localPort).use { client ->
                client.soTimeout = 5_000
                client.getOutputStream().apply {
                    write(expectedUp)
                    flush()
                }
                assertTrue(serverDone.await(5, TimeUnit.SECONDS))
                val reply = ByteArray(4)
                var read = 0
                while (read < 4) {
                    val r = client.getInputStream().read(reply, read, 4 - read)
                    if (r < 0) break
                    read += r
                }
                assertContentEquals(byteArrayOf(0x40, 0x01, 0x02, 0x03), reply)
            }
            assertContentEquals(expectedUp, receivedUp.toByteArray())
        } finally {
            relay.close()
            upstreamServer.close()
            acceptThread.join(1_000)
        }
    }

    @Test
    fun `raw TunnelBear ovpn resolves CA cert, detects isTunnelBear, and supports account editing and restore`() {
        val (repo, _) = tempStore("tb-raw-ovpn")
        val rawTb = """
            client
            dev tun0
            proto udp
            remote jp.lazerpenguin.com 443
            ca openvpn-server-ca.crt
            auth-user-pass
            data-ciphers AES-256-CBC
            auth SHA256
            reneg-sec 0
        """.trimIndent()

        val added = repo.addOvpn(rawTb, name = "Japan TB").getOrThrow()
        assertTrue(added.isOpenVpn)
        assertTrue(added.isTunnelBear)
        assertEquals("jp", added.countryCode)
        assertEquals("TunnelBear · OpenVPN", added.transportLabel)

        val created = TunnelBearRuntime.saveAccount("first@example.com", "pw1")
        val edited = TunnelBearRuntime.saveAccount("updated@example.com", "pw2", editId = created.id)
        assertEquals(created.id, edited.id)
        assertEquals("updated@example.com", TunnelBearRuntime.activeAccount()?.username)
        assertEquals("pw2", TunnelBearRuntime.activeAccount()?.password)

        val synced = repo.syncBuiltInTunnelBearServers()
        assertEquals(47, synced)
        assertTrue(repo.profiles.value.any { it.id == "tunnelbear-de" })

        TunnelBearRuntime.openBrowserSignUp()
        assertTrue(TunnelBearRuntime.browserSignUpOpen.value)
        TunnelBearRuntime.closeBrowserSignUp()
        assertFalse(TunnelBearRuntime.browserSignUpOpen.value)
    }
}
