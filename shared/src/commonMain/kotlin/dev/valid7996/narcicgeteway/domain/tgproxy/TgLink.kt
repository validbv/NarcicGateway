package dev.valid7996.narcicgeteway.domain.tgproxy

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure Kotlin secrets, bridge capability tokens, and Telegram WEB proxy links
 * (`tg://webproxy?server=...&secret=...`, `https://t.me/webproxy?...`).
 */
object TgLink {
    const val PREFIX = "tgp-"
    private val SECRET = Regex("^(dd)?[0-9a-f]{32}$")
    private val HOST = Regex("^(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}$")
    private const val B64_URL = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun newSecret(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return "dd" + hex(bytes)
    }

    fun isSecret(text: String): Boolean = SECRET.matches(text)

    fun isHost(text: String): Boolean = HOST.matches(text)

    fun isPadded(secret: String): Boolean = secret.startsWith("dd")

    fun keyBytes(secret: String): ByteArray = unhex(secret.removePrefix("dd"))

    fun capability(host: String, secret: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(unhex(secret), "HmacSHA256"))
        return b64url(mac.doFinal("tdesktop-web-proxy-bridge-v1\n$host".toByteArray(Charsets.UTF_8)))
    }

    fun bridgeUrl(host: String, secret: String): String = "https://$host/?bridge=${capability(host, secret)}"

    fun appLink(host: String, secret: String): String = "tg://webproxy?server=$host&secret=$secret"

    fun webLink(host: String, secret: String): String = "https://t.me/webproxy?server=$host&secret=$secret"

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    fun unhex(text: String): ByteArray {
        require(text.length % 2 == 0) { "odd hex" }
        return ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    fun b64url(bytes: ByteArray): String {
        val sb = StringBuilder()
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
            val n = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(B64_URL[(n shr 18) and 63]).append(B64_URL[(n shr 12) and 63])
            if (i + 1 < bytes.size) sb.append(B64_URL[(n shr 6) and 63])
            if (i + 2 < bytes.size) sb.append(B64_URL[n and 63])
            i += 3
        }
        return sb.toString()
    }
}

object TgFrames {
    const val OPEN = 1
    const val DATA = 2
    const val CLOSE = 3
    const val WINDOW = 4
    const val HELLO = 0x10
    const val WELCOME = 0x11

    val HELLO_FRAME: ByteArray = byteArrayOf(0x10, 0, 0, 0, 0, 0, 0, 1, 1)

    class Frame(val type: Int, val stream: Int, val payload: ByteArray)

    fun encode(type: Int, stream: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val out = ByteArray(8 + payload.size)
        out[0] = type.toByte()
        out[1] = (stream ushr 16).toByte()
        out[2] = (stream ushr 8).toByte()
        out[3] = stream.toByte()
        out[4] = (payload.size ushr 24).toByte()
        out[5] = (payload.size ushr 16).toByte()
        out[6] = (payload.size ushr 8).toByte()
        out[7] = payload.size.toByte()
        payload.copyInto(out, 8)
        return out
    }

    fun parse(bytes: ByteArray): List<Frame>? {
        val frames = ArrayList<Frame>()
        var at = 0
        while (at < bytes.size) {
            if (bytes.size - at < 8 || frames.size >= 4096) return null
            val size = ((bytes[at + 4].toInt() and 0xFF) shl 24) or
                ((bytes[at + 5].toInt() and 0xFF) shl 16) or
                ((bytes[at + 6].toInt() and 0xFF) shl 8) or
                (bytes[at + 7].toInt() and 0xFF)
            if (size < 0 || size > 1024 * 1024 || at + 8 + size > bytes.size) return null
            frames += Frame(
                bytes[at].toInt() and 0xFF,
                ((bytes[at + 1].toInt() and 0xFF) shl 16) or
                    ((bytes[at + 2].toInt() and 0xFF) shl 8) or
                    (bytes[at + 3].toInt() and 0xFF),
                bytes.copyOfRange(at + 8, at + 8 + size),
            )
            at += 8 + size
        }
        return if (frames.isEmpty()) null else frames
    }
}

class TgObfs2Client(
    secret16: ByteArray,
    dc: Int,
    tag: Int,
    random: SecureRandom = SecureRandom(),
) {
    val header: ByteArray
    private val up: Cipher
    private val down: Cipher

    init {
        val init = ByteArray(64)
        do {
            random.nextBytes(init)
        } while (!usable(init))
        init[56] = (tag ushr 24).toByte()
        init[57] = (tag ushr 16).toByte()
        init[58] = (tag ushr 8).toByte()
        init[59] = tag.toByte()
        init[60] = dc.toByte()
        init[61] = (dc ushr 8).toByte()

        val upKey = sha256(init.copyOfRange(8, 40) + secret16)
        val reversed = init.copyOfRange(8, 56).reversedArray()
        val downKey = sha256(reversed.copyOfRange(0, 32) + secret16)
        up = aes(upKey, init.copyOfRange(40, 56))
        down = aes(downKey, reversed.copyOfRange(32, 48))
        val sealed = up.update(init)
        header = init.copyOf().also { sealed.copyInto(it, 56, 56, 64) }
    }

    fun seal(data: ByteArray): ByteArray = up.update(data)

    fun open(data: ByteArray): ByteArray = down.update(data)

    private fun usable(init: ByteArray): Boolean {
        if ((init[0].toInt() and 0xFF) == 0xEF) return false
        val first = (init[0].toInt() and 0xFF) or
            ((init[1].toInt() and 0xFF) shl 8) or
            ((init[2].toInt() and 0xFF) shl 16) or
            ((init[3].toInt() and 0xFF) shl 24)
        if (first in FORBIDDEN) return false
        return init[4].toInt() != 0 || init[5].toInt() != 0 || init[6].toInt() != 0 || init[7].toInt() != 0
    }

    private fun aes(key: ByteArray, iv: ByteArray): Cipher =
        Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        }

    private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    companion object {
        private val FORBIDDEN = setOf(
            0x44414548,
            0x54534f50,
            0x20544547,
            0x4954504f,
            0xdddddddd.toInt(),
            0xeeeeeeee.toInt(),
            0x02010316,
        )
    }
}
