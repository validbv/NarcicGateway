package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.data.net.PingService
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopGeoAssets
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopKeyValueStore
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopPlanner
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopSettingsRepository
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.NrgLink
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers
import dev.valid7996.narcicgeteway.domain.config.UrnetworkLocation
import dev.valid7996.narcicgeteway.domain.config.UrnetworkProfile
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.desktop.engines.DesktopUrnetworkActions
import dev.valid7996.narcicgeteway.desktop.engines.UrnetworkDriver
import dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class UrnetworkIntegrationTest {

    private fun tempRepo(): ConfigRepository {
        val tmp = Files.createTempDirectory("urnw-repo-test").toFile().apply { deleteOnExit() }
        return ConfigRepository(DesktopKeyValueStore(tmp.resolve("store.json")))
    }

    @Test
    fun `ensureBuiltInUrnetworkServers seeds ready country list idempotently`() {
        val repo = tempRepo()
        val inserted = repo.ensureBuiltInUrnetworkServers()
        val expectedCount = UrnetworkBuiltInServers.CURATED.size + 1
        assertEquals(expectedCount, inserted)

        val sub = repo.subscriptions.value.firstOrNull { it.id == UrnetworkBuiltInServers.SUBSCRIPTION_ID }
        assertNotNull(sub)
        assertEquals("URnetwork", sub.name)
        assertEquals(expectedCount, sub.serverCount)
        assertEquals(UrnetworkBuiltInServers.REMOTE_LOCATIONS_URL, sub.url)

        val profiles = repo.profiles.value
        assertEquals(expectedCount, profiles.size)
        assertEquals(UrnetworkBuiltInServers.BEST_PROFILE_ID, profiles.first().id)
        assertTrue(profiles.all { it.isUrnetwork && !it.isLocked && it.engineLabel == "URnetwork" })
        assertTrue(profiles.any { it.countryCode == "de" && it.urNetworkSettings()?.locationJson?.contains("country") == true })

        val secondPass = repo.ensureBuiltInUrnetworkServers()
        assertEquals(0, secondPass)
        assertEquals(expectedCount, repo.profiles.value.size)
    }

    @Test
    fun `parseLocationsJson filters non-countries and zero-provider locations`() {
        val sample = """
            {
              "locations": [
                {"location_id": "reg-eu", "location_type": "region", "country_code": "eu", "name": "Europe", "provider_count": 500},
                {"location_id": "empty-cc", "location_type": "country", "country_code": "xx", "name": "Empty", "provider_count": 0},
                {"location_id": "id-de", "location_type": "country", "country_code": "DE", "name": "Germany", "provider_count": 759},
                {"location_id": "id-de", "location_type": "country", "country_code": "DE", "name": "Germany Dup", "provider_count": 10},
                {"location_id": "id-us", "location_type": "country", "country_code": "US", "name": "United States", "provider_count": 19900}
              ]
            }
        """.trimIndent()

        val parsed = UrnetworkBuiltInServers.parseLocationsJson(sample)
        assertEquals(2, parsed.size)
        assertEquals("id-us", parsed[0].id)
        assertEquals("us", parsed[0].code)
        assertEquals(19900, parsed[0].providers)
        assertEquals("id-de", parsed[1].id)
        assertEquals("de", parsed[1].code)
    }

    @Test
    fun `syncUrnetworkServers preserves history and refreshes via subscription`() = runBlocking {
        val repo = tempRepo()
        repo.ensureBuiltInUrnetworkServers()

        val deLoc = UrnetworkBuiltInServers.CURATED.first { it.code == "de" }
        val deId = UrnetworkBuiltInServers.profileIdFor(deLoc.id)
        repo.setPing(deId, 145)
        repo.addUsage(deId, downDelta = 2048L, upDelta = 512L, persist = false)
        repo.setActive(deId)

        val previousHook = PingService.urnetworkLocations
        try {
            PingService.urnetworkLocations = {
                listOf(
                    deLoc.copy(providers = 999),
                    UrnetworkLocation("custom-nl", "nl", "Netherlands", 120),
                )
            }
            val result = repo.updateSubscription(ConfigRepository.DEFAULT_SUB_URNW)
            assertTrue(result.isSuccess)
            assertEquals(3, result.getOrThrow())

            val deAfter = repo.profile(deId)
            assertNotNull(deAfter)
            assertEquals(145, deAfter.lastPingMs)
            assertEquals(2048L, deAfter.bytesDown)
            assertEquals(512L, deAfter.bytesUp)
            assertTrue(repo.profile(UrnetworkBuiltInServers.BEST_PROFILE_ID) != null)
            assertTrue(repo.profile(UrnetworkBuiltInServers.profileIdFor("custom-nl")) != null)
            assertFalse(repo.profiles.value.any { it.id == UrnetworkBuiltInServers.profileIdFor(UrnetworkBuiltInServers.CURATED.first().id) })
        } finally {
            PingService.urnetworkLocations = previousHook
        }
    }

    @Test
    fun `shouldPrecheck skips raw TCP probe on urnetwork profiles and nrg link round trips`() {
        val loc = UrnetworkProfile(
            countryCode = "de",
            countryName = "Germany",
            locationJson = UrnetworkProfile.locationJsonFor("id-de", "de", "Germany"),
            blockerEnabled = true,
        )
        val profile = VpnProfile.fromUrnetwork(
            settings = loc,
            id = "urnetwork-id-de",
            addedAt = 1L,
            name = "Germany · URnetwork",
            subscriptionId = UrnetworkBuiltInServers.SUBSCRIPTION_ID,
            countryCode = "de",
        )
        assertFalse(PingService.shouldPrecheck(profile))

        val encoded = NrgLink.build(profile.name, ProfileSource.Urnetwork(loc))
        assertNotNull(encoded)
        val decoded = NrgLink.parse(encoded)
        assertNotNull(decoded)
        assertEquals(loc, (decoded.source as ProfileSource.Urnetwork).settings)
        assertTrue(LocalPorts.isInternal(LocalPorts.URNWORK_SOCKS))
    }

    private fun urnetworkProfile() = VpnProfile.fromUrnetwork(
        settings = UrnetworkProfile(),
        id = UrnetworkBuiltInServers.BEST_PROFILE_ID,
        addedAt = 0L,
        name = "URnetwork · خودکار",
    )

    private fun plannerWith(available: Boolean, hasAccount: Boolean): DesktopPlanner {
        val tmp = Files.createTempDirectory("planner-urnw-test").toFile().apply { deleteOnExit() }
        val store = DesktopKeyValueStore(tmp.resolve("store.json"))
        return DesktopPlanner(
            ConfigRepository(store),
            DesktopSettingsRepository(store),
            DesktopGeoAssets(tmp.resolve("geo")),
            urnetworkAvailable = { available },
            urnetworkHasAccount = { hasAccount },
        )
    }

    @Test
    fun `desktop planner plans urnetwork on desktop when core and account exist`() {
        val plan = plannerWith(available = true, hasAccount = true).plan(urnetworkProfile())
        assertTrue(plan is DesktopPlanner.Plan.Urnetwork)
        assertEquals(UrnetworkProfile(), (plan as DesktopPlanner.Plan.Urnetwork).profile)
    }

    @Test
    fun `desktop planner asks for instant account when none exists`() {
        val plan = plannerWith(available = true, hasAccount = false).plan(urnetworkProfile())
        assertTrue(plan is DesktopPlanner.Plan.NeedsUrnetworkAuth)
        assertEquals(
            UrnetworkBuiltInServers.BEST_PROFILE_ID,
            (plan as DesktopPlanner.Plan.NeedsUrnetworkAuth).profileId,
        )
    }

    @Test
    fun `desktop planner fails clearly when urnetwork core is missing`() {
        val plan = plannerWith(available = false, hasAccount = true).plan(urnetworkProfile())
        assertTrue(plan is DesktopPlanner.Plan.Failure)
        val message = (plan as DesktopPlanner.Plan.Failure).message
        assertFalse(message.contains("Android only"))
        assertTrue(message.contains("URnetwork"))
    }

    @Test
    fun `core args are socks only with no tun socket and no provide switch`() {
        val args = UrnetworkDriver.buildRunArgs(
            binaryPath = "/cores/urnetwork",
            stateDir = "/data/urnetwork/vpn",
            accountPath = "/data/urnetwork/account/jwt",
            socksPort = 10930,
            dnsList = "8.8.8.8,1.1.1.1",
            desc = "NarcicGetway · Linux",
            locationJson = "",
            blocker = false,
        )
        assertTrue(args.containsAll(listOf("-socks", "127.0.0.1:10930", "-control")))
        assertFalse(args.any { it.contains("tun", ignoreCase = true) })
        assertFalse(args.any { it.contains("provide", ignoreCase = true) })
        assertFalse(args.contains("-blocker"))
        assertFalse(args.contains("-location"))

        val located = UrnetworkDriver.buildRunArgs(
            binaryPath = "urnetwork.exe",
            stateDir = "state",
            accountPath = "jwt",
            socksPort = 24000,
            dnsList = "1.1.1.1",
            desc = "NarcicGetway · Windows",
            locationJson = UrnetworkProfile.locationJsonFor("id-de", "de", "Germany"),
            blocker = true,
        )
        assertTrue(located.contains("-blocker"))
        assertTrue(located.contains("-location"))
        assertTrue(located.any { it.contains("id-de") })
    }

    @Test
    fun `desktop dns parsing and tun filtering drop private resolvers`() {
        val resolv = UrnetworkDriver.parseResolvConf(
            """
            # comment
            nameserver 192.168.1.1
            nameserver 8.8.8.8
            search home.lan
            nameserver fe80::1%wlan0
            """.trimIndent(),
        )
        assertEquals(listOf("192.168.1.1", "8.8.8.8", "fe80::1"), resolv)
        // Under TUN the router/link-local resolvers are unreachable: public only.
        assertEquals(listOf("8.8.8.8"), UrnetworkDriver.filterResolvers(resolv, tunMode = true))
        // Proxy modes keep the system resolvers as they are.
        assertEquals(resolv, UrnetworkDriver.filterResolvers(resolv, tunMode = false))
        // Nothing usable under TUN falls back to public resolvers, never empty.
        assertEquals(
            listOf("8.8.8.8", "1.1.1.1"),
            UrnetworkDriver.filterResolvers(listOf("127.0.0.53", "10.0.0.1"), tunMode = true),
        )

        val ipconfig = UrnetworkDriver.parseIpconfigDns(
            """
               DNS Servers . . . . . . . . . . . : 192.168.1.1
                                                   1.1.1.1
               NetBIOS over Tcpip. . . . . . . . : Enabled
               DNS Servers . . . . . . . . . . . : 8.8.4.4
            """.trimIndent(),
        )
        assertEquals(listOf("192.168.1.1", "1.1.1.1", "8.8.4.4"), ipconfig)
    }

    @Test
    fun `usage parse matches android reading of balance answer`() {
        val now = DesktopUrnetworkActions.parseServerTime("2026-12-24T12:00:00Z")!!
        val json = Json.parseToJsonElement(
            """
            {
              "start_balance_byte_count": 32212254720,
              "balance_byte_count": 30000000000,
              "open_transfer_byte_count": 100000000,
              "active_transfer_balances": {"values": [
                {"start_time": "2026-12-24T00:00:00Z", "end_time": "2026-12-25T01:00:00Z", "paid": false}
              ]}
            }
            """.trimIndent(),
        ).jsonObject
        val usage = DesktopUrnetworkActions.parseUsage(json, now)
        assertEquals(32212254720L, usage.total)
        assertEquals(30000000000L, usage.remaining)
        assertEquals(32212254720L - 30000000000L - 100000000L, usage.used)
        assertFalse(usage.pro)
        assertEquals(DesktopUrnetworkActions.parseServerTime("2026-12-25T01:00:00Z"), usage.resetAt)
        assertEquals(DesktopUrnetworkActions.parseServerTime("2026-12-25T00:00:00Z"), usage.refreshAt)
    }

    @Test
    fun `concurrent device warning and limit errors name the other device`() {
        assertTrue(UrnetworkDriver.CONCURRENT_WARNING.isNotBlank())
        val limit = UrnetworkDriver.readable("client_limit exceeded")
        assertTrue(limit.isNotBlank())
        assertFalse(limit.contains("client_limit"))
    }

    @Test
    fun `driver lifecycle with stub core establishes socks then cleans up fully`() {
        // A stub core speaking the [ur] contract plus a fake SOCKS5 server that
        // answers the data-path probe itself: proves start/stop/cleanup without
        // a live URnetwork account or network (CI has neither).
        if (dev.valid7996.narcicgeteway.desktop.sys.HostOs.current ==
            dev.valid7996.narcicgeteway.desktop.sys.HostOs.WINDOWS
        ) {
            return
        }
        val python = listOf("/usr/bin/python3", "/usr/local/bin/python3")
            .firstOrNull { java.io.File(it).canExecute() } ?: return
        val tmp = Files.createTempDirectory("urnw-driver-test").toFile().apply { deleteOnExit() }
        // Not "urnetwork": the stub launcher below is tmp/urnetwork, and a
        // data directory with the same name makes writeText fail with
        // FileNotFoundException (Is a directory) on Linux/macOS.
        val dataDir = tmp.resolve("urnetwork-data").apply { mkdirs() }
        dataDir.resolve("account").mkdirs()
        dataDir.resolve("account/jwt").writeText("stub-token")
        val pidFile = tmp.resolve("stub.pid")
        val stub = tmp.resolve("urnetwork-stub.py")
        stub.writeText(
            """
            import os, socket, sys, threading
            args = sys.argv[1:]
            port = int(args[args.index("-socks") + 1].rsplit(":", 1)[1])
            open(r"${'$'}PIDFILE", "w").write(str(os.getpid()))
            srv = socket.socket()
            srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            srv.bind(("127.0.0.1", port))
            srv.listen(8)
            print("[ur] listening 127.0.0.1:%d" % port, flush=True)
            print('[ur] ev {"t":"stage","s":"connect","location":{"best":true}}', flush=True)
            print('[ur] ev {"t":"window","added":1,"target":4,"eval":0,"evalFailed":0,"stall":""}', flush=True)
            print('[ur] ev {"t":"providers","n":1,"countries":[{"cc":"de","n":1}]}', flush=True)
            def handle(c):
                try:
                    c.recv(3)
                    c.sendall(bytes([5, 0]))
                    head = c.recv(4)
                    atyp = head[3]
                    if atyp == 1:
                        c.recv(6)
                    elif atyp == 3:
                        n = c.recv(1)[0]
                        c.recv(n + 2)
                    elif atyp == 4:
                        c.recv(18)
                    c.sendall(bytes([5, 0, 0, 1, 127, 0, 0, 1, 0, 80]))
                    c.recv(4096)
                    c.sendall(b"HTTP/1.1 204 No Content\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                except Exception:
                    pass
                finally:
                    c.close()
            def accept_loop():
                while True:
                    try:
                        c, _ = srv.accept()
                    except Exception:
                        return
                    threading.Thread(target=handle, args=(c,), daemon=True).start()
            threading.Thread(target=accept_loop, daemon=True).start()
            for line in sys.stdin:
                if line.strip() == "quit":
                    break
            """.trimIndent().replace("${'$'}PIDFILE", pidFile.absolutePath),
        )
        val launcher = tmp.resolve("urnetwork").apply {
            writeText("#!/bin/sh\nexec $python \"${'$'}0.py\" \"\$@\"\n")
            setExecutable(true)
        }
        // The launcher execs the python stub beside it.
        stub.renameTo(tmp.resolve("urnetwork.py"))

        val driver = UrnetworkDriver(
            store = null,
            dataDirOverride = dataDir,
            binaryOverride = launcher,
        )
        val result = driver.start(UrnetworkProfile(), preferredSocksPort = 0, tunMode = true)
        assertTrue(result.isSuccess, "stub start failed: ${result.exceptionOrNull()?.message}")
        val socksPort = result.getOrThrow()
        assertTrue(driver.isAlive())
        assertEquals(UrnetworkRuntime.Phase.CONNECTED, UrnetworkRuntime.live.value.phase)

        driver.stop()
        assertFalse(driver.isAlive())
        assertEquals(UrnetworkRuntime.Phase.IDLE, UrnetworkRuntime.live.value.phase)
        val pid = pidFile.readText().trim().toLong()
        val deadline = System.currentTimeMillis() + 3_000
        var alive = true
        while (System.currentTimeMillis() < deadline) {
            alive = ProcessHandle.of(pid).map { it.isAlive }.orElse(false)
            if (!alive) break
            Thread.sleep(100)
        }
        assertFalse(alive, "stub core process $pid still alive after stop()")
        val portOpen = runCatching {
            java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", socksPort), 300) }
            true
        }.getOrDefault(false)
        assertFalse(portOpen, "SOCKS port $socksPort still open after stop()")
    }

    @Test
    fun `urnetwork runtime tracks live phase and error cleanly`() {
        UrnetworkRuntime.beginSession()
        assertEquals(UrnetworkRuntime.Phase.STARTING, UrnetworkRuntime.live.value.phase)
        UrnetworkRuntime.updateLive { it.copy(phase = UrnetworkRuntime.Phase.FINDING, added = 2, target = 4) }
        assertEquals(2, UrnetworkRuntime.live.value.added)
        UrnetworkRuntime.endSession("failed")
        assertEquals(UrnetworkRuntime.Phase.FAILED, UrnetworkRuntime.live.value.phase)
        assertEquals("failed", UrnetworkRuntime.live.value.error)
        UrnetworkRuntime.endSession()
        assertEquals(UrnetworkRuntime.Phase.IDLE, UrnetworkRuntime.live.value.phase)
    }
}
