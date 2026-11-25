package dev.valid7996.narcicgeteway.data.net

import dev.valid7996.narcicgeteway.domain.config.AwgConfig
import dev.valid7996.narcicgeteway.domain.config.ConfigParser
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.Protocol
import dev.valid7996.narcicgeteway.domain.config.SingBoxConvert
import dev.valid7996.narcicgeteway.domain.config.SingBoxJson
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import org.bouncycastle.crypto.digests.Blake2sDigest
import org.bouncycastle.crypto.macs.HMac
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.math.ec.rfc7748.X25519
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.security.SecureRandom
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Cryptographic WireGuard & AmneziaWG Noise_IKpsk2_25519_ChaChaPoly_BLAKE2s handshake probe.
 * Validates endpoint reachability, peer/client keys, preshared key, and AmneziaWG obfuscation parameters
 * (Jc, Jmin, Jmax, S1, S2, H1, H2, I1..I5) in a single UDP round-trip before bringing up a full tunnel.
 */
@OptIn(ExperimentalEncodingApi::class)
object WireGuardHandshakeProbe {
    private val CONSTRUCTION = "Noise_IKpsk2_25519_ChaChaPoly_BLAKE2s".encodeToByteArray()
    private val IDENTIFIER = "WireGuard v1 zx2c4 Jason@zx2c4.com".encodeToByteArray()
    private val LABEL_MAC1 = "mac1----".encodeToByteArray()
    private val random = SecureRandom()

    data class PeerParams(
        val host: String,
        val port: Int,
        val privateKey: ByteArray,
        val peerPublicKey: ByteArray,
        val preSharedKey: ByteArray,
        val reserved: ByteArray?,
        val awg: AwgParams,
    )

    data class AwgParams(
        val jc: Int = 0,
        val jmin: Int = 0,
        val jmax: Int = 0,
        val s1: Int = 0,
        val s2: Int = 0,
        val h1: Long = 1L,
        val h2Range: LongRange = 2L..2L,
        val h3Range: LongRange = 3L..3L,
        val signaturePackets: List<ByteArray> = emptyList(),
    )

    internal sealed class HandshakeSession {
        class Prepared(
            val params: PeerParams,
            val initiationDatagram: ByteArray,
            val junkDatagrams: List<ByteArray>,
            val senderIndex: ByteArray,
            val chainingKey: ByteArray,
            val hash: ByteArray,
            val ephemeralPrivate: ByteArray,
        ) : HandshakeSession()

        class Invalid(val reason: String) : HandshakeSession()
    }

    suspend fun verifyHandshake(profile: VpnProfile, timeoutMs: Int = RealTestUrls.HANDSHAKE_TIMEOUT_MS): RealTestResult =
        withContext(Dispatchers.IO) {
            val session = prepare(profile)
            if (session is HandshakeSession.Invalid) {
                return@withContext RealTestResult.Failed(session.reason)
            }
            val prep = session as HandshakeSession.Prepared
            runHandshakeUdp(prep, timeoutMs)
        }

    internal fun prepare(profile: VpnProfile): HandshakeSession {
        val params = extractParams(profile).getOrElse {
            return HandshakeSession.Invalid(it.message ?: "Invalid WireGuard keys/config")
        }
        return buildInitiationSession(params)
    }

    internal fun extractParams(profile: VpnProfile): Result<PeerParams> = runCatching {
        val effective = profile.resolveUnsealed() ?: profile
        val linkParsed = effective.standardLink?.let { runCatching { ConfigParser.parse(it) }.getOrNull() }
            ?.takeIf { it.protocol.isWireguardFamily }

        if (linkParsed != null) {
            val host = linkParsed.address.trim()
            require(host.isNotBlank() && host != "-") { "Missing server address" }
            require(linkParsed.port in 1..65535) { "Invalid port" }
            val priv = decodeKey32(linkParsed.secretKey, "private key")
            val pub = decodeKey32(linkParsed.peerPublicKey, "public key")
            val psk = linkParsed.preSharedKey?.takeIf { it.isNotBlank() }?.let { decodeKey32(it, "preshared key") } ?: ByteArray(32)
            val res = linkParsed.reserved?.takeIf { it.isNotBlank() }?.let { SingBoxConvert.reservedOf(it) }
                ?.takeIf { it.size == 3 && it.any { b -> b != 0 } }
                ?.let { byteArrayOf(it[0].toByte(), it[1].toByte(), it[2].toByte()) }
            val awg = parseAwgParams(linkParsed.awg)
            return@runCatching PeerParams(host, linkParsed.port, priv, pub, psk, res, awg)
        }

        val sbJson = when (val src = effective.source) {
            is ProfileSource.SingBox -> src.json
            is ProfileSource.SingBoxConfig -> src.json
            else -> null
        } ?: error("Unsupported WireGuard profile")

        val root = SingBoxJson.parse(sbJson) as? JsonObject ?: error("Invalid SingBox WireGuard JSON")
        val wgObj = (listOfNotNull(root["outbounds"] as? JsonArray, root["endpoints"] as? JsonArray)
            .flatten()
            .mapNotNull { it as? JsonObject }
            .firstOrNull { (it["type"] as? JsonPrimitive)?.contentOrNull.equals("wireguard", ignoreCase = true) })
            ?: error("Missing wireguard outbound")

        val peerObj = (wgObj["peers"] as? JsonArray)?.firstOrNull() as? JsonObject
        val host = ((wgObj["server"] as? JsonPrimitive)?.contentOrNull
            ?: (peerObj?.get("address") as? JsonPrimitive)?.contentOrNull
            ?: effective.address).trim()
        require(host.isNotBlank() && host != "-") { "Missing server address" }
        val port = (wgObj["server_port"] as? JsonPrimitive)?.intOrNull
            ?: (peerObj?.get("port") as? JsonPrimitive)?.intOrNull
            ?: effective.port.takeIf { it in 1..65535 }
            ?: 51820
        require(port in 1..65535) { "Invalid port" }

        val privStr = (wgObj["private_key"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val pubStr = (wgObj["peer_public_key"] as? JsonPrimitive)?.contentOrNull
            ?: (peerObj?.get("public_key") as? JsonPrimitive)?.contentOrNull.orEmpty()
        val pskStr = (wgObj["pre_shared_key"] as? JsonPrimitive)?.contentOrNull
            ?: (peerObj?.get("pre_shared_key") as? JsonPrimitive)?.contentOrNull
        val reservedArr = (peerObj?.get("reserved") ?: wgObj["reserved"]) as? JsonArray
        val res = reservedArr?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }?.takeIf { it.size == 3 }
            ?.let { byteArrayOf(it[0].toByte(), it[1].toByte(), it[2].toByte()) }

        PeerParams(
            host = host,
            port = port,
            privateKey = decodeKey32(privStr, "private key"),
            peerPublicKey = decodeKey32(pubStr, "public key"),
            preSharedKey = pskStr?.takeIf { it.isNotBlank() }?.let { decodeKey32(it, "preshared key") } ?: ByteArray(32),
            reserved = res,
            awg = AwgParams(),
        )
    }

    internal fun parseAwgParams(awg: AwgConfig): AwgParams {
        if (awg.isEmpty) return AwgParams()
        val jc = awg["jc"].takeIf { it.isNotBlank() }?.let {
            it.toIntOrNull()?.takeIf { v -> v in 0..128 } ?: error("Invalid AWG Jc")
        } ?: 0
        val jmin = awg["jmin"].takeIf { it.isNotBlank() }?.let {
            it.toIntOrNull()?.takeIf { v -> v in 0..1280 } ?: error("Invalid AWG Jmin")
        } ?: 0
        val jmax = awg["jmax"].takeIf { it.isNotBlank() }?.let {
            it.toIntOrNull()?.takeIf { v -> v in 0..1280 } ?: error("Invalid AWG Jmax")
        } ?: if (jc > 0) maxOf(jmin, 50) else 0
        if (jc > 0 && jmax < jmin) error("Invalid AWG Jmin/Jmax")

        val s1 = awg["s1"].takeIf { it.isNotBlank() }?.let {
            it.toIntOrNull()?.takeIf { v -> v in 0..1132 } ?: error("Invalid AWG S1")
        } ?: 0
        val s2 = awg["s2"].takeIf { it.isNotBlank() }?.let {
            it.toIntOrNull()?.takeIf { v -> v in 0..1188 } ?: error("Invalid AWG S2")
        } ?: 0
        val h1 = awg["h1"].takeIf { it.isNotBlank() }?.let { parseHeaderRange(it, "H1").first } ?: 1L
        val h2 = awg["h2"].takeIf { it.isNotBlank() }?.let { parseHeaderRange(it, "H2") } ?: (2L..2L)
        val h3 = awg["h3"].takeIf { it.isNotBlank() }?.let { parseHeaderRange(it, "H3") } ?: (3L..3L)
        if (awg["h4"].isNotBlank()) parseHeaderRange(awg["h4"], "H4")

        val cps = listOf("i1", "i2", "i3", "i4", "i5").mapNotNull { k ->
            awg[k].takeIf { it.isNotBlank() }?.let(::compileCpsPacket)
        }
        return AwgParams(
            jc = jc,
            jmin = jmin,
            jmax = jmax,
            s1 = s1,
            s2 = s2,
            h1 = h1,
            h2Range = h2,
            h3Range = h3,
            signaturePackets = cps,
        )
    }

    private fun parseHeaderRange(raw: String, field: String): LongRange {
        val parts = raw.trim().split('-').map { it.trim() }
        return if (parts.size == 2) {
            val a = parts[0].toLongOrNull() ?: error("Invalid AWG $field")
            val b = parts[1].toLongOrNull() ?: error("Invalid AWG $field")
            require(a in 0L..0xFFFFFFFFL && b in a..0xFFFFFFFFL) { "Invalid AWG $field" }
            a..b
        } else {
            val v = raw.trim().toLongOrNull() ?: error("Invalid AWG $field")
            require(v in 0L..0xFFFFFFFFL) { "Invalid AWG $field" }
            v..v
        }
    }

    private fun decodeKey32(raw: String, label: String): ByteArray {
        val cleaned = raw.trim().replace('-', '+').replace('_', '/')
        val padded = when (cleaned.length % 4) {
            2 -> "$cleaned=="
            3 -> "$cleaned="
            else -> cleaned
        }
        val bytes = runCatching { Base64.decode(padded) }.getOrNull() ?: error("Invalid $label")
        require(bytes.size == 32) { "Invalid $label length" }
        return bytes
    }

    internal fun buildInitiationSession(
        params: PeerParams,
        fixedEphemeralPriv: ByteArray? = null,
        fixedSenderIndex: ByteArray? = null,
    ): HandshakeSession.Prepared {
        val ePriv = fixedEphemeralPriv ?: ByteArray(32).also { random.nextBytes(it) }
        val ePub = ByteArray(32)
        X25519.scalarMultBase(ePriv, 0, ePub, 0)

        val sPub = ByteArray(32)
        X25519.scalarMultBase(params.privateKey, 0, sPub, 0)

        var c = blake2s(CONSTRUCTION)
        var h = blake2s(c + IDENTIFIER)
        h = blake2s(h + params.peerPublicKey)

        c = kdf1(c, ePub)
        h = blake2s(h + ePub)

        val es = ByteArray(32)
        X25519.scalarMult(ePriv, 0, params.peerPublicKey, 0, es, 0)
        val (c1, k1) = kdf2(c, es)
        c = c1
        val encStatic = aeadEncrypt(k1, ByteArray(12), sPub, h)
        h = blake2s(h + encStatic)

        val ss = ByteArray(32)
        X25519.scalarMult(params.privateKey, 0, params.peerPublicKey, 0, ss, 0)
        val (c2, k2) = kdf2(c, ss)
        c = c2
        val encTimestamp = aeadEncrypt(k2, ByteArray(12), currentTai64n(), h)
        h = blake2s(h + encTimestamp)

        val senderIndex = fixedSenderIndex ?: ByteArray(4).also { random.nextBytes(it) }
        val core = ByteArray(148)
        putLeUint32(core, 0, params.awg.h1)
        if (params.awg.s1 == 0 && params.awg.h1 == 1L && params.reserved != null) {
            core[1] = params.reserved[0]
            core[2] = params.reserved[1]
            core[3] = params.reserved[2]
        }
        System.arraycopy(senderIndex, 0, core, 4, 4)
        System.arraycopy(ePub, 0, core, 8, 32)
        System.arraycopy(encStatic, 0, core, 40, 48)
        System.arraycopy(encTimestamp, 0, core, 88, 28)

        val mac1Key = blake2s(LABEL_MAC1 + params.peerPublicKey)
        val mac1 = keyedBlake2s16(mac1Key, core.copyOfRange(0, 116))
        System.arraycopy(mac1, 0, core, 116, 16)
        // mac2 [132..147] stays all zeros when no cookie is required

        val datagram = if (params.awg.s1 > 0) {
            ByteArray(params.awg.s1 + core.size).also { buf ->
                val pad = ByteArray(params.awg.s1)
                random.nextBytes(pad)
                System.arraycopy(pad, 0, buf, 0, pad.size)
                System.arraycopy(core, 0, buf, pad.size, core.size)
            }
        } else {
            core
        }

        val junk = buildList {
            addAll(params.awg.signaturePackets)
            repeat(params.awg.jc) {
                val len = if (params.awg.jmax > params.awg.jmin) {
                    params.awg.jmin + random.nextInt(params.awg.jmax - params.awg.jmin + 1)
                } else {
                    params.awg.jmin
                }
                add(ByteArray(len).also { if (len > 0) random.nextBytes(it) })
            }
        }

        return HandshakeSession.Prepared(
            params = params,
            initiationDatagram = datagram,
            junkDatagrams = junk,
            senderIndex = senderIndex,
            chainingKey = c,
            hash = h,
            ephemeralPrivate = ePriv,
        )
    }

    internal fun verifyResponsePacket(session: HandshakeSession.Prepared, packet: ByteArray, length: Int): RealTestResult? {
        val awg = session.params.awg
        val s2 = awg.s2
        if (length < s2 + 60) return null

        val header = readLeUint32(packet, s2)
        // Cookie reply (server under load): proves MAC1 and server public key matched
        if (header in awg.h3Range) {
            return if (length >= s2 + 64 && packet.sliceArray((s2 + 8) until (s2 + 12)).contentEquals(session.senderIndex)) {
                RealTestResult.Success(latencyMs = 1L)
            } else {
                null
            }
        }

        if (header !in awg.h2Range) return null
        if (length < s2 + 92) return RealTestResult.Failed("Truncated handshake response")

        val recvIdx = packet.copyOfRange(s2 + 8, s2 + 12)
        if (!recvIdx.contentEquals(session.senderIndex)) return null

        val rEphemPub = packet.copyOfRange(s2 + 12, s2 + 44)
        val encEmpty = packet.copyOfRange(s2 + 44, s2 + 60)

        var c = kdf1(session.chainingKey, rEphemPub)
        var h = blake2s(session.hash + rEphemPub)

        val ee = ByteArray(32)
        X25519.scalarMult(session.ephemeralPrivate, 0, rEphemPub, 0, ee, 0)
        c = kdf1(c, ee)

        val se = ByteArray(32)
        X25519.scalarMult(session.params.privateKey, 0, rEphemPub, 0, se, 0)
        c = kdf1(c, se)

        val (_, tau, k) = kdf3(c, session.params.preSharedKey)
        h = blake2s(h + tau)

        return try {
            aeadDecrypt(k, ByteArray(12), encEmpty, h)
            RealTestResult.Success(latencyMs = 1L)
        } catch (_: Throwable) {
            RealTestResult.Failed("Handshake key verification failed")
        }
    }

    private fun runHandshakeUdp(prep: HandshakeSession.Prepared, timeoutMs: Int): RealTestResult {
        val params = prep.params
        val addr = runCatching { InetAddress.getByName(params.host) }.getOrNull()
            ?: return RealTestResult.Failed("DNS error")

        DatagramSocket().use { socket ->
            socket.soTimeout = timeoutMs.coerceIn(500, 5_000)
            for (junk in prep.junkDatagrams) {
                if (junk.isNotEmpty()) {
                    socket.send(DatagramPacket(junk, junk.size, addr, params.port))
                }
            }
            val t0 = System.nanoTime()
            socket.send(DatagramPacket(prep.initiationDatagram, prep.initiationDatagram.size, addr, params.port))

            val buf = ByteArray(2048)
            val deadline = System.nanoTime() + timeoutMs * 1_000_000L
            while (true) {
                val remMs = ((deadline - System.nanoTime()) / 1_000_000L).toInt()
                if (remMs <= 0) {
                    return RealTestResult.Timeout("Handshake timeout")
                }
                socket.soTimeout = remMs
                val rx = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(rx)
                } catch (_: SocketTimeoutException) {
                    return RealTestResult.Timeout("Handshake timeout")
                } catch (e: Throwable) {
                    return RealTestResult.Failed(e.message?.take(36) ?: "UDP error")
                }
                val verified = verifyResponsePacket(prep, buf, rx.length)
                if (verified != null) {
                    return if (verified is RealTestResult.Success) {
                        val ms = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
                        RealTestResult.Success(ms)
                    } else {
                        verified
                    }
                }
            }
        }
    }

    internal fun compileCpsPacket(spec: String): ByteArray? {
        val out = ByteArrayOutputStream()
        val tagRegex = Regex("<(b|r|rc|rd|t|c)(?:\\s+([^>]*))?>")
        var matched = false
        for (m in tagRegex.findAll(spec)) {
            matched = true
            val tag = m.groupValues[1]
            val arg = m.groupValues[2].trim()
            when (tag) {
                "b" -> {
                    val hex = arg.removePrefix("0x").removePrefix("0X").replace(" ", "")
                    if (hex.length % 2 == 0) {
                        for (i in hex.indices step 2) {
                            out.write(hex.substring(i, i + 2).toInt(16))
                        }
                    }
                }
                "r", "rc", "rd" -> {
                    val len = (arg.toIntOrNull() ?: 16).coerceIn(0, 1280)
                    val b = ByteArray(len).also { random.nextBytes(it) }
                    out.write(b)
                }
                "t" -> out.write(ByteArray(4).also { putLeUint32(it, 0, System.currentTimeMillis() / 1000L) })
                "c" -> out.write(ByteArray(4))
            }
        }
        return if (matched) out.toByteArray().takeIf { it.isNotEmpty() } else null
    }

    private fun currentTai64n(): ByteArray {
        val nowMs = System.currentTimeMillis()
        val sec = (nowMs / 1000L) + 0x400000000000000AL
        val nano = ((nowMs % 1000L) * 1_000_000L).toInt()
        return ByteArray(12).apply {
            for (i in 0..7) this[i] = ((sec ushr ((7 - i) * 8)) and 0xFF).toByte()
            for (i in 0..3) this[8 + i] = ((nano ushr ((3 - i) * 8)) and 0xFF).toByte()
        }
    }

    private fun putLeUint32(dst: ByteArray, offset: Int, value: Long) {
        dst[offset] = (value and 0xFF).toByte()
        dst[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        dst[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        dst[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun readLeUint32(src: ByteArray, offset: Int): Long =
        (src[offset].toLong() and 0xFF) or
            ((src[offset + 1].toLong() and 0xFF) shl 8) or
            ((src[offset + 2].toLong() and 0xFF) shl 16) or
            ((src[offset + 3].toLong() and 0xFF) shl 24)

    fun blake2s(input: ByteArray): ByteArray {
        val d = Blake2sDigest(256)
        d.update(input, 0, input.size)
        return ByteArray(32).also { d.doFinal(it, 0) }
    }

    fun keyedBlake2s16(key: ByteArray, input: ByteArray): ByteArray {
        val d = Blake2sDigest(key, 16, null, null)
        d.update(input, 0, input.size)
        return ByteArray(16).also { d.doFinal(it, 0) }
    }

    private fun hmacBlake2s(key: ByteArray, data: ByteArray): ByteArray {
        val mac = HMac(Blake2sDigest(256))
        mac.init(KeyParameter(key))
        mac.update(data, 0, data.size)
        return ByteArray(32).also { mac.doFinal(it, 0) }
    }

    fun kdf1(key: ByteArray, input: ByteArray): ByteArray {
        val prk = hmacBlake2s(key, input)
        return hmacBlake2s(prk, byteArrayOf(0x01))
    }

    fun kdf2(key: ByteArray, input: ByteArray): Pair<ByteArray, ByteArray> {
        val prk = hmacBlake2s(key, input)
        val t1 = hmacBlake2s(prk, byteArrayOf(0x01))
        val t2 = hmacBlake2s(prk, t1 + byteArrayOf(0x02))
        return t1 to t2
    }

    fun kdf3(key: ByteArray, input: ByteArray): Triple<ByteArray, ByteArray, ByteArray> {
        val prk = hmacBlake2s(key, input)
        val t1 = hmacBlake2s(prk, byteArrayOf(0x01))
        val t2 = hmacBlake2s(prk, t1 + byteArrayOf(0x02))
        val t3 = hmacBlake2s(prk, t2 + byteArrayOf(0x03))
        return Triple(t1, t2, t3)
    }

    fun aeadEncrypt(key: ByteArray, nonce: ByteArray, plaintext: ByteArray, aad: ByteArray): ByteArray {
        val cipher = ChaCha20Poly1305()
        cipher.init(true, AEADParameters(KeyParameter(key), 128, nonce, aad))
        val out = ByteArray(cipher.getOutputSize(plaintext.size))
        val len = cipher.processBytes(plaintext, 0, plaintext.size, out, 0)
        cipher.doFinal(out, len)
        return out
    }

    fun aeadDecrypt(key: ByteArray, nonce: ByteArray, ciphertext: ByteArray, aad: ByteArray): ByteArray {
        val cipher = ChaCha20Poly1305()
        cipher.init(false, AEADParameters(KeyParameter(key), 128, nonce, aad))
        val out = ByteArray(cipher.getOutputSize(ciphertext.size))
        val len = cipher.processBytes(ciphertext, 0, ciphertext.size, out, 0)
        val fin = cipher.doFinal(out, len)
        return out.copyOf(len + fin)
    }
}
