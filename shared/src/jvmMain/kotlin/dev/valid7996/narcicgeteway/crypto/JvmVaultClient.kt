package dev.valid7996.narcicgeteway.crypto

import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Pure-JVM client for the encrypted Vault endpoint (`POST /api/app/vault`) using the
 * caller-provided secret (HMAC-SHA256 timestamp signature + AES-256-GCM envelope).
 */
object JvmVaultClient {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val random = SecureRandom()

    fun fetch(workerUrl: String, secret: String, socksPort: Int = 0): String? {
        val url = workerUrl.trim()
        val trimmedSecret = secret.trim()
        if (url.isEmpty() || trimmedSecret.isEmpty()) return null

        val tsStr = System.currentTimeMillis().toString()
        val secretBytes = trimmedSecret.toByteArray(Charsets.UTF_8)
        val sigHex = hmacSha256Hex(secretBytes, tsStr.toByteArray(Charsets.UTF_8))

        val body = post(url, Proxy.NO_PROXY, tsStr, sigHex)
            ?: socksPort.takeIf { it in 1024..65535 }?.let { port ->
                post(url, Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port)), tsStr, sigHex)
            }
            ?: return null

        return decryptEnvelope(body, trimmedSecret)
    }

    fun decryptEnvelope(rawBody: String, secret: String): String? {
        val trimmedSecret = secret.trim()
        if (rawBody.isBlank() || trimmedSecret.isEmpty()) return null
        return runCatching {
            val obj = json.parseToJsonElement(rawBody).jsonObject
            val ver = obj["v"]?.jsonPrimitive?.intOrNull ?: return null
            if (ver != 1) return null
            val ivB64 = obj["iv"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
            val dB64 = obj["d"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null

            val decoder = Base64.getDecoder()
            val iv = decoder.decode(ivB64.trim())
            val ct = decoder.decode(dB64.trim())
            if (iv.size != 12 || ct.size < 16) return null

            val aesKey = MessageDigest.getInstance("SHA-256").digest(trimmedSecret.toByteArray(Charsets.UTF_8))
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(128, iv))
            cipher.doFinal(ct).decodeToString().takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun encryptEnvelopeForTest(plaintextJson: String, secret: String): String {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val aesKey = MessageDigest.getInstance("SHA-256").digest(secret.trim().toByteArray(Charsets.UTF_8))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plaintextJson.toByteArray(Charsets.UTF_8))
        val enc = Base64.getEncoder()
        return """{"v":1,"iv":"${enc.encodeToString(iv)}","d":"${enc.encodeToString(ct)}"}"""
    }

    fun hmacSha256Hex(secret: String, message: String): String =
        hmacSha256Hex(secret.toByteArray(Charsets.UTF_8), message.toByteArray(Charsets.UTF_8))

    fun hmacSha256Hex(secretBytes: ByteArray, msgBytes: ByteArray): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secretBytes, "HmacSHA256"))
        return mac.doFinal(msgBytes).joinToString("") { "%02x".format(it) }
    }

    private fun post(url: String, proxy: Proxy, tsStr: String, sigHex: String): String? = runCatching {
        val conn = (URL(url).openConnection(proxy) as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 20_000
            doOutput = true
            useCaches = false
            instanceFollowRedirects = false
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-Narcic-Timestamp", tsStr)
            setRequestProperty("X-Narcic-Sig", sigHex)
        }
        try {
            conn.outputStream.use { it.write("{}".toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode != 200) return@runCatching null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                .takeIf { it.isNotBlank() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
