package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ManagedProcess
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import dev.valid7996.narcicgeteway.domain.config.DnsTunnelProfile
import dev.valid7996.narcicgeteway.domain.config.MasterDnsProfile
import dev.valid7996.narcicgeteway.domain.config.WhiteDnsConfig
import dev.valid7996.narcicgeteway.domain.config.WhiteDnsProfile
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.platform.DnsRecordType
import dev.valid7996.narcicgeteway.platform.DnsResult
import dev.valid7996.narcicgeteway.platform.DnsTransport
import dev.valid7996.narcicgeteway.platform.dnsQuery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.util.UUID
import kotlin.random.Random

/** A started DNS engine: its local SOCKS5 port and the routes that must stay off the TUN. */
data class DnsEngineStart(
    val socksPort: Int,
    /** Resolver routes (IPv4 literals or CIDRs) the TUN must bypass, or the engine loops into itself. */
    val bypassRoutes: List<String>,
    /** The resolver entries the engine was actually started with. */
    val resolverEntries: List<String>,
)

/**
 * Desktop driver for the DNS-tunnel engines: DNSTT/VayDNS (zeddns), MasterDNS (MasterDnsVPN client)
 * and WhiteDNS (StormDNS / CottenDNS / Soar clients).
 *
 * The WhiteDNS engines are the pinned upstream clients built by the desktop-natives workflow, not
 * the proprietary WhiteDNS shell that ships inside the Android app; all three take the same
 * `-config <file> -resolvers <file>` arguments the Android controller passes, and the generated
 * config is the same one Android renders ([WhiteDnsConfig] / [MasterDnsProfile.toToml]), with the
 * local listener forced to a loopback SOCKS5 port this driver owns.
 *
 * Resolver choice, readiness and failure reporting mirror the Android controllers
 * (WhiteDnsController / MasterDnsController / NrgVpnService): the engine scans resolvers (MTU
 * tests), sets up a session, and only then opens its SOCKS port, so an accepting port that answers
 * a SOCKS5 greeting is the readiness signal. CottenMax and Soar open the listener earlier, so for
 * them the engine's own "connected" line is required as well.
 */
class DnsTunnelDriver(
    private val binaryFor: (String) -> File? = { EngineWorkspace.extractBinary(it) },
    private val workRoot: File = HostOs.workDir("dnstunnel"),
    private val bundledResolvers: () -> List<String> = { loadBundledResolvers() },
    private val systemResolvers: () -> List<String> = { detectSystemResolvers() },
    private val fastestResolvers: (List<String>, Int, String, Boolean) -> List<String> =
        { candidates, count, domain, full -> probeFastestResolvers(candidates, count, domain, full) },
    private val processStarter: (String, List<String>, File, (String) -> Unit) -> ManagedProcess =
        { tag, command, dir, onLine -> ProcessSupervisor.start(tag, command, dir, onLine = onLine) },
) {
    private var process: ManagedProcess? = null
    private var configFiles: List<File> = emptyList()
    @Volatile private var tracker: DnsEngineLogTracker? = null

    // ------------------------------------------------------------------ MasterDNS

    fun startMasterDns(
        profile: MasterDnsProfile,
        settings: AppSettings,
        preferredPort: Int,
        idleTimeoutMs: Long = MASTER_IDLE_TIMEOUT_MS,
        maxTimeoutMs: Long = MASTER_MAX_TIMEOUT_MS,
    ): Result<DnsEngineStart> {
        stop()
        if (!profile.isValid) {
            return Result.failure(IllegalStateException("MasterDNS needs domains and an encryption key"))
        }
        val bundled = bundledResolvers()
        val (effective0, pool) = masterResolverPlan(profile, settings, bundled)
        val effective = prescreenMaster(applyMasterPool(effective0, pool, settings), pool.isNotEmpty())

        val invalid = MasterDnsProfile.invalidResolvers(effective.resolvers)
        val all = MasterDnsProfile.splitResolvers(effective.resolvers)
        if (all.isEmpty() || invalid.size == all.size) {
            return Result.failure(
                IllegalStateException("MasterDNS has no usable resolvers (must be IP addresses): ${invalid.joinToString()}"),
            )
        }
        if (invalid.isNotEmpty()) LogBus.append("W/MasterDns ignoring non-IP resolvers: ${invalid.joinToString()}")
        val entries = all.filter { MasterDnsProfile.isNumericResolver(it) }

        val bin = binaryFor(BIN_MASTERDNS)
            ?: return Result.failure(
                IllegalStateException("MasterDNS core ($BIN_MASTERDNS) is missing from this desktop build"),
            )
        val port = PortAllocator.allocateTcp(preferredPort)
        val dir = File(workRoot, "masterdns").apply { mkdirs() }
        cleanStale(dir)
        val id = UUID.randomUUID().toString()
        val cfg = File(dir, ".dns-$id.toml")
        val res = File(dir, ".dns-$id.resolvers")
        return try {
            writePrivate(cfg, forceLocalSocksToml(effective.copy(listenPort = port).toToml("127.0.0.1"), port))
            writePrivate(res, entries.joinToString("\n"))
            launch(
                tag = "MasterDns",
                label = "MasterDNS",
                bin = bin,
                args = listOf("-config", cfg.absolutePath, "-resolvers", res.absolutePath),
                dir = dir,
                files = listOf(cfg, res),
                port = port,
                entries = entries,
                tunnelReadyRequired = false,
                idleTimeoutMs = idleTimeoutMs,
                maxTimeoutMs = maxTimeoutMs,
            )
        } catch (t: Throwable) {
            stop()
            Result.failure(IllegalStateException("MasterDNS could not start: ${t.message}", t))
        }
    }

    // ------------------------------------------------------------------ WhiteDNS

    fun startWhiteDns(
        profile: WhiteDnsProfile,
        settings: AppSettings,
        preferredPort: Int,
        idleTimeoutMs: Long = WHITE_IDLE_TIMEOUT_MS,
        maxTimeoutMs: Long = WHITE_MAX_TIMEOUT_MS,
    ): Result<DnsEngineStart> {
        stop()
        val p = profile.normalized()
        if (!p.isValid) {
            return Result.failure(
                IllegalStateException(
                    if (p.isSoar) {
                        "Soar needs one ASCII tunnel domain (max 45 characters) and a base64 32-byte server public key"
                    } else {
                        "${p.engineLabel} needs domains and an encryption key"
                    },
                ),
            )
        }
        val entries = whiteResolverPlan(p, settings, bundledResolvers())
        if (entries.isEmpty() && !(p.isSoar && p.soar.discovery)) {
            return Result.failure(
                IllegalStateException(
                    if (p.isSoar) "Soar needs resolvers or discovery turned on" else "${p.engineLabel} has no resolvers to scan",
                ),
            )
        }
        val binName = when {
            p.isSoar -> BIN_SOAR
            p.isCottenDns -> BIN_COTTENDNS
            else -> BIN_STORMDNS
        }
        val bin = binaryFor(binName)
            ?: return Result.failure(
                IllegalStateException("${p.engineLabel} core ($binName) is missing from this desktop build"),
            )
        val port = PortAllocator.allocateTcp(preferredPort)
        val dir = File(workRoot, "whitedns/${p.engine}").apply { mkdirs() }
        cleanStale(dir)
        val id = UUID.randomUUID().toString()
        val cfg = File(dir, if (p.isSoar) ".dns-$id.json" else ".dns-$id.toml")
        val res = File(dir, ".dns-$id.resolvers")
        return try {
            val config = if (p.isSoar) {
                WhiteDnsConfig.renderSoarJson(p, "127.0.0.1", port, systemResolvers())
            } else {
                forceLocalSocksToml(WhiteDnsConfig.renderRuntimeToml(p, settings.whiteDns, "127.0.0.1", port), port)
            }
            writePrivate(cfg, config)
            writePrivate(res, WhiteDnsConfig.renderResolvers(entries))
            launch(
                tag = "WhiteDns",
                label = p.engineLabel,
                bin = bin,
                args = listOf("-config", cfg.absolutePath, "-resolvers", res.absolutePath),
                dir = dir,
                files = listOf(cfg, res),
                port = port,
                entries = entries,
                tunnelReadyRequired = p.usesCottenMax || p.isSoar,
                idleTimeoutMs = idleTimeoutMs,
                maxTimeoutMs = maxTimeoutMs,
            )
        } catch (t: Throwable) {
            stop()
            Result.failure(IllegalStateException("${p.engineLabel} could not start: ${t.message}", t))
        }
    }

    // ------------------------------------------------------------------ DNSTT / VayDNS

    fun startDnsTunnel(profile: DnsTunnelProfile, preferredPort: Int): Result<Int> {
        stop()
        if (profile.domain.isBlank() || profile.publicKey.isBlank()) {
            return Result.failure(IllegalStateException("DNS tunnel requires both domain and public key"))
        }
        val bin = EngineWorkspace.extractBinary("zeddns")
            ?: return Result.failure(IllegalStateException("zeddns binary is missing from desktop resources"))

        val port = PortAllocator.allocateTcp(preferredPort)
        val listenAddr = "127.0.0.1:$port"
        val args = buildArgs(bin, profile, listenAddr)
        val tag = if (profile.isVaydns) "VayDns" else "Dnstt"

        val proc = processStarter(tag, args, HostOs.workDir("dnstunnel")) {}
        closeStdin(proc)
        process = proc

        if (!proc.waitForTcpPort(port, timeoutMs = 15_000L)) {
            val out = proc.recentOutput(8)
            stop()
            return Result.failure(IllegalStateException("DNS tunnel ($tag) did not open port $port: $out"))
        }

        LogBus.append("I/$tag listening on $listenAddr (domain=${profile.domain})")
        return Result.success(port)
    }

    internal fun buildArgs(bin: File, profile: DnsTunnelProfile, listenAddr: String): List<String> = buildList {
        add(bin.absolutePath)
        add("-dns-addr"); add(profile.dnsAddress())
        add("-domain"); add(profile.domain)
        add("-pubkey"); add(profile.publicKey)
        add("-listen"); add(listenAddr)
        add("-resolver-mode"); add(profile.resolverMode)
        add("-rr-spread"); add(profile.rrSpreadCount.toString())
        if (!profile.isVaydns || profile.dnsttCompat) add("-dnstt-compat")
        if (profile.socksUser.isNotEmpty()) {
            add("-socks-user"); add(profile.socksUser)
            add("-socks-pass"); add(profile.socksPass)
        }
        if (profile.isVaydns) {
            if (profile.recordType != "txt") { add("-record-type"); add(profile.recordType) }
            if (profile.maxQnameLen != 101) { add("-max-qname-len"); add(profile.maxQnameLen.toString()) }
            if (profile.rps > 0) { add("-rps"); add(profile.rps.toString()) }
            if (profile.idleTimeout > 0) { add("-idle-timeout"); add(profile.idleTimeout.toString()) }
            if (profile.keepalive > 0) { add("-keepalive"); add(profile.keepalive.toString()) }
            if (profile.udpTimeout > 0) { add("-udp-timeout"); add(profile.udpTimeout.toString()) }
            if (profile.maxNumLabels > 0) { add("-max-num-labels"); add(profile.maxNumLabels.toString()) }
            if (profile.clientIdSize > 0) { add("-clientid-size"); add(profile.clientIdSize.toString()) }
        } else {
            if (profile.authoritative) add("-authoritative")
            if (profile.dnsPayloadSize > 0) { add("-max-payload"); add(profile.dnsPayloadSize.toString()) }
        }
    }

    // ------------------------------------------------------------------ shared launch / readiness

    private fun launch(
        tag: String,
        label: String,
        bin: File,
        args: List<String>,
        dir: File,
        files: List<File>,
        port: Int,
        entries: List<String>,
        tunnelReadyRequired: Boolean,
        idleTimeoutMs: Long,
        maxTimeoutMs: Long,
    ): Result<DnsEngineStart> {
        val track = DnsEngineLogTracker()
        tracker = track
        configFiles = files
        val proc = processStarter(tag, listOf(bin.absolutePath) + args, dir) { line -> track.feed(line) }
        // The upstream clients prompt on stdin ("Press Enter to exit...", startup-mode choice).
        // A supervised engine must never wait for console input: EOF makes those prompts return.
        closeStdin(proc)
        process = proc
        LogBus.append("I/$tag $label started; scanning ${entries.size} resolver entries, SOCKS 127.0.0.1:$port opens after the MTU scan and session setup")

        val failure = awaitReady(proc, track, port, tunnelReadyRequired, idleTimeoutMs, maxTimeoutMs)
        if (failure != null) {
            val detail = proc.recentOutput(6).takeIf { it.isNotBlank() }
            stop()
            return Result.failure(
                IllegalStateException("$label failed: $failure" + (detail?.let { "\n$it" } ?: "")),
            )
        }
        // The SOCKS listener can accept before the log reader has fed the Accepted lines
        // (MasterDNS/StormDNS do not require the session marker), and an empty accepted set
        // would fall back to bypassing every configured resolver, rejected ones included.
        // Give the reader a short grace window to name the accepted resolvers first; the
        // all-entries fallback stays for engines that never name them.
        val graceDeadline = System.currentTimeMillis() + ACCEPTED_GRACE_MS
        while (
            entries.size > 1 &&
            track.acceptedResolvers().isEmpty() &&
            !track.tunnelReady &&
            proc.isAlive &&
            System.currentTimeMillis() < graceDeadline
        ) {
            try {
                Thread.sleep(25)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
        }
        val bypass = bypassRoutes(entries, track.acceptedResolvers())
        LogBus.append("I/$tag $label SOCKS5 ready on 127.0.0.1:$port (TUN bypass routes: ${bypass.size})")
        return Result.success(DnsEngineStart(socksPort = port, bypassRoutes = bypass, resolverEntries = entries))
    }

    /** Null when ready, otherwise the failure reason, mirroring the Android controllers' failures. */
    private fun awaitReady(
        proc: ManagedProcess,
        track: DnsEngineLogTracker,
        port: Int,
        tunnelReadyRequired: Boolean,
        idleTimeoutMs: Long,
        maxTimeoutMs: Long,
    ): String? {
        val begin = System.currentTimeMillis()
        track.touch(begin)
        while (true) {
            if ((!tunnelReadyRequired || track.tunnelReady) && socks5Accepts(port)) return null
            if (!proc.isAlive) {
                return when {
                    track.soarError != null -> track.soarError
                    track.noUsableResolver -> noResolverMessage(track)
                    else -> "engine exited during startup" +
                        (track.lastErrorLine?.let { ": $it" } ?: "")
                }
            }
            if (track.noUsableResolver) return noResolverMessage(track)
            if (track.sessionFailures >= SESSION_FAILURES_TO_GIVE_UP) {
                return "the server refused the session (${track.usable} usable resolvers): ${track.sessionError.orEmpty()}"
            }
            val now = System.currentTimeMillis()
            if (now - track.lastActivityAt > idleTimeoutMs || now - begin > maxTimeoutMs) {
                return if (track.sessionFailures > 0) {
                    "the server refused the session (${track.usable} usable resolvers): ${track.sessionError.orEmpty()}"
                } else {
                    "resolver scan stalled (${track.checked}/${track.total} checked, ${track.usable} usable)"
                }
            }
            try {
                Thread.sleep(250)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return "interrupted while waiting for the engine"
            }
        }
    }

    private fun noResolverMessage(track: DnsEngineLogTracker): String =
        "no usable resolver found (${maxOf(track.total, track.checked)} tried); " +
            "this network may block DNS tunnels, or the resolver list does not fit it"

    fun isAlive(): Boolean = process?.isAlive == true

    @Synchronized
    fun stop() {
        process?.stop()
        process = null
        tracker = null
        configFiles.forEach { runCatching { it.delete() } }
        configFiles = emptyList()
    }

    // ------------------------------------------------------------------ resolver plans (Android parity)

    private fun applyMasterPool(
        profile: MasterDnsProfile,
        pool: List<String>,
        settings: AppSettings,
    ): MasterDnsProfile {
        val resolved = resolveResolverHosts(profile)
        if (pool.isEmpty()) return resolved
        val domain = resolved.domains.split(',', '\n').map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        val fastest = fastestResolvers(pool, 3, domain, settings.dnsPoolFullVerification)
        if (fastest.isEmpty()) return resolved
        LogBus.append("I/MasterDns DNS pool picked: ${fastest.joinToString()}")
        return resolved.copy(resolvers = fastest.joinToString(","))
    }

    private fun prescreenMaster(profile: MasterDnsProfile, hasPool: Boolean): MasterDnsProfile {
        if (hasPool) return profile
        val all = MasterDnsProfile.splitResolvers(profile.resolvers)
        if (all.size <= PRESCREEN_KEEP || all.any { '/' in it }) return profile
        val domain = profile.domains.split(',', '\n').map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        LogBus.append("I/MasterDns checking ${all.size} resolvers before the MTU scan…")
        val fastest = fastestResolvers(all, PRESCREEN_KEEP, domain, false)
        if (fastest.isEmpty()) {
            LogBus.append("I/MasterDns no resolver answered the quick check; the client will test all ${all.size}")
            return profile
        }
        LogBus.append("I/MasterDns kept the ${fastest.size} fastest of ${all.size} resolvers for the MTU scan")
        return profile.copy(resolvers = fastest.joinToString(","))
    }

    private fun resolveResolverHosts(p: MasterDnsProfile): MasterDnsProfile {
        if (p.resolvers.isBlank()) return p
        val out = MasterDnsProfile.splitResolvers(p.resolvers).map { entry ->
            if (MasterDnsProfile.isNumericResolver(entry)) return@map entry
            val ipv6 = entry.startsWith("[")
            val sep = if (ipv6) entry.indexOf("]:") else entry.lastIndexOf(':')
            val host = if (sep >= 0) (if (ipv6) entry.substring(1, sep) else entry.substring(0, sep))
            else entry.trim('[', ']')
            val portSuffix = if (sep >= 0) entry.substring(if (ipv6) sep + 1 else sep) else ""
            runCatching { InetAddress.getByName(host).hostAddress }.getOrNull()
                ?.let { "$it$portSuffix" } ?: entry
        }
        return p.copy(resolvers = out.joinToString(","))
    }

    companion object {
        const val BIN_MASTERDNS = "masterdns"
        const val BIN_STORMDNS = "stormdns"
        const val BIN_COTTENDNS = "cottendns"
        const val BIN_SOAR = "soar"

        const val MASTER_IDLE_TIMEOUT_MS = 90_000L
        const val MASTER_MAX_TIMEOUT_MS = 300_000L
        const val WHITE_IDLE_TIMEOUT_MS = 120_000L
        const val WHITE_MAX_TIMEOUT_MS = 600_000L
        const val PROBE_IDLE_TIMEOUT_MS = 90_000L
        const val PROBE_MAX_TIMEOUT_MS = 150_000L

        private const val SESSION_FAILURES_TO_GIVE_UP = 3
        private const val ACCEPTED_GRACE_MS = 2_000L
        private const val PRESCREEN_KEEP = 32
        private const val STALE_MS = 24L * 60L * 60L * 1_000L
        private val STALE_FILE = Regex("""\.dns-[A-Za-z0-9-]+\.(toml|json|resolvers)""")

        /**
         * MasterDNS resolver choice, as Android: the app-wide override, then the profile's own
         * list, then the bundled list; plus the optional DNS pool.
         */
        internal fun masterResolverPlan(
            profile: MasterDnsProfile,
            settings: AppSettings,
            bundled: List<String>,
        ): Pair<MasterDnsProfile, List<String>> {
            val effective = when {
                settings.dnsGlobalResolverEnabled && settings.dnsGlobalResolvers.isNotBlank() ->
                    profile.copy(resolvers = settings.dnsGlobalResolvers)
                profile.resolvers.isNotBlank() -> profile
                else -> profile.copy(resolvers = bundled.joinToString(","))
            }
            val pool = when {
                settings.dnsPoolEnabled && settings.dnsPoolText.isNotBlank() ->
                    settings.dnsPoolText.split('\n', ',').map { it.trim() }
                        .filter { it.isNotEmpty() && !it.startsWith("#") }
                settings.dnsPoolEnabled -> bundled
                profile.resolvers.isBlank() -> bundled
                else -> emptyList()
            }
            return effective to pool
        }

        /**
         * WhiteDNS resolver choice, as Android: the app-wide override, then the connection's own
         * list, then the WhiteDNS settings list, then the bundled list. Soar takes single
         * addresses only and gets public resolvers up front when nothing is configured.
         */
        internal fun whiteResolverPlan(
            profile: WhiteDnsProfile,
            settings: AppSettings,
            bundled: List<String>,
        ): List<String> {
            val chosen = when {
                settings.dnsGlobalResolverEnabled && settings.dnsGlobalResolvers.isNotBlank() ->
                    MasterDnsProfile.splitResolvers(settings.dnsGlobalResolvers)
                profile.resolverList().isNotEmpty() -> profile.resolverList()
                else -> MasterDnsProfile.splitResolvers(settings.whiteDns.resolvers)
            }.filter { MasterDnsProfile.isNumericResolver(it) }
            if (!profile.isSoar) return chosen.ifEmpty { bundled }
            val ips = chosen.filter { '/' !in it }
            val use = ips.ifEmpty {
                (listOf("8.8.8.8", "1.1.1.1", "9.9.9.9") + bundled.filter { '/' !in it }).distinct()
            }
            return use.take(if (profile.soar.discovery) 8192 else 128)
        }

        /**
         * Routes that must bypass the TUN. Once the engine is up it only talks to the resolvers
         * that passed its scan, so those are bypassed; if the engine never named them, every
         * configured resolver is bypassed rather than risking a loop. CIDR entries stay CIDRs.
         * IPv6 resolvers are dropped: the desktop TUN is IPv4-only, so they never enter it.
         */
        internal fun bypassRoutes(entries: List<String>, accepted: Collection<String>): List<String> {
            val source = accepted.takeIf { it.isNotEmpty() } ?: entries
            return source.mapNotNull { routeOf(it) }.distinct()
        }

        internal fun routeOf(entry: String): String? {
            var text = entry.trim()
            if (text.isEmpty() || text.startsWith("#")) return null
            if (text.startsWith("[")) return null // IPv6 literal: never routed into the IPv4 TUN
            // Strip a :port suffix (but keep a CIDR suffix).
            val slash = text.indexOf('/')
            val hostPart = if (slash >= 0) text.substring(0, slash) else text
            val cidrPart = if (slash >= 0) text.substring(slash) else ""
            val host = hostPart.substringBefore(':')
            if (!isIpv4(host)) return null
            if (cidrPart.isNotEmpty()) {
                val prefix = cidrPart.drop(1).toIntOrNull() ?: return null
                if (prefix !in 0..32) return null
                if (prefix == 32) return host
                return "${networkAddress(host, prefix)}/$prefix"
            }
            return host
        }

        private fun networkAddress(host: String, prefix: Int): String {
            val parts = host.split('.').map { it.toInt() }
            var value = (parts[0] shl 24) or (parts[1] shl 16) or (parts[2] shl 8) or parts[3]
            val mask = if (prefix == 0) 0 else (-1 shl (32 - prefix))
            value = value and mask
            return listOf(24, 16, 8, 0).joinToString(".") { ((value ushr it) and 0xFF).toString() }
        }

        internal fun isIpv4(host: String): Boolean {
            val parts = host.split('.')
            return parts.size == 4 && parts.all { p ->
                p.isNotEmpty() && p.all { it.isDigit() } && p.toIntOrNull()?.let { it in 0..255 } == true
            }
        }

        /**
         * Forces the generated engine config onto the loopback SOCKS5 listener this driver owns.
         * A profile's raw extra keys (WhiteDNS extraToml) may override engine tuning, but never
         * the listen address/port, protocol, SOCKS auth, the local DNS listener, the terminal UI
         * or the interactive startup prompt.
         */
        internal fun forceLocalSocksToml(toml: String, port: Int): String {
            val forced = linkedMapOf(
                "LISTEN_IP" to "\"127.0.0.1\"",
                "LISTEN_PORT" to port.toString(),
                "PROTOCOL_TYPE" to "\"SOCKS5\"",
                "SOCKS5_AUTH" to "false",
                "SOCKS5_USER" to "\"\"",
                "SOCKS5_PASS" to "\"\"",
                "LOCAL_DNS_ENABLED" to "false",
                "TERMINAL_UI" to "\"plain\"",
            )
            val lines = LinkedHashMap<String, String>()
            for (raw in toml.lines()) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val eq = line.indexOf('=')
                if (eq <= 0) continue
                val key = line.substring(0, eq).trim().uppercase()
                var value = line.substring(eq + 1).trim()
                if (key == "STARTUP_MODE") {
                    val mode = value.trim('"').lowercase()
                    value = if (mode == "logs") "\"logs\"" else "\"resolvers\""
                }
                lines[key] = value
            }
            if ("STARTUP_MODE" !in lines) lines["STARTUP_MODE"] = "\"resolvers\""
            forced.forEach { (k, v) -> lines[k] = v }
            return lines.entries.joinToString("\n") { "${it.key} = ${it.value}" } + "\n"
        }

        /** True when something on [port] answers a SOCKS5 no-auth greeting as a SOCKS5 server. */
        internal fun socks5Accepts(port: Int, timeoutMs: Int = 600): Boolean = runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), timeoutMs)
                socket.soTimeout = timeoutMs
                socket.getOutputStream().apply {
                    write(byteArrayOf(5, 1, 0))
                    flush()
                }
                val reply = ByteArray(2)
                var read = 0
                while (read < 2) {
                    val n = socket.getInputStream().read(reply, read, 2 - read)
                    if (n < 0) return@use false
                    read += n
                }
                reply[0].toInt() == 5 && reply[1].toInt() == 0
            }
        }.getOrDefault(false)

        internal fun loadBundledResolvers(): List<String> = runCatching {
            DnsTunnelDriver::class.java.getResourceAsStream("/assets/whitedns_default_resolvers.txt")
                ?.bufferedReader()?.useLines { lines ->
                    lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
                }
                ?: emptyList()
        }.getOrDefault(emptyList())

        /** The physical network's DNS servers (for Soar), never loopback or link-local ones. */
        internal fun detectSystemResolvers(): List<String> {
            val found = mutableListOf<String>()
            runCatching {
                val resolvConf = File("/etc/resolv.conf")
                if (resolvConf.exists()) {
                    resolvConf.readLines().forEach { line ->
                        val parts = line.trim().split(Regex("\\s+"))
                        if (parts.size >= 2 && parts[0] == "nameserver") found += parts[1].substringBefore('%')
                    }
                }
            }
            if (found.isEmpty() && HostOs.current == HostOs.WINDOWS) {
                runCatching {
                    val proc = ProcessBuilder("ipconfig", "/all").redirectErrorStream(true).start()
                    val text = proc.inputStream.bufferedReader().readText()
                    proc.waitFor(4, java.util.concurrent.TimeUnit.SECONDS)
                    Regex("""DNS Servers[^:]*:\s*([0-9a-fA-F.:]+)""").findAll(text)
                        .forEach { found += it.groupValues[1] }
                }
            }
            return found.filter { ip ->
                ip.isNotBlank() && !ip.startsWith("127.") && ip != "::1" &&
                    !ip.startsWith("169.254.") && !ip.lowercase().startsWith("fe80")
            }.distinct().take(8)
        }

        /** The Android DnsProbe ranking: median answer time of a random label under the tunnel domain. */
        internal fun probeFastestResolvers(
            candidates: List<String>,
            count: Int,
            tunnelDomain: String,
            fullVerification: Boolean,
        ): List<String> {
            val samples = if (fullVerification) 3 else 1
            val hosts = candidates.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if (hosts.isEmpty()) return emptyList()
            val domain = tunnelDomain.trim().trim('.').ifBlank { "google.com" }
            val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
            fun splitHostPort(value: String): Pair<String, Int> {
                if (value.startsWith("[")) {
                    val close = value.indexOf(']')
                    if (close > 0) {
                        return value.substring(1, close) to
                            (value.substring(close + 1).removePrefix(":").toIntOrNull() ?: 53)
                    }
                }
                val colon = value.lastIndexOf(':')
                if (colon > 0 && value.indexOf(':') == colon) {
                    value.substring(colon + 1).toIntOrNull()?.takeIf { it in 1..65535 }
                        ?.let { return value.substring(0, colon) to it }
                }
                return value to 53
            }
            val ranked = runBlocking(Dispatchers.IO) {
                hosts.chunked(24).flatMap { group ->
                    group.map { entry ->
                        async {
                            val (host, port) = splitHostPort(entry)
                            val times = ArrayList<Long>(samples)
                            repeat(samples) {
                                val label = buildString(8) { repeat(8) { append(alphabet[Random.nextInt(alphabet.length)]) } }
                                val result = withContext(Dispatchers.IO) {
                                    dnsQuery(host, port, "$label.$domain", DnsRecordType.A, DnsTransport.UDP, 1500)
                                }
                                when (result) {
                                    is DnsResult.Ok -> times += result.reply.elapsedMs
                                    is DnsResult.Failed -> result.elapsedMs.takeIf { it >= 0 }?.let { times += it }
                                }
                            }
                            val median = when {
                                times.isEmpty() -> null
                                times.size % 2 == 1 -> times.sorted()[times.size / 2]
                                else -> (times.sorted()[times.size / 2 - 1] + times.sorted()[times.size / 2]) / 2
                            }
                            median?.let { entry to it }
                        }
                    }.awaitAll()
                }.filterNotNull().sortedBy { it.second }
            }
            if (ranked.isEmpty()) LogBus.append("W/DnsProbe no resolver in the pool answered")
            return ranked.take(count).map { it.first }
        }

        private fun closeStdin(proc: ManagedProcess) {
            runCatching { proc.process.outputStream.close() }
        }

        private fun writePrivate(file: File, text: String) {
            file.writeText(text)
            runCatching {
                Files.setPosixFilePermissions(
                    file.toPath(),
                    setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                )
            }
        }

        private fun cleanStale(dir: File) {
            val cutoff = System.currentTimeMillis() - STALE_MS
            dir.listFiles()?.forEach { f ->
                if (f.isFile && STALE_FILE.matches(f.name) && f.lastModified() < cutoff) runCatching { f.delete() }
            }
        }
    }
}

/**
 * Tracks one DNS engine's output lines the way the Android controllers do: scan progress, usable
 * resolvers, session refusals, the connected marker, and which resolvers the engine accepted
 * (those are the ones the TUN must bypass). Colour markup (`<green>`, ANSI) is stripped first,
 * because the upstream clients wrap their log lines in it.
 */
internal class DnsEngineLogTracker {
    @Volatile var checked = 0; private set
    @Volatile var total = 0; private set
    @Volatile var usable = 0; private set
    @Volatile var noUsableResolver = false; private set
    @Volatile var sessionFailures = 0; private set
    @Volatile var sessionError: String? = null; private set
    @Volatile var soarError: String? = null; private set
    @Volatile var lastErrorLine: String? = null; private set
    @Volatile var tunnelReady = false; private set
    @Volatile var lastActivityAt = System.currentTimeMillis(); private set

    private val accepted = linkedSetOf<String>()

    fun touch(now: Long) {
        lastActivityAt = now
    }

    fun acceptedResolvers(): List<String> = synchronized(accepted) { accepted.toList() }

    fun feed(raw: String) {
        val line = clean(raw)
        if (line.isEmpty()) return
        lastActivityAt = System.currentTimeMillis()

        PROGRESS.find(line)?.let { match ->
            val fields = FIELD.findAll(match.groupValues[1])
                .associate { it.groupValues[1] to it.groupValues[2] }
            fields["completed"]?.toIntOrNull()?.let { checked = it }
            fields["total"]?.toIntOrNull()?.let { total = it }
            fields["valid"]?.toIntOrNull()?.let { usable = it }
            if (fields["phase"].equals("connected", ignoreCase = true)) tunnelReady = true
        }
        SCAN_PROGRESS.find(line)?.let { p ->
            checked = p.groupValues[2].toInt()
            total = p.groupValues[3].toInt()
            usable = p.groupValues[4].toInt()
        }
        ACCEPTED.find(line)?.let { m ->
            synchronized(accepted) { accepted += m.groupValues[1] }
        }
        RESOLVERS_LINE.find(line)?.let { m ->
            for (group in 1..3) {
                m.groupValues.getOrNull(group)?.split(',')
                    ?.map { it.trim() }?.filter { it.isNotEmpty() && it != "-" }
                    ?.forEach { synchronized(accepted) { accepted += it } }
            }
        }
        SOAR_PATHS.find(line)?.let { m ->
            m.groupValues[1].split(';').forEach { detail ->
                detail.trim().substringBefore('/').trim().takeIf { it.isNotEmpty() }
                    ?.let { synchronized(accepted) { accepted += it } }
            }
        }
        SCAN_VALID.find(line)?.let { m ->
            synchronized(accepted) { accepted += m.groupValues[1] }
        }

        if (line.startsWith("SOAR_READY")) tunnelReady = true
        if (line.startsWith("SOAR_ERROR:")) soarError = line.removePrefix("SOAR_ERROR:").trim().take(200)
        val lower = line.lowercase()
        when {
            NO_RESOLVER.any { it in lower } -> noUsableResolver = true
            "session initialized successfully" in lower -> {
                sessionFailures = 0
                sessionError = null
                tunnelReady = true
            }
            else -> SESSION_FAILED.find(line)?.let {
                sessionFailures++
                sessionError = it.groupValues[1].trim().take(160)
            }
        }
        if ("error" in lower || "failed" in lower) lastErrorLine = line.take(200)
    }

    companion object {
        private val ANSI = Regex("\\u001B\\[[;?0-9]*[ -/]*[@-~]")
        private val COLOR_TAG = Regex("</?[a-zA-Z]+>")
        private val FILE_LINE = Regex("""^\d{4}/\d{2}/\d{2} \d{2}:\d{2}:\d{2} (?:\[[^]]+] )?\[(DEBUG|INFO|WARN|ERROR)] ?(.*)$""")
        private val PROGRESS = Regex("""WD_PROGRESS\s+(.*)$""")
        private val FIELD = Regex("""(\w+)=([^\s]+)""")
        private val SCAN_PROGRESS = Regex("""(Accepted|Rejected) \((\d+)/(\d+)\).*?valid=(\d+)""")
        private val ACCEPTED = Regex("""Accepted \(\d+/\d+\):\s*\S+\s+via\s+(\S+)""")
        private val RESOLVERS_LINE = Regex("""WD_RESOLVERS\s+active=(\S+)\s+standby=(\S+)\s+valid=(\S+)""")
        private val SOAR_PATHS = Regex("""SOAR_PATHS\s+(.*)$""")
        private val SCAN_VALID = Regex("""WD_SCAN\s+event=valid\s+resolver=(\S+)""")
        private val SESSION_FAILED = Regex("""Session initialization failed:\s*(.*)$""", RegexOption.IGNORE_CASE)
        private val NO_RESOLVER = listOf(
            "no valid connections found after mtu testing",
            "mtu tests failed: no valid connections",
            "no valid connections after mtu testing",
        )

        internal fun clean(raw: String): String {
            var line = ANSI.replace(raw, "").trim()
            line = COLOR_TAG.replace(line, "")
            FILE_LINE.find(line)?.let { line = it.groupValues[2].trim() }
            return line
        }
    }
}
