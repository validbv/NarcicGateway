package dev.valid7996.narcicgeteway.domain.config

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The extra Xray editor fields PattNG exposes (curve preferences, xdrive, sockopt, targetStrategy). */
class PattNgXrayOptionsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `vless link keeps pattng tls and sockopt fields`() {
        val link = "vless://11111111-1111-1111-1111-111111111111@example.com:443" +
            "?type=xdrive&security=tls&sni=example.com&fp=unsafe" +
            "&cs=TLS_AES_256_GCM_SHA384&cp=X25519MLKEM768&esr=1" +
            "&dialMode=oob.0&tut=1200&target=ForceIPv4" +
            "&xdriveService=s3&xdriveSecrets=one,two&xdriveExtra=%7B%22template%22%3A%22x%22%7D" +
            "&encryption=none#Office"

        val c = ConfigParser.parse(link)
        assertEquals("X25519MLKEM768", c.tls.curvePreferences)
        assertTrue(c.tls.enableSessionResumption)
        assertEquals("oob.0", c.dialMode)
        assertEquals(1200, c.tcpUserTimeout)
        assertEquals("ForceIPv4", c.targetStrategy)
        assertEquals("s3", c.transport.xdriveService)
        assertEquals("one,two", c.transport.xdriveSecrets)

        val outbound = json.parseToJsonElement(XrayJsonBuilder.build(c)).jsonObject
            .getValue("outbounds").jsonArray.first().jsonObject
        assertEquals("ForceIPv4", outbound["targetStrategy"]!!.jsonPrimitive.content)
        val stream = outbound["streamSettings"]!!.jsonObject
        val tls = stream["tlsSettings"]!!.jsonObject
        assertEquals("X25519MLKEM768", tls["curvePreferences"]!!.jsonArray.first().jsonPrimitive.content)
        assertEquals("true", tls["enableSessionResumption"]!!.jsonPrimitive.content)
        val sockopt = stream["sockopt"]!!.jsonObject
        assertEquals("oob.0", sockopt["dialMode"]!!.jsonPrimitive.content)
        assertEquals("1200", sockopt["tcpUserTimeout"]!!.jsonPrimitive.content)
    }

    @Test
    fun `vmess share link round-trips the new fields`() {
        val c = ServerConfig(
            protocol = Protocol.VMESS,
            remark = "vmess",
            address = "example.com",
            port = 443,
            userId = "11111111-1111-1111-1111-111111111111",
            transport = TransportConfig(network = "ws", path = "/ws"),
            tls = SecurityConfig(
                security = "tls",
                sni = "example.com",
                fingerprint = "unsafe",
                curvePreferences = "X25519",
                enableSessionResumption = true,
            ),
            dialMode = "ttl.10",
            tcpUserTimeout = 900,
            targetStrategy = "UseIP",
        )
        val parsed = ConfigParser.parse(ShareLink.build(c))
        assertEquals("X25519", parsed.tls.curvePreferences)
        assertTrue(parsed.tls.enableSessionResumption)
        assertEquals("ttl.10", parsed.dialMode)
        assertEquals(900, parsed.tcpUserTimeout)
        assertEquals("UseIP", parsed.targetStrategy)
    }

    @Test
    fun `xdrive settings merge service path secrets and extra`() {
        val c = ServerConfig(
            protocol = Protocol.VLESS,
            remark = "x",
            address = "example.com",
            port = 443,
            userId = "u",
            encryption = "none",
            transport = TransportConfig(
                network = "xdrive",
                path = "/remote",
                xdriveService = "s3",
                xdriveSecrets = "one,two",
                xdriveExtra = """{"template":"tpl"}""",
            ),
            tls = SecurityConfig(security = "tls", sni = "example.com", fingerprint = "unsafe"),
        )
        val stream = json.parseToJsonElement(XrayJsonBuilder.build(c)).jsonObject
            .getValue("outbounds").jsonArray.first().jsonObject
            .getValue("streamSettings").jsonObject
        val xdrive = stream["xdriveSettings"]!!.jsonObject
        assertEquals("s3", xdrive["service"]?.jsonPrimitive?.content)
        assertEquals("/remote", xdrive["remoteFolder"]!!.jsonPrimitive.content)
        assertEquals("tpl", xdrive["template"]!!.jsonPrimitive.content)
        assertEquals("two", xdrive["secrets"]!!.jsonArray[1].jsonPrimitive.content)
    }
}
