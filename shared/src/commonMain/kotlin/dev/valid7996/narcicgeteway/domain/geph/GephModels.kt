package dev.valid7996.narcicgeteway.domain.geph

import androidx.compose.runtime.compositionLocalOf
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import kotlinx.serialization.Serializable

@Serializable
enum class GephLevel { FREE, PLUS }

@Serializable
data class GephAccountInfo(
    val userId: Long = 0L,
    val plusExpiresUnix: Long? = null,
    val recurring: Boolean = false,
    val bwUsedMb: Int? = null,
    val bwLimitMb: Int? = null,
    val isLegacy: Boolean = false,
) {
    fun level(nowUnix: Long = dev.valid7996.narcicgeteway.platform.currentTimeMillis() / 1000L): GephLevel =
        if ((plusExpiresUnix ?: 0L) > nowUnix) GephLevel.PLUS else GephLevel.FREE

    fun usageSummaryText(): String? {
        val limit = bwLimitMb ?: return null
        val used = (bwUsedMb ?: 0).coerceAtLeast(0)
        return if (limit > 0) {
            trRuntime(
                "$used of $limit MB",
                "$used از $limit مگابایت",
                "$used من $limit ميجابايت",
                "$used de $limit MB",
                "$used из $limit МБ",
                "$used / $limit MB",
            )
        } else {
            null
        }
    }
}

@Serializable
data class GephExit(
    val key: String,
    val country: String,
    val city: String,
    val load: Double = 0.0,
    val category: String = "core",
    val levels: Set<String> = emptySet(),
) {
    val streaming: Boolean get() = category.equals("streaming", ignoreCase = true)

    fun allows(level: GephLevel): Boolean =
        levels.isEmpty() || if (level == GephLevel.FREE) "Free" in levels else "Plus" in levels
}

data class GephCountryGroup(
    val code: String,
    val exits: List<GephExit>,
) {
    val cities: List<String> get() = exits.map { it.city }.filter { it.isNotBlank() }.distinct()
    val lightestLoad: Double get() = exits.minOfOrNull { it.load } ?: 1.0
    val allowFree: Boolean get() = exits.any { it.allows(GephLevel.FREE) }
}

@Serializable
data class GephExitPing(
    val ok: Boolean,
    val ms: Long? = null,
    val atMs: Long = 0L,
)

sealed class GephSecretStatus {
    data class Current(val userId: Long) : GephSecretStatus()
    data object Retired : GephSecretStatus()
    data object Invalid : GephSecretStatus()
}

interface GephActions {
    fun isBinaryAvailable(): Boolean

    suspend fun registerFreeAccount(onProgress: (Int) -> Unit = {}): Result<GephAccountInfo?>

    suspend fun signInWithSecret(secretInput: String): Result<GephAccountInfo?>

    suspend fun signInLegacy(username: String, password: String): Result<GephAccountInfo?>

    suspend fun refreshAccountInfo(): Result<GephAccountInfo?>

    suspend fun logoutAccount(): Result<Unit>

    fun currentSecret(): String?

    suspend fun syncExits(): Result<Int>

    suspend fun pingCountry(countryCode: String): Result<Int>

    suspend fun pingAllCountries(onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): Result<Map<String, Int>>
}

val LocalGephActions = compositionLocalOf<GephActions?> { null }
