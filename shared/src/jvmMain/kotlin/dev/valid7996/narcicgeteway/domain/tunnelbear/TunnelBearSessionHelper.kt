package dev.valid7996.narcicgeteway.domain.tunnelbear

import kotlinx.coroutines.runBlocking
import java.net.Socket

/**
 * Prepares runtime Xray+sing-box OpenVPN configs for TunnelBear sessions on Android & Desktop:
 * resolves healthy pool IPs, launches [OpenVpnSplitRelay] in split-TCP mode, and injects active
 * user credentials without altering stored profile configs.
 */
object TunnelBearSessionHelper {
    data class PreparedSession(
        val configJson: String,
        val relay: OpenVpnSplitRelay?,
        val upstreamHosts: Set<String>,
    )

    fun prepareSession(
        xrayConfigJson: String,
        protectSocket: (Socket) -> Boolean = { true },
    ): PreparedSession {
        val target = TunnelBearConfig.inspectXrayConfig(xrayConfigJson)
            ?: return PreparedSession(xrayConfigJson, null, emptySet())

        val account = TunnelBearRuntime.activeAccount()
        val splitTcp = TunnelBearRuntime.useSplitTcp.value
        val candidates = runBlocking {
            TunnelBearLatencyProbe.candidateHosts(target.host)
        }
        val hosts = (candidates + listOf(target.host)).distinct()

        return if (splitTcp) {
            val relay = OpenVpnSplitRelay(
                hosts = hosts,
                port = TunnelBearBuiltInServers.TCP_PORT,
                protectSocket = protectSocket,
            )
            try {
                relay.start()
                val rewritten = TunnelBearConfig.rewriteXrayConfigJson(
                    xrayConfigJson = xrayConfigJson,
                    targetHost = "127.0.0.1",
                    targetPort = relay.localPort,
                    network = "tcp",
                    username = account?.username,
                    password = account?.password,
                )
                PreparedSession(rewritten, relay, hosts.toSet())
            } catch (t: Throwable) {
                runCatching { relay.close() }
                throw t
            }
        } else {
            val rewritten = TunnelBearConfig.rewriteXrayConfigJson(
                xrayConfigJson = xrayConfigJson,
                targetHost = hosts.firstOrNull() ?: target.host,
                targetPort = TunnelBearBuiltInServers.UDP_PORT,
                network = "udp",
                username = account?.username,
                password = account?.password,
            )
            PreparedSession(rewritten, null, hosts.toSet())
        }
    }
}
