package dev.valid7996.narcicgeteway.ui.servers

import androidx.compose.runtime.compositionLocalOf

/**
 * Interface between Compose UI and the native Android URnetwork implementation:
 * the instant account, the daily data, the exit locations and the profile the
 * settings page adds for connecting.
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

    fun setLocation(location: UrnetworkLocationUi?)

    /** Adds (or updates) the URnetwork profile for the chosen location and makes it active. */
    suspend fun addProfile(): Boolean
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
