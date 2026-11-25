package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.desktop.engines.AetherDriver
import dev.valid7996.narcicgeteway.desktop.engines.Ikev2Driver
import dev.valid7996.narcicgeteway.desktop.sys.PhysicalRouteDetector
import dev.valid7996.narcicgeteway.desktop.sys.ServerEndpointExtractor
import dev.valid7996.narcicgeteway.desktop.sys.TunController
import dev.valid7996.narcicgeteway.desktop.ui.DesktopRenderConfig
import dev.valid7996.narcicgeteway.domain.config.AetherProfile
import dev.valid7996.narcicgeteway.domain.config.Ikev2Auth
import dev.valid7996.narcicgeteway.domain.config.Ikev2Profile
import java.io.File
import java.nio.file.Files
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DesktopNetworkLayerTest {
    private val driver = Ikev2Driver()
    private val eapProfile = Ikev2Profile(
        server = "45.136.155.55",
        remoteId = "fr-par.prod.surfshark.com",
        authType = Ikev2Auth.EAP_MSCHAPV2,
        username = "alice",
        password = "p<a>ss&word",
    )

    @Test
    fun `windows ikev2 script patches pbk remoteId, keeps credentials out, and includes fallback`() {
        val ca = Files.createTempFile("ca", ".cer").toFile().apply { deleteOnExit() }
        val script = driver.buildWindowsScript(eapProfile, ca)

        assertTrue("-TunnelType Ikev2" in script && "-AuthenticationMethod Eap" in script)
        assertTrue("IDR=" in script && "IdrType=1" in script)
        assertTrue("UseMachineRootCert=1" in script && "DisableIKENameEkuCheck=1" in script)
        assertTrue("DirectRasDialer" in script && "RasSetEapUserData" in script)
        assertTrue("GCMAES256" in script && "AES128" in script)
        assertFalse("alice" in script || "p<a>ss" in script, "credentials must stay in environment variables only")
        assertTrue(script.lines().any { it == "\"@" }, "PowerShell here-string terminator must start at column 0")
        assertTrue(script.lines().none { it.contains("\"@") && it != "\"@" }, "PowerShell here-string terminator must not have leading whitespace")
    }

    @Test
    fun `aether sanitizeProfile strips ipv6 endpoints and downgrades ipVersion when ipv6 disabled`() {
        val ipv6Prof = AetherProfile(
            protocol = AetherProfile.PROTO_WG_OVER_MASQUE,
            ipVersion = AetherProfile.IP_V6,
            server = "[2606:4700:10::1]",
            serverPort = 443,
            wiwOuter = "[2606:4700:103::bc72:634c]:443",
            wiwInner = "[2606:4700:d0::a29f:c001]:2408",
        )
        val sanitized = AetherDriver.sanitizeProfile(ipv6Prof, enableIpv6 = false)
        assertEquals(AetherProfile.IP_V4, sanitized.ipVersion)
        assertEquals("", sanitized.server)
        assertEquals("", sanitized.wiwOuter)
        assertEquals("", sanitized.wiwInner)

        val untouched = AetherDriver.sanitizeProfile(ipv6Prof, enableIpv6 = true)
        assertEquals(ipv6Prof, untouched)
    }

    @Test
    fun `linux nmcli command configures strongswan cleanly without inline password`() {
        val work = Files.createTempDirectory("ike").toFile()
        val ca = File(work, "ca.cer").apply { writeText("PEM") }
        val cmd = driver.linuxAddCommand(eapProfile, ca)
        val data = cmd[cmd.indexOf("vpn.data") + 1]

        assertEquals("strongswan", cmd[cmd.indexOf("vpn-type") + 1])
        assertTrue("address=45.136.155.55" in data)
        assertTrue("remote-identity=fr-par.prod.surfshark.com" in data)
        assertTrue("certificate=${ca.absolutePath}" in data)
        assertFalse("p<a>ss" in cmd.joinToString(" "))
    }

    @Test
    fun `macos plist profile is valid xml with escaped password`() {
        val xml = driver.buildMacProfileXml(eapProfile)
        val doc = DocumentBuilderFactory.newInstance().apply {
            isValidating = false
            setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        }.newDocumentBuilder().parse(xml.byteInputStream())

        assertEquals("plist", doc.documentElement.tagName)
        assertTrue("<string>p&lt;a&gt;ss&amp;word</string>" in xml)
        assertTrue("<key>RemoteIdentifier</key><string>fr-par.prod.surfshark.com</string>" in xml)
    }

    @Test
    fun `ikev2 certificate auth is refused cleanly`() {
        val res = driver.connect(eapProfile.copy(authType = Ikev2Auth.CERTIFICATE, userCertAlias = "mycert"))
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull()!!.message!!.contains("key store"))
    }

    @Test
    fun `physical route detector parses windows, macos, and linux gateway formats`() {
        val win = PhysicalRouteDetector.parseWindowsRouteOutput("192.168.1.1|Ethernet|19\n")
        assertNotNull(win)
        assertEquals("192.168.1.1", win.gateway)
        assertEquals("Ethernet", win.interfaceName)
        assertEquals(19, win.interfaceIndex)

        val mac = PhysicalRouteDetector.parseMacosRouteOutput("   gateway: 10.0.0.1\n interface: en0\n")
        assertNotNull(mac)
        assertEquals("10.0.0.1", mac.gateway)
        assertEquals("en0", mac.interfaceName)

        val lin = PhysicalRouteDetector.parseLinuxRouteOutput("default via 172.16.0.1 dev wlan0 proto dhcp metric 600\n")
        assertNotNull(lin)
        assertEquals("172.16.0.1", lin.gateway)
        assertEquals("wlan0", lin.interfaceName)

        val netshRoutes = """
            Publish  Type      Met  Prefix                    Idx  Gateway/Interface Name
            -------  --------  ---  ------------------------  ---  ------------------------
            No       Manual    0    0.0.0.0/0                  19  192.168.1.1
            No       Manual    0    0.0.0.0/0                  17  100.127.255.254
        """.trimIndent()
        val netshIfaces = """
            Idx     Met         MTU          State                Name
            ---  ----------  ----------  ------------  ---------------------------
              1          75  4294967295  connected     Loopback Pseudo-Interface 1
             17           5       65535  connected     FSVpnSDK-HydraTunnel
             19          35        1500  connected     Ethernet
        """.trimIndent()
        val netsh = PhysicalRouteDetector.parseWindowsNetshOutput(netshRoutes, netshIfaces)
        assertNotNull(netsh)
        assertEquals("192.168.1.1", netsh.gateway)
        assertEquals("Ethernet", netsh.interfaceName)
        assertEquals(19, netsh.interfaceIndex)

        val routePrint = """
            Active Routes:
            Network Destination        Netmask          Gateway       Interface  Metric
                      0.0.0.0          0.0.0.0      192.168.1.1     192.168.1.11     35
            Persistent Routes:
              Network Address          Netmask  Gateway Address  Metric
                      0.0.0.0          0.0.0.0  100.127.255.254       1
        """.trimIndent()
        val rp = PhysicalRouteDetector.parseWindowsRoutePrintOutput(routePrint)
        assertNotNull(rp)
        assertEquals("192.168.1.1", rp.gateway)
    }

    @Test
    fun `server endpoint extractor filters private and dns literals while capturing proxy endpoints`() {
        val cfg = """
            {
              "dns": { "servers": [{ "tag": "dns-remote", "server": "8.8.8.8" }] },
              "outbounds": [
                { "tag": "proxy", "protocol": "vless", "settings": { "vnext": [{ "address": "198.51.100.10", "port": 443 }] } },
                { "tag": "direct", "protocol": "freedom" },
                { "tag": "sb", "type": "openvpn-client", "server": "85.204.70.113", "server_port": 1443 }
              ]
            }
        """.trimIndent()
        val hosts = ServerEndpointExtractor.extractHosts(cfg)
        assertTrue("198.51.100.10" in hosts)
        assertTrue("85.204.70.113" in hosts)
        assertFalse("8.8.8.8" in hosts)
    }

    @Test
    fun `tun controller generates valid hev yaml`() {
        val yaml = TunController().buildHevYaml(socksPort = 10808, mtu = 1420, tunName = "NarcicTun")
        assertTrue("name: NarcicTun" in yaml)
        assertTrue("port: 10808" in yaml)
        assertTrue("mtu: 1420" in yaml)
    }

    @Test
    fun `render config uses gpu acceleration instead of forcing software`() {
        val api = DesktopRenderConfig.preferredGpuApi()
        assertTrue(api in setOf("DIRECT3D", "METAL", "OPENGL"))
    }
}
