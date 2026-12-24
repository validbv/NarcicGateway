package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import dev.valid7996.narcicgeteway.desktop.sys.SessionTrafficTracker
import dev.valid7996.narcicgeteway.desktop.sys.WindowsNative
import dev.valid7996.narcicgeteway.domain.config.SstpProfile
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.abs

internal interface UnixProcessHandle {
    val isAlive: Boolean
    fun stop()
    fun recentOutput(maxLines: Int = 15): String
}

/**
 * SSTP driver.
 *
 * Windows uses the built-in RAS SSTP client. Linux and macOS use the external
 * `sstpc` + `pppd` pair under root (pkexec / administrator prompt). macOS has
 * no native SSTP client, so that path is explicitly experimental: it only
 * runs when `sstpc` is installed (e.g. `brew install sstp-client`), the server
 * certificate can be verified (system CA or a custom CA — never `--cert-warn`),
 * and the password can be kept out of argv. Otherwise it fails with a clear
 * fallback message (IKEv2, or OpenVPN on TCP 443 to the same server).
 *
 * The password is never placed in process arguments. It lives only in a
 * private (0600) pppd options file that the root wrapper deletes on exit;
 * sstpc's pppd plugin supplies the MPPE keys for SSTP crypto binding.
 */
class SstpDriver internal constructor(
    private val commandRunner: ProtocolCommandRunner,
    private val processStarter: (List<String>, File) -> UnixProcessHandle,
    private val executableFinder: (String) -> File?,
    private val sleeper: (Long) -> Unit,
) {
    constructor() : this(
        commandRunner = ::runProtocolCommand,
        processStarter = { command, workDir ->
            val managed = ProcessSupervisor.start("SSTP", command, workDir)
            object : UnixProcessHandle {
                override val isAlive: Boolean get() = managed.isAlive
                override fun stop() = managed.stop()
                override fun recentOutput(maxLines: Int): String = managed.recentOutput(maxLines)
            }
        },
        executableFinder = { name -> defaultFindExecutable(name) },
        sleeper = { Thread.sleep(it) },
    )

    companion object {
        const val WIN_CONN_NAME = "NarcicGetway-SSTP"
        internal const val PPP_LINK_NAME = "narcic-sstp"

        internal fun defaultFindExecutable(name: String): File? {
            // A bundled copy (if a future build ships one) wins over PATH.
            runCatching { EngineWorkspace.extractBinary(name) }.getOrNull()?.let { return it }
            val dirs = when (HostOs.current) {
                HostOs.MACOS -> listOf(
                    File("/opt/homebrew/sbin"), File("/opt/homebrew/bin"),
                    File("/usr/local/sbin"), File("/usr/local/bin"),
                    File("/opt/local/sbin"), File("/opt/local/bin"),
                    File("/usr/sbin"), File("/usr/bin"),
                )
                else -> listOf(
                    File("/usr/sbin"), File("/usr/bin"),
                    File("/usr/local/sbin"), File("/usr/local/bin"),
                    File("/sbin"), File("/bin"),
                )
            }
            return findExecutable(listOf(name), dirs)
        }
    }

    private var unixProcess: UnixProcessHandle? = null
    private var unixWorkDir: File? = null
    private val trafficTracker = SessionTrafficTracker(listOf(WIN_CONN_NAME, "ppp0"))

    fun connect(
        profile: SstpProfile,
        workDir: File = HostOs.workDir("sstp"),
        enableIpv6: Boolean = false,
        mtu: Int = 1360,
    ): Result<Unit> {
        return when (HostOs.current) {
            HostOs.WINDOWS -> connectWindows(profile, enableIpv6, mtu)
            HostOs.LINUX -> connectUnix(profile, workDir, mtu, isMacos = false)
            HostOs.MACOS -> connectUnix(profile, workDir, mtu, isMacos = true)
        }
    }

    fun queryTrafficTotals(): Pair<Long, Long>? = trafficTracker.querySessionTotals()

    fun disconnect() {
        when (HostOs.current) {
            HostOs.WINDOWS -> runCatching {
                ProcessBuilder("rasdial", WIN_CONN_NAME, "/DISCONNECT")
                    .redirectErrorStream(true).start().waitFor(4, TimeUnit.SECONDS)
            }
            HostOs.LINUX, HostOs.MACOS -> disconnectUnix()
        }
    }

    fun isConnected(): Boolean = when (HostOs.current) {
        HostOs.WINDOWS -> runCatching {
            val p = ProcessBuilder("rasdial").redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor(3, TimeUnit.SECONDS) && out.contains(WIN_CONN_NAME, ignoreCase = true)
        }.getOrDefault(false)
        HostOs.LINUX, HostOs.MACOS -> {
            val dir = unixWorkDir
            unixProcess?.isAlive == true && dir != null && File(dir, "sstp.ready").exists()
        }
    }

    private fun connectWindows(profile: SstpProfile, enableIpv6: Boolean, mtu: Int): Result<Unit> {
        trafficTracker.captureBaseline()
        disconnect()
        val host = profile.serverHost()
        val port = profile.effectivePort()
        val server = if (port != 443) "$host:$port" else host

        val pbkFile = WindowsNative.windowsPhonebookFile()
        WindowsNative.upsertPbkSection(
            pbkFile = pbkFile,
            entryName = WIN_CONN_NAME,
            sectionText = buildWindowsPbkEntry(serverAddress = server, enableIpv6 = enableIpv6),
        )

        val rc = WindowsNative.rasDial(
            pbkPath = pbkFile.absolutePath,
            entryName = WIN_CONN_NAME,
            username = profile.username,
            password = profile.password,
        )
        return if (rc == 0) {
            WindowsNative.trySetWindowsInterfaceMtu(WIN_CONN_NAME, minOf(mtu.coerceIn(1200, 1400), 1360))
            WindowsNative.flushDnsCache()
            LogBus.append("I/SSTP connected to $server")
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException("SSTP failed (rasdial $rc)"))
        }
    }

    internal fun buildWindowsPbkEntry(
        entryName: String = WIN_CONN_NAME,
        serverAddress: String,
        enableIpv6: Boolean = false,
    ): String {
        val guidHex = UUID.randomUUID().toString().replace("-", "").uppercase()
        val uid = abs(UUID.randomUUID().leastSignificantBits % 89999999L) + 10000000L
        return """
            [$entryName]
            Encoding=1
            PBVersion=8
            Type=2
            AutoLogon=0
            UseRasCredentials=1
            DialParamsUID=$uid
            Guid=$guidHex
            VpnStrategy=5
            ExcludedProtocols=0
            LcpExtensions=1
            DataEncryption=256
            SwCompression=0
            NegotiateMultilinkAlways=0
            SkipDoubleDialDialog=0
            DialMode=0
            OverridePref=15
            RedialAttempts=3
            RedialSeconds=60
            IdleDisconnectSeconds=0
            RedialOnLinkFailure=1
            CallbackMode=0
            DisableIKENameEkuCheck=0
            AuthenticateServer=0
            ShareMsFilePrint=1
            BindMsNetClient=1
            SharedPhoneNumbers=0
            GlobalDeviceSettings=0
            PreviewUserPw=1
            PreviewDomain=1
            PreviewPhoneNumber=0
            ShowDialingProgress=0
            ShowMonitorIconInTaskBar=1
            CustomAuthKey=0
            AuthRestrictions=512
            IpPrioritizeRemote=1
            IpInterfaceMetric=0
            IpHeaderCompression=0
            IpAddress=0.0.0.0
            IpDnsAddress=0.0.0.0
            IpDns2Address=0.0.0.0
            IpWinsAddress=0.0.0.0
            IpWins2Address=0.0.0.0
            IpAssign=1
            IpNameAssign=1
            IpDnsFlags=0
            IpNBTFlags=1
            TcpWindowSize=0
            UseFlags=2
            IpSecFlags=0
            IpDnsSuffix=
            Ipv6Assign=${if (enableIpv6) 1 else 0}
            Ipv6Address=::
            Ipv6PrefixLength=0
            Ipv6PrioritizeRemote=${if (enableIpv6) 1 else 0}
            Ipv6InterfaceMetric=0
            Ipv6NameAssign=${if (enableIpv6) 1 else 0}
            Ipv6DnsAddress=::
            Ipv6Dns2Address=::
            Ipv6Prefix=0000000000000000
            Ipv6InterfaceId=0000000000000000

            NETCOMPONENTS=
            ms_msclient=1
            ms_server=1

            MEDIA=rastapi
            Port=VPN1-0
            Device=WAN Miniport (SSTP)

            DEVICE=vpn
            PhoneNumber=$serverAddress
            TryNextAlternateOnFail=1
        """.trimIndent().replace("\n", "\r\n")
    }

    // ------------------------------------------------------------------
    // Linux / macOS: sstpc + pppd under root
    // ------------------------------------------------------------------

    internal data class UnixSstpPlan(
        val command: List<String>,
        val sstpcCommand: List<String>,
        val scriptFile: File,
        val optionsFile: File,
        val caFile: File?,
        val readyFile: File,
        val errorFile: File,
        val stopFile: File,
        val logFile: File,
    )

    internal fun validateUnixProfile(profile: SstpProfile, isMacos: Boolean): String? {
        if (profile.serverHost().isBlank()) return "SSTP server is empty"
        if (profile.username.isBlank()) return "SSTP username is empty"
        if (profile.password.isEmpty()) return "SSTP password is empty"
        if (profile.username.any { it == '\n' || it == '\r' } ||
            profile.password.any { it == '\n' || it == '\r' }
        ) {
            return "SSTP username/password must not contain line breaks"
        }
        if (isMacos && profile.acceptAllCertificates && profile.customCaPem.isBlank()) {
            return "Experimental macOS SSTP requires certificate verification: this profile trusts " +
                "all certificates, so it was not started. Disable \"trust all certificates\" (or add " +
                "the server CA), or use IKEv2 / OpenVPN on TCP 443 to the same server instead."
        }
        return null
    }

    internal fun pppQuote(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    internal fun buildPppOptions(profile: SstpProfile, mtu: Int, isMacos: Boolean): String {
        val effectiveMtu = minOf(mtu.coerceIn(1200, 1400), profile.mtu.coerceIn(1200, 1400))
        val authLines = when (profile.authProtocol.uppercase()) {
            SstpProfile.AUTH_PAP -> listOf(
                "refuse-eap", "refuse-chap", "refuse-mschap", "refuse-mschap-v2",
            )
            SstpProfile.AUTH_CHAP -> listOf(
                "refuse-eap", "refuse-pap", "refuse-mschap", "refuse-mschap-v2",
            )
            else -> listOf(
                "require-mschap-v2", "require-mppe",
                "refuse-eap", "refuse-pap", "refuse-chap", "refuse-mschap",
            )
        }
        return buildList {
            add("name ${pppQuote(profile.username)}")
            add("password ${pppQuote(profile.password)}")
            add("remotename $PPP_LINK_NAME")
            add("linkname $PPP_LINK_NAME")
            add("ipparam $PPP_LINK_NAME")
            add("noauth")
            add("noipdefault")
            add("noccp")
            add("nobsdcomp")
            add("nodeflate")
            add("defaultroute")
            if (isMacos) add("replacedefaultroute")
            add("usepeerdns")
            add("mtu $effectiveMtu")
            add("mru ${profile.mru.coerceIn(1200, 1400)}")
            add("lcp-echo-interval 20")
            add("lcp-echo-failure 3")
            addAll(authLines)
        }.joinToString("\n") + "\n"
    }

    internal fun buildSstpcCommand(
        profile: SstpProfile,
        sstpc: File,
        optionsFile: File,
        caFile: File?,
        isMacos: Boolean,
        supportsSaveServerRoute: Boolean,
    ): List<String> {
        val host = profile.serverHost()
        val port = profile.effectivePort()
        val target = if (port != 443) "$host:$port" else host
        return buildList {
            add(sstpc.absolutePath)
            add("--log-stderr")
            add("--ipparam"); add(PPP_LINK_NAME)
            add("--host"); add(profile.effectiveSni())
            add("--tls-ext")
            if (caFile != null) {
                add("--ca-cert"); add(caFile.absolutePath)
            } else if (!isMacos && profile.acceptAllCertificates) {
                // Linux keeps the profile's explicit trust-all setting; macOS
                // experimental mode refuses it in validateUnixProfile().
                add("--cert-warn")
            }
            if (supportsSaveServerRoute) add("--save-server-route")
            add(target)
            // Everything after the host is passed to pppd by sstpc. The
            // credential itself is inside the private options file, not argv.
            add("file"); add(optionsFile.absolutePath)
        }
    }

    internal fun buildUnixWrapperScript(
        plan: UnixSstpPlan,
        isMacos: Boolean,
    ): String {
        val sstpcCmd = plan.sstpcCommand.joinToString(" ") { shellQuote(it) }
        val readyCheck = if (isMacos) {
            """
            ppp_iface() {
              for i in ${'$'}(/sbin/ifconfig -l); do
                case "${'$'}i" in
                  ppp*) if /sbin/ifconfig "${'$'}i" 2>/dev/null | grep -q 'inet '; then echo "${'$'}i"; return 0; fi ;;
                esac
              done
              return 1
            }
            default_iface() { /sbin/route -n get default 2>/dev/null | awk '/interface:/{print ${'$'}2}'; }
            """.trimIndent()
        } else {
            """
            ppp_iface() {
              ip -o -4 addr show up 2>/dev/null | awk '${'$'}2 ~ /^ppp/ {print ${'$'}2; exit}'
            }
            default_iface() { ip -4 route show default 2>/dev/null | awk '{for(i=1;i<=NF;i++) if(${'$'}i=="dev") print ${'$'}(i+1)}' | head -n 1; }
            """.trimIndent()
        }
        val dnsSetup = if (isMacos) {
            """
            # Snapshot the primary service DNS so cleanup can restore it exactly.
            PHYS_IFACE="${'$'}(/sbin/route -n get default 2>/dev/null | awk '/interface:/{print ${'$'}2}')"
            DNS_SERVICE=""
            DNS_SNAPSHOT=""
            if [ -n "${'$'}PHYS_IFACE" ]; then
              DNS_SERVICE="${'$'}(/usr/sbin/networksetup -listnetworkserviceorder 2>/dev/null | awk -v dev="${'$'}PHYS_IFACE" '
                /^\\([0-9]+\\) / { svc=${'$'}0; sub(/^\\([0-9]+\\) /, "", svc) }
                index(${'$'}0, "Device: " dev ")") { print svc; exit }')"
              if [ -n "${'$'}DNS_SERVICE" ]; then
                DNS_SNAPSHOT="${'$'}(/usr/sbin/networksetup -getdnsservers "${'$'}DNS_SERVICE" 2>/dev/null | grep -E '^[0-9.]+${'$'}' | tr '\\n' ' ')"
              fi
            fi
            apply_peer_dns() {
              [ -n "${'$'}DNS_SERVICE" ] || return 0
              PEER_DNS="${'$'}(grep -E 'DNS address' ${shellQuote(plan.logFile.absolutePath)} 2>/dev/null | grep -oE '[0-9]+\\.[0-9]+\\.[0-9]+\\.[0-9]+' | sort -u | tr '\\n' ' ')"
              if [ -n "${'$'}PEER_DNS" ]; then
                /usr/sbin/networksetup -setdnsservers "${'$'}DNS_SERVICE" ${'$'}PEER_DNS >/dev/null 2>&1 || true
              fi
            }
            restore_dns() {
              [ -n "${'$'}DNS_SERVICE" ] || return 0
              if [ -n "${'$'}DNS_SNAPSHOT" ]; then
                /usr/sbin/networksetup -setdnsservers "${'$'}DNS_SERVICE" ${'$'}DNS_SNAPSHOT >/dev/null 2>&1 || true
              else
                /usr/sbin/networksetup -setdnsservers "${'$'}DNS_SERVICE" Empty >/dev/null 2>&1 || true
              fi
              /usr/bin/dscacheutil -flushcache >/dev/null 2>&1 || true
            }
            """.trimIndent()
        } else {
            """
            apply_peer_dns() { :; }
            restore_dns() {
              command -v resolvectl >/dev/null 2>&1 && resolvectl flush-caches >/dev/null 2>&1 || true
            }
            """.trimIndent()
        }
        return """
            #!/bin/bash
            # Narcic Getway SSTP root wrapper. Contains no secrets: the pppd
            # options file it points at is private and deleted by cleanup().
            umask 077
            READY=${shellQuote(plan.readyFile.absolutePath)}
            ERROR=${shellQuote(plan.errorFile.absolutePath)}
            STOP=${shellQuote(plan.stopFile.absolutePath)}
            LOG=${shellQuote(plan.logFile.absolutePath)}
            OPTIONS=${shellQuote(plan.optionsFile.absolutePath)}
            CHILD=""
            $readyCheck
            $dnsSetup
            cleanup() {
              if [ -n "${'$'}CHILD" ] && kill -0 "${'$'}CHILD" 2>/dev/null; then
                kill -TERM "${'$'}CHILD" 2>/dev/null || true
                for _ in 1 2 3 4 5 6 7 8 9 10; do
                  kill -0 "${'$'}CHILD" 2>/dev/null || break
                  sleep 0.3
                done
                kill -KILL "${'$'}CHILD" 2>/dev/null || true
              fi
              # pppd removes the default route it installed when it exits;
              # make sure no stale ppp default route survives a hard kill.
              IFACE="${'$'}(default_iface)"
              case "${'$'}IFACE" in
                ppp*) ${if (isMacos) "/sbin/route -n delete default >/dev/null 2>&1 || true" else "ip route del default dev \"${'$'}IFACE\" >/dev/null 2>&1 || true"} ;;
              esac
              restore_dns
              rm -f "${'$'}OPTIONS" "${'$'}READY"
            }
            trap cleanup EXIT INT TERM
            rm -f "${'$'}READY" "${'$'}ERROR" "${'$'}STOP"
            : > "${'$'}LOG"
            $sstpcCmd >>"${'$'}LOG" 2>&1 &
            CHILD=${'$'}!
            while kill -0 "${'$'}CHILD" 2>/dev/null; do
              if [ -f "${'$'}STOP" ]; then
                exit 0
              fi
              IFACE="${'$'}(ppp_iface)"
              if [ -n "${'$'}IFACE" ] && [ "${'$'}(default_iface)" = "${'$'}IFACE" ] && [ ! -f "${'$'}READY" ]; then
                apply_peer_dns
                echo "${'$'}IFACE" > "${'$'}READY"
              fi
              sleep 0.4
            done
            wait "${'$'}CHILD"
            RC=${'$'}?
            if [ ! -f "${'$'}STOP" ] && [ "${'$'}RC" -ne 0 ]; then
              tail -n 20 "${'$'}LOG" > "${'$'}ERROR" 2>/dev/null || echo "sstpc exited with code ${'$'}RC" > "${'$'}ERROR"
            fi
            exit "${'$'}RC"
        """.trimIndent() + "\n"
    }

    /** First ppp interface with an IPv4 address in `ifconfig`/`ip addr` output. */
    internal fun parsePppInterface(output: String): String? {
        val mac = Regex("""(?m)^(ppp\d+):.*?^\s+inet\s+\d+\.\d+\.\d+\.\d+""", RegexOption.DOT_MATCHES_ALL)
        mac.find(output)?.let { return it.groupValues[1] }
        val linux = Regex("""(?m)^\d+:\s+(ppp\d+)\s+inet\s+\d+\.\d+\.\d+\.\d+""")
        return linux.find(output)?.groupValues?.getOrNull(1)
    }

    internal fun parseDefaultRouteInterface(output: String): String? {
        Regex("""(?m)^\s*interface:\s*(\S+)""").find(output)?.let { return it.groupValues[1] }
        return Regex("""(?m)^default\b.*\bdev\s+(\S+)""").find(output)?.groupValues?.getOrNull(1)
    }

    internal fun parsePeerDns(output: String): List<String> =
        output.lineSequence()
            .filter { "DNS address" in it }
            .mapNotNull { Regex("""\d+\.\d+\.\d+\.\d+""").find(it)?.value }
            .distinct()
            .toList()

    internal fun connectUnix(
        profile: SstpProfile,
        workDir: File,
        mtu: Int,
        isMacos: Boolean,
        waitMs: Long = if (isMacos) 75_000L else 45_000L,
    ): Result<Unit> {
        validateUnixProfile(profile, isMacos)?.let {
            return Result.failure(IllegalStateException(it))
        }
        val sstpc = executableFinder("sstpc") ?: return Result.failure(
            IllegalStateException(
                if (isMacos) {
                    "Experimental macOS SSTP needs the external sstpc client (not installed). " +
                        "Install it with \"brew install sstp-client\", or use IKEv2 / OpenVPN on TCP 443 " +
                        "to the same server instead."
                } else {
                    "sstpc is not installed. Install the sstp-client package, or use IKEv2 / OpenVPN " +
                        "on TCP 443 to the same server instead."
                },
            ),
        )
        if (executableFinder("pppd") == null && !File("/usr/sbin/pppd").exists()) {
            return Result.failure(
                IllegalStateException(
                    "pppd is not available, so SSTP cannot run here. Use IKEv2 / OpenVPN on TCP 443 " +
                        "to the same server instead.",
                ),
            )
        }

        trafficTracker.captureBaseline()
        disconnectUnix()
        workDir.mkdirs()
        unixWorkDir = workDir

        val optionsFile = writePrivateFile(
            File(workDir, "sstp-ppp.options"),
            buildPppOptions(profile, mtu, isMacos),
        )
        val caFile = profile.customCaPem.trim().takeIf { it.isNotEmpty() }?.let { pem ->
            writePrivateFile(File(workDir, "sstp-ca.pem"), pem + "\n")
        }
        if (!isMacos && profile.acceptAllCertificates && caFile == null) {
            LogBus.append("W/SSTP certificate verification is disabled by this profile (trust-all)")
        }
        val help = commandRunner(listOf(sstpc.absolutePath, "--help"), 5_000L, null)
        val sstpcCommand = buildSstpcCommand(
            profile = profile,
            sstpc = sstpc,
            optionsFile = optionsFile,
            caFile = caFile,
            isMacos = isMacos,
            supportsSaveServerRoute = "--save-server-route" in help.output,
        )
        val scriptFile = File(workDir, "sstp-root-wrapper.sh")
        val plan = UnixSstpPlan(
            command = if (isMacos) macAdminScriptCommand(scriptFile) else listOf("pkexec", "/bin/bash", scriptFile.absolutePath),
            sstpcCommand = sstpcCommand,
            scriptFile = scriptFile,
            optionsFile = optionsFile,
            caFile = caFile,
            readyFile = File(workDir, "sstp.ready"),
            errorFile = File(workDir, "sstp.error"),
            stopFile = File(workDir, "sstp.stop"),
            logFile = File(workDir, "sstp.log"),
        )
        listOf(plan.readyFile, plan.errorFile, plan.stopFile).forEach { runCatching { it.delete() } }
        scriptFile.writeText(buildUnixWrapperScript(plan, isMacos))
        scriptFile.setExecutable(true, true)

        if (isMacos) {
            LogBus.append("I/SSTP experimental macOS mode: sstpc+pppd as root, certificate verification on")
        }
        val process = runCatching { processStarter(plan.command, workDir) }.getOrElse { err ->
            cleanupUnixFiles(workDir)
            return Result.failure(IllegalStateException("Failed to start SSTP helper: ${err.message}"))
        }
        unixProcess = process

        val deadline = System.currentTimeMillis() + waitMs
        while (System.currentTimeMillis() < deadline) {
            if (plan.readyFile.exists()) {
                val iface = runCatching { plan.readyFile.readText().trim() }.getOrDefault("")
                LogBus.append("I/SSTP connected via $iface (${profile.serverHost()}:${profile.effectivePort()})")
                return Result.success(Unit)
            }
            if (plan.errorFile.exists() || !process.isAlive) break
            sleeper(250L)
        }

        val detail = sanitizeSstpDetail(
            profile,
            listOf(
                runCatching { plan.errorFile.readText() }.getOrDefault(""),
                runCatching { plan.logFile.readText() }.getOrDefault(""),
                process.recentOutput(8),
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
        )
        disconnectUnix()
        return Result.failure(
            IllegalStateException(
                buildString {
                    append(
                        if (isMacos) {
                            "Experimental macOS SSTP did not come up (sstpc+pppd). "
                        } else {
                            "SSTP did not come up (sstpc+pppd). "
                        },
                    )
                    if (detail.isNotBlank()) append(detail.lineSequence().lastOrNull { it.isNotBlank() }?.trim()).append(" ")
                    append(
                        "Check the server, username/password and certificate; if the pppd plugin is " +
                            "missing or incompatible, use IKEv2 / OpenVPN on TCP 443 to the same server.",
                    )
                },
            ),
        )
    }

    internal fun sanitizeSstpDetail(profile: SstpProfile, detail: String): String =
        if (profile.password.isEmpty()) detail else detail.replace(profile.password, "***")

    private fun disconnectUnix() {
        val dir = unixWorkDir
        val process = unixProcess
        if (dir != null) {
            runCatching { File(dir, "sstp.stop").writeText("stop") }
        }
        if (process != null) {
            val deadline = System.currentTimeMillis() + 6_000L
            while (process.isAlive && System.currentTimeMillis() < deadline) {
                sleeper(200L)
            }
            if (process.isAlive) process.stop()
        }
        unixProcess = null
        if (dir != null) cleanupUnixFiles(dir)
    }

    private fun cleanupUnixFiles(workDir: File) {
        listOf("sstp-ppp.options", "sstp.ready", "sstp.stop").forEach { name ->
            runCatching { File(workDir, name).delete() }
        }
    }
}
