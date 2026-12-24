package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers
import dev.valid7996.narcicgeteway.domain.config.UrnetworkLocation
import dev.valid7996.narcicgeteway.domain.config.UrnetworkProfile
import dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkActions
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkLocationUi
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkUsageUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * The URnetwork answers of the desktop: the instant account, the daily data,
 * the exit locations and the ready-made servers — the desktop twin of
 * Android's UrnetworkActionsAndroid, over [UrnetworkDriver].
 */
class DesktopUrnetworkActions(
    private val driver: UrnetworkDriver,
    private val configRepository: ConfigRepository,
) : UrnetworkActions {

    override fun isCoreAvailable(): Boolean = driver.isAvailable()

    override fun hasAccount(): Boolean = driver.hasAccount()

    override fun accountName(): String? = driver.accountName()

    override fun seedPhrase(): String? = driver.seedPhrase()

    override suspend fun createAccount(): String? = withContext(Dispatchers.IO) {
        driver.createAccount()
    }

    override suspend fun restoreAccount(phrase: String): String? = withContext(Dispatchers.IO) {
        driver.restoreAccount(phrase)
    }

    override suspend fun usage(): UrnetworkUsageUi? = withContext(Dispatchers.IO) {
        if (!driver.hasAccount()) return@withContext null
        when (val r = driver.api("balance")) {
            is UrnetworkDriver.ApiResult.Ok -> parseUsage(r.json, System.currentTimeMillis())
            else -> null
        }
    }

    override suspend fun locations(): List<UrnetworkLocationUi> = withContext(Dispatchers.IO) {
        val (list, live) = fetchLocationsWithSource()
        if (live && list.isNotEmpty()) {
            runCatching { configRepository.syncUrnetworkServers(list) }
        }
        list.map { it.toUi() }
    }

    override suspend fun syncServers(): Int = withContext(Dispatchers.IO) {
        val (list, live) = fetchLocationsWithSource()
        if (list.isEmpty()) return@withContext 0
        if (live) {
            runCatching { configRepository.syncUrnetworkServers(list) }
        } else {
            runCatching { configRepository.ensureBuiltInUrnetworkServers() }
        }
        list.size
    }

    override fun blockerEnabled(): Boolean = driver.blockerEnabled()

    override fun setBlocker(on: Boolean) = driver.setBlocker(on)

    override fun selectedLocation(): UrnetworkLocationUi? {
        // The active URnetwork server is the truth: the settings picker and the
        // servers page stay on the same country even when the server was picked
        // on the servers page itself.
        runCatching {
            val settings = configRepository.activeProfile()?.urNetworkSettings()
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
        val json = driver.savedLocationJson().ifBlank { return null }
        val name = driver.savedLocationName()
        val code = driver.savedLocationCode()
        val id = locationIdFrom(json)
        if (id.isBlank() || code.isNullOrBlank()) return null
        return UrnetworkLocationUi(id = id, code = code, name = name ?: code.uppercase(), providers = 0)
    }

    override fun setLocation(location: UrnetworkLocationUi?) {
        if (location == null) {
            driver.clearLocation()
        } else {
            val json = UrnetworkProfile.locationJsonFor(location.id, location.code, location.name)
            driver.saveLocation(json, location.name, location.code)
        }
        // ... and make that country's server the active one, when it is listed.
        val id = if (location == null) UrnetworkBuiltInServers.BEST_PROFILE_ID
        else UrnetworkBuiltInServers.profileIdFor(location.id)
        runCatching {
            if (configRepository.profile(id) != null) configRepository.setActive(id)
        }
    }

    /**
     * Live provider locations for the ping batch: same sources as [locations],
     * without touching the server list unless the answer is live.
     */
    suspend fun fetchLocations(): List<UrnetworkLocation> = withContext(Dispatchers.IO) {
        UrnetworkRuntime.setCoreAvailable(driver.isAvailable())
        UrnetworkRuntime.setHasAccount(driver.hasAccount())
        val (list, live) = fetchLocationsWithSource()
        if (live && list.isNotEmpty()) {
            runCatching { configRepository.syncUrnetworkServers(list) }
        }
        list
    }

    private fun fetchLocationsWithSource(): Pair<List<UrnetworkLocation>, Boolean> {
        if (driver.hasAccount()) {
            when (val r = driver.api("locations")) {
                is UrnetworkDriver.ApiResult.Ok -> {
                    val raw = r.json.toString()
                    val parsed = UrnetworkBuiltInServers.parseLocationsJson(raw)
                    if (parsed.isNotEmpty()) {
                        saveCachedLocations(raw)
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
                saveCachedLocations(publicRaw)
                return parsed to true
            }
        }

        val cached = runCatching { cacheFile().readText() }.getOrNull()
            ?.let { UrnetworkBuiltInServers.parseLocationsJson(it) }
            .orEmpty()
        if (cached.isNotEmpty()) return cached to false

        return UrnetworkBuiltInServers.CURATED to false
    }

    private fun cacheFile(): File = File(driver.dataDir, "locations-cache.json")

    private fun saveCachedLocations(raw: String) {
        runCatching { cacheFile().writeText(raw) }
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

    private fun UrnetworkLocation.toUi() =
        UrnetworkLocationUi(id = id, code = code, name = name, providers = providers)

    companion object {
        internal fun locationIdFrom(locationJson: String): String = runCatching {
            val root = kotlinx.serialization.json.Json.parseToJsonElement(locationJson).jsonObject
            (root["connect_location_id"] as? JsonObject)
                ?.get("location_id")?.jsonPrimitive?.contentOrNull
        }.getOrNull().orEmpty()

        /**
         * The account's data as `/subscription/balance` answers it — the same
         * reading as Android's UrnetworkUsage: total is what the balances
         * started with, used is total − remaining − pending, reset is the
         * soonest end among the live free balances, refresh is the next
         * 00:00 UTC on the free plan (the monthly end on Pro).
         */
        internal fun parseUsage(json: JsonObject, now: Long): UrnetworkUsageUi {
            val total = json.long("start_balance_byte_count")
            val remaining = json.long("balance_byte_count")
            val pending = json.long("open_transfer_byte_count")
            val pro = json["current_subscription"].isPresentNonNull()
            // The SDK binds lists as {"values": [...]} for gomobile; plain arrays are read too.
            val raw = json["active_transfer_balances"]
            val list: JsonArray? = when (raw) {
                is JsonArray -> raw
                is JsonObject -> (raw["values"] as? JsonArray) ?: (raw["list"] as? JsonArray)
                else -> null
            }
            data class Balance(val end: Long?, val paid: Boolean)
            val balances = list.orEmpty().mapNotNull { el ->
                val b = el as? JsonObject ?: return@mapNotNull null
                Balance(
                    end = parseServerTime(b.string("end_time")),
                    paid = b["paid"]?.jsonPrimitive?.booleanOrNull ?: false,
                )
            }
            val live = balances.filter { (it.end ?: Long.MAX_VALUE) > now }
            val free = live.filter { !it.paid }
            val resetAt = (free.ifEmpty { live }).mapNotNull { it.end }.minOrNull()
            val refreshAt = if (pro) resetAt else nextFreeRefresh(now)
            return UrnetworkUsageUi(
                total = total,
                remaining = remaining,
                used = (total - remaining - pending).coerceAtLeast(0L),
                pro = pro,
                resetAt = resetAt,
                refreshAt = refreshAt,
            )
        }

        private const val DAY = 86_400_000L

        /** The first 00:00 UTC after [now], when the server grants the free daily data. */
        internal fun nextFreeRefresh(now: Long): Long = Math.floorDiv(now, DAY) * DAY + DAY

        private val TIME = Regex("""^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2}):(\d{2})(\.\d+)?\s*(Z|UTC|[+-]\d{2}:?\d{2})?""")

        /** A server time, RFC 3339 or Go's default form, to epoch milliseconds; null when unreadable. */
        internal fun parseServerTime(text: String?): Long? {
            val m = TIME.find(text?.trim().orEmpty()) ?: return null
            val g = m.groupValues
            return runCatching {
                val base = java.time.LocalDateTime.of(
                    g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].toInt(),
                )
                val zone = g[8].let { z ->
                    if (z.isEmpty() || z == "Z" || z == "UTC") java.time.ZoneOffset.UTC
                    else java.time.ZoneOffset.of(if (z.contains(':')) z else z.substring(0, 3) + ":" + z.substring(3))
                }
                val nanos = g[7].removePrefix(".").padEnd(9, '0').take(9).ifEmpty { "0" }.toLong()
                base.toInstant(zone).toEpochMilli() + nanos / 1_000_000
            }.getOrNull()
        }

        private fun JsonObject.long(name: String): Long =
            this[name]?.jsonPrimitive?.longOrNull ?: 0L

        private fun JsonObject.string(name: String): String? =
            this[name]?.jsonPrimitive?.contentOrNull

        private fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray(emptyList())
    }
}
