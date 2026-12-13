package dev.valid7996.narcicgeteway.ui

import android.content.Context
import dev.valid7996.narcicgeteway.NrgSecureApp
import dev.valid7996.narcicgeteway.core.CoreProbe
import dev.valid7996.narcicgeteway.core.UrnetworkSupport
import dev.valid7996.narcicgeteway.core.UrnetworkUsage
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.net.NetworkInfoRepository
import dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers
import dev.valid7996.narcicgeteway.domain.config.UrnetworkLocation
import dev.valid7996.narcicgeteway.domain.config.UrnetworkProfile
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkActions
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkLocationUi
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkUsageUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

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
        if (!UrnetworkSupport.hasAccount(context)) return@withContext null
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
        val (list, live) = fetchLocationsWithSource(context)
        // Keep the ready-made servers on the servers page in step with the live
        // answer: Best on top, one server per country.
        if (live && list.isNotEmpty()) {
            runCatching { repo(context).syncUrnetworkServers(list) }
        }
        list.map { it.toUi() }
    }

    override suspend fun syncServers(): Int = withContext(Dispatchers.IO) {
        val (list, live) = fetchLocationsWithSource(context)
        if (list.isEmpty()) return@withContext 0
        if (live) {
            runCatching { repo(context).syncUrnetworkServers(list) }
        } else {
            runCatching { repo(context).ensureBuiltInUrnetworkServers() }
        }
        list.size
    }

    override fun blockerEnabled(): Boolean = UrnetworkSupport.blocker(context)

    override fun setBlocker(on: Boolean) = UrnetworkSupport.setBlocker(context, on)

    override fun selectedLocation(): UrnetworkLocationUi? {
        // The active URnetwork server is the truth: the settings picker and the
        // servers page stay on the same country even when the server was picked
        // on the servers page itself.
        runCatching {
            val settings = repo(context).activeProfile()?.urNetworkSettings()
            if (settings != null) {
                if (settings.isBest) return null
                val id = locationIdFrom(settings.locationJson)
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
        val id = locationIdFrom(json)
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
            val repository = repo(context)
            if (repository.profile(id) != null) repository.setActive(id)
        }
    }

    companion object {
        private const val PREF_NAME = "urnetwork"
        private const val KEY_LOCATIONS = "locations"
        private const val KEY_LOCATIONS_AT = "locations_at"

        private fun prefs(context: Context) =
            context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

        private fun repo(context: Context) =
            (context.applicationContext as NrgSecureApp).container.configRepository

        private fun UrnetworkLocation.toUi() =
            UrnetworkLocationUi(id = id, code = code, name = name, providers = providers)

        private fun locationIdFrom(locationJson: String): String = runCatching {
            JSONObject(locationJson).optJSONObject("connect_location_id")?.optString("location_id")
        }.getOrNull().orEmpty()

        /**
         * Fetches active URnetwork provider locations via the authenticated core CLI first
         * (so circumvention extenders work if needed), falling back to the public
         * `/network/provider-locations` endpoint, cached JSON, and [UrnetworkBuiltInServers.CURATED].
         */
        suspend fun fetchLocations(context: Context): List<UrnetworkLocation> =
            withContext(Dispatchers.IO) { fetchLocationsWithSource(context).first }

        private fun fetchLocationsWithSource(context: Context): Pair<List<UrnetworkLocation>, Boolean> {
            if (UrnetworkSupport.hasAccount(context)) {
                when (val r = UrnetworkSupport.api(context, "locations")) {
                    is UrnetworkSupport.ApiResult.Ok -> {
                        val raw = r.json.toString()
                        val parsed = UrnetworkBuiltInServers.parseLocationsJson(raw)
                        if (parsed.isNotEmpty()) {
                            saveCachedLocations(context, raw)
                            return parsed to true
                        }
                    }
                    else -> Unit
                }
            }

            val publicRaw = fetchPublicLocationsJson()
            if (publicRaw != null) {
                val parsed = UrnetworkBuiltInServers.parseLocationsJson(publicRaw)
                if (parsed.isNotEmpty()) {
                    saveCachedLocations(context, publicRaw)
                    return parsed to true
                }
            }

            val cached = prefs(context).getString(KEY_LOCATIONS, null)
                ?.let { UrnetworkBuiltInServers.parseLocationsJson(it) }
                .orEmpty()
            if (cached.isNotEmpty()) return cached to false

            return UrnetworkBuiltInServers.CURATED to false
        }

        private fun saveCachedLocations(context: Context, raw: String) {
            prefs(context).edit()
                .putString(KEY_LOCATIONS, raw)
                .putLong(KEY_LOCATIONS_AT, System.currentTimeMillis())
                .apply()
        }

        private fun fetchPublicLocationsJson(): String? = runCatching {
            val conn = (URL(UrnetworkBuiltInServers.REMOTE_LOCATIONS_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (conn.responseCode in 200..299) {
                    conn.inputStream.bufferedReader().use { it.readText() }
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()

        /** Measures URnetwork reachability and marks countries that currently have live providers. */
        suspend fun probeProfiles(context: Context, profiles: List<VpnProfile>): Map<String, Long> =
            withContext(Dispatchers.IO) {
                UrnetworkRuntime.setCoreAvailable(UrnetworkSupport.isBinaryAvailable(context))
                UrnetworkRuntime.setHasAccount(UrnetworkSupport.hasAccount(context))

                val (locations, live) = fetchLocationsWithSource(context)
                if (live && locations.isNotEmpty()) {
                    runCatching { repo(context).syncUrnetworkServers(locations) }
                }
                val liveIds = locations.map { it.id }.toSet()

                val activeId = runCatching { repo(context).activeProfile()?.id }.getOrNull()
                val vpnUp = VpnManager.activeKind.value == VpnManager.KIND_URNW && VpnManager.deviceVpnActive()
                val activeMs = if (vpnUp) {
                    runCatching { CoreProbe.measureDelay(NetworkInfoRepository.DELAY_TEST_URL) }.getOrDefault(-1L)
                } else {
                    -1L
                }
                val controlMs = measureTlsHandshakeMs("api.bringyour.com", 443, 3_000)

                profiles.associate { profile ->
                    val settings = profile.urNetworkSettings()
                    if (settings == null) {
                        profile.id to -1L
                    } else if (vpnUp && profile.id == activeId && activeMs > 0L) {
                        profile.id to activeMs
                    } else if (settings.isBest) {
                        profile.id to controlMs
                    } else {
                        val id = locationIdFrom(settings.locationJson)
                        val available = id.isNotBlank() && id in liveIds
                        profile.id to if (available) controlMs else -1L
                    }
                }
            }

        private fun measureTlsHandshakeMs(host: String, port: Int, timeoutMs: Int): Long = runCatching {
            val start = System.nanoTime()
            Socket().use { raw ->
                raw.tcpNoDelay = true
                raw.connect(InetSocketAddress(host, port), timeoutMs)
                raw.soTimeout = timeoutMs
                val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                    .createSocket(raw, host, port, true) as SSLSocket
                ssl.soTimeout = timeoutMs
                ssl.use { it.startHandshake() }
            }
            ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
        }.getOrDefault(-1L)
    }
}
