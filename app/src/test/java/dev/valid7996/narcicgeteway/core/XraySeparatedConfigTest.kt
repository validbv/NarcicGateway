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

    private fun secrets(): () -> String {
        var next = 0
        return { "secret-${next++}" }
    }

    private fun obj(text: String): JsonObject = json.parseToJsonElement(text).jsonObject
    private fun JsonObject.tag() = this["tag"]?.jsonPrimitive?.content
    private fun JsonObject.protocol() = this["protocol"]?.jsonPrimitive?.content
    private fun outbounds(root: JsonObject) = root["outbounds"]!!.jsonArray.map { it.jsonObject }

    @Test
    fun `raw PattNG options pass through and no API or metrics listener is opened`() {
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

        val prepared = XraySeparatedConfig.prepare(config, ports(19001), newSecret = secrets())
        val root = obj(prepared.configJson)
        val outbound = outbounds(root).single()
        val stream = outbound["streamSettings"]!!.jsonObject
        val tls = stream["tlsSettings"]!!.jsonObject
        val sockopt = stream["sockopt"]!!.jsonObject

        assertEquals(19001, prepared.metricsSocksPort)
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
        // No API listener, and metrics is tag-only (no listen => no pprof
        // port); the only way in is the authenticated metrics SOCKS.
        assertNull(root["api"])
        assertEquals("narcic-metrics", root["metrics"]!!.jsonObject["tag"]!!.jsonPrimitive.content)
        assertNull(root["metrics"]!!.jsonObject["listen"])
        val metricsInbound = root["inbounds"]!!.jsonArray.map { it.jsonObject }
            .single { it.tag() == "narcic-metrics-in" }
        assertEquals(19001, metricsInbound["port"]!!.jsonPrimitive.content.toInt())
        val metricsSettings = metricsInbound["settings"]!!.jsonObject
        assertEquals("password", metricsSettings["auth"]!!.jsonPrimitive.content)
        val account = metricsSettings["accounts"]!!.jsonArray.single().jsonObject
        assertEquals(prepared.metricsUser, account["user"]!!.jsonPrimitive.content)
        assertEquals(prepared.metricsPass, account["pass"]!!.jsonPrimitive.content)
        val firstRule = root["routing"]!!.jsonObject["rules"]!!.jsonArray.first().jsonObject
        assertEquals("narcic-metrics", firstRule["outboundTag"]!!.jsonPrimitive.content)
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

        val prepared = XraySeparatedConfig.prepare(config, ports(19101, 19102, 19103), newSecret = secrets())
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
        val rules = root["routing"]!!.jsonObject["rules"]!!.jsonArray.map { it.jsonObject }
        assertEquals("narcic-metrics", rules[0]["outboundTag"]!!.jsonPrimitive.content)
        assertEquals("fragment", rules[1]["outboundTag"]!!.jsonPrimitive.content)
        // Bridge/carrier SOCKS hops carry matching per-session credentials.
        val bridgeServer = proxy["settings"]!!.jsonObject["servers"]!!.jsonArray.single().jsonObject
        val bridgeUser = bridgeServer["users"]!!.jsonArray.single().jsonObject
        assertEquals("password", carrierInbound["settings"]!!.jsonObject["auth"]!!.jsonPrimitive.content)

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
        val bridgeAccount = bridgeInbound["users"]!!.jsonArray.single().jsonObject
        assertEquals(bridgeUser["user"]!!.jsonPrimitive.content, bridgeAccount["username"]!!.jsonPrimitive.content)
        assertEquals(bridgeUser["pass"]!!.jsonPrimitive.content, bridgeAccount["password"]!!.jsonPrimitive.content)
        val carrierAccount = carrierInbound["settings"]!!.jsonObject["accounts"]!!
            .jsonArray.single().jsonObject
        assertEquals(carrierAccount["user"]!!.jsonPrimitive.content, carrier["username"]!!.jsonPrimitive.content)
        assertEquals(carrierAccount["pass"]!!.jsonPrimitive.content, carrier["password"]!!.jsonPrimitive.content)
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

        val prepared = XraySeparatedConfig.prepare(config, ports(19201, 19202, 19203), newSecret = secrets())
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
            ports(19301),
            ensureSocksPort = 19302,
            newSecret = secrets(),
        )
        assertEquals(19302, prepared.socksPort)
        val inbounds = obj(prepared.configJson)["inbounds"]!!.jsonArray.map { it.jsonObject }
        val probe = inbounds.single { it.protocol() == "socks" && it["port"]!!.jsonPrimitive.content == "19302" }
        val account = probe["settings"]!!.jsonObject["accounts"]!!.jsonArray.single().jsonObject
        assertEquals(prepared.socksUser, account["user"]!!.jsonPrimitive.content)
        assertEquals(prepared.socksPass, account["pass"]!!.jsonPrimitive.content)
    }

    @Test
    fun `metrics counters diff into traffic delta without a subprocess`() {
        val first = XraySeparatedConfig.outboundCountersFromMetricsJson(
            """{"stats":{"outbound":{"proxy":{"uplink":300,"downlink":1200}}}}""",
        )
        val second = XraySeparatedConfig.outboundCountersFromMetricsJson(
            """{"stats":{"outbound":{"proxy":{"uplink":450,"downlink":2000}}}}""",
        )
        val raw = XraySeparatedConfig.trafficDeltaRaw(first, second)
        assertEquals("proxy,uplink,150;proxy,downlink,800", raw)
        assertEquals(800L to 150L, XrayController.trafficDeltaOf(raw))
        // Counter reset (core restart) never yields a negative delta.
        val reset = XraySeparatedConfig.trafficDeltaRaw(second, first)
        assertEquals("proxy,uplink,300;proxy,downlink,1200", reset)
        assertEquals("", XraySeparatedConfig.trafficDeltaRaw(first, first))
    }

    @Test
    fun `raw api and metrics sections and colliding tags are neutralized`() {
        val config = """
            {
              "api":{"tag":"narcic-metrics","listen":"0.0.0.0:10085","services":["StatsService","HandlerService"]},
              "metrics":{"tag":"proxy","listen":"0.0.0.0:11111"},
              "inbounds":[{"tag":"narcic-metrics-in","listen":"127.0.0.1","port":10808,"protocol":"socks"}],
              "outbounds":[
                {"tag":"proxy","protocol":"freedom"},
                {"tag":"narcic-metrics","protocol":"blackhole"}
              ],
              "routing":{"rules":[{"type":"field","outboundTag":"proxy","network":"tcp"}]}
            }
        """.trimIndent()
        val prepared = XraySeparatedConfig.prepare(config, ports(19401), newSecret = secrets())
        val root = obj(prepared.configJson)
        assertNull(root["api"])
        val metricsTag = root["metrics"]!!.jsonObject["tag"]!!.jsonPrimitive.content
        assertNull(root["metrics"]!!.jsonObject["listen"])
        // Metrics tag must not collide with an existing outbound/inbound,
        // or the core would replace that handler.
        assertTrue(metricsTag !in setOf("proxy", "narcic-metrics", "narcic-metrics-in"))
        assertEquals(
            listOf("proxy", "narcic-metrics"),
            outbounds(root).map { it.tag() },
        )
        val rules = root["routing"]!!.jsonObject["rules"]!!.jsonArray.map { it.jsonObject }
        assertEquals(metricsTag, rules.first()["outboundTag"]!!.jsonPrimitive.content)
        assertEquals("proxy", rules.last()["outboundTag"]!!.jsonPrimitive.content)
    }

    @Test
    fun `wireguard split allowed ips route only those cidrs to the endpoint`() {
        val config = """
            {"inbounds":[{"tag":"socks-in","listen":"127.0.0.1","port":10808,"protocol":"socks"}],
             "outbounds":[{"tag":"proxy","protocol":"singbox","settings":{"use":"wg","viaXray":true,
               "config":{"endpoints":[{"type":"wireguard","tag":"wg","address":["172.16.0.2/32"],
                 "peers":[{"address":"wg.example","port":51820,"allowed_ips":["10.0.0.0/8","fd00::/8"]}]}],
                 "route":{"final":"wg"}}}}]}
        """.trimIndent()
        val prepared = XraySeparatedConfig.prepare(config, ports(19501, 19502), newSecret = secrets())
        val bridge = obj(prepared.singBox!!.configJson)
        val rules = bridge["route"]!!.jsonObject["rules"]!!.jsonArray.map { it.jsonObject }
        val split = rules.single { it["ip_cidr"] != null }
        assertEquals(
            listOf("10.0.0.0/8", "fd00::/8"),
            split["ip_cidr"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals("narcic-sb0-wg", split["outbound"]!!.jsonPrimitive.content)
        val fallback = rules.single { it["ip_cidr"] == null && it["inbound"] != null }
        assertEquals("narcic-sb0-split-direct", fallback["outbound"]!!.jsonPrimitive.content)
        assertTrue(
            bridge["outbounds"]!!.jsonArray.map { it.jsonObject }
                .any { it.tag() == "narcic-sb0-split-direct" },
        )
    }

    @Test
    fun `wireguard full allowed ips keep the plain inbound rule`() {
        val config = """
            {"inbounds":[{"tag":"socks-in","listen":"127.0.0.1","port":10808,"protocol":"socks"}],
             "outbounds":[{"tag":"proxy","protocol":"singbox","settings":{"use":"wg","viaXray":true,
               "config":{"endpoints":[{"type":"wireguard","tag":"wg","address":["172.16.0.2/32"],
                 "peers":[{"address":"wg.example","port":51820,"allowed_ips":["0.0.0.0/0","::/0"]}]}],
                 "route":{"final":"wg"}}}}]}
        """.trimIndent()
        val prepared = XraySeparatedConfig.prepare(config, ports(19601, 19602), newSecret = secrets())
        val bridge = obj(prepared.singBox!!.configJson)
        val rules = bridge["route"]!!.jsonObject["rules"]!!.jsonArray.map { it.jsonObject }
        assertTrue(rules.none { it["ip_cidr"] != null })
        assertEquals("narcic-sb0-wg", rules.first()["outbound"]!!.jsonPrimitive.content)
    }

    @Test
    fun `libbox owner rejects a second holder explicitly`() {
        val main = Any()
        val bridge = Any()
        assertTrue(LibboxSessionOwner.acquire(main, "main sing-box"))
        try {
            assertTrue(!LibboxSessionOwner.acquire(bridge, "bridge"))
            assertEquals("main sing-box", LibboxSessionOwner.currentOwnerLabel())
            assertTrue(LibboxSessionOwner.acquire(main, "main sing-box"))
        } finally {
            LibboxSessionOwner.release(main)
        }
        assertTrue(LibboxSessionOwner.acquire(bridge, "bridge"))
        LibboxSessionOwner.release(bridge)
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

