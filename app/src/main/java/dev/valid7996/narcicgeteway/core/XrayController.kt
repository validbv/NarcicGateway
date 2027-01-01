package dev.valid7996.narcicgeteway.core

import android.content.Context
import android.net.VpnService
import dev.valid7996.narcicgeteway.domain.model.AppSettings

/**
 * Main separated Xray core. The implementation is [XrayProcess] running the
 * patterniha fork as `libxray.so`; there is no libv2ray in nrgcore anymore.
 */
object XrayController {
    @Volatile
    private var appContext: Context? = null

    @Volatile
    var onCoreShutdown: (() -> Unit)? = null

    private val process = XrayProcess("main") {
        onCoreShutdown?.invoke()
    }

    val lastError: String?
        get() = process.lastError

    val isRunning: Boolean
        get() = process.isRunning

    fun runtimeReport(limit: Int = 12): String {
        val context = appContext ?: return "unavailable: Xray process not initialized"
        return process.runtimeReport(context, limit)
    }

    fun cryptoAcceleration(): String = XrayRuntimeReport.cryptoAcceleration()

    @Synchronized
    fun init(context: Context) {
        appContext = context.applicationContext
        CoreCrashLog.install(context)
    }

    fun warmUp(context: Context) {
        init(context)
    }

    fun start(
        configJson: String,
        service: VpnService? = null,
        settings: AppSettings = AppSettings(),
    ): Boolean {
        val context = service ?: appContext ?: return false
        init(context)
        return process.start(
            context = context,
            configJson = configJson,
            service = service,
            settings = settings,
        )
    }

    fun stop() {
        process.stop()
    }

    fun readTrafficDelta(): Pair<Long, Long> {
        val context = appContext ?: return 0L to 0L
        return trafficDeltaOf(process.rawTrafficDelta(context))
    }

    fun trafficDeltaOf(raw: String?): Pair<Long, Long> {
        raw ?: return 0L to 0L
        var down = 0L
        var up = 0L

        val byTag = HashMap<String, LongArray>()
        for (entry in raw.split(';')) {
            if (entry.isEmpty()) continue
            val parts = entry.split(',')
            if (parts.size != 3) continue
            val value = parts[2].toLongOrNull() ?: continue
            if (parts[0] !in NOT_A_METER) {
                val slot = byTag.getOrPut(parts[0]) { LongArray(2) }
                when (parts[1]) {
                    "downlink" -> slot[0] += value
                    "uplink" -> slot[1] += value
                }
            }

            if (parts[0] != "proxy" && !dev.valid7996.narcicgeteway.domain.config.AutoSelectTags.isMember(parts[0])) continue
            when (parts[1]) {
                "downlink" -> down += value
                "uplink" -> up += value
            }
        }
        if (down == 0L && up == 0L && byTag.isNotEmpty()) {
            val busiest = byTag.values.maxByOrNull { it[0] + it[1] }
            if (busiest != null) return busiest[0] to busiest[1]
        }
        return down to up
    }

    private val NOT_A_METER = setOf("direct", "block", "blocked", "dns-out", "dns_out", "api", "fragment")

    fun measureDelay(url: String): Long = measureDelayDetailed(url).ms

    fun measureDelayDetailed(url: String): CoreProbe.DelayOutcome {
        if (!process.isRunning) {
            return CoreProbe.DelayOutcome(-1L, "core not running")
        }
        return process.measureDelay(url)
    }

    fun autoSelectStatus(): String? = process.autoSelectStatus()

    fun autoSelectPin(group: String, member: String): Boolean =
        process.autoSelectPin(group, member)

    fun autoSelectNetworkChanged() = process.autoSelectNetworkChanged()

    fun measureOutboundDelay(configJson: String, url: String): Long {
        val context = appContext ?: return -1L
        return XrayProcess.measureOutboundDelay(context, configJson, url)
    }
}
