package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ManagedProcess
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import dev.valid7996.narcicgeteway.domain.config.DnsTunnelProfile
import dev.valid7996.narcicgeteway.domain.config.MasterDnsProfile
import java.io.File

class DnsTunnelDriver {
    private var process: ManagedProcess? = null

    fun startMasterDns(profile: MasterDnsProfile, preferredPort: Int): Result<Int> {
        // MasterDNS has its own protocol and core; it must not be silently run through
        // the zeddns (dnstt/vaydns) engine, which cannot speak it and would never connect.
        // Until a real MasterDNS core is bundled for desktop, fail loudly instead.
        stop()
        return Result.failure(
            IllegalStateException(
                "MasterDNS is not supported on desktop yet: no MasterDNS core is bundled. " +
                    "Use a Dnstt/VayDns profile on desktop, or this profile on Android.",
            ),
        )
    }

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

        val proc = ProcessSupervisor.start(
            tag = tag,
            command = args,
            workingDir = HostOs.workDir("dnstunnel"),
        )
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

    fun isAlive(): Boolean = process?.isAlive == true

    fun stop() {
        process?.stop()
        process = null
    }
}
