package dev.valid7996.narcicgeteway.domain.config

import kotlinx.serialization.Serializable

/**
 * Built-in Geph5 exit selection profile backed by `geph5-client v0.5.5`.
 * An empty [countryCode] selects the automatic mode (fastest recently measured allowed
 * country, falling back to Geph's own `auto`).
 */
@Serializable
data class GephProfile(
    val countryCode: String = CODE_AUTO,
    val countryName: String = "",
    val cityName: String = "",
    val allowDirect: Boolean = true,
) {
    val isAuto: Boolean get() = countryCode.isBlank()

    fun normalizedCountry(): String = countryCode.trim().uppercase()

    companion object {
        const val CODE_AUTO = ""
    }
}
