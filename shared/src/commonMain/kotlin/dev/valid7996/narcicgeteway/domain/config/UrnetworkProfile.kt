package dev.valid7996.narcicgeteway.domain.config

import kotlinx.serialization.Serializable

/**
 * Built-in URnetwork profile: one URnetwork account (30 GB a day, free) carried by the
 * bundled `liburnetwork.so` core daemon. One profile per chosen exit location; the
 * account itself lives in the app, not in the profile.
 */
@Serializable
data class UrnetworkProfile(
    val countryCode: String = CODE_BEST,
    val countryName: String = "",
    val locationJson: String = "",
    val blockerEnabled: Boolean = false,
) {
    val isBest: Boolean get() = countryCode.isBlank() || countryCode.equals(CODE_BEST, ignoreCase = true)

    /** The `sdk.ConnectLocation` JSON handed to the core with `-location`; empty means best available. */
    fun effectiveLocationJson(): String = locationJson.trim().takeIf { it.isNotBlank() }.orEmpty()

    companion object {
        const val CODE_BEST = ""
    }
}
