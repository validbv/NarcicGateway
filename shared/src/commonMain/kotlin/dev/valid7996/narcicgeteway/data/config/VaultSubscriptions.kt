package dev.valid7996.narcicgeteway.data.config

import kotlin.concurrent.Volatile
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

class VaultFetchException(
    val code: String,
    cause: Throwable? = null,
) : IllegalStateException("Vault error ($code)", cause)

object VaultSyncBridge {
    @Volatile
    var isAvailable: (() -> Boolean)? = null

    @Volatile
    var fetcher: ((secret: String) -> String?)? = null
}

@Serializable
internal data class VaultPayload(
    val syncedAt: Long = 0L,
    val count: Int = 0,
    val subscriptions: List<VaultSubscriptionItem> = emptyList(),
)

@Serializable
internal data class VaultSubscriptionItem(
    val id: String,
    val name: String = "",
    val expireAt: Long? = null,
    val configs: List<String> = emptyList(),
)

internal object VaultPayloadCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parse(rawJson: String): VaultPayload? {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return null
        return runCatching { json.decodeFromString<VaultPayload>(trimmed) }.getOrNull()
    }

    fun normalizeExpireAtMs(raw: Long?): Long? {
        val value = raw?.takeIf { it > 0L } ?: return null
        return if (value < 10_000_000_000L) value * 1000L else value
    }
}
