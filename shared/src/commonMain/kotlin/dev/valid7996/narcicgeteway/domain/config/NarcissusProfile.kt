package dev.valid7996.narcicgeteway.domain.config

import kotlinx.serialization.Serializable

/**
 * Built-in or user-created Firefox VPN (Mozilla IP Protection) profile backed by the
 * bundled Narcissus core daemon.
 */
@Serializable
data class NarcissusProfile(
    val countryCode: String = CODE_RECOMMENDED,
    val countryName: String = "",
    val cityName: String = "",
    val serverHost: String = "",
    val serverPort: Int = DEFAULT_SERVER_PORT,
    val transport: String = TRANSPORT_H2,
    val apiRelay: String = "",
    val sharedRelayEnabled: Boolean = true,
) {
    val isFastest: Boolean get() = countryCode.equals(CODE_FASTEST, ignoreCase = true)
    val isRecommended: Boolean get() = countryCode.isBlank() || countryCode.equals(CODE_RECOMMENDED_CODE, ignoreCase = true)

    fun effectiveLocationParam(): String = when {
        isFastest -> CODE_FASTEST
        isRecommended -> CODE_RECOMMENDED
        else -> countryCode.trim().uppercase()
    }

    /** Code passed to `narcissus -app` `POST /api/locations/ping` (`null` for `fastest` so core picks min). */
    fun pingQueryCode(): String? = when {
        isFastest -> null
        isRecommended -> CODE_RECOMMENDED_CODE
        else -> countryCode.trim().uppercase().takeIf { it.isNotEmpty() }
    }

    companion object {
        const val DEFAULT_SERVER_PORT = 2499
        const val TRANSPORT_H2 = "h2"
        const val TRANSPORT_H3 = "h3"
        const val TRANSPORT_H1 = "h1"
        const val CODE_RECOMMENDED = ""
        const val CODE_RECOMMENDED_CODE = "REC"
        const val CODE_FASTEST = "fastest"
    }
}
