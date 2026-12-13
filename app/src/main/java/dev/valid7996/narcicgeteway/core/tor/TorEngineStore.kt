package dev.valid7996.narcicgeteway.core.tor

import android.content.Context
import dev.valid7996.narcicgeteway.domain.tor.TorLastConnect
import dev.valid7996.narcicgeteway.domain.tor.TorRuntime
import dev.valid7996.narcicgeteway.domain.tor.WebTunnelBridgeParser

internal class TorEngineStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun lastGoodBridge(networkKey: String): String =
        prefs.getString(lastGoodKey(networkKey), "").orEmpty()

    fun saveLastGoodBridge(networkKey: String, bridgeLine: String) {
        val trimmed = bridgeLine.trim()
        if (networkKey.isBlank() || trimmed.isEmpty()) return
        prefs.edit().putString(lastGoodKey(networkKey), trimmed).apply()
    }

    fun readLastConnect(): TorLastConnect {
        val at = prefs.getLong(KEY_LAST_AT, 0L)
        if (at <= 0L) return TorLastConnect()
        return TorLastConnect(
            atMillis = at,
            bridgeEndpoint = prefs.getString(KEY_LAST_BRIDGE, "").orEmpty(),
            bootstrapMs = prefs.getLong(KEY_LAST_MS, 0L),
            fragment = prefs.getBoolean(KEY_LAST_FRAG, false),
            warm = prefs.getBoolean(KEY_LAST_WARM, false),
        )
    }

    fun saveLastConnect(last: TorLastConnect) {
        prefs.edit()
            .putLong(KEY_LAST_AT, last.atMillis)
            .putString(KEY_LAST_BRIDGE, last.bridgeEndpoint)
            .putLong(KEY_LAST_MS, last.bootstrapMs)
            .putBoolean(KEY_LAST_FRAG, last.fragment)
            .putBoolean(KEY_LAST_WARM, last.warm)
            .apply()
        TorRuntime.setLastConnect(last)
    }

    var ptProxyUnsupported: Boolean
        get() = prefs.getBoolean(KEY_PT_PROXY_UNSUPPORTED, false)
        set(value) { prefs.edit().putBoolean(KEY_PT_PROXY_UNSUPPORTED, value).apply() }

    var refreshedBridges: String
        get() = prefs.getString(KEY_REFRESHED, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_REFRESHED, value).apply()
            TorRuntime.setRefreshedBridges(WebTunnelBridgeParser.parseAll(value))
        }

    var lastRefreshAt: Long
        get() = prefs.getLong(KEY_REFRESHED_AT, 0L)
        set(value) { prefs.edit().putLong(KEY_REFRESHED_AT, value).apply() }

    var fastRelayList: String
        get() = prefs.getString(KEY_FAST_RELAYS, "").orEmpty()
        set(value) {
            prefs.edit()
                .putString(KEY_FAST_RELAYS, value)
                .putLong(KEY_FAST_RELAYS_AT, System.currentTimeMillis())
                .apply()
        }

    val fastRelayAt: Long
        get() = prefs.getLong(KEY_FAST_RELAYS_AT, 0L)

    fun syncRuntime() {
        TorRuntime.setLastConnect(readLastConnect())
        TorRuntime.setRefreshedBridges(WebTunnelBridgeParser.parseAll(refreshedBridges))
    }

    private fun lastGoodKey(networkKey: String): String =
        KEY_LAST_GOOD_PREFIX + networkKey.trim().lowercase().ifEmpty { "unknown" }

    private companion object {
        const val PREFS = "nrg_tor_engine_store_v1"
        const val KEY_LAST_GOOD_PREFIX = "last_good_"
        const val KEY_LAST_AT = "last_at"
        const val KEY_LAST_BRIDGE = "last_bridge"
        const val KEY_LAST_MS = "last_ms"
        const val KEY_LAST_FRAG = "last_frag"
        const val KEY_LAST_WARM = "last_warm"
        const val KEY_PT_PROXY_UNSUPPORTED = "pt_proxy_unsupported"
        const val KEY_REFRESHED = "refreshed_bridges"
        const val KEY_REFRESHED_AT = "refreshed_at"
        const val KEY_FAST_RELAYS = "fast_relays"
        const val KEY_FAST_RELAYS_AT = "fast_relays_at"
    }
}
