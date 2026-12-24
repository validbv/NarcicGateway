package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.desktop.sys.DesktopInstalledApps
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.PerAppTunConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DesktopPerAppTunTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun root(config: String): JsonObject = json.parseToJsonElement(config).jsonObject
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.objs(key: String): List<JsonObject> =
        (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
    private fun JsonObject.strs(key: String): List<String> =
        (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()

    @Test
    fun `include mode routes only selected processes to the engine socks`() {
        val selections = listOf(
            "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe",
            "Telegram",
        )
        val config = PerAppTunConfig.build(
            socksPort = 10808,
            mtu = 1420,
            bypassMode = false,
            selections = selections,
            bypassIpv4s = listOf("203.0.113.7", "not-an-ip"),
            os = HostOs.WINDOWS,
        )
        assertEquals(emptyList(), PerAppTunConfig.validate(config, bypassMode = false, selections, HostOs.WINDOWS))

        val root = root(config)
        val tun = root.objs("inbounds").single { it.str("type") == "tun" }
        assertEquals("NarcicTun", tun.str("interface_name"))
        assertEquals("true", tun.str("auto_route"))
        assertEquals(listOf("172.19.0.1/30"), tun.strs("address"))

        val socks = root.objs("outbounds").single { it.str("tag") == "proxy" }
        assertEquals("socks", socks.str("type"))
        assertEquals("127.0.0.1", socks.str("server"))
        assertEquals("10808", socks.str("server_port"))

        val route = root["route"]!!.jsonObject
        assertEquals("direct", route.str("final"))
        assertEquals("true", route.str("auto_detect_interface"))
        val rules = route.objs("rules")

        val pathRule = rules.single { it.strs("process_path").isNotEmpty() && it.str("outbound") == "proxy" }
        assertEquals(
            listOf("C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe"),
            pathRule.strs("process_path"),
        )
        val nameRule = rules.single {
            it.str("outbound") == "proxy" && "chrome.exe" in it.strs("process_name")
        }
        assertTrue("Telegram.exe" in nameRule.strs("process_name"), "bare names gain .exe on Windows")

        // Engine processes and the server endpoint stay direct, before the
        // selected-app rules, so the tunnel can never swallow its own core.
        val coreRule = rules.single { "xray.exe" in it.strs("process_name") }
        assertEquals("direct", coreRule.str("outbound"))
        assertTrue(rules.indexOf(coreRule) < rules.indexOf(pathRule))
        val bypassRule = rules.single { it.strs("ip_cidr").contains("203.0.113.7/32") }
        assertEquals("direct", bypassRule.str("outbound"))
        assertTrue(rules.none { it.strs("ip_cidr").any { cidr -> "not-an-ip" in cidr } })

        // DNS is hijacked and split by the same process rules.
        assertTrue(rules.any { it.str("action") == "hijack-dns" })
        val dns = root["dns"]!!.jsonObject
        assertEquals("dns-direct", dns.objs("servers").first().str("tag"), "first DNS server is the default")
        val dnsProcessRule = dns.objs("rules").single { "chrome.exe" in it.strs("process_name") }
        assertEquals("dns-remote", dnsProcessRule.str("server"))
        val remote = dns.objs("servers").single { it.str("tag") == "dns-remote" }
        assertEquals("proxy", remote.str("detour"))
    }

    @Test
    fun `bypass mode routes everything except selected processes`() {
        val selections = listOf("/Applications/Safari.app/Contents/MacOS/Safari")
        val config = PerAppTunConfig.build(
            socksPort = 10809,
            mtu = 9000,
            bypassMode = true,
            selections = selections,
            enableIpv6 = true,
            os = HostOs.MACOS,
        )
        assertEquals(emptyList(), PerAppTunConfig.validate(config, bypassMode = true, selections, HostOs.MACOS))

        val root = root(config)
        val tun = root.objs("inbounds").single { it.str("type") == "tun" }
        assertEquals(null, tun.str("interface_name"), "macOS picks its own utun<N>")
        assertEquals("1500", tun.str("mtu"), "mtu is clamped")
        assertTrue("fdfe:dcba:9876::1/126" in tun.strs("address"))

        val route = root["route"]!!.jsonObject
        assertEquals("proxy", route.str("final"))
        val rules = route.objs("rules")
        assertTrue(
            rules.any {
                it.str("outbound") == "direct" &&
                    "/Applications/Safari.app/Contents/MacOS/Safari" in it.strs("process_path")
            },
        )
        assertTrue(rules.any { it.str("outbound") == "direct" && "Safari" in it.strs("process_name") })

        val dns = root["dns"]!!.jsonObject
        assertEquals("dns-remote", dns.objs("servers").first().str("tag"), "first DNS server is the default")
        assertTrue(dns.objs("rules").none { it.str("action") == "reject" }, "AAAA stays when IPv6 is on")
    }

    @Test
    fun `linux interface name and empty selection handling`() {
        val config = PerAppTunConfig.build(
            socksPort = 10810,
            mtu = 1280,
            bypassMode = false,
            selections = listOf("/usr/bin/firefox"),
            os = HostOs.LINUX,
        )
        val tun = root(config).objs("inbounds").single()
        assertEquals("narcictun0", tun.str("interface_name"))

        assertFailsWith<IllegalArgumentException> {
            PerAppTunConfig.build(10810, 1420, bypassMode = false, selections = emptyList(), os = HostOs.LINUX)
        }
        assertFailsWith<IllegalArgumentException> {
            PerAppTunConfig.build(0, 1420, bypassMode = false, selections = listOf("firefox"), os = HostOs.LINUX)
        }
        val problems = PerAppTunConfig.validate(config, bypassMode = true, listOf("/usr/bin/firefox"), HostOs.LINUX)
        assertTrue(problems.isNotEmpty(), "a config built for include mode must not validate as bypass")
    }

    @Test
    fun `classify splits paths and names and de-duplicates`() {
        val selection = PerAppTunConfig.classify(
            listOf(
                "  \"C:\\Apps\\My App\\app.exe\" ",
                "app.exe",
                "chrome",
                "",
                "/usr/bin/firefox",
            ),
            HostOs.WINDOWS,
        )
        assertEquals(listOf("C:\\Apps\\My App\\app.exe", "/usr/bin/firefox"), selection.processPaths)
        assertEquals(listOf("app.exe", "chrome.exe", "firefox.exe"), selection.processNames)
    }

    @Test
    fun `windows registry, macos plist and linux desktop parsing`() {
        val names = """
            HKEY_LOCAL_MACHINE\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\Chrome
                DisplayName    REG_SZ    Google Chrome

            HKEY_LOCAL_MACHINE\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\NoExe
                DisplayName    REG_SZ    Iconless App
        """.trimIndent()
        val icons = """
            HKEY_LOCAL_MACHINE\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\Chrome
                DisplayIcon    REG_SZ    C:\Program Files\Google\Chrome\Application\chrome.exe,0

            HKEY_LOCAL_MACHINE\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\NoExe
                DisplayIcon    REG_SZ    C:\Apps\icon.ico
        """.trimIndent()
        val apps = DesktopInstalledApps.parseWindowsRegistry(names, icons)
        assertEquals(1, apps.size)
        assertEquals("Google Chrome", apps.single().label)
        assertEquals("C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe", apps.single().packageName)

        assertEquals(
            "Safari",
            DesktopInstalledApps.parsePlistExecutable(
                "<dict><key>CFBundleExecutable</key><string>Safari</string></dict>",
            ),
        )
        assertEquals(null, DesktopInstalledApps.parsePlistExecutable("<dict/>"))

        val desktop = DesktopInstalledApps.parseDesktopEntry(
            """
            [Desktop Entry]
            Name=Firefox
            Exec=env MOZ_ENABLE_WAYLAND=1 /usr/bin/firefox %u
            Categories=Network;WebBrowser;
            """.trimIndent(),
        )
        assertEquals("Firefox", desktop?.label)
        assertEquals("/usr/bin/firefox", desktop?.packageName)
        assertEquals(
            null,
            DesktopInstalledApps.parseDesktopEntry(
                "[Desktop Entry]\nName=Hidden\nExec=/usr/bin/hidden\nNoDisplay=true\n",
            ),
        )
        assertEquals("code", DesktopInstalledApps.desktopExecCommand("code --new-window %F"))
    }

    @Test
    fun `system paths are flagged per OS`() {
        assertTrue(DesktopInstalledApps.isSystemPath("C:\\Windows\\System32\\svchost.exe", HostOs.WINDOWS))
        assertTrue(DesktopInstalledApps.isSystemPath("/System/Library/CoreServices/Finder.app/Contents/MacOS/Finder", HostOs.MACOS))
        assertTrue(DesktopInstalledApps.isSystemPath("/usr/lib/systemd/systemd", HostOs.LINUX))
        assertEquals(false, DesktopInstalledApps.isSystemPath("/usr/bin/firefox", HostOs.LINUX))
        assertEquals(false, DesktopInstalledApps.isSystemPath("C:\\Program Files\\App\\app.exe", HostOs.WINDOWS))
    }
}
