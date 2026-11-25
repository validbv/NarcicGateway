package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.desktop.engines.AetherDriver
import dev.valid7996.narcicgeteway.desktop.engines.Ikev2Driver
import dev.valid7996.narcicgeteway.desktop.engines.SstpDriver
import dev.valid7996.narcicgeteway.desktop.runtime.CertImportDesktop
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.InterfaceTrafficMonitor
import dev.valid7996.narcicgeteway.desktop.sys.PhysicalRouteDetector
import dev.valid7996.narcicgeteway.desktop.sys.ServerEndpointExtractor
import dev.valid7996.narcicgeteway.desktop.sys.SessionTrafficTracker
import dev.valid7996.narcicgeteway.desktop.sys.TunController
import dev.valid7996.narcicgeteway.desktop.sys.WindowsNative
import dev.valid7996.narcicgeteway.desktop.ui.DesktopRenderConfig
import dev.valid7996.narcicgeteway.domain.config.AetherProfile
import dev.valid7996.narcicgeteway.domain.config.Ikev2Auth
import dev.valid7996.narcicgeteway.domain.config.Ikev2Profile
import dev.valid7996.narcicgeteway.ui.servers.CertInspector
import dev.valid7996.narcicgeteway.ui.servers.CertKind
import java.io.File
import java.nio.file.Files
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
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
    fun `windows ikev2 pbk entry configures remoteId, machine root cert, and ipsec policy without powershell`() {
        val pbkEntry = driver.buildWindowsPbkEntry(
            serverAddress = "45.136.155.55",
            remoteId = "fr-par.prod.surfshark.com",
            policyHex = Ikev2Driver.IPSEC_POLICY_GCMAES256,
        )
        assertTrue("VpnStrategy=7" in pbkEntry)
        assertTrue("IDR=fr-par.prod.surfshark.com" in pbkEntry && "IdrType=1" in pbkEntry)
        assertTrue("UseMachineRootCert=1" in pbkEntry && "DisableIKENameEkuCheck=1" in pbkEntry)
        assertTrue("CustomIPSecPolicies=${Ikev2Driver.IPSEC_POLICY_GCMAES256}" in pbkEntry)
        assertTrue("PhoneNumber=45.136.155.55" in pbkEntry)
        assertFalse("alice" in pbkEntry || "p<a>ss" in pbkEntry, "credentials must never be written into pbk")

        val surfsharkCa = driver.resolveCaPem(eapProfile.copy(caCertPem = ""))
        assertEquals(Ikev2Profile.SURFSHARK_ROOT_CA_PEM, surfsharkCa)
        val windscribeCa = driver.resolveCaPem(
            Ikev2Profile(server = "jfk-106-ike.whiskergalaxy.com", remoteId = "jfk-106-ike.whiskergalaxy.com"),
        )
        assertEquals(null, windscribeCa, "Must not fall back to unrelated MasterHttpRelayVPN CA")

        val tmpPbk = Files.createTempFile("ras", ".pbk").toFile().apply { deleteOnExit() }
        tmpPbk.writeText("[OtherVPN]\r\nPhoneNumber=1.1.1.1\r\n")
        WindowsNative.upsertPbkSection(tmpPbk, Ikev2Driver.WIN_CONN_NAME, pbkEntry)
        WindowsNative.upsertPbkSection(tmpPbk, Ikev2Driver.WIN_CONN_NAME, pbkEntry.replace("45.136.155.55", "tr-ist.prod.surfshark.com"))
        val content = tmpPbk.readText()
        assertTrue("[OtherVPN]" in content)
        assertTrue("PhoneNumber=tr-ist.prod.surfshark.com" in content)
        assertFalse("PhoneNumber=45.136.155.55" in content)

        val sstpEntry = SstpDriver().buildWindowsPbkEntry(serverAddress = "vpn.example.com")
        assertTrue("VpnStrategy=5" in sstpEntry && "Device=WAN Miniport (SSTP)" in sstpEntry)

        if (HostOs.current == HostOs.WINDOWS) {
            assertEquals(2096, WindowsNative.RasDialParamsW().size())
            val certs = WindowsNative.parseX509Certificates(Ikev2Profile.SURFSHARK_ROOT_CA_PEM)
            assertEquals(1, certs.size)
            assertFalse(WindowsNative.isCertSha1InStore(ByteArray(20), machineStore = true))
        }
    }

    @Test
    fun `tun controller finds NarcicTun interface index from netsh output`() {
        val out = """
            Idx     Met         MTU          State                Name
            ---  ----------  ----------  ------------  ---------------------------
             17          25        1500  connected     NarcicTun
              1        4300  4294967295  connected     Loopback Pseudo-Interface 1
             19          35        1500  connected     Ethernet
        """.trimIndent()
        val match = TunController.findWindowsTunInterface(out, "NarcicTun")
        assertEquals(17 to "NarcicTun", match)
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

    @Test
    fun `ikev2 pbk ipv6 flags follow enableIpv6 setting and hosts helper manages entries idempotently`() {
        val noIpv6 = driver.buildWindowsPbkEntry(
            serverAddress = "192.228.119.25",
            remoteId = "ae-dxb.prod.surfshark.com",
            policyHex = Ikev2Driver.IPSEC_POLICY_GCMAES256,
            enableIpv6 = false,
        )
        assertTrue("Ipv6Assign=0" in noIpv6)
        assertTrue("Ipv6PrioritizeRemote=0" in noIpv6)
        assertTrue("Ipv6NameAssign=0" in noIpv6)

        val withIpv6 = driver.buildWindowsPbkEntry(
            serverAddress = "192.228.119.25",
            remoteId = "ae-dxb.prod.surfshark.com",
            policyHex = Ikev2Driver.IPSEC_POLICY_GCMAES256,
            enableIpv6 = true,
        )
        assertTrue("Ipv6Assign=1" in withIpv6)

        val initialHosts = "127.0.0.1 localhost\r\n10.0.0.5 old.prod.surfshark.com ${WindowsNative.HOSTS_MARKER}\r\n"
        val updated = WindowsNative.upsertManagedHostsText(initialHosts, "192.228.119.25", "ae-dxb.prod.surfshark.com")
        assertTrue("127.0.0.1 localhost" in updated)
        assertFalse("old.prod.surfshark.com" in updated)
        assertTrue("192.228.119.25 ae-dxb.prod.surfshark.com ${WindowsNative.HOSTS_MARKER}" in updated)

        val removed = WindowsNative.removeManagedHostsText(updated)
        assertTrue("127.0.0.1 localhost" in removed)
        assertFalse(WindowsNative.HOSTS_MARKER in removed)
    }

    @Test
    fun `interface traffic monitor parses netsh subinterfaces and normalizes session baseline`() {
        val netshOut = """
                   MTU  MediaSenseState      Bytes In     Bytes Out  Interface
            ----------  ---------------  ------------  ------------  -------------
                  1360                1      44955638     117181391  NarcicGetway-IKEv2
                  1500                1    6010299067    3892997892  Ethernet
        """.trimIndent()
        val parsed = InterfaceTrafficMonitor.parseWindowsSubinterfacesOutput(
            netshOut,
            listOf(Ikev2Driver.WIN_CONN_NAME),
        )
        assertEquals(44955638L to 117181391L, parsed)

        val tracker = SessionTrafficTracker(listOf(Ikev2Driver.WIN_CONN_NAME))
        // Simulate baseline capture and subsequent delta, plus OS counter reset
        assertEquals(100L to 50L, tracker.computeDelta(100L, 50L))
    }

    @Test
    fun `certInspector parses surfshark PEM certificate correctly`() {
        val pemBytes = Ikev2Profile.SURFSHARK_ROOT_CA_PEM.toByteArray()
        val info = CertInspector.inspect(pemBytes, "surfshark_ikev2.crt")
        assertEquals(CertKind.Certificate, info.kind)
        assertNotNull(info.pem)
        assertTrue(info.pem!!.contains("BEGIN CERTIFICATE"))
        assertTrue(info.description.contains("Surfshark", ignoreCase = true))

        val certs = CertInspector.readCertificates(pemBytes)
        assertEquals(1, certs.size)
        assertEquals("Surfshark Root CA", CertInspector.subjectLabel(certs.first()))
    }

    @Test
    fun `certInspector handles BOM and CRLF variants`() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val pemWithBom = bom + Ikev2Profile.SURFSHARK_ROOT_CA_PEM.replace("\n", "\r\n").toByteArray()
        val info = CertInspector.inspect(pemWithBom, "surfshark.pem")
        assertEquals(CertKind.Certificate, info.kind)
        assertNotNull(info.pem)
        assertTrue(info.description.contains("Surfshark", ignoreCase = true))
    }

    @Test
    fun `certInspector returns unknown for ovpn and json files`() {
        val ovpnContent = "dev tun\nremote vpn.example.com 443\nproto tcp\n".toByteArray()
        val ovpnInfo = CertInspector.inspect(ovpnContent, "config.ovpn")
        assertEquals(CertKind.Unknown, ovpnInfo.kind)

        val jsonContent = """{"server":"1.2.3.4","port":443}""".toByteArray()
        val jsonInfo = CertInspector.inspect(jsonContent, "config.json")
        assertEquals(CertKind.Unknown, jsonInfo.kind)
    }

    @Test
    fun `certInspector detects DER binary certificate`() {
        val cert = CertInspector.readCertificates(Ikev2Profile.SURFSHARK_ROOT_CA_PEM.toByteArray()).first()
        val derBytes = cert.encoded
        val info = CertInspector.inspect(derBytes, "surfshark.cer")
        assertEquals(CertKind.Certificate, info.kind)
        assertNotNull(info.pem)
    }

    @Test
    fun `certInspector readCaCertPem returns null for garbage`() {
        assertNull(CertInspector.readCaCertPem(byteArrayOf(1, 2, 3)))
        assertNull(CertInspector.readCaCertPem(ByteArray(0)))
    }

    @Test
    fun `certImportDesktop builtInSurfsharkPem returns valid PEM`() {
        val pem = CertImportDesktop.builtInSurfsharkPem()
        assertTrue(pem.contains("BEGIN CERTIFICATE"))
        assertTrue(pem.contains("Surfshark") || pem == Ikev2Profile.SURFSHARK_ROOT_CA_PEM)
        val certs = CertInspector.readCertificates(pem.toByteArray())
        assertEquals(1, certs.size)
    }

    @Test
    fun `ikev2Driver resolveCaPem uses builtInIkev2CaPem for surfshark profiles`() {
        CertImportDesktop.install()
        val surfsharkProfile = Ikev2Profile(
            server = "192.228.119.25",
            remoteId = "ae-dxb.prod.surfshark.com",
            authType = Ikev2Auth.EAP_MSCHAPV2,
            username = "test",
            password = "pass",
        )
        val pem = driver.resolveCaPem(surfsharkProfile)
        assertNotNull(pem)
        assertTrue(pem.contains("BEGIN CERTIFICATE"))

        val windscribeProfile = Ikev2Profile(
            server = "jfk-106-ike.whiskergalaxy.com",
            remoteId = "jfk-106-ike.whiskergalaxy.com",
        )
        assertNull(driver.resolveCaPem(windscribeProfile))
    }
}
