package dev.valid7996.narcicgeteway.ui.servers

import androidx.compose.runtime.compositionLocalOf

/**
 * Interface between Compose UI and the native Android URnetwork implementation:
 * the instant account, the daily data, the exit locations and the ready-made
 * servers the settings page syncs into the servers list.
 */
interface UrnetworkActions {

    fun isCoreAvailable(): Boolean

    fun hasAccount(): Boolean

    fun accountName(): String?

    /** The recovery phrase, when this phone stored it. */
    fun seedPhrase(): String?

    /** Makes the instant account (the user accepted URnetwork's terms on the page). Null on success, else the reason. */
    suspend fun createAccount(): String?

    /** Signs in with a recovery phrase. Null on success, else the reason. */
    suspend fun restoreAccount(phrase: String): String?

    /** The daily data of the account, or null when it could not be read. */
    suspend fun usage(): UrnetworkUsageUi?

    /** The countries URnetwork has providers in right now, most providers first. */
    suspend fun locations(): List<UrnetworkLocationUi>

    fun blockerEnabled(): Boolean

    fun setBlocker(on: Boolean)

    fun selectedLocation(): UrnetworkLocationUi?

    /**
     * Sets the chosen exit location — and makes that country's server the active one
     * (Best when null), so the settings picker and the servers page stay on the same
     * server.
     */
    fun setLocation(location: UrnetworkLocationUi?)

    /**
     * Fetches the countries fresh and syncs the ready-made server list (Best + one
     * server per country) into the servers page. Returns how many country servers
     * are listed now, or 0 when the list could not be fetched and nothing is listed.
     */
    suspend fun syncServers(): Int
}

data class UrnetworkUsageUi(
    val total: Long,
    val remaining: Long,
    val used: Long,
    val pro: Boolean,
    val resetAt: Long?,
    val refreshAt: Long?,
) {
    val fraction: Float get() = if (total <= 0L) 0f else (used.toFloat() / total.toFloat()).coerceIn(0f, 1f)
}

data class UrnetworkLocationUi(
    val id: String,
    val code: String,
    val name: String,
    val providers: Int,
)

val LocalUrnetworkActions = compositionLocalOf<UrnetworkActions?> { null }
