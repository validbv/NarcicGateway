package dev.valid7996.narcicgeteway.core.tor

import dev.valid7996.narcicgeteway.domain.tor.WebTunnelBridge
import kotlinx.serialization.Serializable

@Serializable
data class TorBridgeScore(
    val success: Int = 0,
    val fail: Int = 0,
    val consecutiveFail: Int = 0,
    val latencyMs: Int = 0,
    val lastSeen: Long = 0L,
    val lastFail: Long = 0L,
    val throughputKbps: Int = 0,
) {
    fun coolingDown(now: Long): Boolean =
        consecutiveFail >= COOLDOWN_AFTER && now - lastFail < COOLDOWN_MS

    fun rank(): Double {
        val latencyPenalty = if (latencyMs > 0) latencyMs / 1000.0 else 1.5
        val speedBonus = (throughputKbps / 100.0).coerceAtMost(5.0)
        return success * 3.0 - fail * 1.0 - consecutiveFail * 2.0 - latencyPenalty + speedBonus
    }

    companion object {
        const val COOLDOWN_AFTER = 2
        const val COOLDOWN_MS = 30 * 60_000L
    }
}

object TorBridgeRanking {
    fun order(
        bridges: List<WebTunnelBridge>,
        scores: Map<String, TorBridgeScore>,
        now: Long = System.currentTimeMillis(),
    ): List<WebTunnelBridge> {
        val indexed = bridges.withIndex()
        val cooling = indexed.filter { scores[key(it.value)]?.coolingDown(now) == true }
        val rest = indexed.filterNot { scores[key(it.value)]?.coolingDown(now) == true }
        val known = rest.filter { scores[key(it.value)]?.let { s -> s.success > 0 || s.latencyMs > 0 } == true }
            .sortedByDescending { scores.getValue(key(it.value)).rank() }
        val unknown = rest.filterNot { it in known }
        return (known + unknown + cooling).map { it.value }
    }

    fun key(bridge: WebTunnelBridge): String = bridge.url.lowercase()
}
