package dev.valid7996.narcicgeteway.core.softether.kittoku

import dev.valid7996.narcicgeteway.core.LogBus
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates the 3-stage SoftEther SSL-VPN handshake (SoftEther HTTP/PropertyPack -> DHCP -> ARP),
 * brings up Android's TUN via [IPTerminal], and manages TCP/UDP bidirectional forwarding.
 */
internal class SoftEtherSession(private val bridge: SoftEtherBridge) {
    private var incomingManager: IncomingManager? = null
    private var outgoingManager: OutgoingManager? = null
    private var softEtherClient: SoftEtherClient? = null
    private var dhcpClient: DhcpClient? = null
    private var arpClient: ARPClient? = null
    private var jobMain: Job? = null

    private val stopping = AtomicBoolean(false)

    fun start() {
        bridge.handler = CoroutineExceptionHandler { _, throwable ->
            val expectedStop = stopping.get()
            if (expectedStop) {
                LogBus.append("D/SoftEther stopped (${throwable.javaClass.simpleName})")
                cleanup()
                bridge.onDown(null)
            } else {
                val msg = throwable.message?.takeIf { it.isNotBlank() } ?: throwable.javaClass.simpleName
                LogBus.append("E/SoftEther session error: $msg")
                cleanup()
                bridge.onDown(msg)
            }
        }

        jobMain = bridge.scope.launch(bridge.handler) {
            LogBus.append("I/SoftEther connecting to ${bridge.serverHost}:${bridge.serverPort} (hub=${bridge.serverHubName}, udp=${bridge.udpAccelerationConfig != null})")
            bridge.attachTCPTerminal()

            if (bridge.udpAccelerationConfig != null) {
                val udpReady = runCatching {
                    bridge.attachUDPTerminal()
                    true
                }.onFailure { err ->
                    LogBus.append("W/SoftEther UDP acceleration unavailable (${err.message}); falling back to TCP")
                    bridge.udpAccelerationConfig = null
                    runCatching { bridge.udpTerminal?.close() }
                    bridge.udpTerminal = null
                }.getOrDefault(false)
                if (udpReady) {
                    launch { bridge.udpAccelerationConfig?.initializeNATTAddress() }
                }
            }

            val incoming = IncomingManager(bridge).also { incomingManager = it }
            incoming.launchJobTCP()

            // Stage 1: SoftEther HTTP/Watermark/Login
            val seClient = SoftEtherClient(bridge).also { softEtherClient = it }
            incoming.registerMailbox(seClient)
            seClient.launchJobNegotiation()
            val seMsg = withTimeoutOrNull(SOFTETHER_NEGOTIATION_TIMEOUT) { bridge.controlMailbox.receive() }
            incoming.unregisterMailbox(seClient)
            if (seMsg == null || seMsg.from != Where.SOFTETHER || seMsg.result != ControlResult.PROCEEDED) {
                fail("SoftEther handshake failed (${seMsg?.result ?: "timeout"})")
                return@launch
            }

            bridge.tcpTerminal?.setTimeoutForData()
            if (bridge.udpAccelerationConfig != null) {
                incoming.launchJobUDP()
            }

            // Stage 2: Virtual Ethernet DHCP
            val dhcp = DhcpClient(bridge).also { dhcpClient = it }
            incoming.registerMailbox(dhcp)
            dhcp.launchJobNegotiation()
            val dhcpMsg = withTimeoutOrNull(DHCP_NEGOTIATION_TIMEOUT) { bridge.controlMailbox.receive() }
            incoming.unregisterMailbox(dhcp)
            if (dhcpMsg == null || dhcpMsg.from != Where.DHCP || dhcpMsg.result != ControlResult.PROCEEDED) {
                fail("SoftEther DHCP failed (${dhcpMsg?.result ?: "timeout"})")
                return@launch
            }

            // Stage 3: Default gateway ARP resolution + ongoing ARP reply listener
            val arp = ARPClient(bridge).also { arpClient = it }
            incoming.registerMailbox(arp)
            arp.launchJobNegotiation()
            val arpMsg = withTimeoutOrNull(ARP_NEGOTIATION_TIMEOUT) { bridge.controlMailbox.receive() }
            if (arpMsg == null || arpMsg.from != Where.ARP || arpMsg.result != ControlResult.PROCEEDED) {
                fail("SoftEther gateway ARP failed (${arpMsg?.result ?: "timeout"})")
                return@launch
            }
            arp.launchJobControl()

            // Stage 4: TUN interface + bidirectional loop
            bridge.attachIPTerminal()
            bridge.ipTerminal!!.initializeBuilder()

            val outgoing = OutgoingManager(bridge).also { outgoingManager = it }
            outgoing.launchJobRetrieve()
            outgoing.launchJobMain()

            LogBus.append("I/SoftEther tunnel established (ip=${bridge.assignedIpAddress.toInetAddress().hostAddress}, mtu=${bridge.internalEthernetMTU})")
            bridge.onUp()
        }
    }

    private fun fail(reason: String) {
        if (!stopping.compareAndSet(false, true)) return
        LogBus.append("E/SoftEther $reason")
        cleanup()
        bridge.onDown(reason)
    }

    fun stop() {
        if (!stopping.compareAndSet(false, true)) return
        cleanup()
    }

    private fun cleanup() {
        bridge.reportUdpStatus(UDPStatus.CLOSED)
        runCatching { jobMain?.cancel() }
        runCatching { outgoingManager?.cancel() }
        runCatching { incomingManager?.cancel() }
        runCatching { softEtherClient?.cancel() }
        runCatching { dhcpClient?.cancel() }
        runCatching { arpClient?.cancel() }
        runCatching { bridge.ipTerminal?.close() }
        runCatching { bridge.udpTerminal?.close() }
        runCatching { bridge.tcpTerminal?.close() }
        runCatching { bridge.controlMailbox.close() }
        runCatching { bridge.httpRequestChannel.close() }
    }
}
