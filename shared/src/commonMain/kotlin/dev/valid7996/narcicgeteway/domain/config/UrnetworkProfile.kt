package dev.valid7996.narcicgeteway.domain.config

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Built-in URnetwork profile: one URnetwork account (30 GB a day, free) carried by the
 * bundled URnetwork core daemon (`liburnetwork.so` on Android, `urnetwork[.exe]` on desktop). One profile per chosen exit location; the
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

        /**
         * The `sdk.ConnectLocation` JSON for one country, the same shape MLM writes when a
         * country is picked: the location id, the country type and code, and the name.
         * Empty means the best available location.
         */
        fun locationJsonFor(id: String, code: String, name: String): String = buildJsonObject {
            putJsonObject("connect_location_id") { put("location_id", id) }
            put("location_type", "country")
            put("country_code", code.lowercase())
            put("country_location_id", id)
            put("name", name)
        }.toString()
    }
}

/** One country of URnetwork's `/network/provider-locations`, as the servers list shows it. */
data class UrnetworkLocation(
    val id: String,
    val code: String,
    val name: String,
    val providers: Int = 0,
) {
    /** The `sdk.ConnectLocation` JSON handed to the core with `-location`. */
    val locationJson: String get() = UrnetworkProfile.locationJsonFor(id, code, name)
}
