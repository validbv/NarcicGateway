package dev.valid7996.narcicgeteway.core.tor

import android.content.Context
import dev.valid7996.narcicgeteway.domain.tor.WebTunnelBridge
import org.json.JSONObject

class TorBridgeScoreStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun scores(networkKey: String): Map<String, TorBridgeScore> {
        val raw = prefs.getString(networkKey, null) ?: return emptyMap()
        return runCatching {
            val json = JSONObject(raw)
            json.keys().asSequence().associateWith { k ->
                val o = json.getJSONObject(k)
                TorBridgeScore(
                    success = o.optInt("s"),
                    fail = o.optInt("f"),
                    consecutiveFail = o.optInt("cf"),
                    latencyMs = o.optInt("l"),
                    lastSeen = o.optLong("ls"),
                    lastFail = o.optLong("lf"),
                    throughputKbps = o.optInt("t"),
                )
            }
        }.getOrDefault(emptyMap())
    }

    fun recordScan(networkKey: String, latencies: Map<WebTunnelBridge, Int>) =
        update(networkKey) { map, now ->
            latencies.forEach { (bridge, ms) ->
                val k = TorBridgeRanking.key(bridge)
                val old = map[k] ?: TorBridgeScore()
                map[k] = old.copy(latencyMs = ms, lastSeen = now)
            }
        }

    fun recordSuccess(networkKey: String, bridge: WebTunnelBridge) = update(networkKey) { map, now ->
        val k = TorBridgeRanking.key(bridge)
        val old = map[k] ?: TorBridgeScore()
        map[k] = old.copy(success = old.success + 1, consecutiveFail = 0, lastSeen = now)
    }

    fun recordThroughput(networkKey: String, bridge: WebTunnelBridge, kbps: Int) = update(networkKey) { map, now ->
        val k = TorBridgeRanking.key(bridge)
        val old = map[k] ?: TorBridgeScore()
        val next = if (old.throughputKbps > 0) (old.throughputKbps + kbps) / 2 else kbps
        map[k] = old.copy(throughputKbps = next, lastSeen = now)
    }

    fun recordFailure(networkKey: String, bridges: List<WebTunnelBridge>) = update(networkKey) { map, now ->
        bridges.forEach { bridge ->
            val k = TorBridgeRanking.key(bridge)
            val old = map[k] ?: TorBridgeScore()
            map[k] = old.copy(
                fail = old.fail + 1,
                consecutiveFail = old.consecutiveFail + 1,
                lastFail = now,
            )
        }
    }

    @Synchronized
    private fun update(networkKey: String, mutator: (MutableMap<String, TorBridgeScore>, Long) -> Unit) {
        if (networkKey.isBlank()) return
        val now = System.currentTimeMillis()
        val map = scores(networkKey).toMutableMap()
        mutator(map, now)
        val encoded = JSONObject()
        map.entries
            .sortedByDescending { it.value.lastSeen.coerceAtLeast(it.value.lastFail) }
            .take(MAX_ENTRIES)
            .forEach { (k, v) ->
                encoded.put(
                    k,
                    JSONObject()
                        .put("s", v.success)
                        .put("f", v.fail)
                        .put("cf", v.consecutiveFail)
                        .put("l", v.latencyMs)
                        .put("ls", v.lastSeen)
                        .put("lf", v.lastFail)
                        .put("t", v.throughputKbps),
                )
            }
        prefs.edit().putString(networkKey, encoded.toString()).apply()
    }

    private companion object {
        const val PREFS = "nrg_tor_bridge_scores_v1"
        const val MAX_ENTRIES = 120
    }
}
