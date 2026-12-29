package dev.valid7996.narcicgeteway.domain.config

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@OptIn(ExperimentalEncodingApi::class)
class NrgLinkFieldCoverageTest {
    private val srcDir = File("../shared/src/commonMain/kotlin/dev/valid7996/narcicgeteway/domain/config")

    private fun fieldsOf(file: String, className: String): List<String> {
        val text = File(srcDir, file).readText()
        val start = text.indexOf("data class $className(")
        require(start >= 0) { "$className not found in $file" }
        var depth = 0
        var i = text.indexOf('(', start)
        val body = StringBuilder()
        while (i < text.length) {
            val c = text[i]
            if (c == '(') depth++
            else if (c == ')') { depth--; if (depth == 0) break }
            if (depth >= 1) body.append(c)
            i++
        }
        return Regex("""^\s*val\s+(\w+)\s*:""", RegexOption.MULTILINE)
            .findAll(body.toString()).map { it.groupValues[1] }.toList()
    }

    private fun payloadJson(source: ProfileSource): String {
        val link = NrgLink.build("n", source)!!
        val body = link.removePrefix(NrgLink.SCHEME)
        return Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
            .decode(body).decodeToString()
    }

    private fun assertAllFieldsPresent(file: String, className: String, source: ProfileSource) {
        val json = payloadJson(source)
        val fields = fieldsOf(file, className)

        assertTrue("$className: no fields parsed — the extractor is broken", fields.size >= 3)
        val missing = fields.filterNot { json.contains("\"$it\"") }
        assertTrue("$className is missing from the share link: $missing", missing.isEmpty())

        assertTrue("the check has no teeth", !json.contains("\"bogusFieldXyz\""))
    }

    @Test
    fun `openconnect carries every field`() =
        assertAllFieldsPresent("OpenConnectProfile.kt", "OpenConnectProfile", ProfileSource.OpenConnect(OpenConnectProfile()))

    @Test
    fun `ikev2 carries every field`() =
        assertAllFieldsPresent("Ikev2Profile.kt", "Ikev2Profile", ProfileSource.Ikev2(Ikev2Profile()))

    @Test
    fun `ssh carries every field`() =
        assertAllFieldsPresent("SshProfile.kt", "SshProfile", ProfileSource.Ssh(SshProfile(host = "h")))

    @Test
    fun `dns tunnel carries every field`() = assertAllFieldsPresent(
        "DnsTunnelProfile.kt", "DnsTunnelProfile",
        ProfileSource.DnsTunnel(DnsTunnelProfile(engine = DnsTunnelProfile.ENGINE_DNSTT, domain = "d", publicKey = "k")),
    )

    @Test
    fun `masterdns carries every field`() =
        assertAllFieldsPresent("MasterDnsProfile.kt", "MasterDnsProfile", ProfileSource.MasterDns(MasterDnsProfile()))

    @Test
    fun `whitedns carries every field`() =
        assertAllFieldsPresent("WhiteDnsProfile.kt", "WhiteDnsProfile", ProfileSource.WhiteDns(WhiteDnsProfile()))

    @Test
    fun `psiphon carries every field`() =
        assertAllFieldsPresent("PsiphonProfile.kt", "PsiphonProfile", ProfileSource.Psiphon(PsiphonProfile()))

    @Test
    fun `lantern carries every field`() =
        assertAllFieldsPresent(
            "LanternProfile.kt",
            "LanternProfile",
            ProfileSource.Lantern(
                LanternProfile(serverTag = "nl-ams-01", country = "NL", smartRouting = true, blockAds = true),
            ),
        )

    @Test
    fun `narcissus carries every field`() =
        assertAllFieldsPresent("NarcissusProfile.kt", "NarcissusProfile", ProfileSource.Narcissus(NarcissusProfile()))

    @Test
    fun `urnetwork carries every field`() =
        assertAllFieldsPresent("UrnetworkProfile.kt", "UrnetworkProfile", ProfileSource.Urnetwork(UrnetworkProfile()))

    @Test
    fun `geph carries every field`() =
        assertAllFieldsPresent(
            "GephProfile.kt",
            "GephProfile",
            ProfileSource.Geph(GephProfile(countryCode = "NL", countryName = "Netherlands", cityName = "Amsterdam", allowDirect = false)),
        )

    @Test
    fun `warp carries every field`() =
        assertAllFieldsPresent(
            "WarpProfile.kt",
            "WarpProfile",
            ProfileSource.Warp(WarpProfile(exitCountryCode = "DE")),
        )

    @Test
    fun `windscribe carries every field`() =
        assertAllFieldsPresent(
            "WindscribeProfile.kt",
            "WindscribeProfile",
            ProfileSource.Windscribe(
                WindscribeProfile(
                    serverId = "113",
                    dcId = "113",
                    locationId = "16",
                    countryCode = "DE",
                    cityName = "Frankfurt",
                    nick = "Sausage Party",
                    hostname = "de-040.whiskergalaxy.com",
                    ip = "146.70.62.66",
                    ip2 = "146.70.62.67",
                    ip3 = "146.70.62.68",
                    wgPublicKey = "e1kA4Tn1REdBHHo3BZsApwhCybD+VpGQ9FoUxUq4mzY=",
                    ovpnX509 = "fra-113.windscribe.com",
                    load = 3,
                    weight = 1,
                    wgPort = 443,
                    ovpnTcpPort = 443,
                    ovpnUdpPort = 443,
                    premiumOnly = false,
                    protocolOverride = WindscribeProtocol.WIREGUARD,
                    inlinePrivateKey = "priv",
                    inlineAddresses = "100.64.0.2/32",
                    inlinePresharedKey = "psk",
                    inlineAllowedIps = "0.0.0.0/0",
                    inlineDns = "10.255.255.1",
                    inlineMtu = 1280,
                    inlineReserved = "1,2,3",
                    inlineKeepAlive = 25,
                    isManualImport = true,
                ),
            ),
        )

    @Test
    fun `a fully populated openconnect profile is byte-for-byte identical after a round trip`() {
        val p = OpenConnectProfile(
            server = "https://vpn.example.com:8443/grp", protocol = OpenConnectProfile.PROTO_PULSE,
            username = "u", password = "p", authgroup = "g", caCertPem = "CA", serverCertSha256 = "sha256:x",
            clientCertPem = "CERT", clientKeyPem = "KEY", clientKeyPassword = "kp", userAgent = "UA",
            reportedOs = "win", tokenMode = OpenConnectProfile.TOKEN_TOTP, tokenSecret = "seed",
            disableDtls = true, clientCertP12Base64 = "p12", sni = "front.example.com", mtu = 1300,
            reconnectTimeoutSec = 42, proxy = "socks5://127.0.0.1:1080", proxyAuth = "basic",
            disableIpv6 = true, formEntries = mapOf("a" to "b"),
        )
        val back = NrgLink.parse(NrgLink.build("n", ProfileSource.OpenConnect(p))!!)!!
        assertTrue("every field must survive", (back.source as ProfileSource.OpenConnect).settings == p)
    }

    @Test
    fun `a fully populated urnetwork profile is identical after a round trip`() {
        val p = UrnetworkProfile(
            countryCode = "de",
            countryName = "Germany",
            locationJson = UrnetworkProfile.locationJsonFor(
                id = "018bab1d-5b38-1698-e335-d5ad3a486f25",
                code = "de",
                name = "Germany",
            ),
            blockerEnabled = true,
        )
        val back = NrgLink.parse(NrgLink.build("Germany · URnetwork", ProfileSource.Urnetwork(p))!!)!!
        assertTrue("every urnetwork field must survive", (back.source as ProfileSource.Urnetwork).settings == p)
    }

    @Test
    fun `proton carries every field`() =
        assertAllFieldsPresent(
            "../proton/ProtonProfile.kt",
            "ProtonProfile",
            ProfileSource.Proton(
                dev.valid7996.narcicgeteway.domain.proton.ProtonProfile(
                    logicalName = "NL-FREE#1",
                    countryCode = "NL",
                    entryIp = "185.159.157.1",
                    entryIpv6 = "2a07:b944::1",
                    wgPublicKey = "WgPubKeyBase64Value=",
                    privateKey = "WgPrivKeyBase64Value=",
                    localAddress = "10.2.0.2/32",
                    dns = "10.2.0.1",
                    wgPort = 51820,
                    label = "0",
                    score = 1.25,
                    load = 42,
                    transportMode = dev.valid7996.narcicgeteway.domain.proton.ProtonTransportMode.AUTO,
                    preferredVia = "stealth-v4",
                ),
            ),
        )

    @Test
    fun `argo carries every field`() =
        assertAllFieldsPresent(
            "../argo/ArgoModels.kt",
            "ArgoProfile",
            ProfileSource.Argo(
                dev.valid7996.narcicgeteway.domain.argo.ArgoProfile(
                    host = "ssam.lybsijm.com",
                    port = 443,
                    kind = dev.valid7996.narcicgeteway.domain.argo.ArgoProfile.KIND_PUBLIC,
                    protocol = "B",
                    src = "bundled",
                    from = "lib.br",
                    seen = 1_700_000_000L,
                    userAdded = true,
                    profileScope = "global",
                    cc0 = "DE",
                    v0 = 206L,
                    ip0 = "104.21.1.2",
                    headers = mapOf("x-custom" to "1"),
                ),
            ),
        )
}
