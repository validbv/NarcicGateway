package dev.valid7996.narcicgeteway.desktop.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SystemProxyTest {
    @Test
    fun windowsServerNamesTheSocksPort() {
        // A bare "host:port" would be taken for an HTTP proxy and nothing would load through a SOCKS port.
        assertEquals("socks=127.0.0.1:10808", SystemProxy.windowsServer("127.0.0.1", 10808, null))
        assertEquals(
            "http=127.0.0.1:10809;https=127.0.0.1:10809;socks=127.0.0.1:10808",
            SystemProxy.windowsServer("127.0.0.1", 10808, 10809),
        )
    }

    @Test
    fun registryValuesAreReadBack() {
        val out = """
            HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Internet Settings
                ProxyServer    REG_SZ    corp-proxy:8080
        """.trimIndent()
        assertEquals("REG_SZ" to "corp-proxy:8080", SystemProxy.parseRegValue(out, "ProxyServer"))
        assertEquals("REG_DWORD" to "0x1", SystemProxy.parseRegValue("    ProxyEnable    REG_DWORD    0x1", "ProxyEnable"))
        assertEquals("REG_SZ" to "localhost;<local>", SystemProxy.parseRegValue("    ProxyOverride    REG_SZ    localhost;<local>", "ProxyOverride"))
        assertNull(SystemProxy.parseRegValue("ERROR: The system was unable to find the specified registry key or value.", "ProxyServer"))
    }

    @Test
    fun macProxyStateIsParsed() {
        val on = SystemProxy.parseNetworksetup("Enabled: Yes\nServer: 10.1.1.1\nPort: 3128\nAuthenticated Proxy Enabled: 0")
        assertEquals(Triple(true, "10.1.1.1", "3128"), on)
        val off = SystemProxy.parseNetworksetup("Enabled: No\nServer: \nPort: 0\nAuthenticated Proxy Enabled: 0")
        assertEquals(Triple(false, "", "0"), off)
    }

    @Test
    fun macServiceIsFoundByItsDevice() {
        val ports = """
            Hardware Port: Ethernet Adapter (en4)
            Device: en4
            Ethernet Address: aa:bb

            Hardware Port: Wi-Fi
            Device: en0
            Ethernet Address: cc:dd
        """.trimIndent()
        assertEquals("Wi-Fi", SystemProxy.serviceOfDevice(ports, "en0"))
        assertEquals("Ethernet Adapter (en4)", SystemProxy.serviceOfDevice(ports, "en4"))
        assertNull(SystemProxy.serviceOfDevice(ports, "en9"))
    }

    @Test
    fun engineOutputLevelsAreRecognised() {
        assertEquals('W', DesktopLog.levelOf("2024/05/01 10:00:00 [Warning] core: something"))
        assertEquals('E', DesktopLog.levelOf("2024/05/01 10:00:00 [Error] failed to dial"))
        assertEquals('E', DesktopLog.levelOf("+0330 2024-05-01 10:00:00 ERROR outbound/wireguard: handshake"))
        assertEquals('D', DesktopLog.levelOf("DEBUG something"))
        assertEquals('I', DesktopLog.levelOf("Xray 1.8 started"))
    }
}
