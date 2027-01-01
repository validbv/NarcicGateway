package dev.valid7996.narcicgeteway.domain.config

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every PattNG option value, alone and all four together, in a normal Xray
 * profile and in an Aether profile: nothing picked is dropped or inert.
 */
class PattNgOptionsTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun base(security: String = "tls") = ServerConfig(
        protocol = Protocol.VLESS,
        remark = "t",
        address = "example.com",
        port = 443,
        userId = "11111111-2222-3333-4444-555555555555",
        transport = TransportConfig(network = "tcp"),
        tls = SecurityConfig(
            security = security,
            sni = "example.com",
            fingerprint = "unsafe",
            publicKey = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
            shortId = "abcd",
        ),
    )

    private fun streamOf(c: ServerConfig): JsonObject =
        json.parseToJsonElement(XrayJsonBuilder.build(c)).jsonObject["outbounds"]!!.jsonArray
            .map { it.jsonObject }
            .first { it["protocol"]?.jsonPrimitive?.content == "vless" }["streamSettings"]!!.jsonObject

    private fun expectedMask(dial: String, mask: String): JsonObject? {
        if (mask.isBlank()) return null
        val parsed = json.parseToJsonElement(mask).jsonObject
        return if (Decoy222Config.isDecoy222(dial)) {
            Decoy222Config.withoutFragmentMasks(parsed)
        } else {
            parsed
        }
    }

    private fun withDial(c: ServerConfig, v: String) =
        c.copy(transport = c.transport.copy(dialMode = v.ifBlank { null }))

    private fun withMask(c: ServerConfig, v: String) =
        c.copy(transport = c.transport.copy(finalMask = v.ifBlank { null }))

    private fun withCurve(c: ServerConfig, v: String) =
        c.copy(tls = c.tls.copy(curvePreferences = v.ifBlank { null }))

    private fun withCipher(c: ServerConfig, v: String) =
        c.copy(tls = c.tls.copy(cipherSuites = v.ifBlank { null }))

    private fun assertAllFour(c: ServerConfig, dial: String, mask: String, curve: String, cipher: String) {
        val stream = streamOf(c)
        val sec = if (c.tls.security == "reality") "realitySettings" else "tlsSettings"
        if (dial.isBlank()) assertNull(stream["sockopt"]?.jsonObject?.get("dialMode"))
        else assertEquals(dial, stream["sockopt"]!!.jsonObject["dialMode"]!!.jsonPrimitive.content)
        val expected = expectedMask(dial, mask)
        if (expected == null) assertNull(stream["finalmask"])
        else assertEquals(expected, stream["finalmask"])
        val tls = stream[sec]!!.jsonObject
        if (curve.isBlank()) assertNull(tls["curvePreferences"])
        else assertEquals(
            curve.split(","),
            tls["curvePreferences"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        if (cipher.isBlank()) assertNull(tls["cipherSuites"])
        else assertEquals(cipher, tls["cipherSuites"]!!.jsonPrimitive.content)
        // And the link carries all four back.
        val back = ConfigParser.parse(ShareLink.build(c))
        assertEquals(dial.ifBlank { null }, back.transport.dialMode)
        assertEquals(mask.ifBlank { null }, back.transport.finalMask)
        assertEquals(curve.ifBlank { null }, back.tls.curvePreferences)
        assertEquals(cipher.ifBlank { null }, back.tls.cipherSuites)
    }

    @Test
    fun `every dialMode value alone reaches sockopt and round-trips`() {
        for ((value, label) in XrayEditPresets.dialModes) {
            assertAllFour(withDial(base(), value), value, "", "", "")
            assertEquals(label, value.ifBlank { "default" }, label)
        }
    }

    @Test
    fun `every finalMask value alone reaches finalmask and round-trips`() {
        for ((label, value) in XrayEditPresets.finalMasks) {
            assertAllFour(withMask(base(), value), "", value, "", "")
            assertTrue(label, label.isNotBlank())
        }
        // merge in particular is emitted, not filtered out.
        val merge = XrayEditPresets.finalMasks.first { it.first == "merge" }.second
        val tcp = streamOf(withMask(base(), merge))["finalmask"]!!.jsonObject["tcp"]!!.jsonArray
        assertEquals("merge", tcp[0].jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun `every curve value alone reaches tlsSettings and round-trips`() {
        for ((value, _) in XrayEditPresets.curvePreferences) {
            assertAllFour(withCurve(base(), value), "", "", value, "")
        }
    }

    @Test
    fun `every cipher value alone reaches tlsSettings and round-trips`() {
        for ((value, _) in XrayEditPresets.cipherSuites) {
            assertAllFour(withCipher(base(), value), "", "", "", value)
        }
    }

    @Test
    fun `all four together in every combination of values`() {
        for ((dial, _) in XrayEditPresets.dialModes) {
            for ((_, mask) in XrayEditPresets.finalMasks) {
                for ((curve, _) in XrayEditPresets.curvePreferences) {
                    for ((cipher, _) in XrayEditPresets.cipherSuites) {
                        val c = withCipher(withCurve(withMask(withDial(base(), dial), mask), curve), cipher)
                        assertAllFour(c, dial, mask, curve, cipher)
                    }
                }
            }
        }
    }

    @Test
    fun `editing one option keeps the other three`() {
        val dial = "oob.0"
        val mask = XrayEditPresets.finalMasks.first { it.first == "merge" }.second
        val curve = "X25519MLKEM768,X25519"
        val cipher = XrayEditPresets.SEMI_PYTHON_CIPHER_SUITES
        val full = withCipher(withCurve(withMask(withDial(base(), dial), mask), curve), cipher)
        // Change each one in turn, as the editor's pickers do.
        assertAllFour(withDial(full, "ttl.10"), "ttl.10", mask, curve, cipher)
        val tlshello = XrayEditPresets.finalMasks[1].second
        assertAllFour(withMask(full, tlshello), dial, tlshello, curve, cipher)
        assertAllFour(withCurve(full, "X25519"), dial, mask, "X25519", cipher)
        assertAllFour(
            withCipher(full, XrayEditPresets.REAL_FIREFOX_CIPHER_SUITES),
            dial, mask, curve, XrayEditPresets.REAL_FIREFOX_CIPHER_SUITES,
        )
        // Clearing one leaves the rest.
        assertAllFour(withDial(full, ""), "", mask, curve, cipher)
        assertAllFour(withMask(full, ""), dial, "", curve, cipher)
        assertAllFour(withCurve(full, ""), dial, mask, "", cipher)
        assertAllFour(withCipher(full, ""), dial, mask, curve, "")
    }

    @Test
    fun `reality carries curve and cipher in realitySettings with unsafe fingerprint`() {
        val mask = XrayEditPresets.finalMasks.first { it.first == "merge" }.second
        val c = withCipher(
            withCurve(withMask(withDial(base("reality"), "oob.0,0"), mask), "X25519MLKEM768"),
            XrayEditPresets.REAL_FIREFOX_CIPHER_SUITES,
        )
        assertAllFour(c, "oob.0,0", mask, "X25519MLKEM768", XrayEditPresets.REAL_FIREFOX_CIPHER_SUITES)
        val reality = streamOf(c)["realitySettings"]!!.jsonObject
        assertEquals("unsafe", reality["fingerprint"]!!.jsonPrimitive.content)
    }

    @Test
    fun `no security keeps curve and cipher in profile and link, emits no tlsSettings`() {
        val c = withCipher(withCurve(base(""), "X25519"), XrayEditPresets.SEMI_PYTHON_CIPHER_SUITES)
        val stream = streamOf(c)
        assertNull(stream["tlsSettings"])
        assertNull(stream["realitySettings"])
        val back = ConfigParser.parse(ShareLink.build(c))
        assertEquals("X25519", back.tls.curvePreferences)
        assertEquals(XrayEditPresets.SEMI_PYTHON_CIPHER_SUITES, back.tls.cipherSuites)
    }

    @Test
    fun `tls picks need unsafe fingerprint, reality and none do not`() {
        assertTrue(XrayEditPresets.tlsPicksNeedUnsafe("tls", "chrome", "x", null))
        assertTrue(XrayEditPresets.tlsPicksNeedUnsafe("tls", null, null, "X25519"))
        assertFalse(XrayEditPresets.tlsPicksNeedUnsafe("tls", "unsafe", "x", "X25519"))
        assertFalse(XrayEditPresets.tlsPicksNeedUnsafe("tls", "chrome", null, null))
        assertFalse(XrayEditPresets.tlsPicksNeedUnsafe("reality", "chrome", "x", "X25519"))
        assertFalse(XrayEditPresets.tlsPicksNeedUnsafe("", "chrome", "x", "X25519"))
    }

    @Test
    fun `global fragment does not sit in front of Decoy222`() {
        val options = XrayJsonBuilder.BuildOptions(fragmentEnabled = true)
        val decoy = withDial(base(), "Decoy222.auto.chatgpt.com")
        val decoyStream = json.parseToJsonElement(XrayJsonBuilder.build(decoy, options = options))
            .jsonObject["outbounds"]!!.jsonArray.map { it.jsonObject }
            .first { it["protocol"]?.jsonPrimitive?.content == "vless" }["streamSettings"]!!.jsonObject
        assertEquals(
            "Decoy222.auto.chatgpt.com",
            decoyStream["sockopt"]!!.jsonObject["dialMode"]!!.jsonPrimitive.content,
        )
        assertNull(decoyStream["sockopt"]!!.jsonObject["dialerProxy"])

        val plainStream = json.parseToJsonElement(XrayJsonBuilder.build(base(), options = options))
            .jsonObject["outbounds"]!!.jsonArray.map { it.jsonObject }
            .first { it["protocol"]?.jsonPrimitive?.content == "vless" }["streamSettings"]!!.jsonObject
        assertEquals(
            "fragment",
            plainStream["sockopt"]!!.jsonObject["dialerProxy"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun `Decoy222 drops only fragment finalmasks`() {
        val mask = """{"tcp":[{"type":"fragment","settings":{"packets":"tlshello"}},{"type":"merge","settings":{}}],"udp":[{"type":"noise","settings":{}}]}"""
        val stream = streamOf(withMask(withDial(base(), "Decoy222.auto.chatgpt.com"), mask))
        val tcp = stream["finalmask"]!!.jsonObject["tcp"]!!.jsonArray
        assertEquals(1, tcp.size)
        assertEquals("merge", tcp[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertNotNull(stream["finalmask"]!!.jsonObject["udp"])
    }

    @Test
    fun `tcpUserTimeout browserDialerMode sessionResumption and targetStrategy round-trip and reach config`() {
        val c = base().copy(
            transport = base().transport.copy(
                dialMode = "Decoy222.auto.chatgpt.com",
                tcpUserTimeout = 12345,
                browserDialerMode = "OkHttp",
            ),
            tls = base().tls.copy(enableSessionResumption = true),
            targetStrategy = "ForceIPv4",
        )
        val root = json.parseToJsonElement(XrayJsonBuilder.build(c)).jsonObject
        val outbound = root["outbounds"]!!.jsonArray.map { it.jsonObject }
            .first { it["protocol"]?.jsonPrimitive?.content == "vless" }
        assertEquals("ForceIPv4", outbound["targetStrategy"]!!.jsonPrimitive.content)
        val stream = outbound["streamSettings"]!!.jsonObject
        assertEquals("12345", stream["sockopt"]!!.jsonObject["tcpUserTimeout"]!!.jsonPrimitive.content)
        assertEquals("true", stream["tlsSettings"]!!.jsonObject["enableSessionResumption"]!!.jsonPrimitive.content)
        val back = ConfigParser.parse(ShareLink.build(c))
        assertEquals(12345, back.transport.tcpUserTimeout)
        assertEquals("OkHttp", back.transport.browserDialerMode)
        assertTrue(back.tls.enableSessionResumption)
        assertEquals("ForceIPv4", back.targetStrategy)
        // VMess JSON carries the same PattNG members.
        val vmess = c.copy(protocol = Protocol.VMESS)
        val vmessBack = ConfigParser.parse(ShareLink.build(vmess))
        assertEquals(12345, vmessBack.transport.tcpUserTimeout)
        assertEquals("OkHttp", vmessBack.transport.browserDialerMode)
        assertTrue(vmessBack.tls.enableSessionResumption)
        assertEquals("ForceIPv4", vmessBack.targetStrategy)
    }

    // ---- Aether ----

    private fun aether(
        dial: String = "",
        mask: String = "",
        curve: String = "",
        cipher: String = "",
    ) = AetherProfile(
        protocol = AetherProfile.PROTO_MASQUE,
        dialMode = dial,
        finalMask = mask,
        curvePreferences = curve,
        cipherSuites = cipher,
    )

    private fun exitOutbound(p: AetherProfile): JsonObject =
        json.parseToJsonElement(
            AetherExitJson.exitConfig(p.finalMask, p.dialMode, p.targetStrategy, p.tcpUserTimeout),
        ).jsonObject["outbounds"]!!.jsonArray[0].jsonObject

    private fun assertAether(p: AetherProfile) {
        // Exit JSON: dialMode in sockopt, finalMask (merge included) in finalmask.
        val exit = exitOutbound(p)
        val stream = exit["streamSettings"]?.jsonObject
        if (p.dialMode.isBlank() && p.tcpUserTimeout <= 0) assertNull(stream?.get("sockopt"))
        else {
            if (p.dialMode.isNotBlank()) assertEquals(
                p.dialMode,
                stream!!["sockopt"]!!.jsonObject["dialMode"]!!.jsonPrimitive.content,
            )
            if (p.tcpUserTimeout > 0) assertEquals(
                p.tcpUserTimeout.toString(),
                stream!!["sockopt"]!!.jsonObject["tcpUserTimeout"]!!.jsonPrimitive.content,
            )
        }
        val expected = expectedMask(p.dialMode, p.finalMask)
        if (expected == null) assertNull(stream?.get("finalmask"))
        else assertEquals(expected, stream!!["finalmask"])
        assertNull(exit["settings"]?.jsonObject?.get("dialMode"))
        assertNull(exit["settings"]?.jsonObject?.get("finalMask"))
        // Core arguments: curve/cipher override the fingerprint's groups/suites.
        val args = AetherCommands.buildArguments(p, LocalPorts.AETHER_SOCKS)
        fun argValue(flag: String) = args.getOrNull(args.indexOf(flag) + 1)
        if (p.curvePreferences.isBlank()) {
            assertEquals("X25519MLKEM768:X25519:P-256:P-384", argValue("--tls-groups"))
        } else {
            assertEquals(p.curvePreferences.replace(",", ":"), argValue("--tls-groups"))
            assertFalse(args.contains("--tls-key-shares"))
        }
        if (p.cipherSuites.isBlank()) {
            assertEquals("ALL:!aPSK:!ECDSA+SHA1:!3DES", argValue("--tls-ciphers"))
        } else {
            val expected = p.cipherSuites.split(":")
                .joinToString(":") { AetherCommands.boringSslCipherName(it) }
            assertEquals(expected, argValue("--tls-ciphers"))
            assertFalse(argValue("--tls-ciphers")!!.contains("TLS_"))
        }
        // Link round-trip keeps all four.
        val (_, back) = AetherLink.parse(AetherLink.build(p, "t"))!!
        assertEquals(p.dialMode, back.dialMode)
        assertEquals(p.finalMask, back.finalMask)
        assertEquals(p.curvePreferences, back.curvePreferences)
        assertEquals(p.cipherSuites, back.cipherSuites)
        assertEquals(p.tcpUserTimeout, back.tcpUserTimeout)
    }

    @Test
    fun `aether every value alone`() {
        for ((value, _) in XrayEditPresets.dialModes) assertAether(aether(dial = value))
        for ((_, value) in XrayEditPresets.finalMasks) assertAether(aether(mask = value))
        for ((value, _) in XrayEditPresets.curvePreferences) assertAether(aether(curve = value))
        for ((value, _) in XrayEditPresets.cipherSuites) assertAether(aether(cipher = value))
    }

    @Test
    fun `aether all four together in every combination of values`() {
        for ((dial, _) in XrayEditPresets.dialModes) {
            for ((_, mask) in XrayEditPresets.finalMasks) {
                for ((curve, _) in XrayEditPresets.curvePreferences) {
                    for ((cipher, _) in XrayEditPresets.cipherSuites) {
                        assertAether(aether(dial, mask, curve, cipher))
                    }
                }
            }
        }
    }

    @Test
    fun `aether editing one option keeps the other three`() {
        val mask = XrayEditPresets.finalMasks.first { it.first == "merge" }.second
        val full = aether(
            dial = "Decoy222.auto.chatgpt.com",
            mask = mask,
            curve = "X25519MLKEM768,X25519",
            cipher = XrayEditPresets.SEMI_PYTHON_CIPHER_SUITES,
        )
        assertAether(full.copy(dialMode = "ttl.10"))
        assertAether(full.copy(finalMask = XrayEditPresets.finalMasks[2].second))
        assertAether(full.copy(curvePreferences = "X25519"))
        assertAether(full.copy(cipherSuites = XrayEditPresets.REAL_FIREFOX_CIPHER_SUITES))
        assertAether(full.copy(dialMode = ""))
        assertAether(full.copy(finalMask = ""))
        assertAether(full.copy(curvePreferences = ""))
        assertAether(full.copy(cipherSuites = ""))
        val exit = exitOutbound(full)
        assertNotNull(exit["streamSettings"])
    }
}
