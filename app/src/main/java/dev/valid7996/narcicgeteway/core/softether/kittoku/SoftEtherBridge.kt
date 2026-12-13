package dev.valid7996.narcicgeteway.core.softether.kittoku

import android.net.VpnService
import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.domain.softether.SoftEtherProfile
import dev.valid7996.narcicgeteway.domain.softether.SoftEtherRuntime
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import java.net.Inet4Address
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.SecretKey
import javax.net.ssl.SSLSocket

internal const val TCP_TUNNEL_SAFE_MTU = 1350
private const val UDP_OUTER_MTU = 1400

internal enum class Where {
    SOFTETHER,
    DHCP,
    ARP,
    CONTROL,
}

internal enum class ControlResult {
    PROCEEDED,
    ERR_TIMEOUT,
    INVALID_CONFIGURATION,
}

internal data class ControlMessage(
    val from: Where,
    val result: ControlResult,
    val supplement: String? = null,
)

internal enum class UDPStatus {
    CLOSED,
    OPEN,
}

internal class UDPAccelerationConfig(random: SecureRandom) {
    @Volatile
    var status = UDPStatus.CLOSED

    lateinit var clientReportedAddress: Inet4Address
    var clientNATTAddress: Inet4Address? = null
    var clientReportedPort = 0
    var clientNATTPort = 0
    var clientCookie = 0
    lateinit var clientKey: SecretKey

    var serverCurrentAddress: Inet4Address? = null
    lateinit var serverReportedAddress: Inet4Address
    var serverNATTAddress: Inet4Address? = null
    var serverCurrentPort = 0
    var serverReportedPort = 0
    var serverNATTPort = 0
    var serverCookie = 0
    lateinit var serverKey: SecretKey

    private val nattHostname: String

    @Volatile
    var nattAddress: Inet4Address? = null

    val validServerPorts: List<Int>
        get() = buildList {
            if (serverCurrentPort != 0) add(serverCurrentPort)
            if (serverReportedPort != 0 && serverReportedPort != serverCurrentPort) add(serverReportedPort)
            if (serverNATTPort != 0 && serverNATTPort != serverCurrentPort && serverNATTPort != serverReportedPort) {
                add(serverNATTPort)
            }
        }

    val validServerAddresses: List<Inet4Address>
        get() = buildList {
            serverCurrentAddress?.also { add(it) }
            if (serverReportedAddress != serverCurrentAddress) add(serverReportedAddress)
            serverNATTAddress?.also {
                if (it != serverCurrentAddress && it != serverReportedAddress) add(it)
            }
        }

    init {
        val hex = random.nextBytes(1).toHexString().lowercase()
        nattHostname = "x${hex[0]}.x${hex[1]}.dev.servers.nat-traversal.softether-network.net"
    }

    fun initializeNATTAddress(): Boolean = try {
        nattAddress = Inet4Address.getByName(nattHostname) as Inet4Address
        true
    } catch (e: Exception) {
        LogBus.append("W/SoftEther NAT-T $nattHostname unresolved (${e.javaClass.simpleName}); direct UDP only")
        false
    }
}

internal class SoftEtherBridge(
    val scope: CoroutineScope,
    val service: VpnService,
    val profile: SoftEtherProfile,
    val configureBuilder: (VpnService.Builder) -> Unit,
    val fallbackDns: List<String>,
    userMtu: Int,
    val onUp: () -> Unit,
    val onDown: (String?) -> Unit,
) {
    lateinit var handler: CoroutineExceptionHandler
    lateinit var socket: SSLSocket

    var tcpTerminal: TCPTerminal? = null
    var udpTerminal: UDPTerminal? = null
    var ipTerminal: IPTerminal? = null

    val controlMailbox = Channel<ControlMessage>(1)
    val httpRequestChannel = Channel<Boolean>(1)

    val serverHost: String = profile.dialHost()
    val serverPort: Int = profile.effectivePort()
    val serverHubName: String = profile.effectiveHub()
    val clientUsername: String = profile.effectiveUsername()
    val clientPassword: String = profile.effectivePassword()
    val random = SecureRandom()
    val clientMacAddress = byteArrayOf(0x5E) + random.nextBytes(5)

    var udpAccelerationConfig: UDPAccelerationConfig? = null
    val internalEthernetMTU: Int
    val maxInternalFrameSize: Int

    val assignedIpAddress = ByteArray(IPv4_ADDRESS_SIZE)
    val subnetMask = ByteArray(IPv4_ADDRESS_SIZE)
    val defaultGatewayIpAddress = ByteArray(IPv4_ADDRESS_SIZE)
    val defaultGatewayMacAddress = ByteArray(ETHERNET_MAC_ADDRESS_SIZE)
    val dhcpServerIpAddress = ByteArray(IPv4_ADDRESS_SIZE)

    var dnsServerIpAddress: ByteArray? = null
    var leaseTime: Long? = null

    val rxBytes = AtomicLong(0L)
    val txBytes = AtomicLong(0L)

    init {
        val useUdp = profile.udpAcceleration || SoftEtherRuntime.udpAcceleration.value
        val derivedMtu = if (useUdp) {
            udpAccelerationConfig = UDPAccelerationConfig(random)
            UDP_OUTER_MTU -
                IPv4_HEADER_SIZE -
                UDP_HEADER_SIZE -
                UDP_SOFTETHER_HEADER_SIZE -
                CHACHA20_POLY1305_NONCE_SIZE -
                CHACHA20_POLY1305_TAG_SIZE -
                ETHERNET_HEADER_SIZE
        } else {
            TCP_TUNNEL_SAFE_MTU
        }
        internalEthernetMTU = if (userMtu in 1200 until derivedMtu) userMtu else derivedMtu
        maxInternalFrameSize = internalEthernetMTU + ETHERNET_HEADER_SIZE
    }

    fun attachTCPTerminal() {
        tcpTerminal = TCPTerminal(this)
    }

    fun attachUDPTerminal() {
        udpTerminal = UDPTerminal(this)
    }

    fun attachIPTerminal() {
        ipTerminal = IPTerminal(this)
    }

    fun reportUdpStatus(status: UDPStatus) {
        SoftEtherRuntime.setUdpChannelActive(status == UDPStatus.OPEN)
    }
}
