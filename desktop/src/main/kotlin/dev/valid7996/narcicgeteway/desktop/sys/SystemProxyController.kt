package dev.valid7996.narcicgeteway.desktop.sys

import dev.valid7996.narcicgeteway.core.LogBus
import java.io.File
import java.util.concurrent.TimeUnit

object SystemProxyController {
    private const val TAG = "SystemProxy"
    private val lockFile: File get() = File(HostOs.runtimeDir(), "system-proxy.active")
    private const val BYPASS_LIST =
        "localhost;127.*;10.*;172.16.*;172.17.*;172.18.*;172.19.*;172.20.*;172.21.*;172.22.*;172.23.*;172.24.*;172.25.*;172.26.*;172.27.*;172.28.*;172.29.*;172.30.*;172.31.*;192.168.*;<local>"

    @Volatile
    var isApplied: Boolean = false
        private set

    fun recoverIfDirty() {
        if (lockFile.exists()) {
            LogBus.append("I/$TAG recovering stale system proxy from previous session")
            clear()
        }
    }

    /**
     * Clears the OS proxy if we applied it OR if Windows still has ProxyEnable=1 pointing at loopback
     * (e.g., stale proxy left behind when switching to TUN/VPN mode).
     */
    fun clearIfLocalProxyActive() {
        if (isApplied || lockFile.exists()) {
            clear()
            return
        }
        if (HostOs.current == HostOs.WINDOWS) {
            val regKey = """HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings"""
            val enableOut = execOutput(listOf("reg", "query", regKey, "/v", "ProxyEnable")).orEmpty()
            val serverOut = execOutput(listOf("reg", "query", regKey, "/v", "ProxyServer")).orEmpty()
            val enabled = enableOut.contains("0x1")
            val isLoopback = serverOut.contains("127.0.0.1") || serverOut.contains("localhost", ignoreCase = true)
            if (enabled && isLoopback) {
                LogBus.append("I/$TAG clearing stale loopback Windows proxy")
                clear()
            }
        }
    }

    fun enable(httpPort: Int, socksPort: Int? = null): Boolean {
        return when (HostOs.current) {
            HostOs.WINDOWS -> enableWindows(httpPort)
            HostOs.MACOS -> enableMacos(httpPort, socksPort)
            HostOs.LINUX -> enableLinux(httpPort, socksPort)
        }.also { ok ->
            isApplied = ok
            if (ok) {
                runCatching { lockFile.writeText("$httpPort:${socksPort ?: 0}") }
                LogBus.append("I/$TAG enabled (127.0.0.1:$httpPort)")
            } else {
                LogBus.append("W/$TAG failed to apply system proxy on port $httpPort")
            }
        }
    }

    fun clear(): Boolean {
        val ok = when (HostOs.current) {
            HostOs.WINDOWS -> clearWindows()
            HostOs.MACOS -> clearMacos()
            HostOs.LINUX -> clearLinux()
        }
        isApplied = false
        runCatching { lockFile.delete() }
        if (ok) LogBus.append("I/$TAG cleared")
        return ok
    }

    private fun enableWindows(httpPort: Int): Boolean {
        val regKey = """HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings"""
        val r1 = exec(listOf("reg", "add", regKey, "/v", "ProxyEnable", "/t", "REG_DWORD", "/d", "1", "/f"))
        val r2 = exec(listOf("reg", "add", regKey, "/v", "ProxyServer", "/t", "REG_SZ", "/d", "127.0.0.1:$httpPort", "/f"))
        val r3 = exec(listOf("reg", "add", regKey, "/v", "ProxyOverride", "/t", "REG_SZ", "/d", BYPASS_LIST, "/f"))
        notifyWindowsWinInet()
        return r1 && r2 && r3
    }

    private fun clearWindows(): Boolean {
        val regKey = """HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings"""
        val r1 = exec(listOf("reg", "add", regKey, "/v", "ProxyEnable", "/t", "REG_DWORD", "/d", "0", "/f"))
        exec(listOf("reg", "delete", regKey, "/v", "ProxyServer", "/f"))
        notifyWindowsWinInet()
        return r1
    }

    private fun notifyWindowsWinInet() {
        val script = """
            Add-Type -Namespace Win32 -Name WinINet -MemberDefinition '[System.Runtime.InteropServices.DllImport("wininet.dll", SetLastError=true)] public static extern bool InternetSetOption(System.IntPtr hInternet, int dwOption, System.IntPtr lpBuffer, int dwBufferLength);'
            [Win32.WinINet]::InternetSetOption([System.IntPtr]::Zero, 39, [System.IntPtr]::Zero, 0) | Out-Null
            [Win32.WinINet]::InternetSetOption([System.IntPtr]::Zero, 37, [System.IntPtr]::Zero, 0) | Out-Null
        """.trimIndent()
        val encoded = PhysicalRouteDetector.encodePowerShellCommand(script)
        exec(listOf("powershell", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-EncodedCommand", encoded), timeoutSec = 5)
    }

    private fun enableMacos(httpPort: Int, socksPort: Int?): Boolean {
        val services = macosNetworkServices()
        if (services.isEmpty()) return false
        var any = false
        for (svc in services) {
            val h1 = exec(listOf("networksetup", "-setwebproxy", svc, "127.0.0.1", "$httpPort"))
            val h2 = exec(listOf("networksetup", "-setwebproxystate", svc, "on"))
            val s1 = exec(listOf("networksetup", "-setsecurewebproxy", svc, "127.0.0.1", "$httpPort"))
            val s2 = exec(listOf("networksetup", "-setsecurewebproxystate", svc, "on"))
            if (socksPort != null) {
                exec(listOf("networksetup", "-setsocksfirewallproxy", svc, "127.0.0.1", "$socksPort"))
                exec(listOf("networksetup", "-setsocksfirewallproxystate", svc, "on"))
            }
            if (h1 && h2 && s1 && s2) any = true
        }
        return any
    }

    private fun clearMacos(): Boolean {
        val services = macosNetworkServices()
        if (services.isEmpty()) return true
        for (svc in services) {
            exec(listOf("networksetup", "-setwebproxystate", svc, "off"))
            exec(listOf("networksetup", "-setsecurewebproxystate", svc, "off"))
            exec(listOf("networksetup", "-setsocksfirewallproxystate", svc, "off"))
        }
        return true
    }

    private fun macosNetworkServices(): List<String> {
        val out = execOutput(listOf("networksetup", "-listallnetworkservices")) ?: return emptyList()
        return out.lines()
            .drop(1)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("*") }
    }

    private fun enableLinux(httpPort: Int, socksPort: Int?): Boolean {
        val m = exec(listOf("gsettings", "set", "org.gnome.system.proxy", "mode", "manual"))
        exec(listOf("gsettings", "set", "org.gnome.system.proxy.http", "host", "127.0.0.1"))
        exec(listOf("gsettings", "set", "org.gnome.system.proxy.http", "port", "$httpPort"))
        exec(listOf("gsettings", "set", "org.gnome.system.proxy.https", "host", "127.0.0.1"))
        exec(listOf("gsettings", "set", "org.gnome.system.proxy.https", "port", "$httpPort"))
        if (socksPort != null) {
            exec(listOf("gsettings", "set", "org.gnome.system.proxy.socks", "host", "127.0.0.1"))
            exec(listOf("gsettings", "set", "org.gnome.system.proxy.socks", "port", "$socksPort"))
        }
        return m
    }

    private fun clearLinux(): Boolean =
        exec(listOf("gsettings", "set", "org.gnome.system.proxy", "mode", "none"))

    private fun exec(cmd: List<String>, timeoutSec: Long = 4): Boolean = runCatching {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        p.waitFor(timeoutSec, TimeUnit.SECONDS) && p.exitValue() == 0
    }.getOrDefault(false)

    private fun execOutput(cmd: List<String>): String? = runCatching {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().readText()
        if (p.waitFor(4, TimeUnit.SECONDS) && p.exitValue() == 0) text else null
    }.getOrNull()
}
