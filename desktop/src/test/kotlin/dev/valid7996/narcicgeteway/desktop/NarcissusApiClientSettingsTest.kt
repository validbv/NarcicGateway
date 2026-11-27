package dev.valid7996.narcicgeteway.desktop

import com.sun.net.httpserver.HttpServer
import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusApiClient
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusCoreSettingsUpdate
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusHostedConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

class NarcissusApiClientSettingsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `applyLocationAndTransport and saveNetworkAndTransport preserve routing urls and dns`() {
        var currentConfig = buildJsonObject {
            put("version", 2)
            putJsonObject("proxy") {
                put("listen", "127.0.0.1:10920")
                put("country", "")
                put("server", "old.example")
                put("transport", "h2")
                put("ip_version", "auto")
            }
            putJsonObject("network") {
                put("api_relay", "")
                put("api_relay_enabled", false)
                put("shared_relay_enabled", true)
                put("api_relay_ech", "on")
                put("hello_split", "auto")
            }
            putJsonObject("dns") {
                put("servers", buildJsonArray { add(JsonPrimitive("https://1.1.1.1/dns-query")) })
                put("fallback_to_system", true)
            }
            putJsonObject("routing") {
                put("enabled", false)
                put("region", "ir")
                put("geosite_url", "https://raw.githubusercontent.com/Chocolate4U/Iran-v2ray-rules/release/geosite.dat")
                put("geoip_url", "https://raw.githubusercontent.com/Chocolate4U/Iran-v2ray-rules/release/geoip.dat")
                put("update_interval", "240h0m0s")
            }
            putJsonObject("dashboard") {
                put("enabled", true)
                put("listen", "127.0.0.1:10921")
            }
            putJsonObject("system_proxy") { put("mode", "clear") }
        }
        var lastLocation = ""

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/api/settings") { ex ->
                when (ex.requestMethod) {
                    "GET" -> {
                        val resp = """{"config":$currentConfig}""".toByteArray()
                        ex.sendResponseHeaders(200, resp.size.toLong())
                        ex.responseBody.use { it.write(resp) }
                    }
                    "PUT" -> {
                        val body = ex.requestBody.bufferedReader().readText()
                        val cfg = json.parseToJsonElement(body).jsonObject["config"]!!.jsonObject
                        val routing = cfg["routing"]?.jsonObject
                        val geosite = routing?.get("geosite_url")?.jsonPrimitive?.contentOrNull.orEmpty()
                        val geoip = routing?.get("geoip_url")?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (!geosite.startsWith("https://")) {
                            val err = """{"error":"routing.geosite_url must be an https URL"}""".toByteArray()
                            ex.sendResponseHeaders(400, err.size.toLong())
                            ex.responseBody.use { it.write(err) }
                            return@createContext
                        }
                        if (!geoip.startsWith("https://")) {
                            val err = """{"error":"routing.geoip_url must be an https URL"}""".toByteArray()
                            ex.sendResponseHeaders(400, err.size.toLong())
                            ex.responseBody.use { it.write(err) }
                            return@createContext
                        }
                        currentConfig = cfg
                        val ok = """{"saved":true}""".toByteArray()
                        ex.sendResponseHeaders(200, ok.size.toLong())
                        ex.responseBody.use { it.write(ok) }
                    }
                }
            }
            server.createContext("/api/location") { ex ->
                val body = ex.requestBody.bufferedReader().readText()
                lastLocation = json.parseToJsonElement(body).jsonObject["country"]!!.jsonPrimitive.content
                val ok = """{"ok":true}""".toByteArray()
                ex.sendResponseHeaders(200, ok.size.toLong())
                ex.responseBody.use { it.write(ok) }
            }
            server.start()

            val client = NarcissusApiClient({ "http://127.0.0.1:${server.address.port}" }, { "tok" })
            val profile = NarcissusProfile(
                countryCode = "DE",
                countryName = "Germany",
                transport = NarcissusProfile.TRANSPORT_H3,
                apiRelay = "https://relay.example/fxa",
                sharedRelayEnabled = false,
            )
            val applied = client.applyLocationAndTransport(profile)
            assertTrue("Expected success but got ${applied.exceptionOrNull()}", applied.isSuccess)
            assertEquals("DE", lastLocation)
            assertEquals("h3", currentConfig["proxy"]!!.jsonObject["transport"]!!.jsonPrimitive.content)
            assertEquals("DE", currentConfig["proxy"]!!.jsonObject["country"]!!.jsonPrimitive.content)
            assertEquals("https://raw.githubusercontent.com/Chocolate4U/Iran-v2ray-rules/release/geosite.dat", currentConfig["routing"]!!.jsonObject["geosite_url"]!!.jsonPrimitive.content)
            assertEquals("on", currentConfig["network"]!!.jsonObject["api_relay_ech"]!!.jsonPrimitive.content)

            val saved = client.saveNetworkAndTransport(
                apiRelay = "https://custom.example/relay",
                apiRelayEnabled = true,
                sharedRelayEnabled = true,
                transport = NarcissusProfile.TRANSPORT_H2,
            )
            assertTrue("Expected success but got ${saved.exceptionOrNull()}", saved.isSuccess)
            assertEquals("h2", currentConfig["proxy"]!!.jsonObject["transport"]!!.jsonPrimitive.content)
            assertEquals("https://custom.example/relay", currentConfig["network"]!!.jsonObject["api_relay"]!!.jsonPrimitive.content)
            assertTrue(currentConfig["dns"]!!.jsonObject["fallback_to_system"]!!.jsonPrimitive.content.toBoolean())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `hosted config builder preserves existing routing and dns fields`() {
        val existing = buildJsonObject {
            putJsonObject("routing") {
                put("enabled", true)
                put("geosite_url", "https://example.com/geosite.dat")
            }
            putJsonObject("dns") {
                put("fallback_to_system", true)
            }
        }
        val merged = NarcissusHostedConfig.buildConfigJson(existing, socksPort = 10920, apiPort = 10921)
        assertEquals("false", merged["routing"]!!.jsonObject["enabled"]!!.jsonPrimitive.content)
        assertEquals("https://example.com/geosite.dat", merged["routing"]!!.jsonObject["geosite_url"]!!.jsonPrimitive.content)
            assertEquals("true", merged["dns"]!!.jsonObject["fallback_to_system"]!!.jsonPrimitive.content)
    }

    @Test
    fun `saveCoreSettings persists all fields and default built-in profile preserves user global settings`() {
        var currentConfig = buildJsonObject {
            put("version", 2)
            putJsonObject("proxy") {
                put("listen", "127.0.0.1:10920")
                put("country", "")
                put("server", "")
                put("transport", "h2")
                put("ip_version", "auto")
            }
            putJsonObject("accounts") {
                put("switch_threshold_percent", 95.0)
            }
            putJsonObject("network") {
                put("api_relay", "")
                put("api_relay_enabled", false)
                put("shared_relay_enabled", true)
                put("api_relay_ech", "on")
                put("hello_split", "auto")
                put("upstream_proxy_enabled", false)
                put("upstream_proxy", "")
            }
        }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/api/settings") { ex ->
                when (ex.requestMethod) {
                    "GET" -> {
                        val resp = """{"config":$currentConfig}""".toByteArray()
                        ex.sendResponseHeaders(200, resp.size.toLong())
                        ex.responseBody.use { it.write(resp) }
                    }
                    "PUT" -> {
                        val body = ex.requestBody.bufferedReader().readText()
                        currentConfig = json.parseToJsonElement(body).jsonObject["config"]!!.jsonObject
                        val ok = """{"saved":true}""".toByteArray()
                        ex.sendResponseHeaders(200, ok.size.toLong())
                        ex.responseBody.use { it.write(ok) }
                    }
                }
            }
            server.createContext("/api/location") { ex ->
                val ok = """{"ok":true}""".toByteArray()
                ex.sendResponseHeaders(200, ok.size.toLong())
                ex.responseBody.use { it.write(ok) }
            }
            server.start()

            val client = NarcissusApiClient({ "http://127.0.0.1:${server.address.port}" }, { "tok" })
            val saved = client.saveCoreSettings(
                NarcissusCoreSettingsUpdate(
                    transport = NarcissusProfile.TRANSPORT_H3,
                    ipVersion = "ipv4",
                    sharedRelayEnabled = false,
                    apiRelay = "https://worker.example/fx",
                    apiRelayEnabled = true,
                    apiRelayEch = "require",
                    helloSplit = "sni",
                    upstreamProxyEnabled = true,
                    upstreamProxy = "socks5://127.0.0.1:1080",
                    switchThresholdPercent = 80.0,
                ),
            )
            assertTrue("Expected success but got ${saved.exceptionOrNull()}", saved.isSuccess)
            assertEquals("h3", currentConfig["proxy"]!!.jsonObject["transport"]!!.jsonPrimitive.content)
            assertEquals("ipv4", currentConfig["proxy"]!!.jsonObject["ip_version"]!!.jsonPrimitive.content)
            assertEquals("false", currentConfig["network"]!!.jsonObject["shared_relay_enabled"]!!.jsonPrimitive.content)
            assertEquals("require", currentConfig["network"]!!.jsonObject["api_relay_ech"]!!.jsonPrimitive.content)
            assertEquals("sni", currentConfig["network"]!!.jsonObject["hello_split"]!!.jsonPrimitive.content)
            assertEquals("socks5://127.0.0.1:1080", currentConfig["network"]!!.jsonObject["upstream_proxy"]!!.jsonPrimitive.content)

            // Connecting a built-in server with default values must keep user's global Firefox Settings.
            val builtInDefault = NarcissusProfile(countryCode = "DE", countryName = "Germany")
            assertTrue(client.applyLocationAndTransport(builtInDefault).isSuccess)
            assertEquals("DE", currentConfig["proxy"]!!.jsonObject["country"]!!.jsonPrimitive.content)
            assertEquals("h3", currentConfig["proxy"]!!.jsonObject["transport"]!!.jsonPrimitive.content)
            assertEquals("false", currentConfig["network"]!!.jsonObject["shared_relay_enabled"]!!.jsonPrimitive.content)

            val hosted = NarcissusHostedConfig.buildConfigJson(
                existing = currentConfig,
                socksPort = 10920,
                apiPort = 10921,
                profile = builtInDefault,
            )
            assertEquals("h3", hosted["proxy"]!!.jsonObject["transport"]!!.jsonPrimitive.content)
            assertEquals("false", hosted["network"]!!.jsonObject["shared_relay_enabled"]!!.jsonPrimitive.content)
        } finally {
            server.stop(0)
        }
    }
}
