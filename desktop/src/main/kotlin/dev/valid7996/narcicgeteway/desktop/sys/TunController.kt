package dev.valid7996.narcicgeteway.desktop.sys

import dev.valid7996.narcicgeteway.core.LogBus
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

enum class DesktopTunEngine { HEV, ZEPTUN }

data class DefaultRouteInfo(
    val gateway: String,
    val interfaceName: String,
    val interfaceIndex: Int? = null,
)

object PhysicalRouteDetector {
    fun detect(): DefaultRouteInfo? = when (HostOs.current) {
        HostOs.WINDOWS -> detectWindows()
        HostOs.MACOS -> detectMacos()
        HostOs.LINUX -> detectLinux()
    }

    internal fun parseWindowsRouteOutput(output: String): DefaultRouteInfo? {
        val lines = output.lines().map { it.trim() }.filter { it.isNotEmpty() }
        // Format from PowerShell Get-NetRoute: "<NextHop>|<InterfaceAlias>|<ifIndex>"
        for (line in lines) {
            val parts = line.split('|')
            if (parts.size >= 3) {
                val gw = parts[0].trim()
                val alias = parts[1].trim()
                val idx = parts[2].trim().toIntOrNull()
                if (gw.isNotBlank() && gw != "0.0.0.0" && idx != null) {
                    return DefaultRouteInfo(gw, alias, idx)
                }
            }
        }
        return null
    }

    private val VIRTUAL_IFACE_MARKERS = listOf(
        "wintun", "zeptun", "narcictun", "loopback", "fsvpnsdk", "hydra", "wireguard", "openvpn", "tap", "tailscale",
    )

    private fun isVirtualAdapter(name: String): Boolean {
        val low = name.lowercase()
        return VIRTUAL_IFACE_MARKERS.any { it in low }
    }

    internal fun parseWindowsNetshOutput(routeOut: String, ifaceOut: String): DefaultRouteInfo? {
        val ifaces = mutableMapOf<Int, Pair<Int, String>>()
        val ifRegex = Regex("^\\s*(\\d+)\\s+(\\d+)\\s+\\d+\\s+\\S+\\s+(.+?)\\s*$", RegexOption.MULTILINE)
        for (m in ifRegex.findAll(ifaceOut)) {
            val idx = m.groupValues[1].toIntOrNull() ?: continue
            val met = m.groupValues[2].toIntOrNull() ?: 0
            val name = m.groupValues[3].trim()
            if (name.isNotEmpty()) ifaces[idx] = met to name
        }

        val routeRegex = Regex("^\\s*\\S+\\s+\\S+\\s+(\\d+)\\s+0\\.0\\.0\\.0/0\\s+(\\d+)\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+)\\b", RegexOption.MULTILINE)
        data class Candidate(val metric: Int, val info: DefaultRouteInfo)
        val candidates = mutableListOf<Candidate>()
        for (m in routeRegex.findAll(routeOut)) {
            val routeMet = m.groupValues[1].toIntOrNull() ?: 0
            val idx = m.groupValues[2].toIntOrNull() ?: continue
            val gw = m.groupValues[3].trim()
            if (gw == "0.0.0.0") continue
            val (ifMet, name) = ifaces[idx] ?: (0 to "Interface#$idx")
            if (isVirtualAdapter(name)) continue
            candidates += Candidate(routeMet + ifMet, DefaultRouteInfo(gw, name, idx))
        }
        return candidates.minByOrNull { it.metric }?.info
    }

    internal fun parseWindowsRoutePrintOutput(output: String): DefaultRouteInfo? {
        val regex = Regex("^\\s*0\\.0\\.0\\.0\\s+0\\.0\\.0\\.0\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+)\\s+\\d+\\.\\d+\\.\\d+\\.\\d+\\s+(\\d+)\\s*$")
        var bestMetric = Int.MAX_VALUE
        var bestGw: String? = null
        for (raw in output.lines()) {
            val line = raw.trim()
            if (line.contains("Persistent", ignoreCase = true)) break
            val m = regex.matchEntire(line) ?: continue
            val gw = m.groupValues[1]
            val met = m.groupValues[2].toIntOrNull() ?: Int.MAX_VALUE
            if (gw != "0.0.0.0" && met < bestMetric) {
                bestMetric = met
                bestGw = gw
            }
        }
        return bestGw?.let { DefaultRouteInfo(gateway = it, interfaceName = "Default", interfaceIndex = null) }
    }

    private fun detectWindows(): DefaultRouteInfo? {
        val routeOut = runCmd(listOf("netsh", "interface", "ipv4", "show", "route"), timeoutSec = 5)
        val ifaceOut = runCmd(listOf("netsh", "interface", "ipv4", "show", "interfaces"), timeoutSec = 5)
        if (!routeOut.isNullOrBlank()) {
            parseWindowsNetshOutput(routeOut, ifaceOut.orEmpty())?.let { return it }
        }

        val routePrint = runCmd(listOf("route", "print", "0.0.0.0"), timeoutSec = 5)
        if (!routePrint.isNullOrBlank()) {
            parseWindowsRoutePrintOutput(routePrint)?.let { return it }
        }

        return null
    }

    internal fun parseMacosRouteOutput(output: String): DefaultRouteInfo? {
        var gw: String? = null
        var iface: String? = null
        output.lines().forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith("gateway:") -> gw = trimmed.removePrefix("gateway:").trim()
                trimmed.startsWith("interface:") -> iface = trimmed.removePrefix("interface:").trim()
            }
        }
        val g = gw?.takeIf { it.isNotBlank() } ?: return null
        val i = iface?.takeIf { it.isNotBlank() } ?: return null
        return DefaultRouteInfo(g, i, null)
    }

    private fun detectMacos(): DefaultRouteInfo? {
        val out = runCmd(listOf("route", "-n", "get", "default")) ?: return null
        return parseMacosRouteOutput(out)
    }

    internal fun parseLinuxRouteOutput(output: String): DefaultRouteInfo? {
        // default via 192.168.1.1 dev eth0 proto dhcp metric 100
        for (line in output.lines()) {
            val tokens = line.trim().split(Regex("\\s+"))
            val viaIdx = tokens.indexOf("via")
            val devIdx = tokens.indexOf("dev")
            if (viaIdx >= 0 && devIdx >= 0 && viaIdx + 1 < tokens.size && devIdx + 1 < tokens.size) {
                return DefaultRouteInfo(tokens[viaIdx + 1], tokens[devIdx + 1], null)
            }
        }
        return null
    }

    private fun detectLinux(): DefaultRouteInfo? {
        val out = runCmd(listOf("ip", "-4", "route", "show", "default")) ?: return null
        return parseLinuxRouteOutput(out)
    }

    private fun runCmd(cmd: List<String>, timeoutSec: Long = 6): String? = runCatching {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val outBuf = StringBuilder()
        val reader = thread(isDaemon = true, name = "route-cmd-read") {
            runCatching { outBuf.append(p.inputStream.bufferedReader().readText()) }
        }
        val exited = p.waitFor(timeoutSec, TimeUnit.SECONDS)
        if (!exited) {
            runCatching { p.destroyForcibly() }
            return@runCatching null
        }
        reader.join(1000)
        if (p.exitValue() == 0) outBuf.toString() else null
    }.getOrNull()
}

class TunController {
    private val TAG = "TunController"
    private var stopSignalFile: File? = null
    private var logTailThread: Thread? = null
    private var managedProcess: ManagedProcess? = null

    @Volatile
    var isRunning: Boolean = false
        private set

    fun start(
        socksPort: Int,
        engine: DesktopTunEngine,
        mtu: Int,
        bypassIpv4s: List<String>,
        allowLan: Boolean = false,
    ): Result<Unit> {
        stop()
        val effectiveEngine = when {
            HostOs.current == HostOs.LINUX -> DesktopTunEngine.HEV
            engine == DesktopTunEngine.ZEPTUN -> EngineWorkspace.ensureZeptunSet()?.let { DesktopTunEngine.ZEPTUN } ?: DesktopTunEngine.HEV
            else -> EngineWorkspace.ensureHevSet()?.let { DesktopTunEngine.HEV }
                ?: EngineWorkspace.ensureZeptunSet()?.let { DesktopTunEngine.ZEPTUN }
                ?: return Result.failure(IllegalStateException("TUN binary (hev/zeptun) not bundled"))
        }

        return when (HostOs.current) {
            HostOs.WINDOWS -> startWindows(socksPort, effectiveEngine, mtu, bypassIpv4s)
            HostOs.MACOS -> startUnixTun(socksPort, effectiveEngine, mtu, bypassIpv4s, isMacos = true)
            HostOs.LINUX -> startUnixTun(socksPort, effectiveEngine, mtu, bypassIpv4s, isMacos = false)
        }
    }

    fun stop() {
        isRunning = false
        stopSignalFile?.let { sig ->
            runCatching { sig.writeText("stop") }
        }
        managedProcess?.let { proc ->
            runCatching { proc.stop(1500) }
        }
        managedProcess = null
        // Wait briefly for elevated script to clean up routes
        val start = System.currentTimeMillis()
        val lock = stopSignalFile?.let { File(it.parentFile, "tun.running") }
        while (lock != null && lock.exists() && System.currentTimeMillis() - start < 4_000) {
            Thread.sleep(100)
        }
        logTailThread?.interrupt()
        logTailThread = null
        stopSignalFile = null
    }

    private fun startWindows(
        socksPort: Int,
        engine: DesktopTunEngine,
        mtu: Int,
        bypassIpv4s: List<String>,
    ): Result<Unit> {
        val route = PhysicalRouteDetector.detect()
            ?: return Result.failure(IllegalStateException("Could not detect default physical network gateway"))

        LogBus.append("I/$TAG physical gateway=${route.gateway} if=${route.interfaceName} (#${route.interfaceIndex}), bypass=${bypassIpv4s.size} IPs")

        val work = HostOs.workDir("tun").apply { mkdirs() }
        val logFile = File(work, "tun.log").apply { writeText("") }
        val readyFile = File(work, "tun.ready").apply { delete() }
        val runningFile = File(work, "tun.running").apply { delete() }
        val sigFile = File(work, "tun.stop").apply { delete() }
        stopSignalFile = sigFile

        val tunMtu = mtu.coerceIn(1280, 1500)
        val hevBin = EngineWorkspace.ensureHevSet()
        val zeptunBin = EngineWorkspace.ensureZeptunSet()
        val useZeptun = engine == DesktopTunEngine.ZEPTUN && zeptunBin != null

        val binPath: String
        val binArgs: List<String>
        if (useZeptun) {
            binPath = zeptunBin!!.absolutePath
            binArgs = buildList {
                add("run")
                add("--tun"); add("NarcicTun")
                add("--preset"); add("desktop")
                add("--mtu"); add(tunMtu.toString())
                add("--address"); add("172.19.0.1/24")
                add("--socks5"); add("127.0.0.1:$socksPort")
                add("--fake-ip")
                add("--dns-hijack")
                bypassIpv4s.distinct().forEach { ip ->
                    add("--exclude"); add("$ip/32")
                }
            }
        } else {
            val hev = hevBin ?: return Result.failure(IllegalStateException("hev-socks5-tunnel.exe missing"))
            val yaml = buildHevYaml(socksPort, tunMtu, "NarcicTun")
            val ymlFile = File(work, "hev-tun.yml").apply { writeText(yaml) }
            binPath = hev.absolutePath
            binArgs = listOf(ymlFile.absolutePath)
        }

        val job = WindowsTunJob(
            tunName = "NarcicTun",
            binPath = binPath,
            binArgs = binArgs,
            coresDir = HostOs.coresDir().absolutePath,
            gateway = route.gateway,
            interfaceIndex = route.interfaceIndex ?: 0,
            bypassIps = bypassIpv4s.distinct(),
            mtu = tunMtu,
            logPath = logFile.absolutePath,
            readyPath = readyFile.absolutePath,
            runningPath = runningFile.absolutePath,
            stopPath = sigFile.absolutePath,
        )
        val jobFile = File(work, "tun-job.json").apply {
            writeText(helperJson.encodeToString(WindowsTunJob.serializer(), job))
        }

        startLogTailer(logFile)

        // Elevate self-helper directly via Win32 ShellExecuteEx("runas") without PowerShell
        val (launcherExe, launcherArgsList, launcherArgsStr) = resolveWindowsHelperCommand(jobFile, work)
        if (isWindowsAdmin()) {
            val launchRes = runCatching {
                ProcessBuilder(listOf(launcherExe) + launcherArgsList)
                    .directory(work)
                    .redirectErrorStream(true)
                    .start()
            }
            if (launchRes.isFailure) {
                stop()
                return Result.failure(IllegalStateException("Failed to start TUN helper: ${launchRes.exceptionOrNull()?.message}"))
            }
        } else {
            val launched = WindowsNative.launchElevated(launcherExe, launcherArgsStr, work)
            if (!launched) {
                stop()
                return Result.failure(IllegalStateException("Administrator elevation declined or failed"))
            }
        }

        // Wait up to 45s for user to accept UAC and TUN to initialize
        val deadline = System.currentTimeMillis() + 45_000L
        while (System.currentTimeMillis() < deadline) {
            if (readyFile.exists()) {
                val status = readyFile.readText().trim()
                if (status == "OK") {
                    isRunning = true
                    return Result.success(Unit)
                }
                if (status.startsWith("ERR:")) {
                    stop()
                    return Result.failure(IllegalStateException(status.removePrefix("ERR:")))
                }
            }
            Thread.sleep(150)
        }

        stop()
        return Result.failure(IllegalStateException("TUN initialization timed out"))
    }

    private fun startUnixTun(
        socksPort: Int,
        engine: DesktopTunEngine,
        mtu: Int,
        bypassIpv4s: List<String>,
        isMacos: Boolean,
    ): Result<Unit> {
        val route = PhysicalRouteDetector.detect()
            ?: return Result.failure(IllegalStateException("Could not detect physical default route"))
        val hev = EngineWorkspace.ensureHevSet()
            ?: return Result.failure(IllegalStateException("hev-socks5-tunnel binary missing"))

        val work = HostOs.workDir("tun").apply { mkdirs() }
        val tunName = if (isMacos) "utun99" else "tun0"
        val yml = File(work, "hev-tun.yml").apply {
            writeText(buildHevYaml(socksPort, mtu.coerceIn(1280, 1500), tunName))
        }

        val sigFile = File(work, "tun.stop").apply { delete() }
        val readyFile = File(work, "tun.ready").apply { delete() }
        stopSignalFile = sigFile

        val bypassLines = if (isMacos) {
            bypassIpv4s.joinToString("\n") { "route -n add -host $it ${route.gateway} >/dev/null 2>&1 || true" }
        } else {
            bypassIpv4s.joinToString("\n") { "ip route replace $it/32 via ${route.gateway} dev ${route.interfaceName} >/dev/null 2>&1 || true" }
        }
        val cleanupBypassLines = if (isMacos) {
            bypassIpv4s.joinToString("\n") { "route -n delete -host $it >/dev/null 2>&1 || true" }
        } else {
            bypassIpv4s.joinToString("\n") { "ip route del $it/32 >/dev/null 2>&1 || true" }
        }

        val upCmds = if (isMacos) {
            """
            ifconfig $tunName 172.19.0.1 172.19.0.2 mtu ${mtu.coerceIn(1280, 1500)} up
            route -n add -net 0.0.0.0/1 172.19.0.2
            route -n add -net 128.0.0.0/1 172.19.0.2
            """.trimIndent()
        } else {
            """
            ip link set dev $tunName mtu ${mtu.coerceIn(1280, 1500)} up
            ip addr replace 172.19.0.1/30 dev $tunName
            ip route replace 0.0.0.0/1 dev $tunName
            ip route replace 128.0.0.0/1 dev $tunName
            """.trimIndent()
        }

        val downCmds = if (isMacos) {
            """
            route -n delete -net 0.0.0.0/1 >/dev/null 2>&1 || true
            route -n delete -net 128.0.0.0/1 >/dev/null 2>&1 || true
            """.trimIndent()
        } else {
            """
            ip route del 0.0.0.0/1 dev $tunName >/dev/null 2>&1 || true
            ip route del 128.0.0.0/1 dev $tunName >/dev/null 2>&1 || true
            """.trimIndent()
        }

        val script = File(work, "tun-unix.sh").apply {
            writeText(
                """
                #!/usr/bin/env bash
                set +e
                $bypassLines
                '${hev.absolutePath}' '${yml.absolutePath}' &
                HPID=$!
                sleep 1
                if ! kill -0 ${'$'}HPID 2>/dev/null; then
                  echo "ERR:hev-socks5-tunnel exited" > '${readyFile.absolutePath}'
                  $cleanupBypassLines
                  exit 1
                fi
                $upCmds
                echo "OK" > '${readyFile.absolutePath}'
                while kill -0 ${'$'}HPID 2>/dev/null && [ ! -f '${sigFile.absolutePath}' ]; do
                  sleep 0.25
                done
                kill ${'$'}HPID 2>/dev/null || true
                wait ${'$'}HPID 2>/dev/null || true
                $downCmds
                $cleanupBypassLines
                """.trimIndent() + "\n",
            )
            setExecutable(true, false)
        }

        val cmd = if (isMacos) {
            listOf("osascript", "-e", "do shell script \"bash '${script.absolutePath}'\" with administrator privileges")
        } else {
            listOf("pkexec", "bash", script.absolutePath)
        }
        managedProcess = ProcessSupervisor.start(TAG, cmd, work)

        val deadline = System.currentTimeMillis() + 25_000L
        while (System.currentTimeMillis() < deadline) {
            if (readyFile.exists()) {
                val res = readyFile.readText().trim()
                if (res == "OK") {
                    isRunning = true
                    return Result.success(Unit)
                }
                if (res.startsWith("ERR:")) {
                    stop()
                    return Result.failure(IllegalStateException(res.removePrefix("ERR:")))
                }
            }
            if (managedProcess?.isAlive != true && !readyFile.exists()) {
                stop()
                return Result.failure(IllegalStateException("TUN privilege elevation failed or was cancelled"))
            }
            Thread.sleep(150)
        }
        stop()
        return Result.failure(IllegalStateException("TUN setup timed out"))
    }

    private fun startLogTailer(logFile: File) {
        logTailThread = thread(isDaemon = true, name = "tun-log-tail") {
            var offset = 0L
            while (!Thread.currentThread().isInterrupted) {
                runCatching {
                    if (logFile.exists() && logFile.length() > offset) {
                        val lines = logFile.inputStream().use {
                            it.skip(offset)
                            val rem = it.readBytes()
                            offset += rem.size
                            rem.decodeToString()
                        }
                        lines.lines().filter { it.isNotBlank() }.forEach {
                            LogBus.append("I/$TAG $it")
                        }
                    }
                }
                runCatching { Thread.sleep(250) }.onFailure { return@thread }
            }
        }
    }

    internal fun buildHevYaml(socksPort: Int, mtu: Int, tunName: String): String =
        """
        tunnel:
          name: $tunName
          mtu: $mtu
          multi-queue: false
          ipv4: 172.19.0.1
        socks5:
          port: $socksPort
          address: 127.0.0.1
          udp: 'udp'
        misc:
          task-stack-size: 81920
          log-level: warn
        """.trimIndent() + "\n"

    private fun isWindowsAdmin(): Boolean = runCatching {
        val p = ProcessBuilder("whoami", "/groups").redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        if (p.waitFor(3, TimeUnit.SECONDS) && p.exitValue() == 0) {
            return@runCatching "S-1-16-12288" in out || ("S-1-5-32-544" in out && "deny only" !in out.lowercase())
        }
        false
    }.getOrDefault(false) || runCatching {
        val p = ProcessBuilder("net", "session").redirectErrorStream(true).start()
        p.waitFor(2, TimeUnit.SECONDS) && p.exitValue() == 0
    }.getOrDefault(false)

    private fun resolveWindowsHelperCommand(jobFile: File, workDir: File): Triple<String, List<String>, String> {
        val appPath = System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() }?.let(::File)
        if (appPath != null && appPath.exists()) {
            val args = listOf("--tun-helper", jobFile.absolutePath)
            val argStr = "\"--tun-helper\" \"${jobFile.absolutePath}\""
            return Triple(appPath.absolutePath, args, argStr)
        }
        val javaHome = File(System.getProperty("java.home"))
        val javaw = File(javaHome, "bin\\javaw.exe").takeIf { it.exists() }
            ?: File(javaHome, "bin\\java.exe")
        val cp = System.getProperty("java.class.path").orEmpty().replace("\\", "\\\\").replace("\"", "\\\"")
        val jobEscaped = jobFile.absolutePath.replace("\\", "\\\\").replace("\"", "\\\"")
        val argFile = File(workDir, "tun-helper.args").apply {
            writeText("-cp\n\"$cp\"\ndev.valid7996.narcicgeteway.desktop.MainKt\n--tun-helper\n\"$jobEscaped\"\n")
        }
        val atArg = "@${argFile.absolutePath}"
        return Triple(javaw.absolutePath, listOf(atArg), "\"$atArg\"")
    }

    @Serializable
    internal data class WindowsTunJob(
        val tunName: String,
        val binPath: String,
        val binArgs: List<String>,
        val coresDir: String,
        val gateway: String,
        val interfaceIndex: Int,
        val bypassIps: List<String>,
        val mtu: Int,
        val logPath: String,
        val readyPath: String,
        val runningPath: String,
        val stopPath: String,
    )

    companion object {
        private val helperJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        internal fun findWindowsTunInterface(ifaceOut: String, preferredName: String): Pair<Int, String>? {
            val lineRegex = Regex("^\\s*(\\d+)\\s+\\d+\\s+\\d+\\s+\\S+\\s+(.+?)\\s*$")
            val entries = ifaceOut.lines().mapNotNull { line ->
                val m = lineRegex.matchEntire(line) ?: return@mapNotNull null
                val idx = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                val name = m.groupValues[2].trim()
                if (name.isEmpty()) null else idx to name
            }
            entries.firstOrNull { it.second.equals(preferredName, ignoreCase = true) }?.let { return it }
            return entries.firstOrNull { (_, name) ->
                val low = name.lowercase()
                ("wintun" in low || "tun" in low) &&
                    "fsvpn" !in low && "hydra" !in low && "loopback" !in low
            }
        }

        private fun execQuiet(cmd: List<String>, timeoutSec: Long = 5): Int = runCatching {
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            p.inputStream.bufferedReader().readText()
            if (p.waitFor(timeoutSec, TimeUnit.SECONDS)) p.exitValue() else -1
        }.getOrDefault(-1)

        private fun execCapture(cmd: List<String>, timeoutSec: Long = 5): String = runCatching {
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor(timeoutSec, TimeUnit.SECONDS)
            out
        }.getOrDefault("")

        fun runWindowsTunHelper(jobFile: File): Int {
            val job = runCatching {
                helperJson.decodeFromString(WindowsTunJob.serializer(), jobFile.readText())
            }.getOrNull() ?: return 1

            val logFile = File(job.logPath)
            val readyFile = File(job.readyPath)
            val runningFile = File(job.runningPath)
            val stopFile = File(job.stopPath)
            val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)

            fun writeLog(msg: String) {
                runCatching { logFile.appendText("[${fmt.format(Date())}] $msg\n") }
            }

            runCatching { runningFile.writeText(ProcessHandle.current().pid().toString()) }
            val addedRoutes = mutableListOf<String>()
            var proc: Process? = null

            try {
                for (ip in job.bypassIps) {
                    val cmd = buildList {
                        add("route"); add("add"); add(ip); add("mask"); add("255.255.255.255")
                        add(job.gateway); add("metric"); add("1")
                        if (job.interfaceIndex > 0) {
                            add("if"); add(job.interfaceIndex.toString())
                        }
                    }
                    execQuiet(cmd)
                    addedRoutes += ip
                }
                writeLog("Installed ${addedRoutes.size} bypass host routes")

                val pb = ProcessBuilder(listOf(job.binPath) + job.binArgs)
                    .directory(File(job.coresDir))
                    .redirectErrorStream(true)
                proc = pb.start()
                writeLog("Started TUN core PID=${proc.pid()}")

                val coreOutBuf = StringBuilder()
                val readerThread = thread(isDaemon = true, name = "tun-core-out") {
                    runCatching {
                        proc.inputStream.bufferedReader().forEachLine { line ->
                            synchronized(coreOutBuf) {
                                if (coreOutBuf.length < 4096) coreOutBuf.appendLine(line)
                            }
                        }
                    }
                }

                var matched: Pair<Int, String>? = null
                repeat(120) {
                    if (!proc.isAlive) return@repeat
                    val ifOut = execCapture(listOf("netsh", "interface", "ipv4", "show", "interfaces"), timeoutSec = 3)
                    matched = findWindowsTunInterface(ifOut, job.tunName)
                    if (matched != null) return@repeat
                    Thread.sleep(100)
                }

                val found = matched
                if (found == null || !proc.isAlive) {
                    runCatching { proc.destroyForcibly() }
                    runCatching { readerThread.join(500) }
                    val detail = synchronized(coreOutBuf) { coreOutBuf.toString().trim() }
                    writeLog("TUN adapter failed to come up: $detail")
                    readyFile.writeText("ERR:TUN adapter did not initialize")
                    return 1
                }

                val (tunIfIdx, tunName) = found
                execQuiet(listOf("netsh", "interface", "ipv4", "set", "address", "name=$tunName", "static", "172.19.0.1", "255.255.255.0"))
                execQuiet(listOf("netsh", "interface", "ipv4", "set", "interface", tunName, "metric=1", "mtu=${job.mtu}", "store=active"))
                execQuiet(listOf("netsh", "interface", "ipv4", "set", "dnsservers", "name=$tunName", "static", "8.8.8.8", "primary"))
                execQuiet(listOf("netsh", "interface", "ipv4", "add", "dnsservers", "name=$tunName", "1.1.1.1", "index=2"))
                execQuiet(listOf("route", "add", "0.0.0.0", "mask", "128.0.0.0", "172.19.0.2", "metric", "1", "if", tunIfIdx.toString()))
                execQuiet(listOf("route", "add", "128.0.0.0", "mask", "128.0.0.0", "172.19.0.2", "metric", "1", "if", tunIfIdx.toString()))
                execQuiet(listOf("ipconfig", "/flushdns"))
                writeLog("TUN interface $tunName (#$tunIfIdx) configured cleanly")
                readyFile.writeText("OK")

                while (proc.isAlive && !stopFile.exists()) {
                    Thread.sleep(200)
                }
                return 0
            } catch (t: Throwable) {
                writeLog("TUN helper error: ${t.message}")
                runCatching {
                    if (!readyFile.exists()) readyFile.writeText("ERR:${t.message ?: "TUN error"}")
                }
                return 1
            } finally {
                runCatching {
                    if (proc != null && proc.isAlive) proc.destroyForcibly()
                }
                execQuiet(listOf("route", "delete", "0.0.0.0", "mask", "128.0.0.0", "172.19.0.2"))
                execQuiet(listOf("route", "delete", "128.0.0.0", "mask", "128.0.0.0", "172.19.0.2"))
                for (ip in addedRoutes) {
                    execQuiet(listOf("route", "delete", ip, "mask", "255.255.255.255"))
                }
                execQuiet(listOf("ipconfig", "/flushdns"))
                runCatching { runningFile.delete() }
                writeLog("TUN torn down cleanly")
            }
        }
    }
}
