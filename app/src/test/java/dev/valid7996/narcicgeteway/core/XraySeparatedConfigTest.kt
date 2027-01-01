package dev.valid7996.narcicgeteway.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XraySeparatedConfigTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun ports(vararg values: Int): () -> Int {
        val iterator = values.iterator()
        return { iterator.next() }
    }

    private fun obj(text: String): JsonObject = json.parseToJsonElement(text).jsonObject
    private fun JsonObject.tag() = this["tag"]?.jsonPrimitive?.content
    private fun JsonObject.protocol() = this["protocol"]?.jsonPrimitive?.content
    private fun outbounds(root: JsonObject) = root["outbounds"]!!.jsonArray.map { it.jsonObject }

    @Test
    fun `raw PattNG options pass through and API stats are added`() {
        val config = """
            {
              "inbounds":[{"tag":"socks-in","listen":"127.0.0.1","port":10808,"protocol":"socks"}],
              "outbounds":[{
                "tag":"proxy","protocol":"vless","targetStrategy":"ForceIPv4",
                "settings":{"vnext":[{"address":"188.114.99.0","port":443,"users":[{"id":"u"}]}]},
                "streamSettings":{
                  "network":"tcp","security":"tls",
                  "tlsSettings":{
                    "serverName":"example.com","fingerprint":"unsafe",
                    "cipherSuites":"TLS_AES_128_GCM_SHA256",
                    "curvePreferences":["X25519MLKEM768","X25519"],
                    "enableSessionResumption":true
                  },
                  "sockopt":{"dialMode":"Decoy222.auto.chatgpt.com","tcpUserTimeout":12345},
                  "finalmask":{"tcp":[{"type":"merge","settings":{"delay":1}}]}
                },
                "browserDialerMode":"OkHttp",
                "futureCoreOption":{"kept":true}
              }],
              "dns":{"servers":["https://1.1.1.1/dns-query"]},
              "routing":{"rules":[]}
            }
        """.trimIndent()

        val prepared = XraySeparatedConfig.prepare(config, ports(19001, 19002))
        val root = obj(prepared.configJson)
        val outbound = outbounds(root).single()
        val stream = outbound["streamSettings"]!!.jsonObject
        val tls = stream["tlsSettings"]!!.jsonObject
        val sockopt = stream["sockopt"]!!.jsonObject

        assertEquals(19001, prepared.apiPort)
        assertEquals(19002, prepared.metricsPort)
        assertEquals(10808, prepared.socksPort)
        assertNull(prepared.singBox)
        assertEquals("ForceIPv4", outbound["targetStrategy"]!!.jsonPrimitive.content)
        assertEquals("OkHttp", outbound["browserDialerMode"]!!.jsonPrimitive.content)
        assertEquals("true", outbound["futureCoreOption"]!!.jsonObject["kept"]!!.jsonPrimitive.content)
        assertEquals("unsafe", tls["fingerprint"]!!.jsonPrimitive.content)
        assertEquals("TLS_AES_128_GCM_SHA256", tls["cipherSuites"]!!.jsonPrimitive.content)
        assertEquals(
            listOf("X25519MLKEM768", "X25519"),
            tls["curvePreferences"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals("true", tls["enableSessionResumption"]!!.jsonPrimitive.content)
        assertEquals("Decoy222.auto.chatgpt.com", sockopt["dialMode"]!!.jsonPrimitive.content)
        assertEquals("12345", sockopt["tcpUserTimeout"]!!.jsonPrimitive.content)
        assertNotNull(stream["finalmask"])
        assertEquals("127.0.0.1:19001", root["api"]!!.jsonObject["listen"]!!.jsonPrimitive.content)
        assertEquals("127.0.0.1:19002", root["metrics"]!!.jsonObject["listen"]!!.jsonPrimitive.content)
        assertTrue(
            root["api"]!!.jsonObject["services"]!!.jsonArray
                .any { it.jsonPrimitive.content == "StatsService" },
        )
        assertEquals(
            "true",
            root["policy"]!!.jsonObject["system"]!!.jsonObject["statsOutboundDownlink"]!!
                .jsonPrimitive.content,
        )
    }

    @Test
    fun `singbox outbound becomes SOCKS to bridge and dialerProxy becomes carrier detour`() {
        val config = """
            {
              "inbounds":[{"tag":"socks-in","listen":"127.0.0.1","port":10808,"protocol":"socks"}],
              "outbounds":[
                {
                  "tag":"proxy","protocol":"singbox",
                  "settings":{
                    "use":"DE","viaXray":true,
                    "config":{
                      "outbounds":[{"type":"tuic","tag":"DE","server":"de.example","server_port":443,"uuid":"u","password":"p"}],
                      "dns":{"servers":[{"tag":"dns-remote","type":"tcp","server":"8.8.8.8","detour":"DE"}],
                             "rules":[{"domain":["example.com"],"server":"dns-remote"}]},
                      "route":{"final":"DE","rules":[{"protocol":"dns","action":"hijack-dns"}]}
                    }
                  },
                  "streamSettings":{"sockopt":{"dialerProxy":"fragment","dialMode":"Decoy222.auto.example.com"}}
                },
                {"tag":"fragment","protocol":"freedom","settings":{"fragment":{"packets":"tlshello"}}}
              ],
              "routing":{"rules":[{"type":"field","outboundTag":"proxy","network":"tcp"}]}
            }
        """.trimIndent()

        val prepared = XraySeparatedConfig.prepare(config, ports(19101, 19102, 19103, 19104))
        val root = obj(prepared.configJson)
        val proxy = outbounds(root).single { it.tag() == "proxy" }
        assertEquals("socks", proxy.protocol())
        assertEquals(
            19101,
            proxy["settings"]!!.jsonObject["servers"]!!.jsonArray.single().jsonObject["port"]!!
                .jsonPrimitive.content.toInt(),
        )
        assertNull(proxy["streamSettings"])

        val carrierInbound = root["inbounds"]!!.jsonArray.map { it.jsonObject }
            .single { it.tag() == "narcic-singbox-carrier-proxy" }
        assertEquals(19102, carrierInbound["port"]!!.jsonPrimitive.content.toInt())
        val firstRule = root["routing"]!!.jsonObject["rules"]!!.jsonArray.first().jsonObject
        assertEquals("fragment", firstRule["outboundTag"]!!.jsonPrimitive.content)

        val bridge = obj(prepared.singBox!!.configJson)
        val bridgeOutbounds = bridge["outbounds"]!!.jsonArray.map { it.jsonObject }
        val leaf = bridgeOutbounds.single { it.tag() == "narcic-sb0-DE" }
        assertEquals("de.example", leaf["server"]!!.jsonPrimitive.content)
        assertEquals("narcic-sb0-xray-carrier", leaf["detour"]!!.jsonPrimitive.content)
        val carrier = bridgeOutbounds.single { it.tag() == "narcic-sb0-xray-carrier" }
        assertEquals(19102, carrier["server_port"]!!.jsonPrimitive.content.toInt())
        val dnsServer = bridge["dns"]!!.jsonObject["servers"]!!.jsonArray.single().jsonObject
        assertEquals("narcic-sb0-dns-remote", dnsServer.tag())
        assertEquals("narcic-sb0-DE", dnsServer["detour"]!!.jsonPrimitive.content)
        val dnsRule = bridge["dns"]!!.jsonObject["rules"]!!.jsonArray.single().jsonObject
        assertEquals("narcic-sb0-dns-remote", dnsRule["server"]!!.jsonPrimitive.content)
        val bridgeInbound = bridge["inbounds"]!!.jsonArray.single().jsonObject
        assertEquals(19101, bridgeInbound["listen_port"]!!.jsonPrimitive.content.toInt())
        val bridgeRule = bridge["route"]!!.jsonObject["rules"]!!.jsonArray.first().jsonObject
        assertEquals("narcic-sb0-DE", bridgeRule["outbound"]!!.jsonPrimitive.content)
    }

    @Test
    fun `multiple singbox outbounds merge with namespaced tags`() {
        fun singBox(tag: String, server: String) = """
            {"tag":"$tag","protocol":"singbox","settings":{"use":"proxy","viaXray":true,
              "config":{"outbounds":[
                {"type":"selector","tag":"proxy","outbounds":["A"],"default":"A"},
                {"type":"trojan","tag":"A","server":"$server","server_port":443,"password":"p"}
              ],"route":{"final":"proxy"}}}}
        """.trimIndent()
        val config = """
            {"inbounds":[{"tag":"socks-in","listen":"127.0.0.1","port":10808,"protocol":"socks"}],
             "outbounds":[${singBox("proxy@0", "a.example")},${singBox("proxy@1", "b.example")},
                          {"tag":"proxy","protocol":"autoselect","settings":{"outbounds":["proxy@0","proxy@1"]}}]}
        """.trimIndent()

        val prepared = XraySeparatedConfig.prepare(config, ports(19201, 19202, 19203, 19204))
        val root = obj(prepared.configJson)
        assertEquals(listOf("socks", "socks", "autoselect"), outbounds(root).map { it.protocol() })

        val bridge = obj(prepared.singBox!!.configJson)
        val tags = bridge["outbounds"]!!.jsonArray.map { it.jsonObject.tag() }
        assertTrue("narcic-sb0-proxy" in tags)
        assertTrue("narcic-sb1-proxy" in tags)
        val selectors = bridge["outbounds"]!!.jsonArray.map { it.jsonObject }
            .filter { it["type"]?.jsonPrimitive?.content == "selector" }
        assertEquals("narcic-sb0-A", selectors[0]["default"]!!.jsonPrimitive.content)
        assertEquals("narcic-sb1-A", selectors[1]["default"]!!.jsonPrimitive.content)
        assertEquals(2, bridge["inbounds"]!!.jsonArray.size)
    }

    @Test
    fun `probe config gets a SOCKS inbound`() {
        val prepared = XraySeparatedConfig.prepare(
            """{"outbounds":[{"tag":"proxy","protocol":"freedom"}]}""",
            ports(19301, 19303),
            ensureSocksPort = 19302,
        )
        assertEquals(19302, prepared.socksPort)
        val inbounds = obj(prepared.configJson)["inbounds"]!!.jsonArray.map { it.jsonObject }
        assertTrue(inbounds.any { it.protocol() == "socks" && it["port"]!!.jsonPrimitive.content == "19302" })
    }

    @Test
    fun `API stats JSON becomes traffic delta raw format`() {
        val raw = XraySeparatedConfig.statsRawFromApiJson(
            """
            {"stat":[
              {"name":"outbound>>>proxy>>>traffic>>>downlink","value":"1200"},
              {"name":"outbound>>>proxy>>>traffic>>>uplink","value":300},
              {"name":"inbound>>>socks-in>>>traffic>>>downlink","value":999}
            ]}
            """.trimIndent(),
        )
        assertEquals("proxy,downlink,1200;proxy,uplink,300", raw)
        assertEquals(1200L to 300L, XrayController.trafficDeltaOf(raw))
    }

    @Test
    fun `autoselect status is extracted from metrics vars`() {
        val status = XraySeparatedConfig.autoSelectStatusFromMetricsJson(
            """{"autoselect":[{"tag":"proxy","selected":"proxy@1","switches":2}],"stats":{}}""",
        )
        assertEquals(
            """[{"tag":"proxy","selected":"proxy@1","switches":2}]""",
            status,
        )
        assertNull(XraySeparatedConfig.autoSelectStatusFromMetricsJson("not json"))
    }
}

