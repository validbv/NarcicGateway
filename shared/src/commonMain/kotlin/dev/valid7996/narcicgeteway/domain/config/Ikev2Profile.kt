@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package dev.valid7996.narcicgeteway.domain.config

import dev.valid7996.narcicgeteway.crypto.ZsxCrypto
import dev.valid7996.narcicgeteway.crypto.ZsxSealRequest
import kotlin.io.encoding.Base64
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Ikev2Profile(

    val server: String = "",

    val remoteId: String = "",

    val localId: String = "",

    val authType: Ikev2Auth = Ikev2Auth.EAP_MSCHAPV2,

    val username: String = "",

    val password: String = "",

    val psk: String = "",

    val caCertPem: String = "",

    val userCertAlias: String = "",

    val ikeProposal: String = "",

    val espProposal: String = "",

    val mtu: Int = 1280,

    val engine: Ikev2Engine = Ikev2Engine.SYSTEM,

    val userCertPem: String = "",

    val userKeyPem: String = "",
) {
    val onSingBox: Boolean get() = engine == Ikev2Engine.SING_BOX

    val effectiveRemoteId: String get() = remoteId.ifBlank { server }

    val effectiveAuth: Ikev2Auth
        get() = if (authType == Ikev2Auth.EAP_TLS) Ikev2Auth.CERTIFICATE else authType

    val isValid: Boolean
        get() = server.isNotBlank() && when (effectiveAuth) {
            Ikev2Auth.EAP_MSCHAPV2 -> username.isNotBlank() && password.isNotBlank()
            Ikev2Auth.CERTIFICATE ->
                if (onSingBox) userCertPem.isNotBlank() && userKeyPem.isNotBlank() else userCertAlias.isNotBlank()
            Ikev2Auth.EAP_TLS -> false
            Ikev2Auth.PSK -> psk.isNotBlank()
        }

    fun plainPassword(): String = openSecret(password)

    fun plainPsk(): String = openSecret(psk)

    fun plainUserKey(): String = openSecret(userKeyPem)

    companion object {
        const val SEALED_PREFIX = "zsx:"

        const val SURFSHARK_ROOT_CA_PEM = """-----BEGIN CERTIFICATE-----
MIIFTTCCAzWgAwIBAgIJAMs9S3fqwv+mMA0GCSqGSIb3DQEBCwUAMD0xCzAJBgNV
BAYTAlZHMRIwEAYDVQQKDAlTdXJmc2hhcmsxGjAYBgNVBAMMEVN1cmZzaGFyayBS
b290IENBMB4XDTE4MDMxNDA4NTkyM1oXDTI4MDMxMTA4NTkyM1owPTELMAkGA1UE
BhMCVkcxEjAQBgNVBAoMCVN1cmZzaGFyazEaMBgGA1UEAwwRU3VyZnNoYXJrIFJv
b3QgQ0EwggIiMA0GCSqGSIb3DQEBAQUAA4ICDwAwggIKAoICAQDEGMNj0aisM63o
SkmVJyZPaYX7aPsZtzsxo6m6p5Wta3MGASoryRsBuRaH6VVa0fwbI1nw5ubyxkua
Na4v3zHVwuSq6F1p8S811+1YP1av+jqDcMyojH0ujZSHIcb/i5LtaHNXBQ3qN48C
c7sqBnTIIFpmb5HthQ/4pW+a82b1guM5dZHsh7q+LKQDIGmvtMtO1+NEnmj81BAp
FayiaD1ggvwDI4x7o/Y3ksfWSCHnqXGyqzSFLh8QuQrTmWUm84YHGFxoI1/8AKdI
yVoB6BjcaMKtKs/pbctk6vkzmYf0XmGovDKPQF6MwUekchLjB5gSBNnptSQ9kNgn
TLqi0OpSwI6ixX52Ksva6UM8P01ZIhWZ6ua/T/tArgODy5JZMW+pQ1A6L0b7egIe
ghpwKnPRG+5CzgO0J5UE6gv000mqbmC3CbiS8xi2xuNgruAyY2hUOoV9/BuBev8t
tE5ZCsJH3YlG6NtbZ9hPc61GiBSx8NJnX5QHyCnfic/X87eST/amZsZCAOJ5v4EP
SaKrItt+HrEFWZQIq4fJmHJNNbYvWzCE08AL+5/6Z+lxb/Bm3dapx2zdit3x2e+m
iGHekuiE8lQWD0rXD4+T+nDRi3X+kyt8Ex/8qRiUfrisrSHFzVMRungIMGdO9O/z
CINFrb7wahm4PqU2f12Z9TRCOTXciQIDAQABo1AwTjAdBgNVHQ4EFgQUYRpbQwyD
ahLMN3F2ony3+UqOYOgwHwYDVR0jBBgwFoAUYRpbQwyDahLMN3F2ony3+UqOYOgw
DAYDVR0TBAUwAwEB/zANBgkqhkiG9w0BAQsFAAOCAgEAn9zV7F/XVnFNZhHFrt0Z
S1Yqz+qM9CojLmiyblMFh0p7t+Hh+VKVgMwrz0LwDH4UsOosXA28eJPmech6/bjf
ymkoXISy/NUSTFpUChGO9RabGGxJsT4dugOw9MPaIVZffny4qYOc/rXDXDSfF2b+
303lLPI43y9qoe0oyZ1vtk/UKG75FkWfFUogGNbpOkuz+et5Y0aIEiyg0yh6/l5Q
5h8+yom0HZnREHhqieGbkaGKLkyu7zQ4D4tRK/mBhd8nv+09GtPEG+D5LPbabFVx
KjBMP4Vp24WuSUOqcGSsURHevawPVBfgmsxf1UCjelaIwngdh6WfNCRXa5QQPQTK
ubQvkvXONCDdhmdXQccnRX1nJWhPYi0onffvjsWUfztRypsKzX4dvM9k7xnIcGSG
EnCC4RCgt1UiZIj7frcCMssbA6vJ9naM0s7JF7N3VKeHJtqe1OCRHMYnWUZt9vrq
X6IoIHlZCoLlv39wFW9QNxelcAOCVbD+19MZ0ZXt7LitjIqe7yF5WxDQN4xru087
FzQ4Hfj7eH1SNLLyKZkA1eecjmRoi/OoqAt7afSnwtQLtMUc2bQDg6rHt5C0e4dC
LqP/9PGZTSJiwmtRHJ/N5qYWIh9ju83APvLm/AGBTR2pXmj9G3KdVOkpIC7L35dI
623cSEC3Q3UZutsEm/UplsM=
-----END CERTIFICATE-----"""

        fun sealPassword(plain: String): String = sealSecret(plain)

        fun sealPsk(plain: String): String = sealSecret(plain)

        fun sealUserKey(plain: String): String = sealSecret(plain)

        private fun sealSecret(plain: String): String {
            if (plain.isBlank()) return ""
            if (plain.startsWith(SEALED_PREFIX)) return plain
            return runCatching {
                val sealed = ZsxCrypto.seal(
                    ZsxSealRequest(
                        configPayload = plain,
                        nameEn = "", nameFa = "", note = "", expiresAt = null, password = null,
                    ),
                )
                SEALED_PREFIX + Base64.encode(sealed)
            }.getOrDefault(plain)
        }

        private fun openSecret(stored: String): String {
            if (!stored.startsWith(SEALED_PREFIX)) return stored
            val b64 = stored.removePrefix(SEALED_PREFIX)
            return runCatching { ZsxCrypto.open(Base64.decode(b64), password = null) }.getOrDefault("")
        }

        fun fromLink(link: String): Pair<String, Ikev2Profile>? {
            val trimmed = link.trim().trim('\uFEFF').trim()
            if (!trimmed.startsWith("ikev2://", ignoreCase = true)) return null
            return runCatching {
                val withoutScheme = trimmed.substring(8)
                val fragment = if (withoutScheme.contains('#')) withoutScheme.substringAfter('#') else ""
                val name = if (fragment.isNotEmpty()) runCatching { ConfigParser.percentDecode(fragment) }.getOrDefault(fragment) else ""
                val mainPart = withoutScheme.substringBefore('#')
                val userInfo = if (mainPart.contains('@')) mainPart.substringBefore('@') else ""
                val hostAndQuery = if (mainPart.contains('@')) mainPart.substringAfter('@') else mainPart
                val hostPort = hostAndQuery.substringBefore('?')
                val query = if (hostAndQuery.contains('?')) hostAndQuery.substringAfter('?') else ""

                val username = if (userInfo.contains(':')) {
                    runCatching { ConfigParser.percentDecode(userInfo.substringBefore(':')) }.getOrDefault(userInfo.substringBefore(':'))
                } else {
                    userInfo
                }
                val password = if (userInfo.contains(':')) {
                    runCatching { ConfigParser.percentDecode(userInfo.substringAfter(':')) }.getOrDefault(userInfo.substringAfter(':'))
                } else {
                    ""
                }

                val server = if (hostPort.startsWith("[")) hostPort.substringBefore(']') + "]" else hostPort.substringBefore(':')
                val queryParams = query.split('&').filter { it.contains('=') }.associate {
                    it.substringBefore('=').lowercase() to runCatching { ConfigParser.percentDecode(it.substringAfter('=')) }.getOrDefault(it.substringAfter('='))
                }
                val remoteId = queryParams["remoteid"] ?: server
                val localId = queryParams["localid"] ?: ""
                val mtu = queryParams["mtu"]?.toIntOrNull() ?: 1280
                val caCertPem = queryParams["ca"]
                    ?: queryParams["cacert"]
                    ?: if (remoteId.contains("surfshark", ignoreCase = true) || server.contains("surfshark", ignoreCase = true)) {
                        SURFSHARK_ROOT_CA_PEM
                    } else {
                        ""
                    }

                name to Ikev2Profile(
                    server = server,
                    remoteId = remoteId,
                    localId = localId,
                    authType = Ikev2Auth.EAP_MSCHAPV2,
                    username = username,
                    password = password,
                    caCertPem = caCertPem,
                    mtu = mtu,
                )
            }.getOrNull()
        }
    }
}

@Serializable
enum class Ikev2Engine {
    @SerialName("system")
    SYSTEM,

    @SerialName("sing_box")
    SING_BOX,
}

@Serializable
enum class Ikev2Auth {
    @SerialName("eap_mschapv2")
    EAP_MSCHAPV2,

    @SerialName("certificate")
    CERTIFICATE,

    @SerialName("eap_tls")
    EAP_TLS,

    @SerialName("psk")
    PSK,
}
