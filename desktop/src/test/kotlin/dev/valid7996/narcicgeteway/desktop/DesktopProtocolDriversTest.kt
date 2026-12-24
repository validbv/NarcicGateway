package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.desktop.engines.Ikev2Driver
import dev.valid7996.narcicgeteway.desktop.engines.ProtocolCommandResult
import dev.valid7996.narcicgeteway.desktop.engines.SoftEtherNativeDriver
import dev.valid7996.narcicgeteway.desktop.engines.SstpDriver
import dev.valid7996.narcicgeteway.desktop.engines.UnixProcessHandle
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.domain.config.Ikev2Auth
import dev.valid7996.narcicgeteway.domain.config.Ikev2Profile
import dev.valid7996.narcicgeteway.domain.config.SstpProfile
import dev.valid7996.narcicgeteway.domain.softether.SoftEtherProfile
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopProtocolDriversTest {

    // ------------------------------------------------------------ IKEv2 macOS

    @Test
    fun `mac ikev2 profile contains eap credentials remote id and bundled ca`() {
        val driver = Ikev2Driver({ _, _, _ -> ProtocolCommandResult(0, "") }, {})
        val profile = Ikev2Profile(
            server = "nl-ams.prod.surfshark.com",
            remoteId = "nl-ams.prod.surfshark.com",
            username = "user&name",
            password = "p<ss>word",
            caCertPem = Ikev2Profile.SURFSHARK_ROOT_CA_PEM,
        )
        val xml = driver.buildMacProfileXml(profile)
        assertTrue("<key>VPNType</key><string>IKEv2</string>" in xml)
        assertTrue("<key>UserDefinedName</key><string>NarcicGetway-IKEv2</string>" in xml)
        assertTrue("<key>ExtendedAuthEnabled</key><integer>1</integer>" in xml)
        assertTrue("user&amp;name" in xml, "username must be XML-escaped")
        assertTrue("p&lt;ss&gt;word" in xml, "password must be XML-escaped")
        assertTrue("<key>ServerCertificateCommonName</key>" in xml)
        assertTrue("com.apple.security.root" in xml, "CA payload must be bundled")
        // Deterministic: same profile -> identical profile (no reinstall churn),
        // changed credential -> different fingerprint.
        assertEquals(xml, driver.buildMacProfileXml(profile))
        assertFalse(
            driver.macProfileFingerprint(profile) ==
                driver.macProfileFingerprint(profile.copy(password = "other")),
        )
    }

    @Test
    fun `mac ikev2 psk profile uses shared secret`() {
        val driver = Ikev2Driver({ _, _, _ -> ProtocolCommandResult(0, "") }, {})
        val xml = driver.buildMacProfileXml(
            Ikev2Profile(
                server = "203.0.113.10",
                remoteId = "203.0.113.10",
                authType = Ikev2Auth.PSK,
                psk = "shared-secret",
            ),
        )
        assertTrue("<key>AuthenticationMethod</key><string>SharedSecret</string>" in xml)
        assertTrue("<string>shared-secret</string>" in xml)
        assertFalse("ServerCertificateCommonName" in xml, "no cert CN for an IP remote id")
    }

    @Test
    fun `mac scutil status and list parsing`() {
        val driver = Ikev2Driver({ _, _, _ -> ProtocolCommandResult(0, "") }, {})
        assertEquals(Ikev2Driver.MacVpnStatus.CONNECTED, driver.parseMacStatus("Connected\nExtended Status..."))
        assertEquals(Ikev2Driver.MacVpnStatus.CONNECTING, driver.parseMacStatus("Connecting"))
        assertEquals(Ikev2Driver.MacVpnStatus.DISCONNECTED, driver.parseMacStatus("Disconnected"))
        assertEquals(
            Ikev2Driver.MacVpnStatus.MISSING,
            driver.parseMacStatus("No such key", exitCode = 1),
        )
        val list = """
            Available network connection services in the current set (*=enabled):
            * (Connected)     1234-ABCD  PPP --> L2TP  "Other"  [PPP:L2TP]
            * (Disconnected)  5678-EFGH  VPN --> IKEv2  "NarcicGetway-IKEv2"  [VPN:IKEv2]
        """.trimIndent()
        assertEquals(
            Ikev2Driver.MacVpnStatus.DISCONNECTED,
            driver.parseMacServiceList(list),
        )
        assertEquals(listOf("scutil", "--nc", "start", "NarcicGetway-IKEv2"), driver.macStartCommand())
        assertEquals(listOf("scutil", "--nc", "stop", "NarcicGetway-IKEv2"), driver.macStopCommand())
    }

    @Test
    fun `mac ikev2 starts installed profile with scutil and waits for connected`() {
        val dir = Files.createTempDirectory("ike-mac").toFile()
        try {
            val profile = Ikev2Profile(
                server = "vpn.example.com",
                remoteId = "vpn.example.com",
                username = "alice",
                password = "secret",
            )
            val commands = mutableListOf<List<String>>()
            var started = false
            val driver = Ikev2Driver(
                commandRunner = { command, _, _ ->
                    commands += command
                    when {
                        command == listOf("scutil", "--nc", "start", "NarcicGetway-IKEv2") -> {
                            started = true
                            ProtocolCommandResult(0, "")
                        }
                        command.take(3) == listOf("scutil", "--nc", "status") ->
                            ProtocolCommandResult(0, if (started) "Connected" else "Disconnected")
                        else -> ProtocolCommandResult(0, "")
                    }
                },
                sleeper = {},
            )
            // Simulate the profile already installed for this exact profile.
            File(dir, "mac-profile.fingerprint").writeText(driver.macProfileFingerprint(profile))
            val result = driver.connectMacos(profile, dir, installWaitMs = 10, connectWaitMs = 1_000)
            assertTrue(result.isSuccess, "expected success, got ${result.exceptionOrNull()}")
            assertTrue(commands.any { it == listOf("scutil", "--nc", "start", "NarcicGetway-IKEv2") })
            assertFalse(commands.any { it.firstOrNull() == "open" }, "installed profile must not reopen")
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `mac ikev2 opens profile then auto starts after install`() {
        val dir = Files.createTempDirectory("ike-mac-install").toFile()
        try {
            val profile = Ikev2Profile(
                server = "vpn.example.com",
                remoteId = "vpn.example.com",
                username = "alice",
                password = "secret",
            )
            var installed = false
            var started = false
            val driver = Ikev2Driver(
                commandRunner = { command, _, _ ->
                    when {
                        command.firstOrNull() == "open" -> {
                            installed = true
                            ProtocolCommandResult(0, "")
                        }
                        command == listOf("scutil", "--nc", "start", "NarcicGetway-IKEv2") -> {
                            started = true
                            ProtocolCommandResult(0, "")
                        }
                        command.take(3) == listOf("scutil", "--nc", "status") -> when {
                            started -> ProtocolCommandResult(0, "Connected")
                            installed -> ProtocolCommandResult(0, "Disconnected")
                            else -> ProtocolCommandResult(1, "No such key")
                        }
                        command == listOf("scutil", "--nc", "list") ->
                            ProtocolCommandResult(0, if (installed) "* (Disconnected) x \"NarcicGetway-IKEv2\"" else "")
                        else -> ProtocolCommandResult(0, "")
                    }
                },
                sleeper = {},
            )
            val result = driver.connectMacos(profile, dir, installWaitMs = 5_000, connectWaitMs = 1_000)
            assertTrue(result.isSuccess, "expected success, got ${result.exceptionOrNull()}")
            assertTrue(File(dir, "mac-profile.fingerprint").exists())
            assertFalse(
                File(dir, "narcic-ikev2.mobileconfig").exists(),
                "secret-bearing profile copy must be deleted after connect",
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    // ------------------------------------------------------------ SSTP unix/mac

    private fun sstpDriver(
        finder: (String) -> File? = { File("/usr/sbin/$it") },
    ): SstpDriver = SstpDriver(
        commandRunner = { _, _, _ -> ProtocolCommandResult(0, "--save-server-route") },
        processStarter = { _, _ ->
            object : UnixProcessHandle {
                override val isAlive: Boolean = false
                override fun stop() = Unit
                override fun recentOutput(maxLines: Int): String = ""
            }
        },
        executableFinder = finder,
        sleeper = {},
    )

    @Test
    fun `sstp unix command keeps password out of argv and verifies certificate on mac`() {
        val driver = sstpDriver()
        val profile = SstpProfile(
            server = "sstp.example.com",
            username = "alice",
            password = "super-secret",
            acceptAllCertificates = false,
        )
        val options = File("/tmp/narcic-test/sstp-ppp.options")
        val command = driver.buildSstpcCommand(
            profile = profile,
            sstpc = File("/opt/homebrew/sbin/sstpc"),
            optionsFile = options,
            caFile = null,
            isMacos = true,
            supportsSaveServerRoute = true,
        )
        assertFalse(command.any { "super-secret" in it }, "password must not be in argv: $command")
        assertFalse("--password" in command)
        assertFalse("--cert-warn" in command, "macOS experimental SSTP must verify certificates")
        assertTrue("--save-server-route" in command)
        assertEquals(listOf("file", options.absolutePath), command.takeLast(2))

        val pppOptions = driver.buildPppOptions(profile, mtu = 1360, isMacos = true)
        assertTrue("password \"super-secret\"" in pppOptions)
        assertTrue("require-mschap-v2" in pppOptions)
        assertTrue("replacedefaultroute" in pppOptions)
        assertTrue("usepeerdns" in pppOptions)
    }

    @Test
    fun `sstp mac refuses trust-all profile with clear fallback`() {
        val driver = sstpDriver()
        val profile = SstpProfile(
            server = "sstp.example.com",
            username = "alice",
            password = "secret",
            acceptAllCertificates = true,
        )
        val error = driver.validateUnixProfile(profile, isMacos = true)
        assertTrue(error != null && "IKEv2" in error && "OpenVPN" in error, "got: $error")
        // Same profile with a custom CA verifies against that CA instead.
        assertEquals(
            null,
            driver.validateUnixProfile(profile.copy(customCaPem = "-----BEGIN CERTIFICATE-----"), isMacos = true),
        )
        // Linux keeps the explicit trust-all setting.
        assertEquals(null, driver.validateUnixProfile(profile, isMacos = false))
    }

    @Test
    fun `sstp mac missing sstpc gives install and fallback message`() {
        val driver = sstpDriver(finder = { null })
        val dir = Files.createTempDirectory("sstp-mac").toFile()
        try {
            val result = driver.connectUnix(
                SstpProfile(
                    server = "sstp.example.com",
                    username = "alice",
                    password = "secret",
                    acceptAllCertificates = false,
                ),
                dir,
                mtu = 1360,
                isMacos = true,
                waitMs = 10,
            )
            val message = result.exceptionOrNull()?.message.orEmpty()
            assertTrue(result.isFailure)
            assertTrue("brew install sstp-client" in message, message)
            assertTrue("OpenVPN" in message, message)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `sstp wrapper script cleans routes dns and secret options`() {
        val driver = sstpDriver()
        val dir = File("/tmp/narcic-test")
        val plan = SstpDriver.UnixSstpPlan(
            command = listOf("osascript"),
            sstpcCommand = listOf("/opt/homebrew/sbin/sstpc", "sstp.example.com", "file", "/tmp/narcic-test/sstp-ppp.options"),
            scriptFile = File(dir, "sstp-root-wrapper.sh"),
            optionsFile = File(dir, "sstp-ppp.options"),
            caFile = null,
            readyFile = File(dir, "sstp.ready"),
            errorFile = File(dir, "sstp.error"),
            stopFile = File(dir, "sstp.stop"),
            logFile = File(dir, "sstp.log"),
        )
        val script = driver.buildUnixWrapperScript(plan, isMacos = true)
        assertTrue("trap cleanup EXIT" in script)
        assertTrue("route -n delete default" in script)
        assertTrue("networksetup -setdnsservers" in script, "DNS snapshot/restore expected")
        assertTrue("rm -f" in script && "sstp-ppp.options" in script)
        assertFalse("super-secret" in script)
    }

    @Test
    fun `sstp status parsers read ppp interface default route and peer dns`() {
        val driver = sstpDriver()
        val ifconfig = """
            en0: flags=8863<UP,BROADCAST> mtu 1500
                inet 192.168.1.20 netmask 0xffffff00
            ppp0: flags=8051<UP,POINTOPOINT,RUNNING> mtu 1360
                inet 10.8.0.2 --> 10.8.0.1 netmask 0xff000000
        """.trimIndent()
        assertEquals("ppp0", driver.parsePppInterface(ifconfig))
        assertEquals(
            "ppp0",
            driver.parseDefaultRouteInterface("   route to: default\n    interface: ppp0\n"),
        )
        assertEquals(
            "ppp0",
            driver.parseDefaultRouteInterface("default dev ppp0 proto static scope link"),
        )
        assertEquals(
            listOf("1.1.1.1", "9.9.9.9"),
            driver.parsePeerDns("primary   DNS address 1.1.1.1\nsecondary DNS address 9.9.9.9"),
        )
    }

    // ------------------------------------------------------------ SoftEther

    private fun softEtherDriver(
        hostOs: HostOs = HostOs.LINUX,
        finder: (String) -> File? = { File("/usr/local/vpnclient/$it") },
        runner: (List<String>, Long, String?) -> ProtocolCommandResult =
            { _, _, _ -> ProtocolCommandResult(0, "") },
    ): SoftEtherNativeDriver = SoftEtherNativeDriver(
        commandRunner = runner,
        executableFinder = finder,
        sleeper = {},
        hostOs = hostOs,
    )

    @Test
    fun `softether vpncmd commands keep password on stdin only`() {
        val driver = softEtherDriver()
        val profile = SoftEtherProfile(
            hostName = "vpn.example.com",
            ip = "203.0.113.5",
            sslPort = 443,
            hub = "MYHUB",
            username = "alice",
            password = "super-secret",
        )
        val vpncmd = File("/usr/local/vpnclient/vpncmd")
        val create = driver.accountCreateCommand(vpncmd, profile)
        assertTrue("/SERVER:203.0.113.5:443" in create)
        assertTrue("/HUB:MYHUB" in create)
        assertTrue("/USERNAME:alice" in create)
        assertTrue("/NICNAME:NARCIC" in create)
        assertFalse(create.any { "super-secret" in it })

        val passwordCommand = driver.accountPasswordCommand(vpncmd)
        assertFalse(passwordCommand.any { "super-secret" in it }, "password must not be in argv")
        assertEquals("super-secret\nsuper-secret\n", driver.accountPasswordStdin(profile))
    }

    @Test
    fun `softether account status and nic parsing`() {
        val driver = softEtherDriver()
        val connected = """
            AccountStatusGet command - Get Current VPN Connection Setting Status
            Item                              |Value
            ----------------------------------+--------------------------------
            VPN Connection Setting Name       |NarcicGetway
            Session Status                    |Connection Completed (Session Established)
        """.trimIndent()
        assertEquals(SoftEtherNativeDriver.AccountStatus.CONNECTED, driver.parseAccountStatus(connected))

        val list = """
            VPN Connection Setting Name |Other
            Status                      |Connected
            VPN Connection Setting Name |NarcicGetway
            Status                      |Retrying
        """.trimIndent()
        assertEquals(SoftEtherNativeDriver.AccountStatus.CONNECTING, driver.parseAccountStatus(list))

        val nics = """
            Virtual Network Adapter Name |VPN
            Virtual Network Adapter Name |NARCIC
        """.trimIndent()
        assertEquals(setOf("VPN", "NARCIC"), driver.parseNicNames(nics))
    }

    @Test
    fun `softether mac fallback explains tap and openvpn l2tp alternative`() {
        val driver = softEtherDriver(hostOs = HostOs.MACOS)
        val result = driver.connect(
            SoftEtherProfile(hostName = "vpn.example.com", ip = "203.0.113.5", sslPort = 443),
        )
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue(result.isFailure)
        assertTrue("TAP" in message && "utun" in message, message)
        assertTrue("OpenVPN" in message && "L2TP/IPsec" in message, message)
    }

    @Test
    fun `softether missing native client is a clear optional error`() {
        val driver = softEtherDriver(finder = { null })
        val result = driver.connect(
            SoftEtherProfile(hostName = "vpn.example.com", ip = "203.0.113.5", sslPort = 443),
        )
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue(result.isFailure)
        assertTrue("not installed" in message, message)
        assertTrue("OpenVPN" in message, message)
    }

    @Test
    fun `softether windows adapter ipv4 detection ignores link local`() {
        val driver = softEtherDriver(hostOs = HostOs.WINDOWS)
        val noDhcp = """
            Ethernet adapter NARCIC:
               IPv4 Address. . . . . . . . . . . : 169.254.10.20
            Wireless LAN adapter Wi-Fi:
               IPv4 Address. . . . . . . . . . . : 192.168.1.20
        """.trimIndent()
        assertFalse(driver.parseWindowsAdapterHasIpv4(noDhcp))
        val dhcp = """
            Ethernet adapter NARCIC:
               IPv4 Address. . . . . . . . . . . : 192.168.30.10
        """.trimIndent()
        assertTrue(driver.parseWindowsAdapterHasIpv4(dhcp))
    }

    @Test
    fun `softether linux connect drives vpncmd account lifecycle and dhcp`() {
        val commands = mutableListOf<List<String>>()
        var passwordStdin: String? = null
        val driver = softEtherDriver(
            runner = { command, _, stdin ->
                commands += command
                when {
                    "AccountPasswordSet" in command -> {
                        passwordStdin = stdin
                        ProtocolCommandResult(0, "The command completed successfully.")
                    }
                    "VersionGet" in command -> ProtocolCommandResult(0, "Version |4.44")
                    "NicList" in command -> ProtocolCommandResult(
                        0,
                        "Virtual Network Adapter Name |NARCIC",
                    )
                    "AccountStatusGet" in command -> ProtocolCommandResult(
                        0,
                        "Session Status |Connection Completed (Session Established)",
                    )
                    command.take(3) == listOf("nmcli", "device", "connect") ->
                        ProtocolCommandResult(0, "Device successfully activated")
                    command.take(2) == listOf("ip", "-o") ->
                        ProtocolCommandResult(0, "5: vpn_narcic    inet 192.168.30.10/24 scope global vpn_narcic")
                    command.take(4) == listOf("ip", "-4", "route", "show") ->
                        ProtocolCommandResult(0, "default via 192.168.30.1 dev vpn_narcic proto dhcp metric 100")
                    else -> ProtocolCommandResult(0, "The command completed successfully.")
                }
            },
        )
        val result = driver.connect(
            SoftEtherProfile(
                hostName = "vpn.example.com",
                ip = "203.0.113.5",
                sslPort = 443,
                hub = "MYHUB",
                username = "alice",
                password = "super-secret",
            ),
        )
        assertTrue(result.isSuccess, "expected success, got ${result.exceptionOrNull()}")
        assertEquals("super-secret\nsuper-secret\n", passwordStdin)
        assertFalse(commands.flatten().any { "super-secret" in it }, "password leaked into argv")
        assertTrue(commands.any { "AccountCreate" in it })
        assertTrue(commands.any { "AccountConnect" in it })
        assertTrue(driver.isConnected())

        driver.disconnect()
        assertTrue(commands.any { "AccountDisconnect" in it })
        assertTrue(commands.any { "AccountDelete" in it }, "temporary account must be deleted")
        assertFalse(driver.isConnected())
    }
}
