package dev.valid7996.narcicgeteway.desktop.core

import java.io.File
import java.util.Properties

/**
 * The operating system's proxy setting, set while a connection runs and put back as it was afterwards.
 *
 * What this fixes over the first version:
 *  - the engine's port is a SOCKS port, but Windows (`host:port`), macOS (web proxy) and GNOME (http/https) were all
 *    pointed at it as an HTTP proxy, so browsers got a SOCKS server where they expected HTTP and nothing loaded;
 *    now only SOCKS is set, and HTTP too when the engine has a real HTTP listener ([httpPort]);
 *  - disconnecting switched the proxy off instead of restoring it, erasing the user's own proxy; what was there is
 *    saved first and put back;
 *  - a crash left the proxy pointing at a dead port, and the internet looked broken until the user found it;
 *    the saved copy lives on disk and [recoverIfNeeded] puts it back at the next start;
 *  - running programs on Windows were never told about the change.
 */
object SystemProxy {

    fun set(host: String, socksPort: Int, httpPort: Int? = null): Boolean {
        if (!backupFile().isFile) saveBackup()
        val ok = when (Os.current) {
            Os.LINUX -> linuxSet(host, socksPort, httpPort)
            Os.WINDOWS -> windowsSet(host, socksPort, httpPort)
            Os.MACOS -> macSet(host, socksPort, httpPort)
            else -> false
        }
        if (ok) {
            DesktopLog.i(TAG, "system proxy: SOCKS $host:$socksPort" + (httpPort?.let { ", HTTP $host:$it" } ?: ""))
        } else {
            DesktopLog.e(TAG, "could not set the system proxy on ${Os.current}")
            // Nothing was changed, so there is nothing to put back.
            backupFile().delete()
        }
        return ok
    }

    /** Puts the proxy setting back as it was before [set]; without a saved copy it just switches the proxy off. */
    fun clear(): Boolean {
        val saved = loadBackup()
        val ok = if (saved != null) {
            val restored = when (Os.current) {
                Os.LINUX -> linuxRestore(saved)
                Os.WINDOWS -> windowsRestore(saved)
                Os.MACOS -> macRestore(saved)
                else -> false
            }
            if (restored) DesktopLog.i(TAG, "system proxy put back as it was") else DesktopLog.w(TAG, "could not put the system proxy back completely")
            restored
        } else {
            when (Os.current) {
                Os.LINUX -> linuxOff()
                Os.WINDOWS -> windowsOff()
                Os.MACOS -> macOff()
                else -> false
            }
        }
        backupFile().delete()
        return ok
    }

    /** At start: a copy on disk means the last run ended without restoring the proxy (a crash, a kill). */
    fun recoverIfNeeded() {
        if (!backupFile().isFile) return
        DesktopLog.w(TAG, "the last run did not restore the system proxy; putting it back")
        clear()
    }

    // ------------------------------------------------------------------ the saved copy

    private const val TAG = "SystemProxy"

    private fun backupFile(): File {
        val os = System.getProperty("os.name").lowercase()
        val home = System.getProperty("user.home")
        val dir = when {
            os.contains("win") -> File(System.getenv("APPDATA") ?: "$home\\AppData\\Roaming", "NarcicGeteway")
            os.contains("mac") -> File("$home/Library/Application Support/NarcicGeteway")
            else -> File(System.getenv("XDG_CONFIG_HOME") ?: "$home/.config", "narcicgeteway")
        }
        return File(dir, "system-proxy-backup.properties")
    }

    private fun saveBackup() {
        val props = Properties()
        props.setProperty("os", Os.current.name)
        runCatching {
            when (Os.current) {
                Os.LINUX -> linuxSnapshot(props)
                Os.WINDOWS -> windowsSnapshot(props)
                Os.MACOS -> macSnapshot(props)
                else -> Unit
            }
            val file = backupFile()
            file.parentFile?.mkdirs()
            file.outputStream().use { props.store(it, "System proxy before Narcic Getway changed it") }
        }.onFailure { DesktopLog.w(TAG, "could not save the current proxy setting: ${it.message}") }
    }

    private fun loadBackup(): Properties? {
        val file = backupFile()
        if (!file.isFile) return null
        return runCatching { Properties().also { p -> file.inputStream().use { p.load(it) } } }.getOrNull()
            ?.takeIf { it.getProperty("os") == Os.current.name }
    }

    private val bypass = listOf("localhost", "127.0.0.0/8", "::1", "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16")

    // ------------------------------------------------------------------ Windows

    private const val WIN_KEY = """HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings"""
    private val winValues = listOf("ProxyEnable", "ProxyServer", "ProxyOverride", "AutoConfigURL")

    /** `socks=h:p`, preceded by `http=` and `https=` when there is an HTTP listener. A bare `h:p` would mean HTTP. */
    internal fun windowsServer(host: String, socksPort: Int, httpPort: Int?): String = buildString {
        if (httpPort != null) append("http=$host:$httpPort;https=$host:$httpPort;")
        append("socks=$host:$socksPort")
    }

    /** One line of `reg query ... /v Name`: (type, data). */
    internal fun parseRegValue(output: String, name: String): Pair<String, String>? {
        val line = output.lineSequence().firstOrNull { it.trim().startsWith(name, ignoreCase = true) && "REG_" in it } ?: return null
        val m = Regex("""^\s*\S+\s+(REG_[A-Z_]+)\s*(.*)$""").find(line) ?: return null
        return m.groupValues[1] to m.groupValues[2].trim()
    }

    private fun windowsSnapshot(props: Properties) {
        for (name in winValues) {
            val (code, out) = exec("reg", "query", WIN_KEY, "/v", name, quiet = true)
            val parsed = if (code == 0) parseRegValue(out, name) else null
            if (parsed != null) {
                props.setProperty("win.$name.type", parsed.first)
                props.setProperty("win.$name.data", parsed.second)
            }
        }
    }

    private fun windowsSet(host: String, socksPort: Int, httpPort: Int?): Boolean {
        val ok = exec("reg", "add", WIN_KEY, "/v", "ProxyServer", "/t", "REG_SZ", "/d", windowsServer(host, socksPort, httpPort), "/f").first == 0 &&
            exec("reg", "add", WIN_KEY, "/v", "ProxyOverride", "/t", "REG_SZ", "/d",
                "localhost;127.*;10.*;172.16.*;192.168.*;<local>", "/f").first == 0 &&
            exec("reg", "add", WIN_KEY, "/v", "ProxyEnable", "/t", "REG_DWORD", "/d", "1", "/f").first == 0
        if (ok) windowsNotify()
        return ok
    }

    private fun windowsOff(): Boolean {
        val ok = exec("reg", "add", WIN_KEY, "/v", "ProxyEnable", "/t", "REG_DWORD", "/d", "0", "/f").first == 0
        windowsNotify()
        return ok
    }

    private fun windowsRestore(saved: Properties): Boolean {
        var ok = true
        for (name in winValues) {
            val type = saved.getProperty("win.$name.type")
            val data = saved.getProperty("win.$name.data")
            val r = if (type != null && data != null) {
                exec("reg", "add", WIN_KEY, "/v", name, "/t", type, "/d", data, "/f").first
            } else {
                // It did not exist before; deleting a value that is not there is fine, so its result is not checked.
                exec("reg", "delete", WIN_KEY, "/v", name, "/f", quiet = true)
                0
            }
            if (r != 0) ok = false
        }
        windowsNotify()
        return ok
    }

    /** Programs that are already running read the proxy again only when told (WinINET settings changed + refresh). */
    private fun windowsNotify() {
        val script = "\$sig='[DllImport(\"wininet.dll\")] public static extern bool InternetSetOption(IntPtr h,int o,IntPtr b,int l);'; " +
            "\$t=Add-Type -MemberDefinition \$sig -Name W -Namespace N -PassThru; " +
            "[void]\$t::InternetSetOption([IntPtr]::Zero,39,[IntPtr]::Zero,0); " +
            "[void]\$t::InternetSetOption([IntPtr]::Zero,37,[IntPtr]::Zero,0)"
        runCatching { exec("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script, timeoutSec = 20) }
    }

    // ------------------------------------------------------------------ macOS

    private val macKinds = listOf("webproxy", "securewebproxy", "socksfirewallproxy")

    /** `networksetup -get...proxy` output: (enabled, server, port). */
    internal fun parseNetworksetup(output: String): Triple<Boolean, String, String> {
        fun field(name: String) = output.lineSequence().firstOrNull { it.trim().startsWith("$name:") }?.substringAfter(':')?.trim().orEmpty()
        return Triple(field("Enabled").equals("Yes", ignoreCase = true), field("Server"), field("Port"))
    }

    /** The network service of [device] (en0 -> "Wi-Fi") from `networksetup -listallhardwareports`. */
    internal fun serviceOfDevice(hardwarePorts: String, device: String): String? {
        var port: String? = null
        for (line in hardwarePorts.lineSequence()) {
            val t = line.trim()
            if (t.startsWith("Hardware Port:")) port = t.substringAfter(':').trim()
            if (t.startsWith("Device:") && t.substringAfter(':').trim() == device) return port
        }
        return null
    }

    private fun macService(): String? {
        val device = exec("route", "-n", "get", "default").second.lineSequence()
            .firstOrNull { it.trim().startsWith("interface:") }?.substringAfter(':')?.trim()
        val byDevice = device?.let { serviceOfDevice(exec("networksetup", "-listallhardwareports").second, it) }
        if (byDevice != null) return byDevice
        val (code, out) = exec("networksetup", "-listallnetworkservices")
        if (code != 0) return null
        return out.lineSequence().drop(1).map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("*") }
    }

    private fun macSnapshot(props: Properties) {
        val service = macService() ?: return
        props.setProperty("mac.service", service)
        for (kind in macKinds) {
            val (enabled, server, port) = parseNetworksetup(exec("networksetup", "-get$kind", service).second)
            props.setProperty("mac.$kind.enabled", enabled.toString())
            props.setProperty("mac.$kind.server", server)
            props.setProperty("mac.$kind.port", port)
        }
    }

    private fun macSet(host: String, socksPort: Int, httpPort: Int?): Boolean {
        val service = macService() ?: return false
        var ok = exec("networksetup", "-setsocksfirewallproxy", service, host, socksPort.toString()).first == 0 &&
            exec("networksetup", "-setsocksfirewallproxystate", service, "on").first == 0
        for (kind in listOf("webproxy", "securewebproxy")) {
            if (httpPort != null) {
                ok = ok && exec("networksetup", "-set$kind", service, host, httpPort.toString()).first == 0 &&
                    exec("networksetup", "-set${kind}state", service, "on").first == 0
            } else {
                // The engine has no HTTP listener: leave the web proxies off rather than aim them at a SOCKS port.
                exec("networksetup", "-set${kind}state", service, "off")
            }
        }
        return ok
    }

    private fun macOff(): Boolean {
        val service = macService() ?: return false
        return macKinds.map { exec("networksetup", "-set${it}state", service, "off").first == 0 }.all { it }
    }

    private fun macRestore(saved: Properties): Boolean {
        val service = saved.getProperty("mac.service") ?: return macOff()
        var ok = true
        for (kind in macKinds) {
            val server = saved.getProperty("mac.$kind.server").orEmpty()
            val port = saved.getProperty("mac.$kind.port").orEmpty()
            val enabled = saved.getProperty("mac.$kind.enabled") == "true"
            if (server.isNotEmpty() && port.isNotEmpty()) exec("networksetup", "-set$kind", service, server, port)
            if (exec("networksetup", "-set${kind}state", service, if (enabled) "on" else "off").first != 0) ok = false
        }
        return ok
    }

    // ------------------------------------------------------------------ Linux (GNOME and KDE)

    private val gnomeKeys = listOf(
        "org.gnome.system.proxy" to "mode",
        "org.gnome.system.proxy" to "autoconfig-url",
        "org.gnome.system.proxy" to "ignore-hosts",
        "org.gnome.system.proxy.socks" to "host",
        "org.gnome.system.proxy.socks" to "port",
        "org.gnome.system.proxy.http" to "host",
        "org.gnome.system.proxy.http" to "port",
        "org.gnome.system.proxy.https" to "host",
        "org.gnome.system.proxy.https" to "port",
        "org.gnome.system.proxy.ftp" to "host",
        "org.gnome.system.proxy.ftp" to "port",
    )

    private val kdeKeys = listOf("ProxyType", "socksProxy", "httpProxy", "httpsProxy", "NoProxyFor")

    private fun linuxSet(host: String, socksPort: Int, httpPort: Int?): Boolean {
        val gnome = gnomeSet(host, socksPort, httpPort)
        val kde = kdeSet(host, socksPort, httpPort)
        return gnome || kde
    }

    private fun linuxOff(): Boolean {
        val gnome = onPath("gsettings") && exec("gsettings", "set", "org.gnome.system.proxy", "mode", "none").first == 0
        val kde = kdeWrite("ProxyType", "0")
        return gnome || kde
    }

    private fun linuxSnapshot(props: Properties) {
        if (onPath("gsettings")) {
            for ((schema, key) in gnomeKeys) {
                val (code, out) = exec("gsettings", "get", schema, key, quiet = true)
                if (code == 0) props.setProperty("gs.$schema|$key", out.trim())
            }
        }
        kdeTool("kreadconfig6", "kreadconfig5")?.let { tool ->
            for (key in kdeKeys) {
                val (code, out) = exec(tool, "--file", "kioslaverc", "--group", "Proxy Settings", "--key", key, quiet = true)
                if (code == 0) props.setProperty("kde.$key", out.trim())
            }
        }
    }

    private fun linuxRestore(saved: Properties): Boolean {
        var ok = false
        if (onPath("gsettings")) {
            var all = true
            for ((schema, key) in gnomeKeys) {
                val value = saved.getProperty("gs.$schema|$key") ?: continue
                if (exec("gsettings", "set", schema, key, value).first != 0) all = false
            }
            ok = all
        }
        val tool = kdeTool("kwriteconfig6", "kwriteconfig5")
        if (tool != null && kdeKeys.any { saved.containsKey("kde.$it") }) {
            var all = true
            for (key in kdeKeys) {
                val value = saved.getProperty("kde.$key") ?: continue
                val r = if (value.isEmpty()) {
                    exec(tool, "--file", "kioslaverc", "--group", "Proxy Settings", "--key", key, "--delete").first
                } else {
                    exec(tool, "--file", "kioslaverc", "--group", "Proxy Settings", "--key", key, value).first
                }
                if (r != 0) all = false
            }
            kdeReload()
            ok = ok || all
        }
        return ok
    }

    private fun gnomeSet(host: String, socksPort: Int, httpPort: Int?): Boolean {
        if (!onPath("gsettings")) return false
        if (exec("gsettings", "set", "org.gnome.system.proxy", "mode", "manual").first != 0) return false
        exec("gsettings", "set", "org.gnome.system.proxy.socks", "host", host)
        exec("gsettings", "set", "org.gnome.system.proxy.socks", "port", socksPort.toString())
        for (proto in listOf("http", "https", "ftp")) {
            // With no HTTP listener these are emptied: left as they were they would point at some old proxy.
            val h = if (httpPort != null && proto != "ftp") host else ""
            val p = if (httpPort != null && proto != "ftp") httpPort else 0
            exec("gsettings", "set", "org.gnome.system.proxy.$proto", "host", h)
            exec("gsettings", "set", "org.gnome.system.proxy.$proto", "port", p.toString())
        }
        exec("gsettings", "set", "org.gnome.system.proxy", "ignore-hosts", bypass.joinToString(",", "[", "]") { "'$it'" })
        return true
    }

    private fun kdeTool(vararg names: String): String? = names.firstOrNull(::onPath)

    private fun kdeWrite(key: String, value: String): Boolean {
        val tool = kdeTool("kwriteconfig6", "kwriteconfig5") ?: return false
        val ok = exec(tool, "--file", "kioslaverc", "--group", "Proxy Settings", "--key", key, value).first == 0
        kdeReload()
        return ok
    }

    private fun kdeReload() {
        exec("dbus-send", "--type=signal", "/KIO/Scheduler", "org.kde.KIO.Scheduler.reparseSlaveConfiguration", "string:", quiet = true)
    }

    private fun kdeSet(host: String, socksPort: Int, httpPort: Int?): Boolean {
        val tool = kdeTool("kwriteconfig6", "kwriteconfig5") ?: return false
        fun write(key: String, value: String) = exec(tool, "--file", "kioslaverc", "--group", "Proxy Settings", "--key", key, value).first == 0
        val ok = write("ProxyType", "1") &&
            write("socksProxy", "socks://$host $socksPort") &&
            write("httpProxy", if (httpPort != null) "http://$host $httpPort" else "") &&
            write("httpsProxy", if (httpPort != null) "http://$host $httpPort" else "") &&
            write("NoProxyFor", bypass.joinToString(","))
        kdeReload()
        return ok
    }

    private fun onPath(tool: String): Boolean =
        System.getenv("PATH").orEmpty().split(File.pathSeparator)
            .any { dir -> dir.isNotEmpty() && File(dir, tool).canExecute() }
}
