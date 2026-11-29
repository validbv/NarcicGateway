package dev.valid7996.narcicgeteway.ui

import android.content.Context
import dev.valid7996.narcicgeteway.NrgSecureApp
import dev.valid7996.narcicgeteway.core.UrnetworkSupport
import dev.valid7996.narcicgeteway.core.UrnetworkUsage
import dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers
import dev.valid7996.narcicgeteway.domain.config.UrnetworkLocation
import dev.valid7996.narcicgeteway.domain.config.UrnetworkProfile
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkActions
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkLocationUi
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkUsageUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The URnetwork answers of Android: the instant account, the daily data, the exit locations. */
class UrnetworkActionsAndroid(private val context: Context) : UrnetworkActions {

    override fun isCoreAvailable(): Boolean = UrnetworkSupport.isBinaryAvailable(context)

    override fun hasAccount(): Boolean = UrnetworkSupport.hasAccount(context)

    override fun accountName(): String? = UrnetworkSupport.accountName(context)

    override fun seedPhrase(): String? = UrnetworkSupport.seedPhrase(context)

    override suspend fun createAccount(): String? = withContext(Dispatchers.IO) {
        UrnetworkSupport.createAccount(context)
    }

    override suspend fun restoreAccount(phrase: String): String? = withContext(Dispatchers.IO) {
        UrnetworkSupport.restoreAccount(context, phrase)
    }

    override suspend fun usage(): UrnetworkUsageUi? = withContext(Dispatchers.IO) {
        when (val r = UrnetworkSupport.api(context, "balance")) {
            is UrnetworkSupport.ApiResult.Ok -> {
                val usage = UrnetworkUsage.parse(r.json, System.currentTimeMillis())
                UrnetworkUsageUi(
                    total = usage.total,
                    remaining = usage.remaining,
                    used = usage.used,
                    pro = usage.pro,
                    resetAt = usage.resetAt,
                    refreshAt = usage.refreshAt(),
                )
            }
            else -> null
        }
    }

    override suspend fun locations(): List<UrnetworkLocationUi> = withContext(Dispatchers.IO) {
        when (val r = UrnetworkSupport.api(context, "locations")) {
            is UrnetworkSupport.ApiResult.Ok -> {
                prefs().edit()
                    .putString("locations", r.json.toString())
                    .putLong("locations_at", System.currentTimeMillis()).apply()
                val list = parseLocations(r.json)
                // Keep the ready-made servers on the servers page in step with the live
                // answer: Best on top, one server per country.
                if (list.isNotEmpty()) {
                    runCatching { repo().syncUrnetworkServers(list.map { it.toShared() }) }
                }
                list
            }
            else -> cachedLocations()
        }
    }

    override suspend fun syncServers(): Int = locations().size

    override fun blockerEnabled(): Boolean = UrnetworkSupport.blocker(context)

    override fun setBlocker(on: Boolean) = UrnetworkSupport.setBlocker(context, on)

    override fun selectedLocation(): UrnetworkLocationUi? {
        // The active URnetwork server is the truth: the settings picker and the
        // servers page stay on the same country even when the server was picked
        // on the servers page itself.
        runCatching {
            val settings = repo().activeProfile()?.urNetworkSettings()
            if (settings != null) {
                if (settings.isBest) return null
                val id = runCatching {
                    JSONObject(settings.locationJson).optJSONObject("connect_location_id")
                        ?.optString("location_id")
                }.getOrNull().orEmpty()
                if (id.isNotBlank() && settings.countryCode.isNotBlank()) {
                    return UrnetworkLocationUi(
                        id = id,
                        code = settings.countryCode.lowercase(),
                        name = settings.countryName.ifBlank { settings.countryCode.uppercase() },
                        providers = 0,
                    )
                }
            }
        }
        val json = UrnetworkSupport.locationJson(context).ifBlank { return null }
        val name = UrnetworkSupport.locationName(context)
        val code = UrnetworkSupport.locationCode(context)
        val id = runCatching {
            JSONObject(json).optJSONObject("connect_location_id")?.optString("location_id")
        }.getOrNull().orEmpty()
        if (id.isBlank() || code.isNullOrBlank()) return null
        return UrnetworkLocationUi(id = id, code = code, name = name ?: code.uppercase(), providers = 0)
    }

    override fun setLocation(location: UrnetworkLocationUi?) {
        if (location == null) {
            UrnetworkSupport.setBestLocation(context)
        } else {
            val json = UrnetworkProfile.locationJsonFor(location.id, location.code, location.name)
            UrnetworkSupport.setLocation(context, json, location.name, location.code)
        }
        // ... and make that country's server the active one, when it is listed.
        val id = if (location == null) UrnetworkBuiltInServers.BEST_PROFILE_ID
        else UrnetworkBuiltInServers.profileIdFor(location.id)
        runCatching {
            val repository = repo()
            if (repository.profile(id) != null) repository.setActive(id)
        }
    }

    private fun prefs() = context.applicationContext.getSharedPreferences("urnetwork", Context.MODE_PRIVATE)

    private fun repo() = (context.applicationContext as NrgSecureApp).container.configRepository

    private fun UrnetworkLocationUi.toShared() =
        UrnetworkLocation(id = id, code = code, name = name, providers = providers)

    private fun cachedLocations(): List<UrnetworkLocationUi> =
        prefs().getString("locations", null)
            ?.let { runCatching { parseLocations(JSONObject(it)) }.getOrNull() }
            .orEmpty()

    /** The countries of `/network/provider-locations`, most providers first. */
    private fun parseLocations(json: JSONObject): List<UrnetworkLocationUi> {
        val arr = json.optJSONArray("locations") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            if (o.optString("location_type") != "country") return@mapNotNull null
            val id = o.optString("location_id").ifBlank { return@mapNotNull null }
            val code = o.optString("country_code").ifBlank { return@mapNotNull null }
            UrnetworkLocationUi(
                id = id,
                code = code.lowercase(),
                name = o.optString("name").ifBlank { code.uppercase() },
                providers = o.optInt("provider_count"),
            )
        }.filter { it.providers > 0 }.sortedByDescending { it.providers }
    }
}
