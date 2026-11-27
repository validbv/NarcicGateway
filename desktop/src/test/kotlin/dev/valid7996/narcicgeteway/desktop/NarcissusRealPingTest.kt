package dev.valid7996.narcicgeteway.desktop

import com.sun.net.httpserver.HttpServer
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.net.PingService
import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusApiClient
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusConnectionTestResult
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusEngineState
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusHostedConfig
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusLocationsPingResponse
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusProxyView
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusStatusView
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class NarcissusRealPingTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun fxProfile(id: String, code: String, address: String = "p.m1.fastly-masque.net", port: Int = 2499): VpnProfile =
        VpnProfile.fromNarcissus(
            settings = NarcissusProfile(
                countryCode = code,
                serverHost = address,
                serverPort = port,
            ),
            id = id,
            addedAt = 1L,
            name = "Firefox · $id",
            countryCode = code.takeIf { it.length == 2 },
        )

    @Test
    fun `api client pingLocations parses reachable, errored, zero, and recommended entries`() {
        var capturedToken = ""
        var capturedCodes: List<String> = emptyList()
        var capturedFresh: Boolean? = null

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/api/locations/ping") { ex ->
                capturedToken = ex.requestHeaders.getFirst("X-Local-Token").orEmpty()
                val req = json.parseToJsonElement(ex.requestBody.bufferedReader().readText()).jsonObject
                capturedCodes = req["codes"]!!.jsonArray.map { it.jsonPrimitive.content }
                capturedFresh = req["fresh"]?.jsonPrimitive?.booleanOrNull

                val resp = """
                    {
                      "locations": [
                        {"code": "de", "name": "Germany", "ping_ms": 142, "error": ""},
                        {"code": "US", "name": "USA", "ping_ms": 0, "error": "dial tcp timeout"},
                        {"code": "NL", "name": "Netherlands", "recommended": true, "ping_ms": 88, "error": ""},
                        {"code": "FR", "name": "France", "ping_ms": 0, "error": ""}
                      ],
                      "pinged_at": "2026-11-27T10:15:00.123456789Z",
                      "target": "www.google.com:443"
                    }
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
            server.start()

            val client = NarcissusApiClient({ "http://127.0.0.1:${server.address.port}" }, { "ping-tok" })
            val result = client.pingLocations(listOf("de", "US", "DE", "rec"), fresh = true)
            assertTrue("Expected success but got ${result.exceptionOrNull()}", result.isSuccess)
            assertEquals("ping-tok", capturedToken)
            assertEquals(listOf("DE", "US", "REC"), capturedCodes)
            assertEquals(true, capturedFresh)

            val map = result.getOrThrow()
            assertEquals(142L, map["DE"])
            assertEquals(-1L, map["US"])
            assertEquals(88L, map["NL"])
            assertEquals(88L, map["REC"])
            assertEquals(-1L, map["FR"])
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `PingService never falls back to open TCP or TLS socket when narcissus tunnel fails`() {
        val prevHook = PingService.narcissusTunnelPing
        val openSocket = ServerSocket(0)
        try {
            val openPort = openSocket.localPort
            // Simulate unauthenticated or unreachable tunnel (empty map / error) while localhost TCP port is open.
            PingService.narcissusTunnelPing = { emptyMap() }
            val unreachableProfile = fxProfile("us", "US", address = "127.0.0.1", port = openPort)
            val delay = runBlocking { PingService.realDelay(unreachableProfile) }
            assertEquals(-1L, delay)
        } finally {
            PingService.narcissusTunnelPing = prevHook
            openSocket.close()
        }
    }

    @Test
    fun `PingService resolves single fastest, recommended, and country delays accurately`() {
        val prevHook = PingService.narcissusTunnelPing
        val recordedCalls = mutableListOf<List<String>>()
        try {
            PingService.narcissusTunnelPing = { codes ->
                recordedCalls += codes
                mapOf(
                    "DE" to 142L,
                    "US" to -1L,
                    "REC" to 88L,
                    "NL" to 64L,
                )
            }

            runBlocking {
                assertEquals(64L, PingService.realDelay(fxProfile("fastest", NarcissusProfile.CODE_FASTEST)))
                assertEquals(88L, PingService.realDelay(fxProfile("rec", NarcissusProfile.CODE_RECOMMENDED)))
                assertEquals(142L, PingService.realDelay(fxProfile("de", "de")))
                assertEquals(-1L, PingService.realDelay(fxProfile("us", "US")))
            }

            assertEquals(
                listOf(emptyList(), listOf("REC"), listOf("DE"), listOf("US")),
                recordedCalls,
            )
        } finally {
            PingService.narcissusTunnelPing = prevHook
        }
    }

    @Test
    fun `PingService measureAll batches Firefox profiles into a single tunnel ping call`() {
        val prevHook = PingService.narcissusTunnelPing
        try {
            val callCount = AtomicInteger(0)
            val queryLog = mutableListOf<List<String>>()
            PingService.narcissusTunnelPing = { codes ->
                callCount.incrementAndGet()
                queryLog += codes
                mapOf(
                    "REC" to 88L,
                    "DE" to 142L,
                    "US" to -1L,
                )
            }

            val withFastest = listOf(
                fxProfile("fastest", NarcissusProfile.CODE_FASTEST),
                fxProfile("rec", NarcissusProfile.CODE_RECOMMENDED),
                fxProfile("de", "DE"),
                fxProfile("us", "US"),
            )
            val out = ConcurrentHashMap<String, Int?>()
            runBlocking {
                PingService.measureAll(withFastest, useRealDelay = false) { id, ms, _ ->
                    out[id] = ms
                }
            }
            assertEquals(1, callCount.get())
            assertEquals(emptyList<String>(), queryLog.single())
            assertEquals(88, out["fastest"])
            assertEquals(88, out["rec"])
            assertEquals(142, out["de"])
            assertEquals(PingService.FAILED_PING, out["us"])

            // Without `fastest`, measureAll sends only distinct location codes in one call.
            callCount.set(0)
            queryLog.clear()
            out.clear()
            runBlocking {
                PingService.measureAll(listOf(fxProfile("de", "DE"), fxProfile("us", "US")), useRealDelay = true) { id, ms, _ ->
                    out[id] = ms
                }
            }
            assertEquals(1, callCount.get())
            assertEquals(listOf("DE", "US"), queryLog.single())
            assertEquals(142, out["de"])
            assertEquals(PingService.FAILED_PING, out["us"])
        } finally {
            PingService.narcissusTunnelPing = prevHook
        }
    }

    @Test
    fun `api client runConnectionTest parses full HTTPS test stages and exit info`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/api/test") { ex ->
                val resp = """
                    {
                      "ok": true,
                      "target": "https://www.google.com/generate_204",
                      "http_status": 204,
                      "tunnel_ms": 48,
                      "tls_ms": 72,
                      "response_ms": 65,
                      "first_byte_ms": 185,
                      "total_ms": 187,
                      "exit_ipv4": "198.51.100.42",
                      "exit_country": "DE",
                      "exit_city": "Frankfurt",
                      "exit_network": "Fastly"
                    }
                """.trimIndent().toByteArray()
                ex.sendResponseHeaders(200, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
            server.start()

            val client = NarcissusApiClient({ "http://127.0.0.1:${server.address.port}" }, { "tok" })
            val res = client.runConnectionTest().getOrThrow()
            assertTrue(res.ok)
            assertEquals(204, res.httpStatus)
            assertEquals(48L, res.tunnelMs)
            assertEquals(72L, res.tlsMs)
            assertEquals(65L, res.responseMs)
            assertEquals(185L, res.firstByteMs)
            assertEquals(65L, res.effectiveDelayMs)
            assertEquals("DE", res.exitCountry)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `locations ping response accepts pinged_at as RFC 3339 string and as number`() {
        val lenient = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val asString = lenient.decodeFromString(
            NarcissusLocationsPingResponse.serializer(),
            """{"locations":[{"code":"DE","ping_ms":90}],"pinged_at":"2026-11-27T10:15:00Z","target":"www.google.com:443"}""",
        )
        assertEquals(90L, asString.locations.single().pingMs)
        val asNumber = lenient.decodeFromString(
            NarcissusLocationsPingResponse.serializer(),
            """{"locations":[{"code":"DE","ping_ms":90}],"pinged_at":1700000000}""",
        )
        assertEquals(90L, asNumber.locations.single().pingMs)
    }

    @Test
    fun `PingService uses Narcissus active connection test and rejects failed tunnels`() {
        val prevTest = PingService.narcissusConnectionTest
        val prevKind = VpnManager.activeKind.value
        try {
            VpnManager.setActiveKind(VpnManager.KIND_NARCISSUS)
            PingService.narcissusConnectionTest = {
                NarcissusConnectionTestResult(
                    ok = true,
                    httpStatus = 204,
                    tunnelMs = 40,
                    tlsMs = 50,
                    responseMs = 60,
                    firstByteMs = 150,
                    totalMs = 155,
                )
            }
            val okDelay = runBlocking { PingService.realDelayOfActiveConnection() }
            assertEquals(60L, okDelay)

            PingService.narcissusConnectionTest = {
                NarcissusConnectionTestResult(
                    ok = false,
                    error = "TLS handshake timeout",
                    tunnelMs = 45,
                )
            }
            val failedOutcome = runBlocking { PingService.activeConnectionHealth() }
            assertEquals(-1L, failedOutcome.ms)
            assertEquals("TLS handshake timeout", failedOutcome.error)
        } finally {
            PingService.narcissusConnectionTest = prevTest
            VpnManager.setActiveKind(prevKind)
        }
    }

    @Test
    fun `NarcissusStatusView evaluateStartup waits for upstream instead of sleeping listener`() {
        val sleeping = NarcissusStatusView(
            state = NarcissusEngineState(phase = NarcissusEngineState.PHASE_RUNNING),
            proxy = NarcissusProxyView(sleepingSince = "2026-11-27T01:00:00Z"),
            connectPending = true,
        )
        assertEquals(NarcissusStatusView.StartupReadiness.Pending, sleeping.evaluateStartup(true))

        val ready = NarcissusStatusView(
            state = NarcissusEngineState(phase = NarcissusEngineState.PHASE_RUNNING),
            proxy = NarcissusProxyView(upstream = "muc139.m1.fastly-masque.net:2499", sleepingSince = null),
            connectPending = false,
        )
        assertEquals(NarcissusStatusView.StartupReadiness.Ready, ready.evaluateStartup(true))

        val failed = NarcissusStatusView(
            state = NarcissusEngineState(phase = NarcissusEngineState.PHASE_OFF),
            proxy = NarcissusProxyView(wakeError = "Guardian returned HTTP 451"),
            connectFailure = "blocked",
        )
        val res = failed.evaluateStartup(false)
        assertTrue(res is NarcissusStatusView.StartupReadiness.Failed)
        assertEquals("Guardian returned HTTP 451", (res as NarcissusStatusView.StartupReadiness.Failed).message)
    }

    @Test
    fun `HostedConfig builds valid initial server-list fallback cache excluding fastest`() {
        val cache = NarcissusHostedConfig.buildFallbackServerListCacheJson()
        assertEquals("2000-01-01T00:00:00Z", cache["saved_at"]?.jsonPrimitive?.content)
        val countries = cache["countries"]!!.jsonArray
        assertTrue(countries.size >= 20)
        val codes = countries.map { it.jsonObject["code"]!!.jsonPrimitive.content }
        assertTrue("REC" in codes)
        assertTrue("DE" in codes)
        assertTrue("FASTEST" !in codes)
    }
}
