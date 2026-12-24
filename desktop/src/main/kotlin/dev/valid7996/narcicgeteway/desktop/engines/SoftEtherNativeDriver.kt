package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.SessionTrafficTracker
import dev.valid7996.narcicgeteway.desktop.sys.WindowsNative
import dev.valid7996.narcicgeteway.domain.softether.SoftEtherProfile
import java.io.File

/**
 * Optional native SoftEther client (Windows / Linux only).
 *
 * This is deliberately *optional and heavy*: it drives an installed SoftEther
 * VPN Client service through `vpncmd`, creating a virtual network adapter.
 * Nothing is bundled or installed silently. When the client is missing the
 * user gets a clear message instead of a half-started tunnel.
 *
 * macOS is not supported natively: the SoftEther virtual adapter needs a TAP
 * driver, which modern macOS no longer allows (utun is L3-only, SoftEther's
 * native protocol is L2 Ethernet). On macOS the same server should be reached
 * through its OpenVPN clone function (VPN Gate profiles already do this via
 * sing-box) or its L2TP/IPsec function with the built-in macOS client.
 *
 * The account password is fed to `vpncmd AccountPasswordSet` on stdin, never
 * in argv, and the temporary account is deleted on disconnect/failure so the
 * credential is not left stored in the SoftEther client configuration.
 */
class SoftEtherNativeDriver internal constructor(
    private val commandRunner: ProtocolCommandRunner,
    private val executableFinder: (String) -> File?,
    private val sleeper: (Long) -> Unit,
    private val hostOs: HostOs,
) {
    constructor() : this(
        commandRunner = ::runProtocolCommand,
        executableFinder = { name -> defaultFindExecutable(name) },
        sleeper = { Thread.sleep(it) },
        hostOs = HostOs.current,
    )

    companion object {
        const val ACCOUNT_NAME = "NarcicGetway"
        const val NIC_NAME = "NARCIC"
        internal const val WINDOWS_SERVICE = "SEVPNCLIENT"

        internal fun defaultFindExecutable(name: String): File? {
            runCatching { EngineWorkspace.extractBinary(name) }.getOrNull()?.let { return it }
            val exe = HostOs.current.exeName(name)
            val dirs = buildList {
                add(File(HostOs.coresDir(), "softether"))
                add(HostOs.coresDir())
                when (HostOs.current) {
                    HostOs.WINDOWS -> {
                        listOf("ProgramFiles", "ProgramFiles(x86)").forEach { env ->
                            System.getenv(env)?.takeIf { it.isNotBlank() }?.let { base ->
                                add(File(base, "SoftEther VPN Client"))
                                add(File(base, "SoftEther VPN"))
                            }
                        }
                    }
                    HostOs.LINUX -> {
                        add(File("/usr/local/vpnclient"))
                        add(File("/opt/vpnclient"))
                        add(File("/usr/local/bin"))
                        add(File("/usr/bin"))
                    }
                    HostOs.MACOS -> Unit
                }
            }
            return findExecutable(listOf(exe, name), dirs)
        }

        fun macFallbackMessage(profile: SoftEtherProfile): String =
            "Native SoftEther is not supported on macOS: its virtual adapter needs a TAP driver, " +
                "which modern macOS does not allow (utun is L3-only). Connect to the same server " +
                "(${profile.displayHost()}) through its OpenVPN function on TCP ${profile.effectivePort()} " +
                "(VPN Gate servers in the list already do this), or through L2TP/IPsec with the " +
                "built-in macOS VPN client using the server's IPsec pre-shared key."

        fun missingClientMessage(hostOs: HostOs): String =
            "Optional native SoftEther client is not installed. Install SoftEther VPN Client " +
                (if (hostOs == HostOs.WINDOWS) {
                    "(its service and virtual adapter need administrator approval)"
                } else {
                    "(its vpnclient service needs root to create the TAP adapter)"
                }) +
                ", or place vpncmd/vpnclient in the app cores/softether folder. " +
                "Alternatively use a VPN Gate server (OpenVPN) or the same server's OpenVPN/L2TP function."
    }

    enum class AccountStatus {
        CONNECTED,
        CONNECTING,
        DISCONNECTED,
        MISSING,
        UNKNOWN,
    }

    private val trafficTracker = SessionTrafficTracker(listOf("vpn_${NIC_NAME.lowercase()}", NIC_NAME))
    @Volatile private var activeVpncmd: File? = null
    @Volatile private var connected: Boolean = false
    @Volatile private var lastStatusCheckMs: Long = 0L
    @Volatile private var lastStatus: AccountStatus = AccountStatus.UNKNOWN

    fun queryTrafficTotals(): Pair<Long, Long>? = trafficTracker.querySessionTotals()

    fun isConnected(): Boolean {
        if (!connected) return false
        val vpncmd = activeVpncmd ?: return false
        // Telemetry polls every second; vpncmd does not need to.
        val now = System.currentTimeMillis()
        if (now - lastStatusCheckMs < 5_000L && lastStatus != AccountStatus.UNKNOWN) {
            return lastStatus == AccountStatus.CONNECTED
        }
        lastStatusCheckMs = now
        lastStatus = accountStatus(vpncmd)
        return lastStatus == AccountStatus.CONNECTED
    }

    internal fun vpncmdCommand(vpncmd: File, vararg args: String): List<String> =
        listOf(vpncmd.absolutePath, "localhost", "/CLIENT", "/CMD") + args.toList()

    internal fun accountCreateCommand(vpncmd: File, profile: SoftEtherProfile): List<String> =
        vpncmdCommand(
            vpncmd,
            "AccountCreate", ACCOUNT_NAME,
            "/SERVER:${profile.dialHost()}:${profile.effectivePort()}",
            "/HUB:${profile.effectiveHub()}",
            "/USERNAME:${profile.effectiveUsername()}",
            "/NICNAME:$NIC_NAME",
        )

    /** Password goes on stdin (prompt + confirmation), never in argv. */
    internal fun accountPasswordCommand(vpncmd: File): List<String> =
        vpncmdCommand(vpncmd, "AccountPasswordSet", ACCOUNT_NAME, "/TYPE:standard")

    internal fun accountPasswordStdin(profile: SoftEtherProfile): String =
        "${profile.effectivePassword()}\n${profile.effectivePassword()}\n"

    internal fun parseAccountStatus(output: String, accountName: String = ACCOUNT_NAME): AccountStatus {
        val lower = output.lowercase()
        if ("connection completed" in lower || "session established" in lower) {
            return AccountStatus.CONNECTED
        }
        // AccountList rows: name row followed by a Status row.
        val lines = output.lines()
        var inAccount = false
        for (line in lines) {
            val parts = line.split('|', limit = 2).map { it.trim() }
            if (parts.size == 2 && parts[0].contains("VPN Connection Setting Name", ignoreCase = true)) {
                inAccount = parts[1].equals(accountName, ignoreCase = true)
                continue
            }
            if (inAccount && parts.size == 2 &&
                (parts[0].equals("Status", ignoreCase = true) || parts[0].equals("Session Status", ignoreCase = true))
            ) {
                return statusFromText(parts[1])
            }
        }
        if ("not found" in lower || "does not exist" in lower || "no such" in lower) {
            return AccountStatus.MISSING
        }
        return AccountStatus.UNKNOWN
    }

    private fun statusFromText(text: String): AccountStatus = when {
        text.contains("Connected", ignoreCase = true) &&
            !text.contains("Disconnected", ignoreCase = true) -> AccountStatus.CONNECTED
        text.contains("Connecting", ignoreCase = true) ||
            text.contains("Retrying", ignoreCase = true) -> AccountStatus.CONNECTING
        text.contains("Disconnected", ignoreCase = true) ||
            text.contains("Offline", ignoreCase = true) -> AccountStatus.DISCONNECTED
        else -> AccountStatus.UNKNOWN
    }

    internal fun parseNicNames(output: String): Set<String> {
        val names = mutableSetOf<String>()
        for (line in output.lines()) {
            val parts = line.split('|', limit = 2).map { it.trim() }
            if (parts.size == 2 &&
                (parts[0].contains("Virtual Network Adapter Name", ignoreCase = true) ||
                    parts[0].equals("Name", ignoreCase = true))
            ) {
                if (parts[1].isNotEmpty()) names += parts[1]
            }
        }
        return names
    }

    fun connect(profile: SoftEtherProfile): Result<Unit> {
        if (!profile.isValid) {
            return Result.failure(IllegalStateException("SoftEther server is empty"))
        }
        if (hostOs == HostOs.MACOS) {
            return Result.failure(IllegalStateException(macFallbackMessage(profile)))
        }
        val vpncmd = executableFinder("vpncmd")
            ?: return Result.failure(IllegalStateException(missingClientMessage(hostOs)))
        val vpnclient = executableFinder("vpnclient")

        trafficTracker.captureBaseline()
        cleanupAccount(vpncmd)

        ensureClientService(vpncmd, vpnclient)?.let { error ->
            return Result.failure(IllegalStateException(error))
        }

        // Virtual adapter (driver install on Windows may prompt for admin).
        val nicList = commandRunner(vpncmdCommand(vpncmd, "NicList"), 20_000L, null)
        if (NIC_NAME !in parseNicNames(nicList.output)) {
            val created = commandRunner(vpncmdCommand(vpncmd, "NicCreate", NIC_NAME), 60_000L, null)
            if (!created.succeeded && NIC_NAME !in parseNicNames(
                    commandRunner(vpncmdCommand(vpncmd, "NicList"), 20_000L, null).output,
                )
            ) {
                return Result.failure(
                    IllegalStateException(
                        "Could not create the SoftEther virtual adapter \"$NIC_NAME\" " +
                            "(${created.firstUsefulLine()}). Administrator approval is required; " +
                            "approve the driver install or create the adapter in SoftEther VPN Client Manager.",
                    ),
                )
            }
        }
        commandRunner(vpncmdCommand(vpncmd, "NicEnable", NIC_NAME), 20_000L, null)

        // Fresh account every time so server/hub/user/password never go stale.
        commandRunner(vpncmdCommand(vpncmd, "AccountDelete", ACCOUNT_NAME), 20_000L, null)
        val createdAccount = commandRunner(accountCreateCommand(vpncmd, profile), 30_000L, null)
        if (!createdAccount.succeeded) {
            return Result.failure(
                IllegalStateException(
                    "SoftEther AccountCreate failed (${createdAccount.firstUsefulLine()}). " +
                        "Check the server, port and hub name.",
                ),
            )
        }
        val passwordSet = commandRunner(
            accountPasswordCommand(vpncmd),
            30_000L,
            accountPasswordStdin(profile),
        )
        if (!passwordSet.succeeded) {
            cleanupAccount(vpncmd)
            return Result.failure(
                IllegalStateException(
                    "SoftEther AccountPasswordSet failed (${passwordSet.firstUsefulLine()}).",
                ),
            )
        }
        if (profile.udpAcceleration) {
            val udp = commandRunner(
                vpncmdCommand(vpncmd, "AccountUdpAccelEnable", ACCOUNT_NAME),
                15_000L,
                null,
            )
            if (!udp.succeeded) {
                LogBus.append("W/SoftEther UDP acceleration could not be enabled; continuing over TCP")
            }
        }

        val connect = commandRunner(
            vpncmdCommand(vpncmd, "AccountConnect", ACCOUNT_NAME),
            30_000L,
            null,
        )
        if (!connect.succeeded) {
            cleanupAccount(vpncmd)
            return Result.failure(
                IllegalStateException(
                    "SoftEther AccountConnect failed (${connect.firstUsefulLine()}).",
                ),
            )
        }

        val deadline = System.currentTimeMillis() + 60_000L
        var last = AccountStatus.UNKNOWN
        while (System.currentTimeMillis() < deadline) {
            last = accountStatus(vpncmd)
            if (last == AccountStatus.CONNECTED) break
            sleeper(1_000L)
        }
        if (last != AccountStatus.CONNECTED) {
            cleanupAccount(vpncmd)
            return Result.failure(
                IllegalStateException(
                    "SoftEther did not reach Connected state (last status: $last) for " +
                        "${profile.dialHost()}:${profile.effectivePort()} hub ${profile.effectiveHub()}. " +
                        "Check username/password and that the hub accepts standard password authentication.",
                ),
            )
        }

        // L2 is up; the adapter still needs IP/DNS/default route.
        val networkError = configureAdapterNetwork()
        if (networkError != null) {
            cleanupAccount(vpncmd)
            return Result.failure(IllegalStateException(networkError))
        }

        activeVpncmd = vpncmd
        connected = true
        LogBus.append(
            "I/SoftEther native connected to ${profile.dialHost()}:${profile.effectivePort()} " +
                "hub ${profile.effectiveHub()} via adapter $NIC_NAME",
        )
        return Result.success(Unit)
    }

    private fun accountStatus(vpncmd: File): AccountStatus {
        val status = commandRunner(
            vpncmdCommand(vpncmd, "AccountStatusGet", ACCOUNT_NAME),
            15_000L,
            null,
        )
        val parsed = parseAccountStatus(status.output)
        if (parsed != AccountStatus.UNKNOWN) return parsed
        val list = commandRunner(vpncmdCommand(vpncmd, "AccountList"), 15_000L, null)
        return parseAccountStatus(list.output)
    }

    private fun ensureClientService(vpncmd: File, vpnclient: File?): String? {
        // If vpncmd can already talk to the client service, nothing to start.
        if (commandRunner(vpncmdCommand(vpncmd, "VersionGet"), 10_000L, null).succeeded) {
            return null
        }
        return when (hostOs) {
            HostOs.WINDOWS -> {
                val query = commandRunner(listOf("sc", "query", WINDOWS_SERVICE), 10_000L, null)
                if (!query.succeeded) {
                    return "SoftEther VPN Client service ($WINDOWS_SERVICE) is not installed. " +
                        "Install SoftEther VPN Client (administrator approval installs its service " +
                        "and virtual adapter), then connect again."
                }
                val started = if (WindowsNative.isProcessElevated()) {
                    commandRunner(listOf("net", "start", WINDOWS_SERVICE), 30_000L, null).succeeded
                } else {
                    WindowsNative.shellExecuteElevateAndWait(
                        exePath = File(
                            System.getenv("SystemRoot")?.takeIf { it.isNotBlank() } ?: "C:\\Windows",
                            "System32\\net.exe",
                        ).absolutePath,
                        arguments = "start $WINDOWS_SERVICE",
                        timeoutMs = 45_000L,
                    ) == 0
                }
                if (started || commandRunner(vpncmdCommand(vpncmd, "VersionGet"), 10_000L, null).succeeded) {
                    null
                } else {
                    "SoftEther VPN Client service could not be started (administrator approval required)."
                }
            }
            HostOs.LINUX -> {
                if (vpnclient == null) {
                    return missingClientMessage(hostOs)
                }
                val started = commandRunner(
                    listOf("pkexec", vpnclient.absolutePath, "start"),
                    45_000L,
                    null,
                )
                // `vpnclient start` daemonizes; give the management socket a moment.
                repeat(10) {
                    if (commandRunner(vpncmdCommand(vpncmd, "VersionGet"), 5_000L, null).succeeded) {
                        return null
                    }
                    sleeper(500L)
                }
                if (started.succeeded) {
                    "SoftEther vpnclient started but vpncmd cannot reach it on localhost."
                } else {
                    "SoftEther vpnclient could not be started as root (${started.firstUsefulLine()}). " +
                        "Root is required to create the TAP adapter."
                }
            }
            HostOs.MACOS -> macFallbackMessage(SoftEtherProfile())
        }
    }

    /**
     * After the L2 session is established the virtual adapter needs DHCP.
     * Windows does this itself; Linux usually needs an explicit DHCP run and
     * a default route through the TAP interface. Failure is reported (and the
     * account torn down) instead of claiming a working tunnel.
     */
    private fun configureAdapterNetwork(): String? {
        return when (hostOs) {
            HostOs.WINDOWS -> {
                // Wait briefly for DHCP on the SoftEther adapter.
                val deadline = System.currentTimeMillis() + 30_000L
                while (System.currentTimeMillis() < deadline) {
                    val ipconfig = commandRunner(listOf("ipconfig"), 10_000L, null)
                    if (parseWindowsAdapterHasIpv4(ipconfig.output)) {
                        commandRunner(listOf("ipconfig", "/flushdns"), 5_000L, null)
                        return null
                    }
                    sleeper(1_000L)
                }
                "SoftEther connected at L2 but the virtual adapter got no IPv4 address via DHCP. " +
                    "Check that the hub provides DHCP/SecureNAT, then reconnect."
            }
            HostOs.LINUX -> {
                val iface = "vpn_${NIC_NAME.lowercase()}"
                val dhcp = listOf(
                    listOf("nmcli", "device", "connect", iface),
                    listOf("pkexec", "dhclient", "-v", iface),
                    listOf("pkexec", "dhcpcd", iface),
                    listOf("pkexec", "udhcpc", "-i", iface, "-n", "-q"),
                )
                var lastError = ""
                for (command in dhcp) {
                    val result = commandRunner(command, 45_000L, null)
                    if (result.succeeded && linuxInterfaceHasIpv4(iface)) {
                        return ensureLinuxDefaultRoute(iface)
                    }
                    lastError = result.firstUsefulLine()
                }
                "SoftEther connected at L2 but DHCP on $iface failed ($lastError). " +
                    "Install NetworkManager/dhclient/dhcpcd, or configure $iface manually."
            }
            HostOs.MACOS -> macFallbackMessage(SoftEtherProfile())
        }
    }

    internal fun parseWindowsAdapterHasIpv4(ipconfigOutput: String): Boolean {
        var inSoftEtherAdapter = false
        for (line in ipconfigOutput.lines()) {
            if (line.isNotBlank() && !line.startsWith(" ") && !line.startsWith("\t")) {
                inSoftEtherAdapter = NIC_NAME in line || "SoftEther" in line
            }
            if (inSoftEtherAdapter && "IPv4" in line &&
                Regex("""\d+\.\d+\.\d+\.\d+""").containsMatchIn(line) &&
                "169.254." !in line
            ) {
                return true
            }
        }
        return false
    }

    private fun linuxInterfaceHasIpv4(iface: String): Boolean {
        val result = commandRunner(listOf("ip", "-o", "-4", "addr", "show", "dev", iface), 5_000L, null)
        return result.succeeded && Regex("""inet\s+\d+\.\d+\.\d+\.\d+""").containsMatchIn(result.output)
    }

    private fun ensureLinuxDefaultRoute(iface: String): String? {
        val routes = commandRunner(listOf("ip", "-4", "route", "show", "default"), 5_000L, null)
        if (Regex("""(?m)^default\b.*\bdev\s+${Regex.escape(iface)}\b""").containsMatchIn(routes.output)) {
            return null
        }
        // DHCP gave an address but no default route: use the DHCP gateway if
        // the lease exposed one, otherwise fail loudly rather than blackhole.
        val gateway = Regex("""(?m)^default\s+via\s+(\d+\.\d+\.\d+\.\d+)\s+dev\s+${Regex.escape(iface)}\b""")
            .find(routes.output)?.groupValues?.getOrNull(1)
        if (gateway == null) {
            return "SoftEther adapter $iface has an IP but no default route through the tunnel. " +
                "Check the hub DHCP options (default gateway/DNS), then reconnect."
        }
        val added = commandRunner(
            listOf("pkexec", "ip", "route", "replace", "default", "via", gateway, "dev", iface, "metric", "5"),
            20_000L,
            null,
        )
        return if (added.succeeded) {
            null
        } else {
            "Could not install the SoftEther default route via $gateway dev $iface (${added.firstUsefulLine()})."
        }
    }

    fun disconnect() {
        // Never prompt for root/admin just because the app is shutting down:
        // only clean up a session this driver actually started.
        val vpncmd = activeVpncmd
        if (vpncmd != null && connected && hostOs != HostOs.MACOS) {
            disconnectInternal(vpncmd)
        }
        connected = false
        activeVpncmd = null
    }

    private fun disconnectInternal(vpncmd: File) {
        cleanupAccount(vpncmd)
        when (hostOs) {
            HostOs.WINDOWS -> commandRunner(listOf("ipconfig", "/flushdns"), 5_000L, null)
            HostOs.LINUX -> {
                val iface = "vpn_${NIC_NAME.lowercase()}"
                // Release DHCP + drop any tunnel default route/DNS leftovers.
                commandRunner(listOf("nmcli", "device", "disconnect", iface), 15_000L, null)
                commandRunner(listOf("pkexec", "dhclient", "-r", iface), 15_000L, null)
                commandRunner(listOf("pkexec", "ip", "route", "del", "default", "dev", iface), 10_000L, null)
                commandRunner(listOf("resolvectl", "flush-caches"), 5_000L, null)
            }
            HostOs.MACOS -> Unit
        }
        connected = false
    }

    private fun cleanupAccount(vpncmd: File) {
        commandRunner(vpncmdCommand(vpncmd, "AccountDisconnect", ACCOUNT_NAME), 20_000L, null)
        // Delete so the stored credential does not linger in the client config.
        commandRunner(vpncmdCommand(vpncmd, "AccountDelete", ACCOUNT_NAME), 20_000L, null)
    }
}
