package dev.valid7996.narcicgeteway.desktop.sys

import dev.valid7996.narcicgeteway.core.LogBus
import java.io.File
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

    private fun detectWindows(): DefaultRouteInfo? {
        val script = """
            Get-NetRoute -AddressFamily IPv4 -DestinationPrefix '0.0.0.0/0' |
            Where-Object { ${'$'}_.NextHop -ne '0.0.0.0' -and ${'$'}_.InterfaceAlias -notlike '*Wintun*' -and ${'$'}_.InterfaceAlias -notlike '*zeptun*' -and ${'$'}_.InterfaceAlias -notlike '*Loopback*' } |
            Sort-Object RouteMetric, InterfaceMetric |
            Select-Object -First 1 |
            ForEach-Object { "${'$'}(${'$'}_.NextHop)|${'$'}(${'$'}_.InterfaceAlias)|${'$'}(${'$'}_.InterfaceIndex)" }
        """.trimIndent()
        val out = runCmd(listOf("powershell", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-Command", script))
        return out?.let(::parseWindowsRouteOutput)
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

    private fun runCmd(cmd: List<String>): String? = runCatching {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val txt = p.inputStream.bufferedReader().readText()
        if (p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0) txt else null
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
        val binArgs: String
        if (useZeptun) {
            binPath = zeptunBin!!.absolutePath
            val excludes = bypassIpv4s.distinct().joinToString(" ") { "--exclude $it/32" }
            binArgs = "'run', '--tun', 'NarcicTun', '--preset', 'desktop', '--mtu', '$tunMtu', '--address', '172.19.0.1/24', '--socks5', '127.0.0.1:$socksPort', '--fake-ip', '--dns-hijack'${if (excludes.isNotEmpty()) ", '$excludes'" else ""}"
        } else {
            val hev = hevBin ?: return Result.failure(IllegalStateException("hev-socks5-tunnel.exe missing"))
            val yaml = buildHevYaml(socksPort, tunMtu, "NarcicTun")
            val ymlFile = File(work, "hev-tun.yml").apply { writeText(yaml) }
            binPath = hev.absolutePath
            binArgs = "'\"${ymlFile.absolutePath.replace("'", "''")}\"'"
        }

        val bypassArray = bypassIpv4s.distinct().joinToString(",") { "'$it'" }
        val scriptFile = File(work, "tun-runner.ps1")
        scriptFile.writeText(
            """
            ${'$'}ErrorActionPreference = 'Continue'
            ${'$'}logPath = '${logFile.absolutePath.replace("'", "''")}'
            ${'$'}readyPath = '${readyFile.absolutePath.replace("'", "''")}'
            ${'$'}runningPath = '${runningFile.absolutePath.replace("'", "''")}'
            ${'$'}stopPath = '${sigFile.absolutePath.replace("'", "''")}'
            ${'$'}gw = '${route.gateway}'
            ${'$'}ifIdx = ${route.interfaceIndex ?: 0}
            ${'$'}bypass = @($bypassArray)

            function Write-Log(${'$'}msg) {
                Add-Content -Path ${'$'}logPath -Value "[$(Get-Date -Format 'HH:mm:ss')] ${'$'}msg"
            }

            Set-Content -Path ${'$'}runningPath -Value ${'$'}PID
            ${'$'}addedRoutes = @()

            try {
                foreach (${'$'}ip in ${'$'}bypass) {
                    if (${'$'}ifIdx -gt 0) {
                        route add ${'$'}ip mask 255.255.255.255 ${'$'}gw metric 1 if ${'$'}ifIdx 2>&1 | Out-Null
                    } else {
                        route add ${'$'}ip mask 255.255.255.255 ${'$'}gw metric 1 2>&1 | Out-Null
                    }
                    ${'$'}addedRoutes += ${'$'}ip
                }
                Write-Log "Installed ${'$'}(${'$'}addedRoutes.Count) bypass host routes"

                ${'$'}psi = New-Object System.Diagnostics.ProcessStartInfo
                ${'$'}psi.FileName = '${binPath.replace("'", "''")}'
                ${'$'}psi.Arguments = (@($binArgs) -join ' ')
                ${'$'}psi.WorkingDirectory = '${HostOs.coresDir().absolutePath.replace("'", "''")}'
                ${'$'}psi.UseShellExecute = ${'$'}false
                ${'$'}psi.CreateNoWindow = ${'$'}true
                ${'$'}psi.RedirectStandardOutput = ${'$'}true
                ${'$'}psi.RedirectStandardError = ${'$'}true
                ${'$'}proc = [System.Diagnostics.Process]::Start(${'$'}psi)
                Write-Log "Started TUN core PID=${'$'}(${'$'}proc.Id)"

                ${'$'}tunIfIdx = 0
                ${'$'}tunName = 'NarcicTun'
                for (${'$'}i = 0; ${'$'}i -lt 50; ${'$'}i++) {
                    if (${'$'}proc.HasExited) { break }
                    ${'$'}adapter = Get-NetAdapter -ErrorAction SilentlyContinue | Where-Object { ${'$'}_.Name -eq 'NarcicTun' -or ${'$'}_.InterfaceDescription -like '*Wintun*' } | Select-Object -First 1
                    if (${'$'}adapter) {
                        ${'$'}tunIfIdx = ${'$'}adapter.ifIndex
                        ${'$'}tunName = ${'$'}adapter.Name
                        break
                    }
                    Start-Sleep -Milliseconds 150
                }

                if (${'$'}tunIfIdx -eq 0 -or ${'$'}proc.HasExited) {
                    ${'$'}errOut = ${'$'}proc.StandardError.ReadToEnd()
                    Write-Log "TUN adapter failed to come up: ${'$'}errOut"
                    Set-Content -Path ${'$'}readyPath -Value "ERR:TUN adapter did not initialize"
                } else {
                    netsh interface ipv4 set address name="${'$'}tunName" static 172.19.0.1 255.255.255.0 2>&1 | Out-Null
                    netsh interface ipv4 set dnsservers name="${'$'}tunName" static 8.8.8.8 primary 2>&1 | Out-Null
                    netsh interface ipv4 add dnsservers name="${'$'}tunName" 1.1.1.1 index=2 2>&1 | Out-Null
                    netsh interface ipv4 set subinterface "${'$'}tunName" mtu=$tunMtu store=active 2>&1 | Out-Null
                    route add 0.0.0.0 mask 128.0.0.0 172.19.0.2 metric 1 if ${'$'}tunIfIdx 2>&1 | Out-Null
                    route add 128.0.0.0 mask 128.0.0.0 172.19.0.2 metric 1 if ${'$'}tunIfIdx 2>&1 | Out-Null
                    ipconfig /flushdns 2>&1 | Out-Null
                    Write-Log "TUN interface ${'$'}tunName (#${'$'}tunIfIdx) configured cleanly"
                    Set-Content -Path ${'$'}readyPath -Value "OK"

                    while (-not ${'$'}proc.HasExited -and -not (Test-Path ${'$'}stopPath)) {
                        Start-Sleep -Milliseconds 200
                    }
                }
            } finally {
                if (${'$'}proc -and -not ${'$'}proc.HasExited) {
                    try { ${'$'}proc.Kill() } catch {}
                }
                route delete 0.0.0.0 mask 128.0.0.0 172.19.0.2 2>&1 | Out-Null
                route delete 128.0.0.0 mask 128.0.0.0 172.19.0.2 2>&1 | Out-Null
                foreach (${'$'}ip in ${'$'}addedRoutes) {
                    route delete ${'$'}ip mask 255.255.255.255 2>&1 | Out-Null
                }
                ipconfig /flushdns 2>&1 | Out-Null
                Remove-Item ${'$'}runningPath -Force -ErrorAction SilentlyContinue
                Write-Log "TUN torn down cleanly"
            }
            """.trimIndent(),
        )

        startLogTailer(logFile)

        // Elevate via RunAs if needed; if already elevated this starts quietly
        val launcherCmd = if (isWindowsAdmin()) {
            listOf("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-WindowStyle", "Hidden", "-File", scriptFile.absolutePath)
        } else {
            listOf(
                "powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command",
                "Start-Process powershell -Verb RunAs -WindowStyle Hidden -ArgumentList '-NoProfile -ExecutionPolicy Bypass -File \"${scriptFile.absolutePath}\"'",
            )
        }
        val launchRes = runCatching {
            val p = ProcessBuilder(launcherCmd).redirectErrorStream(true).start()
            p.waitFor(5, TimeUnit.SECONDS)
        }
        if (launchRes.isFailure) {
            stop()
            return Result.failure(IllegalStateException("Administrator elevation declined or failed"))
        }

        // Wait up to 20s for user to accept UAC and TUN to initialize
        val deadline = System.currentTimeMillis() + 20_000L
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
        val p = ProcessBuilder("net", "session").redirectErrorStream(true).start()
        p.waitFor(2, TimeUnit.SECONDS) && p.exitValue() == 0
    }.getOrDefault(false)
}
