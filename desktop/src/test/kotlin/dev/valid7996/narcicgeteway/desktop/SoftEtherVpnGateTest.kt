package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopGeoAssets
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopKeyValueStore
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopPlanner
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopSettingsRepository
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.softether.SoftEtherBuiltInServers
import dev.valid7996.narcicgeteway.domain.softether.SoftEtherProbe
import dev.valid7996.narcicgeteway.domain.softether.SoftEtherProbeResult
import dev.valid7996.narcicgeteway.domain.softether.SoftEtherProfile
import dev.valid7996.narcicgeteway.domain.softether.SoftEtherRuntime
import dev.valid7996.narcicgeteway.domain.softether.SoftEtherUri
import dev.valid7996.narcicgeteway.domain.softether.SoftEtherWire
import dev.valid7996.narcicgeteway.domain.softether.VpnGateCsvParser
import dev.valid7996.narcicgeteway.domain.softether.VpnGateListSource
import dev.valid7996.narcicgeteway.domain.softether.VpnGateRepository
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import dev.valid7996.narcicgeteway.ui.engines.BuiltInEngineKind
import dev.valid7996.narcicgeteway.ui.engines.engineKindForProfile
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.Base64
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SoftEtherVpnGateTest {
    private class MemKvStore : KeyValueStore {
        private val s = mutableMapOf<String, String>()
        private val i = mutableMapOf<String, Int>()
        private val b = mutableMapOf<String, Boolean>()
        override fun getString(key: String): String? = s[key]
        override fun putString(key: String, value: String?) {
            if (value == null) s.remove(key) else s[key] = value
        }
        override fun getInt(key: String, default: Int): Int = i[key] ?: default
        override fun putInt(key: String, value: Int) { i[key] = value }
        override fun getBoolean(key: String, default: Boolean): Boolean = b[key] ?: default
        override fun putBoolean(key: String, value: Boolean) { b[key] = value }
        override fun remove(key: String) { s.remove(key); i.remove(key); b.remove(key) }
    }

    @AfterTest
    fun resetState() {
        SoftEtherRuntime.setServersState(emptyList(), null, 0L, 0, null)
        SoftEtherRuntime.setPoolState(emptyMap(), emptySet(), emptySet())
        SoftEtherRuntime.setSweep(null)
        SoftEtherRuntime.setError(null)
        SoftEtherRuntime.publishCustomSourceUrl("")
        SoftEtherRuntime.publishUdpAccelerationSetting(false)
    }

    @Test
    fun `VpnGateCsvParser decodes valid rows extracts ovpn remote and skips invalid rows`() {
        val sampleOvpn = """
            client
            dev tun
            proto tcp
            remote 203.0.113.10 1443
            cipher AES-128-CBC
            auth SHA1
        """.trimIndent()
        val b64 = Base64.getEncoder().encodeToString(sampleOvpn.toByteArray(Charsets.UTF_8))
        val csv = """
            *vpn_servers
            #HostName,IP,Score,Ping,Speed,CountryLong,CountryShort,NumVpnSessions,Uptime,TotalUsers,TotalTraffic,LogType,Operator,Message,OpenVPN_ConfigData_Base64
            public-vpn-123,203.0.113.10,987654,18,50000000,Japan,JP,42,3600000,1200,999999,2weeks,SoftEther Corp,Hello,$b64
            broken-row,1.2.3.4,10
            missing-ovpn,1.2.3.5,10,12,1000,United States,US,1,10,1,1,2weeks,op,msg,
            *
        """.trimIndent()

        val parsed = VpnGateCsvParser.parse(csv)
        assertEquals(1, parsed.size)
        val server = parsed.first()
        assertEquals("public-vpn-123", server.hostName)
        assertEquals("203.0.113.10", server.ip)
        assertEquals(987654L, server.score)
        assertEquals(18, server.ping)
        assertEquals(50_000_000L, server.speedBps)
        assertEquals("Japan", server.countryLong)
        assertEquals("JP", server.countryShort)
        assertEquals(42, server.numSessions)
        assertTrue(server.isOfficialRelay)
        assertEquals("203.0.113.10", server.remoteHost)
        assertEquals(1443, server.remotePort)
        assertTrue(VpnGateCsvParser.decodeOvpn(server.configBase64).contains("remote 203.0.113.10 1443"))
    }

    @Test
    fun `SoftEtherUri parses and formats custom links with parameters and IPv6`() {
        val raw = "softether://alice:s3cr3t@198.51.100.77:992?hub=MYHUB&udp=1&cc=de#Frankfurt%20Relay"
        val (remark, profile) = requireNotNull(SoftEtherUri.parse(raw))
        assertEquals("Frankfurt Relay", remark)
        assertEquals("198.51.100.77", profile.dialHost())
        assertEquals(992, profile.effectivePort())
        assertEquals("MYHUB", profile.effectiveHub())
        assertEquals("alice", profile.effectiveUsername())
        assertEquals("s3cr3t", profile.effectivePassword())
        assertTrue(profile.udpAcceleration)
        assertEquals("DE", profile.countryCode)

        val formatted = SoftEtherUri.format(profile, remark)
        val (roundRemark, roundProfile) = requireNotNull(SoftEtherUri.parse(formatted))
        assertEquals("Frankfurt Relay", roundRemark)
        assertEquals(profile.dialHost(), roundProfile.dialHost())
        assertEquals(992, roundProfile.effectivePort())
        assertEquals("MYHUB", roundProfile.effectiveHub())
        assertEquals("alice", roundProfile.effectiveUsername())
        assertEquals("s3cr3t", roundProfile.effectivePassword())
        assertTrue(roundProfile.udpAcceleration)

        val ipv6Raw = "softether://[2001:db8::1]:5555?udp=true#IPv6Node"
        val (v6Remark, v6Profile) = requireNotNull(SoftEtherUri.parse(ipv6Raw))
        assertEquals("IPv6Node", v6Remark)
        assertEquals("2001:db8::1", v6Profile.dialHost())
        assertEquals(5555, v6Profile.effectivePort())
        assertTrue(v6Profile.udpAcceleration)
        assertNull(SoftEtherUri.parse("vless://something"))
    }

    @Test
    fun `SoftEtherWire PropertyPack roundtrips booleans ints bytes and ascii`() {
        val out = SoftEtherWire.PropertyPack()
        val randomBytes = ByteArray(20) { (it + 1).toByte() }
        val ipv4 = byteArrayOf(10, 0, 0, 2)
        out.booleanProperties[SoftEtherWire.SEP_USE_ENCRYPT] = true
        out.intProperties[SoftEtherWire.SEP_VERSION] = SoftEtherWire.COMPATIBLE_VERSION
        out.intProperties[SoftEtherWire.SEP_CLIENT_PORT] = 443
        out.addressProperties[SoftEtherWire.SEP_CLIENT_IP_ADDRESS] = ipv4
        out.bytesProperties[SoftEtherWire.SEP_RANDOM] = randomBytes
        out.asciiProperties[SoftEtherWire.SEP_METHOD] = "login"
        out.asciiProperties[SoftEtherWire.SEP_HUB_NAME] = "VPNGATE"

        val buf = ByteBuffer.allocate(out.length)
        out.write(buf)
        buf.flip()

        val decoded = SoftEtherWire.PropertyPack()
        decoded.read(buf)
        assertEquals(true, decoded.booleanProperties[SoftEtherWire.SEP_USE_ENCRYPT])
        assertEquals(SoftEtherWire.COMPATIBLE_VERSION, decoded.intProperties[SoftEtherWire.SEP_VERSION])
        assertEquals(443, decoded.intProperties[SoftEtherWire.SEP_CLIENT_PORT])
        assertTrue(ipv4.contentEquals(decoded.addressProperties[SoftEtherWire.SEP_CLIENT_IP_ADDRESS]))
        assertTrue(randomBytes.contentEquals(decoded.bytesProperties[SoftEtherWire.SEP_RANDOM]))
        assertEquals("login", decoded.asciiProperties[SoftEtherWire.SEP_METHOD])
        assertEquals("VPNGATE", decoded.asciiProperties[SoftEtherWire.SEP_HUB_NAME])
    }

    @Test
    fun `SoftEtherProbe classifies refused and non-SoftEther loopback targets accurately`() = runBlocking {
        // Reserve and close a loopback port to get a deterministic REFUSED result without probing public hosts.
        val closedPort = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        val refused = SoftEtherProbe.probe("127.0.0.1", closedPort)
        assertTrue(
            refused is SoftEtherProbeResult.Failed &&
                (refused.reason == SoftEtherProbeResult.Failure.REFUSED ||
                    refused.reason == SoftEtherProbeResult.Failure.UNREACHABLE),
            "expected REFUSED/UNREACHABLE for closed loopback port, got $refused",
        )

        // Plain socket accepting and closing immediately should be classified cleanly as non-SoftEther / TLS failure.
        val plainServer = ServerSocket(0, 4, InetAddress.getLoopbackAddress())
        val plainPort = plainServer.localPort
        val serverThread = thread(isDaemon = true) {
            repeat(6) {
                runCatching {
                    val c = plainServer.accept()
                    c.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\nnot-tls".toByteArray())
                    c.close()
                }
            }
        }
        try {
            val res = SoftEtherProbe.probe("127.0.0.1", plainPort)
            assertTrue(
                res is SoftEtherProbeResult.Failed &&
                    (res.reason == SoftEtherProbeResult.Failure.NOT_SOFTETHER ||
                        res.reason == SoftEtherProbeResult.Failure.TLS_BLOCKED ||
                        res.reason == SoftEtherProbeResult.Failure.UNREACHABLE),
                "expected failed classification for plain HTTP listener, got $res",
            )
        } finally {
            runCatching { plainServer.close() }
            serverThread.join(1_000)
        }
    }

    @Test
    fun `VpnGateRepository loads bundled CSV manages pool keep ban restore custom URL and syncs DesktopPlanner`() = runBlocking {
        val dir = Files.createTempDirectory("vpngate-repo-test").toFile().apply { deleteOnExit() }
        val store = MemKvStore()
        val configRepo = ConfigRepository(store)
        val repo = VpnGateRepository.install(
            VpnGateRepository(
                dataDir = dir,
                store = store,
                onMyListUpdated = { servers, fetchedAt ->
                    configRepo.syncSoftEtherServers(servers, fetchedAt)
                },
            ),
        )

        val offlineCount = repo.loadOfflineOnly().getOrThrow()
        assertEquals(100, offlineCount)
        assertEquals(VpnGateListSource.BUNDLED, SoftEtherRuntime.source.value)
        assertTrue(SoftEtherRuntime.pool.value.size >= 100)
        assertEquals(100, configRepo.profiles.value.count { it.subscriptionId == ConfigRepository.DEFAULT_SUB_SOFTETHER })

        // Verify custom source URL persistence
        repo.setCustomSourceUrl("https://mirror.example.org/iphone/")
        assertEquals("https://mirror.example.org/iphone/", repo.getCustomSourceUrl())
        SoftEtherRuntime.setCustomSourceUrl("https://mirror2.example.org/iphone/")
        assertEquals("https://mirror2.example.org/iphone/", repo.getCustomSourceUrl())

        // Keep, ban, and restore lifecycle
        val target = SoftEtherRuntime.servers.value.first()
        repo.keep(listOf(target.hostName))
        assertTrue(target.hostName in SoftEtherRuntime.kept.value)

        val bannedCount = repo.banAndPurge(listOf(target.hostName))
        assertEquals(1, bannedCount)
        assertTrue(target.hostName in SoftEtherRuntime.hidden.value)
        assertFalse(SoftEtherRuntime.currentMyList().any { it.hostName == target.hostName })

        repo.clearHidden()
        assertFalse(target.hostName in SoftEtherRuntime.hidden.value)
        assertTrue(SoftEtherRuntime.currentMyList().any { it.hostName == target.hostName })

        // Verify DesktopPlanner produces SingBox KIND_SOFTETHER for bundled server;
        // a bare softether:// link without ovpn goes to the native client on
        // Windows/Linux and is a clear failure only on macOS (no TAP adapter).
        val remaining = SoftEtherRuntime.servers.value.first()
        val ovpnText = SoftEtherRuntime.ovpnTextFor(remaining.hostName)
        assertNotNull(ovpnText)
        assertTrue(ovpnText.contains("remote "))

        val profile = configRepo.profiles.value.first { it.isSoftEther && it.softEtherSettings()?.hostName == remaining.hostName }
        assertEquals(BuiltInEngineKind.SoftEther, engineKindForProfile(profile))
        assertTrue(profile.isManagedTunnel)

        val planner = DesktopPlanner(
            configRepository = configRepo,
            settingsRepository = DesktopSettingsRepository(store),
            geoAssets = DesktopGeoAssets(dir.resolve("geo")),
        )
        val plan = planner.plan(profile)
        assertTrue(plan is DesktopPlanner.Plan.SingBox, "expected SingBox plan for VPN Gate profile, got $plan")
        assertEquals(VpnManager.KIND_SOFTETHER, (plan as DesktopPlanner.Plan.SingBox).kind)
        assertTrue(plan.configJson.contains("openvpn-client"))

        val bareLinkProfile = VpnProfile.fromSoftEther(
            settings = SoftEtherProfile(hostName = "198.51.100.99", ip = "198.51.100.99", sslPort = 443),
            id = "custom-se-1",
            addedAt = 1L,
        )
        val barePlan = planner.plan(bareLinkProfile)
        if (HostOs.current == HostOs.MACOS) {
            assertTrue(barePlan is DesktopPlanner.Plan.Failure, "expected Failure on macOS, got $barePlan")
        } else {
            assertTrue(
                barePlan is DesktopPlanner.Plan.SoftEtherNative,
                "expected SoftEtherNative plan for bare link, got $barePlan",
            )
            assertEquals("198.51.100.99", (barePlan as DesktopPlanner.Plan.SoftEtherNative).profile.hostName)
        }

        // Default subscription isolation must remain intact when ensureDefaultSubscriptions runs alongside SoftEther
        val isolatedStore = DesktopKeyValueStore(dir.resolve("isolated.json"))
        val isolatedRepo = ConfigRepository(isolatedStore)
        isolatedRepo.ensureBuiltInSoftEtherServers()
        isolatedRepo.ensureDefaultSubscriptions(autoFetch = false)
        assertTrue(isolatedRepo.subscriptions.value.any { it.id == ConfigRepository.DEFAULT_SUB_SOFTETHER })
        assertTrue(isolatedRepo.subscriptions.value.none { it.url.contains("nargesbv") || it.url.contains("Narcic_APK") })
    }
}
