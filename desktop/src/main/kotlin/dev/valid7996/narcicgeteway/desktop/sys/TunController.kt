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
    private var perAppConfigFile: File? = null
    private var helperRunningFile: File? = null

    @Volatile
    var isRunning: Boolean = false
        private set

    /**
     * True while the TUN core process is actually alive. [isRunning] alone
     * stays set after a crash; the unix wrapper script and the Windows
     * helper both exit when their core dies, which is what this observes.
     */
    fun isAlive(): Boolean {
        if (!isRunning) return false
        managedProcess?.let { return it.isAlive }
        helperRunningFile?.let { return it.exists() }
        return true
    }

    fun start(
        socksPort: Int,
        engine: DesktopTunEngine,
        mtu: Int,
        bypassIpv4s: List<String>,
        allowLan: Boolean = false,
        dnsServers: List<String> = listOf("8.8.8.8", "1.1.1.1"),
    ): Result<Unit> {
        stop()
        // Only plain IPv4 literals / CIDRs may reach route commands and shell scripts.
        val bypass = bypassIpv4s.mapNotNull { normalizeBypassRoute(it) }.distinct()
        val dns = dnsServers.filter { isIpv4(it) }.distinct().take(2)
            .ifEmpty { listOf("8.8.8.8", "1.1.1.1") }
        val effectiveEngine = when {
            HostOs.current == HostOs.LINUX -> DesktopTunEngine.HEV
            engine == DesktopTunEngine.ZEPTUN -> EngineWorkspace.ensureZeptunSet()?.let { DesktopTunEngine.ZEPTUN } ?: DesktopTunEngine.HEV
            else -> EngineWorkspace.ensureHevSet()?.let { DesktopTunEngine.HEV }
                ?: EngineWorkspace.ensureZeptunSet()?.let { DesktopTunEngine.ZEPTUN }
                ?: return Result.failure(IllegalStateException("TUN binary (hev/zeptun) not bundled"))
        }

        return when (HostOs.current) {
            HostOs.WINDOWS -> startWindows(socksPort, effectiveEngine, mtu, bypass, dns)
            HostOs.MACOS -> startUnixTun(socksPort, effectiveEngine, mtu, bypass, isMacos = true)
            HostOs.LINUX -> startUnixTun(socksPort, effectiveEngine, mtu, bypass, isMacos = false)
        }
    }

    /**
     * Per-app TUN: sing-box owns the TUN inbound and splits traffic by
     * process, forwarding the selected side to the engine's SOCKS port.
     * Only meaningful in VPN (TUN) mode; the caller enforces that.
     */
    fun startPerApp(
        socksPort: Int,
        mtu: Int,
        bypassIpv4s: List<String>,
        bypassMode: Boolean,
        selections: Collection<String>,
        enableIpv6: Boolean = false,
        stack: String = "",
        strictRoute: Boolean = false,
        endpointIndependentNat: Boolean = false,
    ): Result<Unit> {
        stop()
        val configJson = runCatching {
            PerAppTunConfig.build(
                socksPort = socksPort,
                mtu = mtu,
                bypassMode = bypassMode,
                selections = selections,
                bypassIpv4s = bypassIpv4s,
                enableIpv6 = enableIpv6,
                stack = stack,
                strictRoute = strictRoute,
                endpointIndependentNat = endpointIndependentNat,
            )
        }.getOrElse { return Result.failure(it) }
        val problems = PerAppTunConfig.validate(configJson, bypassMode, selections)
        if (problems.isNotEmpty()) {
            return Result.failure(
                IllegalStateException("Per-app TUN config is invalid: ${problems.joinToString("; ")}"),
            )
        }
        if (EngineWorkspace.ensureXraySet() == null) {
            return Result.failure(IllegalStateException("sing-box core (xray binary) is not bundled"))
        }
        if (HostOs.current == HostOs.WINDOWS) {
            // sing-box creates its TUN through wintun.dll next to the core.
            EngineWorkspace.ensureZeptunSet() ?: EngineWorkspace.ensureHevSet()
            if (!File(HostOs.coresDir(), "wintun.dll").exists()) {
                return Result.failure(IllegalStateException("wintun.dll is not bundled; per-app TUN cannot start"))
            }
        }

        val work = HostOs.workDir("tun").apply { mkdirs() }
        val cfgFile = File(work, "perapp-singbox.json").apply {
            writeText(configJson)
            setReadable(false, false)
            setReadable(true, true)
            setWritable(false, false)
            setWritable(true, true)
        }
        perAppConfigFile = cfgFile
        LogBus.append(
            "I/$TAG per-app TUN via sing-box: mode=${if (bypassMode) "bypass" else "only-selected"}, " +
                "apps=${selections.size}, socks=$socksPort, bypass=${bypassIpv4s.size} IPs",
        )
        val result = when (HostOs.current) {
            HostOs.WINDOWS -> startWindows(socksPort, DesktopTunEngine.HEV, mtu, bypassIpv4s, listOf("8.8.8.8", "1.1.1.1"), perAppConfig = cfgFile)
            HostOs.MACOS -> startUnixTun(socksPort, DesktopTunEngine.HEV, mtu, bypassIpv4s, isMacos = true, perAppConfig = cfgFile)
            HostOs.LINUX -> startUnixTun(socksPort, DesktopTunEngine.HEV, mtu, bypassIpv4s, isMacos = false, perAppConfig = cfgFile)
        }
        if (result.isFailure) {
            stop()
        }
        return result
    }

    fun stop() {
        isRunning = false
        stopSignalFile?.let { sig ->
            runCatching { sig.writeText("stop") }
        }
        // Give the elevated unix script a moment to kill the core and remove
        // its routes itself before the wrapper process is torn down.
        val scriptDeadline = System.currentTimeMillis() + 3_000
        while (managedProcess?.isAlive == true && System.currentTimeMillis() < scriptDeadline) {
            Thread.sleep(100)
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
        perAppConfigFile?.let { runCatching { it.delete() } }
        perAppConfigFile = null
        helperRunningFile = null
    }

    private fun startWindows(
        socksPort: Int,
        engine: DesktopTunEngine,
        mtu: Int,
        bypassIpv4s: List<String>,
        dnsServers: List<String>,
        perAppConfig: File? = null,
    ): Result<Unit> {
        val route = PhysicalRouteDetector.detect()
            ?: return Result.failure(IllegalStateException("Could not detect default physical network gateway"))

        LogBus.append("I/$TAG physical gateway=${route.gateway} if=${route.interfaceName} (#${route.interfaceIndex}), bypass=${bypassIpv4s.size} IPs")

        val work = HostOs.workDir("tun").apply { mkdirs() }
        val logFile = File(work, "tun.log").apply { writeText("") }
        val readyFile = File(work, "tun.ready").apply { delete() }
        val runningFile = File(work, "tun.running").apply { delete() }
        helperRunningFile = runningFile
        val sigFile = File(work, "tun.stop").apply { delete() }
        stopSignalFile = sigFile

        val tunMtu = mtu.coerceIn(1280, 1500)
        val hevBin = EngineWorkspace.ensureHevSet()
        val zeptunBin = EngineWorkspace.ensureZeptunSet()
        val useZeptun = engine == DesktopTunEngine.ZEPTUN && zeptunBin != null

        val binPath: String
        val binArgs: List<String>
        if (perAppConfig != null) {
            // sing-box sets its own address/routes (auto_route); the elevated
            // helper only installs the engine bypass host routes and watches
            // the process, it must not reconfigure the adapter.
            val core = EngineWorkspace.ensureXraySet()
                ?: return Result.failure(IllegalStateException("sing-box core (xray binary) is not bundled"))
            binPath = core.absolutePath
            binArgs = listOf("singbox", "-c", perAppConfig.absolutePath)
        } else if (useZeptun) {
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
                bypassIpv4s.distinct().forEach { route ->
                    add("--exclude"); add(if ('/' in route) route else "$route/32")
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
            dnsServers = dnsServers,
            mtu = tunMtu,
            logPath = logFile.absolutePath,
            readyPath = readyFile.absolutePath,
            runningPath = runningFile.absolutePath,
            stopPath = sigFile.absolutePath,
            manageRoutes = perAppConfig == null,
        )
        val jobFile = File(work, "tun-job.json").apply {
            writeText(helperJson.encodeToString(WindowsTunJob.serializer(), job))
        }

        startLogTailer(logFile)

        // Elevate self-helper directly via Win32 ShellExecuteEx("runas") without PowerShell
        val (launcherExe, launcherArgsList, launcherArgsStr) = WindowsNative.resolveSelfHelperCommand(
            flag = "--tun-helper",
            argPath = jobFile.absolutePath,
            workDir = work,
            argFileName = "tun-helper.args",
        )
        if (WindowsNative.isProcessElevated()) {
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
        perAppConfig: File? = null,
    ): Result<Unit> {
        val route = PhysicalRouteDetector.detect()
            ?: return Result.failure(IllegalStateException("Could not detect physical default route"))

        val work = HostOs.workDir("tun").apply { mkdirs() }
        val tunName = if (isMacos) "utun99" else "tun0"
        // Per-app: sing-box creates and routes its own TUN (auto_route), the
        // root script only adds the engine bypass host routes around it.
        val coreBin: File
        val coreArgs: List<String>
        if (perAppConfig != null) {
            coreBin = EngineWorkspace.ensureXraySet()
                ?: return Result.failure(IllegalStateException("sing-box core (xray binary) is not bundled"))
            coreArgs = listOf("singbox", "-c", perAppConfig.absolutePath)
        } else {
            coreBin = EngineWorkspace.ensureHevSet()
                ?: return Result.failure(IllegalStateException("hev-socks5-tunnel binary missing"))
            val yml = File(work, "hev-tun.yml").apply {
                writeText(buildHevYaml(socksPort, mtu.coerceIn(1280, 1500), tunName))
            }
            coreArgs = listOf(yml.absolutePath)
        }
        val coreLog = File(work, "tun-core.log").apply { writeText("") }
        val coreCmd = (listOf(coreBin.absolutePath) + coreArgs).joinToString(" ") { shellQuote(it) }

        val sigFile = File(work, "tun.stop").apply { delete() }
        val readyFile = File(work, "tun.ready").apply { delete() }
        stopSignalFile = sigFile

        // Bypass routes go in before the TUN default routes (and come out after them), so a
        // DNS engine's resolver traffic never enters the TUN it feeds.
        val bypassLines = bypassRouteCommands(bypassIpv4s, route.gateway, route.interfaceName, isMacos, add = true)
            .joinToString("\n")
        val cleanupBypassLines = bypassRouteCommands(bypassIpv4s, route.gateway, route.interfaceName, isMacos, add = false)
            .joinToString("\n")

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

        val readyCheck = if (perAppConfig != null) {
            // sing-box logs "sing-box started" once the TUN and routes are up.
            """
            for i in $(seq 1 80); do
              grep -qi "started" '${coreLog.absolutePath}' 2>/dev/null && break
              kill -0 ${'$'}HPID 2>/dev/null || break
              sleep 0.25
            done
            if ! grep -qi "started" '${coreLog.absolutePath}' 2>/dev/null; then
              echo "ERR:sing-box per-app TUN did not start: $(tail -n 3 '${coreLog.absolutePath}' 2>/dev/null | tr '\n' ' ')" > '${readyFile.absolutePath}'
              kill ${'$'}HPID 2>/dev/null || true
              $cleanupBypassLines
              exit 1
            fi
            """.trimIndent()
        } else {
            """
            sleep 1
            if ! kill -0 ${'$'}HPID 2>/dev/null; then
              echo "ERR:hev-socks5-tunnel exited: $(tail -n 3 '${coreLog.absolutePath}' 2>/dev/null | tr '\n' ' ')" > '${readyFile.absolutePath}'
              $cleanupBypassLines
              exit 1
            fi
            $upCmds
            """.trimIndent()
        }
        val effectiveDownCmds = if (perAppConfig != null) "" else downCmds

        val script = File(work, "tun-unix.sh").apply {
            writeText(
                """
                #!/usr/bin/env bash
                set +e
                $bypassLines
                $coreCmd > '${coreLog.absolutePath}' 2>&1 &
                HPID=$!
                $readyCheck
                echo "OK" > '${readyFile.absolutePath}'
                while kill -0 ${'$'}HPID 2>/dev/null && [ ! -f '${sigFile.absolutePath}' ]; do
                  sleep 0.25
                done
                kill ${'$'}HPID 2>/dev/null || true
                wait ${'$'}HPID 2>/dev/null || true
                $effectiveDownCmds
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

        // Includes the time the user needs to answer the admin prompt.
        val deadline = System.currentTimeMillis() + 60_000L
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

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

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

    @Serializable
    internal data class WindowsTunJob(
        val tunName: String,
        val binPath: String,
        val binArgs: List<String>,
        val coresDir: String,
        val gateway: String,
        val interfaceIndex: Int,
        val bypassIps: List<String>,
        val dnsServers: List<String> = listOf("8.8.8.8", "1.1.1.1"),
        val mtu: Int,
        val logPath: String,
        val readyPath: String,
        val runningPath: String,
        val stopPath: String,
        /** False for sing-box per-app TUN: it routes itself, helper only bypasses + watches. */
        val manageRoutes: Boolean = true,
    )

    companion object {
        private val helperJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        internal fun isIpv4(host: String): Boolean {
            val parts = host.split('.')
            return parts.size == 4 && parts.all { p ->
                p.isNotEmpty() && p.all { it.isDigit() } && p.toIntOrNull()?.let { it in 0..255 } == true
            }
        }

        /** A bypass entry as a plain IPv4 literal or CIDR, or null when it is anything else. */
        internal fun normalizeBypassRoute(raw: String): String? {
            val text = raw.trim()
            val slash = text.indexOf('/')
            if (slash < 0) return text.takeIf { isIpv4(it) }
            val host = text.substring(0, slash)
            val prefix = text.substring(slash + 1).toIntOrNull() ?: return null
            if (!isIpv4(host) || prefix !in 0..32) return null
            if (prefix == 32) return host
            return "${routeNetworkAndMask(text).first}/$prefix"
        }

        internal fun routeNetworkAndMask(route: String): Pair<String, String> {
            val slash = route.indexOf('/')
            if (slash < 0) return route to "255.255.255.255"
            val host = route.substring(0, slash)
            val prefix = route.substring(slash + 1).toIntOrNull()?.coerceIn(0, 32) ?: 32
            val maskValue = if (prefix == 0) 0 else (-1 shl (32 - prefix))
            val parts = host.split('.').map { it.toIntOrNull() ?: 0 }
            var value = (parts.getOrElse(0) { 0 } shl 24) or (parts.getOrElse(1) { 0 } shl 16) or
                (parts.getOrElse(2) { 0 } shl 8) or parts.getOrElse(3) { 0 }
            value = value and maskValue
            fun dotted(v: Int) = listOf(24, 16, 8, 0).joinToString(".") { ((v ushr it) and 0xFF).toString() }
            return dotted(value) to dotted(maskValue)
        }

        /** Shell lines that install (or remove) TUN bypass routes on Linux/macOS. */
        internal fun bypassRouteCommands(
            routes: List<String>,
            gateway: String,
            interfaceName: String,
            isMacos: Boolean,
            add: Boolean,
        ): List<String> = routes.mapNotNull { normalizeBypassRoute(it) }.distinct().map { route ->
            val cidr = if ('/' in route) route else "$route/32"
            when {
                isMacos && add -> "route -n add -net $cidr $gateway >/dev/null 2>&1 || true"
                isMacos -> "route -n delete -net $cidr >/dev/null 2>&1 || true"
                add -> "ip route replace $cidr via $gateway dev $interfaceName >/dev/null 2>&1 || true"
                else -> "ip route del $cidr >/dev/null 2>&1 || true"
            }
        }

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
                for (route in job.bypassIps) {
                    val (network, mask) = routeNetworkAndMask(route)
                    val cmd = buildList {
                        add("route"); add("add"); add(network); add("mask"); add(mask)
                        add(job.gateway); add("metric"); add("1")
                        if (job.interfaceIndex > 0) {
                            add("if"); add(job.interfaceIndex.toString())
                        }
                    }
                    execQuiet(cmd)
                    addedRoutes += route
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
                for (attempt in 0 until 160) {
                    if (!proc.isAlive) break
                    val ifOut = execCapture(listOf("netsh", "interface", "ipv4", "show", "interfaces"), timeoutSec = 3)
                    matched = findWindowsTunInterface(ifOut, job.tunName)
                    if (matched != null) break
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
                if (job.manageRoutes) {
                    execQuiet(listOf("netsh", "interface", "ipv4", "set", "address", "name=$tunName", "static", "172.19.0.1", "255.255.255.0"))
                    execQuiet(listOf("netsh", "interface", "ipv4", "set", "interface", tunName, "metric=1", "mtu=${job.mtu}", "store=active"))
                    val dnsServers = job.dnsServers.filter { isIpv4(it) }.ifEmpty { listOf("8.8.8.8", "1.1.1.1") }
                    execQuiet(listOf("netsh", "interface", "ipv4", "set", "dnsservers", "name=$tunName", "static", dnsServers[0], "primary"))
                    dnsServers.getOrNull(1)?.let { second ->
                        execQuiet(listOf("netsh", "interface", "ipv4", "add", "dnsservers", "name=$tunName", second, "index=2"))
                    }
                    execQuiet(listOf("route", "add", "0.0.0.0", "mask", "128.0.0.0", "172.19.0.2", "metric", "1", "if", tunIfIdx.toString()))
                    execQuiet(listOf("route", "add", "128.0.0.0", "mask", "128.0.0.0", "172.19.0.2", "metric", "1", "if", tunIfIdx.toString()))
                    execQuiet(listOf("ipconfig", "/flushdns"))
                    writeLog("TUN interface $tunName (#$tunIfIdx) configured cleanly")
                } else {
                    writeLog("TUN interface $tunName (#$tunIfIdx) up (sing-box per-app, self-routed)")
                }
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
                if (job.manageRoutes) {
                    execQuiet(listOf("route", "delete", "0.0.0.0", "mask", "128.0.0.0", "172.19.0.2"))
                    execQuiet(listOf("route", "delete", "128.0.0.0", "mask", "128.0.0.0", "172.19.0.2"))
                }
                for (route in addedRoutes) {
                    val (network, mask) = routeNetworkAndMask(route)
                    execQuiet(listOf("route", "delete", network, "mask", mask))
                }
                execQuiet(listOf("ipconfig", "/flushdns"))
                runCatching { runningFile.delete() }
                writeLog("TUN torn down cleanly")
            }
        }
    }
}
