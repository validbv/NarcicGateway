package dev.valid7996.narcicgeteway.domain.argo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic & envelope codec for ArgoVPN (`snowcfg`, bridge blocks, falcon origins,
 * HKDF-SHA512/256 + RSA-OAEP-SHA256 + AES-256-GCM session negotiation).
 */
object ArgoProtocol {
    val SNOW_KEYS: Map<String, String> = mapOf(
        "snowcfg" to "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEe9JfBCUoFo1vmiYHLNz0EbAN/xkzFlBrdBFbCGCQ4N41Cjt6c7vNi6dAfJSdn/a39m5AkbBcn9a/ITxMxZNHJQ==",
        "snowcfg-f" to "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEfMH+QlcC9f0wsbsHWJYcei+cp4rO2WnTzHcdhQF3OJFP58+I1O/Z/HTJE9GXUZ5SV3WPQgJF8V/YFoObjvmZtw==",
        "snowcfg-b" to "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEvOr0llysYNMT+F4fRE0S7Bh/s29X8EXyKIbcZFwXmm2KebR9YvG+nBasKrH0QzZLgxdNDggIqgTdU0wAJXtMJA==",
    )

    const val BRIDGE_KEY_SPKI: String =
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEwVEhfRU709R1WPT3cVgu2beUJGJ7OHk27uQjfc6PxpLdg+GKqm/t8c2GMH6FCgcRsB+s8FH+YD8gXiiE5b4g/Q=="

    const val RSA_SPKI: String =
        "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAz/M4JOwjHadx2ZsZZOATv0sT+YCtleYy4BPBBYA1KKypT59gVc5y1geVIbV6ssktTGnWE7q2BQsKG6QLZ13Xzdc/uYHm8hcQewlsUrh5i3qs9kyZSHXV9TqPna4sKX9pVxMxO+PfUWABzygRgDdpP3x/Y8my7oh3NVbRKrWrabcAtuyL3mdQGCWHooaVQfYttLWBuCSDUF8C5AnDUNQ5DnOrQFt8bKMQoqt7aj97Ecf2TiU0jxUAKt5QpmuS+Yjrny6/U7aCFU9iP+uQFwKNBRpxwlR/OS4mIq9gCWkrI7FWJ2i4AGU878IwiwGKYwvJK2Pyk3+6fW4dVg7+K+6B7QIDAQAB"

    private val random = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val MARKER_RE = Regex("[-+]+\\s*(?:BEGIN|END) ARGO VPN BRIDGE BLOCK\\s*[-+]+")

    private val rsaDer: ByteArray by lazy { b64Decode(RSA_SPKI) }
    private val rsaPublicKey: PublicKey by lazy {
        KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(rsaDer))
    }
    val MAC_KEY: ByteArray by lazy {
        hkdfExpand("HmacSHA256", rsaDer, "Argo-RSA-MAC-Key".toByteArray(Charsets.UTF_8), 32)
    }

    data class AuthRequest(
        val header: String,
        val key: ByteArray,
        val iv: ByteArray,
        val aad: ByteArray,
    )

    data class DecodedBridge(
        val host: String,
        val port: Int,
        val protocol: String,
        val sigOk: Boolean,
        val headers: Map<String, String>,
    )

    data class PublicServerEntry(
        val host: String,
        val port: Int,
        val profileScope: String,
    )

    data class DecodedSnowcfg(
        val kid: String,
        val serial: Long,
        val issuedMs: Long,
        val sigOk: Boolean,
        val params: JsonObject,
    )

    fun b64Decode(text: String): ByteArray {
        val clean = text.trim().replace('-', '+').replace('_', '/')
        val padded = when (clean.length % 4) {
            2 -> "$clean=="
            3 -> "$clean="
            else -> clean
        }
        return Base64.getDecoder().decode(padded)
    }

    fun b64UrlDecode(text: String): ByteArray = b64Decode(text)

    fun b64NoPad(bytes: ByteArray): String =
        Base64.getEncoder().withoutPadding().encodeToString(bytes)

    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { b -> "%02x".format(b.toInt() and 0xFF) }

    fun hmac(alg: String, key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance(alg)
        mac.init(SecretKeySpec(key, alg))
        return mac.doFinal(data)
    }

    fun hkdfExtract(alg: String, salt: ByteArray, ikm: ByteArray): ByteArray =
        hmac(alg, salt, ikm)

    fun hkdfExpand(alg: String, prk: ByteArray, info: ByteArray, length: Int): ByteArray {
        if (length <= 0) return ByteArray(0)
        val mac = Mac.getInstance(alg)
        mac.init(SecretKeySpec(prk, alg))
        val out = ByteArrayOutputStream(length)
        var t = ByteArray(0)
        var counter = 1
        while (out.size() < length) {
            mac.reset()
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val take = minOf(t.size, length - out.size())
            out.write(t, 0, take)
            counter++
        }
        return out.toByteArray()
    }

    fun gzip(data: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(data) }
        return bos.toByteArray()
    }

    fun zlibCompress(data: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        DeflaterOutputStream(bos, Deflater()).use { it.write(data) }
        return bos.toByteArray()
    }

    fun inflate(data: ByteArray, maxBytes: Int = 8 * 1024 * 1024): ByteArray {
        val inflater = Inflater()
        inflater.setInput(data)
        val bos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        try {
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) {
                        throw IllegalArgumentException("truncated zlib stream")
                    }
                    break
                }
                bos.write(buf, 0, n)
                if (bos.size() > maxBytes) {
                    throw IllegalArgumentException("inflated data too large")
                }
            }
            return bos.toByteArray()
        } finally {
            inflater.end()
        }
    }

    fun verifyEcdsa(spkiB64: String, data: ByteArray, sigDer: ByteArray): Boolean = try {
        val key = KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(b64Decode(spkiB64)))
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initVerify(key)
        sig.update(data)
        sig.verify(sigDer)
    } catch (_: Exception) {
        false
    }

    fun sealRequest(jsonText: String): String {
        val raw = jsonText.toByteArray(Charsets.UTF_8)
        require(raw.size <= 190) {
            dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Request payload is too large for RSA",
                fa = "محتوای درخواست برای RSA بیش از حد بلند است",
                ar = "محتوى الطلب طويل جداً لـ RSA",
                es = "El contenido de la solicitud es demasiado largo para RSA",
                ru = "Размер запроса слишком велик для RSA",
                zh = "请求负载过长，超出 RSA 限制",
            )
        }
        val cipher = Cipher.getInstance("RSA/ECB/OAEPPadding")
        val spec = OAEPParameterSpec(
            "SHA-256",
            "MGF1",
            MGF1ParameterSpec.SHA256,
            PSource.PSpecified.DEFAULT,
        )
        cipher.init(Cipher.ENCRYPT_MODE, rsaPublicKey, spec)
        val encrypted = cipher.doFinal(raw)
        val pad = ByteArray(1 + random.nextInt(32)).also { random.nextBytes(it) }
        return b64NoPad(gzip(encrypted + pad))
    }

    fun authRequest(
        protocol: String = "A",
        clockOffsetSec: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
    ): AuthRequest {
        val salt = ByteArray(32).also { random.nextBytes(it) }
        val r1 = ByteArray(32).also { random.nextBytes(it) }
        val r2 = ByteArray(32).also { random.nextBytes(it) }
        val prk0 = hkdfExtract("HmacSHA512", r1, r2)
        val secret = hkdfExpand("HmacSHA512", prk0, "ArgoVPN-Derivation".toByteArray(Charsets.UTF_8), 32)
        val prk1 = hkdfExtract("HmacSHA256", salt, secret)
        val key = hkdfExpand("HmacSHA256", prk1, "Argo-AES-Key".toByteArray(Charsets.UTF_8), 32)
        val iv = hkdfExpand("HmacSHA256", prk1, "Argo-AES-IV".toByteArray(Charsets.UTF_8), 12)
        val proto = if (protocol.equals("B", ignoreCase = true)) "B" else "A"
        val t = nowMs + 1000L * clockOffsetSec
        val payload = buildJsonObject {
            put("protocol", proto)
            put("request", "auth")
            put("salt", b64NoPad(salt))
            put("secret", b64NoPad(secret))
            put("t", t)
            put("version", 3)
        }.toString()
        val sealed = sealRequest(payload)
        val aad = hmac("HmacSHA256", MAC_KEY, sealed.toByteArray(Charsets.UTF_8))
        return AuthRequest(header = sealed, key = key, iv = iv, aad = aad)
    }

    fun sessionHeader(
        kind: String,
        session: ArgoSessionInfo,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        val sessionId = sha256Hex(session.uuid + session.token)
        val t = nowMs + 1000L * session.clockOffsetSec
        val payload = buildJsonObject {
            put("request", kind)
            put("sessionId", sessionId)
            put("t", t)
            put("version", 3)
        }.toString()
        return sealRequest(payload)
    }

    fun openAnswer(
        req: AuthRequest,
        body: String,
        clockOffsetSec: Long = 0L,
    ): ArgoSessionInfo {
        val raw = b64Decode(body.trim())
        require(raw.size >= 17) { "short" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(req.key, "AES"),
            GCMParameterSpec(128, req.iv),
        )
        cipher.updateAAD(req.aad)
        val plain = cipher.doFinal(raw).decodeToString()
        val obj = json.parseToJsonElement(plain).jsonObject
        val uuid = (obj["uuid"] as? JsonPrimitive)?.content.orEmpty()
        require(uuid.isNotBlank()) { "no uuid" }
        val headersObj = obj["headers"] as? JsonObject
        val headers = stringMap(headersObj)
        val token = (obj["token"] as? JsonPrimitive)?.content.orEmpty()
        val wsPath = (obj["wsPath"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: "/"
        val grpcServiceName = (obj["grpcServiceName"] as? JsonPrimitive)?.content.orEmpty()
        return ArgoSessionInfo(
            uuid = uuid,
            token = token,
            wsPath = wsPath,
            grpcServiceName = grpcServiceName,
            headers = headers,
            clockOffsetSec = clockOffsetSec,
        )
    }

    fun decodeBridgeBlock(block: String): DecodedBridge {
        val stripped = MARKER_RE.replace(block, "").replace(Regex("\\s+"), "")
        require(stripped.isNotEmpty()) {
            dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Bridge block is empty",
                fa = "بلاک پل خالی است",
                ar = "كتلة الجسر فارغة",
                es = "El bloque de puente está vacío",
                ru = "Блок моста пуст",
                zh = "网桥块为空",
            )
        }
        val outerJson = try {
            inflate(b64Decode(stripped)).decodeToString()
        } catch (e: Exception) {
            throw IllegalArgumentException(
                dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "Not a valid Argo bridge block",
                    fa = "این متن بلاک پل آرگو نیست (باز نشد)",
                    ar = "هذا النص ليس كتلة جسر Argo صالحة",
                    es = "No es un bloque de puente Argo válido",
                    ru = "Это не блок моста Argo",
                    zh = "这不是有效的 Argo 网桥块",
                ),
                e,
            )
        }
        val outer = json.parseToJsonElement(outerJson).jsonObject
        val payloadB64 = (outer["payload"] as? JsonPrimitive)?.content
            ?: throw IllegalArgumentException(
                dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "Bridge block has no valid payload",
                    fa = "بلاک پل محتوای معتبری ندارد",
                    ar = "كتلة الجسر لا تحتوي على بيانات صالحة",
                    es = "El bloque de puente no tiene carga válida",
                    ru = "Блок моста не содержит допустимых данных",
                    zh = "网桥块缺少有效负载",
                ),
            )
        val version = outer["version"]?.jsonPrimitive?.intOrNull ?: -1
        require(version == 1) {
            dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Unsupported bridge block version",
                fa = "نسخهٔ این بلاک پل پشتیبانی نمی‌شود",
                ar = "إصدار كتلة الجسر غير مدعوم",
                es = "Versión del bloque de puente no compatible",
                ru = "Неподдерживаемая версия блока моста",
                zh = "不支持的网桥块版本",
            )
        }
        val sigText = (outer["signature"] as? JsonPrimitive)?.content.orEmpty()
        val sigOk = verifyEcdsa(
            BRIDGE_KEY_SPKI,
            payloadB64.toByteArray(Charsets.UTF_8),
            b64Decode(sigText),
        )
        val inner = try {
            json.parseToJsonElement(b64Decode(payloadB64).decodeToString()).jsonObject
        } catch (e: Exception) {
            throw IllegalArgumentException(
                dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "Could not read bridge block payload",
                    fa = "محتوای بلاک پل خوانده نشد",
                    ar = "تعذّرت قراءة محتوى كتلة الجسر",
                    es = "No se pudo leer el contenido del bloque de puente",
                    ru = "Не удалось прочитать содержимое блока моста",
                    zh = "无法读取网桥块内容",
                ),
                e,
            )
        }
        val hostRaw = (inner["server"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            ?: (inner["hostName"] as? JsonPrimitive)?.content.orEmpty()
        val host = hostRaw.trim().lowercase()
        require(ArgoBuiltInServers.looksLikeHost(host)) {
            dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Invalid server address in bridge block",
                fa = "نشانی سرور داخل بلاک پل معتبر نیست",
                ar = "عنوان الخادم داخل كتلة الجسر غير صالح",
                es = "Dirección de servidor no válida en el bloque de puente",
                ru = "Неверный адрес сервера в блоке моста",
                zh = "网桥块中的服务器地址无效",
            )
        }
        val port = (inner["port"] as? JsonPrimitive)?.content?.toIntOrNull()?.takeIf { it in 1..65535 } ?: 443
        val protoRaw = (inner["protocol"] as? JsonPrimitive)?.content?.trim()?.uppercase().orEmpty()
        val protocol = if (protoRaw == "B") "B" else "A"
        val headers = stringMap(inner["headers"] as? JsonObject)
        return DecodedBridge(
            host = host,
            port = port,
            protocol = protocol,
            sigOk = sigOk,
            headers = headers,
        )
    }

    fun decodeSnowcfg(text: String): DecodedSnowcfg {
        val parts = text.trim().split('.', limit = 6)
        require(parts.size == 6 && parts[0] == "v1") { "not a snowcfg envelope" }
        val kid = parts[1]
        val serialStr = parts[2]
        val issuedStr = parts[3]
        val payloadB64 = parts[4]
        val sigB64Url = parts[5]
        val spki = SNOW_KEYS[kid]
        val sigOk = if (spki != null) {
            verifyEcdsa(
                spki,
                parts.subList(0, 5).joinToString(".").toByteArray(Charsets.UTF_8),
                b64UrlDecode(sigB64Url),
            )
        } else {
            false
        }
        val encoded = b64Decode(payloadB64)
        val inverted = ByteArray(encoded.size) { i -> (encoded[i].toInt().inv() and 0xFF).toByte() }
        val jsonText = inflate(inverted).decodeToString()
        val root = json.parseToJsonElement(jsonText).jsonObject
        val serial = serialStr.toLongOrNull() ?: 0L
        val issuedMs = (issuedStr.toLongOrNull() ?: 0L) * 1000L
        val params = root["parameters"] as? JsonObject ?: buildJsonObject {}
        return DecodedSnowcfg(
            kid = kid,
            serial = serial,
            issuedMs = issuedMs,
            sigOk = sigOk,
            params = params,
        )
    }

    fun publicServersOf(params: JsonObject): List<PublicServerEntry> {
        val keyRe = Regex("^servers?_(ir|global)_", RegexOption.IGNORE_CASE)
        val out = ArrayList<PublicServerEntry>()
        for ((k, v) in params) {
            if (!keyRe.containsMatchIn(k)) continue
            val raw = (v as? JsonPrimitive)?.content ?: continue
            val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: continue
            val host = (obj["server"] as? JsonPrimitive)?.content.orEmpty().trim().lowercase()
            if (!ArgoBuiltInServers.looksLikeHost(host)) continue
            val port = (obj["port"] as? JsonPrimitive)?.content?.toIntOrNull()?.takeIf { it in 1..65535 } ?: 443
            val profile = (obj["profile"] as? JsonPrimitive)?.content.orEmpty().ifBlank {
                if (k.contains("_ir_", ignoreCase = true)) "ir" else "global"
            }
            out += PublicServerEntry(host = host, port = port, profileScope = profile)
        }
        return out
    }

    fun decodeFalconServers(text: String): List<ArgoFalconOrigin> {
        val raw = inflate(b64Decode(text.trim())).decodeToString()
        val arr = json.parseToJsonElement(raw).jsonArray
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val ip = (obj["serverIp"] as? JsonPrimitive)?.content.orEmpty().trim()
            if (ip.isEmpty()) return@mapNotNull null
            val cc = (obj["countryCode"] as? JsonPrimitive)?.content.orEmpty().trim().uppercase().ifBlank { "??" }
            val load = (obj["serverLoad"] as? JsonPrimitive)?.doubleOrNull?.takeIf { !it.isNaN() } ?: 0.0
            ArgoFalconOrigin(ip = ip, cc = cc, load = load)
        }
    }

    private fun stringMap(obj: JsonObject?): Map<String, String> {
        if (obj == null || obj.isEmpty()) return emptyMap()
        return buildMap {
            obj.forEach { (k, v) ->
                (v as? JsonPrimitive)?.content?.let { put(k, it) }
            }
        }
    }
}
