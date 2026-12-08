package dev.valid7996.narcicgeteway.core.softether.kittoku

import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.net.DatagramPacket
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

private const val HTTP_SUFFIX = "\r\n\r\n"
private val HTTP_SUFFIX_BYTES = HTTP_SUFFIX.toByteArray(Charsets.UTF_8)
private const val BUFFER_POOL_SIZE = 32

internal class IncomingManager(private val bridge: SoftEtherBridge) {
    private val bufferSize = max(bridge.socket.session.applicationBufferSize, TCP_SOFTETHER_HEADER_SIZE + ETHERNET_MAX_MTU)
    private val buffer = ByteBuffer.allocate(bufferSize).also { it.limit(0) }

    private var nextTCPKeepAlive = 0L
    private var nextUDPKeepAlive = 0L
    private var nextUDPInquireNATT = 0L

    private var jobTCP: Job? = null
    private var jobUDP: Job? = null

    var softEtherMailbox: Channel<HttpMessage>? = null
    var dhcpMailbox: Channel<EthernetFrame>? = null
    var arpMailbox: Channel<EthernetFrame>? = null

    fun registerMailbox(client: Any) {
        when (client) {
            is SoftEtherClient -> softEtherMailbox = client.mailbox
            is DhcpClient -> dhcpMailbox = client.mailbox
            is ARPClient -> arpMailbox = client.mailbox
        }
    }

    fun unregisterMailbox(client: Any) {
        when (client) {
            is SoftEtherClient -> softEtherMailbox = null
            is DhcpClient -> dhcpMailbox = null
            is ARPClient -> arpMailbox = null
        }
    }

    fun launchJobTCP() {
        jobTCP = bridge.scope.launch(bridge.handler) {
            while (isActive) {
                if (bridge.httpRequestChannel.receive()) {
                    relayHttpMessage(buffer)
                } else {
                    break
                }
            }

            while (isActive) {
                trySendTCPKeepAlive()

                bridge.tcpTerminal!!.ensureBytes(Int.SIZE_BYTES, buffer)
                val numFrame = buffer.int
                if (numFrame == KEEP_ALIVE_FRAME_NUM) {
                    buffer.move(-Int.SIZE_BYTES)
                    processKeepAlivePacket(buffer)
                    continue
                }

                repeat(numFrame) {
                    bridge.tcpTerminal!!.ensureBytes(Int.SIZE_BYTES, buffer)
                    val frameSize = buffer.int
                    bridge.tcpTerminal!!.ensureBytes(frameSize, buffer)

                    if (!isToMeFrame(buffer, bridge.clientMacAddress)) {
                        buffer.move(frameSize)
                        return@repeat
                    }

                    if (isToMePacket(buffer, bridge.assignedIpAddress) && !isDhcpPacket(buffer)) {
                        bridge.rxBytes.addAndGet((frameSize - ETHERNET_HEADER_SIZE).coerceAtLeast(0).toLong())
                        processDataPacket(frameSize, buffer)
                        return@repeat
                    }

                    val frame = EthernetFrame().also { it.readWithGivenSize(frameSize, buffer) }
                    if (frame.etherType == ETHER_TYPE_ARP) {
                        arpMailbox?.send(frame)
                        return@repeat
                    }
                    if (frame.payloadIPv4Packet?.payloadUDPDatagram?.payloadDhcpMessage != null) {
                        dhcpMailbox?.send(frame)
                        return@repeat
                    }
                }
            }
        }
    }

    fun launchJobUDP() {
        jobUDP = bridge.scope.launch(bridge.handler) {
            while (isActive) {
                trySendUDPInquireNATT()
                trySendUDPKeepAlive()

                val received = bridge.udpTerminal!!.tryReceivePacket() ?: continue
                if (!isToMeFrame(received, bridge.clientMacAddress)) continue

                val frameSize = received.remaining()
                if (isToMePacket(received, bridge.assignedIpAddress) && !isDhcpPacket(received)) {
                    bridge.rxBytes.addAndGet((frameSize - ETHERNET_HEADER_SIZE).coerceAtLeast(0).toLong())
                    processDataPacket(frameSize, received)
                    continue
                }

                val frame = EthernetFrame().also { it.readWithGivenSize(frameSize, received) }
                if (frame.etherType == ETHER_TYPE_ARP) {
                    arpMailbox?.send(frame)
                    continue
                }
                if (frame.payloadIPv4Packet?.payloadUDPDatagram?.payloadDhcpMessage != null) {
                    dhcpMailbox?.send(frame)
                    continue
                }
            }
        }
    }

    private suspend fun trySendTCPKeepAlive() {
        val now = System.currentTimeMillis()
        if (now <= nextTCPKeepAlive) return
        val packet = KeepAlivePacket().apply {
            nattAddress = bridge.udpAccelerationConfig?.clientNATTAddress
            nattPort = bridge.udpAccelerationConfig?.clientNATTPort ?: 0
            preparePacket(bridge.random)
        }
        val buf = ByteBuffer.allocate(packet.length)
        packet.write(buf)
        buf.flip()
        bridge.tcpTerminal!!.sendStream(buf)
        nextTCPKeepAlive = now + TCP_KEEP_ALIVE_MIN_INTERVAL + bridge.random.nextInt(TCP_KEEP_ALIVE_INTERVAL_DIFF)
    }

    private suspend fun trySendUDPKeepAlive() {
        val now = System.currentTimeMillis()
        if (now <= nextUDPKeepAlive) return
        bridge.udpTerminal!!.sendData(ByteBuffer.allocate(0))
        nextUDPKeepAlive = now + UDP_KEEP_ALIVE_MIN_INTERVAL + bridge.random.nextInt(UDP_KEEP_ALIVE_INTERVAL_DIFF)
    }

    private suspend fun trySendUDPInquireNATT() {
        val natt = bridge.udpAccelerationConfig?.nattAddress ?: return
        val now = System.currentTimeMillis()
        if (now <= nextUDPInquireNATT) return
        val pkt = DatagramPacket("B".toByteArray(Charsets.US_ASCII), 1, natt, UDP_NATT_PORT)
        bridge.udpTerminal!!.sendPacket(pkt)
        val interval = if (bridge.udpAccelerationConfig?.status == UDPStatus.OPEN) {
            UDP_NATT_INTERVAL_MIN + bridge.random.nextInt(UDP_NATT_INTERVAL_DIFF)
        } else {
            UDP_NATT_INTERVAL_INITIAL
        }
        nextUDPInquireNATT = now + interval
    }

    private suspend fun processDataPacket(frameSize: Int, srcBuffer: ByteBuffer) {
        bridge.ipTerminal?.also {
            val start = srcBuffer.position() + ETHERNET_HEADER_SIZE
            val packetSize = frameSize - ETHERNET_HEADER_SIZE
            if (packetSize > 0) it.writePacket(start, packetSize, srcBuffer.array())
        }
        srcBuffer.move(frameSize)
    }

    private suspend fun processKeepAlivePacket(srcBuffer: ByteBuffer) {
        bridge.tcpTerminal!!.ensureBytes(Int.SIZE_BYTES * 2, srcBuffer)
        val frameSize = srcBuffer.probeInt(Int.SIZE_BYTES)
        bridge.tcpTerminal!!.ensureBytes(frameSize + Int.SIZE_BYTES * 2, srcBuffer)
        val packet = KeepAlivePacket().also { it.read(srcBuffer) }
        bridge.udpAccelerationConfig?.also { cfg ->
            packet.extractNATTInfo()
            if (packet.nattPort != 0) cfg.serverNATTPort = packet.nattPort
            packet.nattAddress?.also { cfg.serverNATTAddress = it }
        }
    }

    private suspend fun relayHttpMessage(srcBuffer: ByteBuffer) {
        var header = ""
        while (true) {
            yield()
            bridge.tcpTerminal!!.ensureBytes(HTTP_SUFFIX_BYTES.size, srcBuffer)
            val startSuffix = srcBuffer.indexOf(HTTP_SUFFIX_BYTES)
            if (startSuffix != null) {
                header += String(srcBuffer.array(), srcBuffer.position(), startSuffix - srcBuffer.position(), Charsets.UTF_8)
                srcBuffer.position(startSuffix + HTTP_SUFFIX_BYTES.size)
                break
            }
            header += String(srcBuffer.array(), srcBuffer.position(), srcBuffer.remaining() - 3, Charsets.UTF_8)
            srcBuffer.position(srcBuffer.limit() - 3)
        }

        val message = HttpMessage()
        header.split("\r\n").forEachIndexed { idx, line ->
            if (idx == 0) {
                message.startLine = line
            } else {
                val sep = line.indexOf(": ")
                assertAlways(sep > 0)
                message.fields[line.take(sep)] = line.substring(sep + 2)
            }
        }

        message.fields["Content-Length"]?.also { lenStr ->
            val body = ByteArray(lenStr.toInt())
            var writeStart = 0
            while (writeStart < body.size) {
                val writeSize = min(body.size - writeStart, srcBuffer.remaining())
                srcBuffer.get(body, writeStart, writeSize)
                writeStart += writeSize
                if (writeStart < body.size) {
                    bridge.tcpTerminal!!.ensureBytes(1, srcBuffer)
                }
            }
            message.body = body
        }

        softEtherMailbox?.send(message)
    }

    fun cancel() {
        jobTCP?.cancel()
        jobUDP?.cancel()
    }
}

internal class OutgoingManager(private val bridge: SoftEtherBridge) {
    private val bufferSize = max(bridge.socket.session.applicationBufferSize, TCP_SOFTETHER_HEADER_SIZE + ETHERNET_MAX_MTU)
    private val mainBuffer = ByteBuffer.allocate(bufferSize)

    private var jobMain: Job? = null
    private var jobRetrieve: Job? = null

    private val retrieveChannel = Channel<ByteBuffer>(BUFFER_POOL_SIZE)
    private val freeBuffers = Channel<ByteBuffer>(BUFFER_POOL_SIZE)

    private suspend fun recycle(buffer: ByteBuffer) {
        freeBuffers.send(buffer)
    }

    fun launchJobMain() {
        jobMain = bridge.scope.launch(bridge.handler) {
            val minCapacity = TCP_SOFTETHER_HEADER_SIZE + ETHERNET_MAX_MTU
            while (isActive) {
                val firstPacket = retrieveChannel.receive()

                val udp = bridge.udpTerminal
                val udpCfg = bridge.udpAccelerationConfig
                if (udp != null && udpCfg?.status == UDPStatus.OPEN) {
                    val size = (firstPacket.remaining() - ETHERNET_HEADER_SIZE).coerceAtLeast(0).toLong()
                    udp.sendData(firstPacket)
                    recycle(firstPacket)
                    bridge.txBytes.addAndGet(size)
                    continue
                }

                mainBuffer.clear()
                mainBuffer.move(Int.SIZE_BYTES)
                var payload = (firstPacket.remaining() - ETHERNET_HEADER_SIZE).coerceAtLeast(0).toLong()
                mainBuffer.putInt(firstPacket.remaining())
                mainBuffer.put(firstPacket)
                recycle(firstPacket)
                var frameNum = 1

                while (mainBuffer.remaining() >= minCapacity) {
                    val polled = retrieveChannel.tryReceive().getOrNull() ?: break
                    payload += (polled.remaining() - ETHERNET_HEADER_SIZE).coerceAtLeast(0).toLong()
                    mainBuffer.putInt(polled.remaining())
                    mainBuffer.put(polled)
                    recycle(polled)
                    frameNum += 1
                }

                mainBuffer.putInt(0, frameNum)
                mainBuffer.flip()
                bridge.tcpTerminal!!.sendStream(mainBuffer)
                bridge.txBytes.addAndGet(payload)
            }
        }
    }

    fun launchJobRetrieve() {
        jobRetrieve = bridge.scope.launch(bridge.handler) {
            val pktCap = bridge.internalEthernetMTU + ETHERNET_HEADER_SIZE
            repeat(BUFFER_POOL_SIZE) { freeBuffers.send(ByteBuffer.allocate(pktCap)) }
            while (isActive) {
                val buf = freeBuffers.receive()
                bridge.ipTerminal!!.retrievePacket(buf)
                retrieveChannel.send(buf)
            }
        }
    }

    fun cancel() {
        jobMain?.cancel()
        jobRetrieve?.cancel()
        retrieveChannel.close()
        freeBuffers.close()
    }
}
