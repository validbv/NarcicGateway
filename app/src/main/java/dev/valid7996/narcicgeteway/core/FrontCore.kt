package dev.valid7996.narcicgeteway.core

import android.content.Context
import android.net.VpnService
import dev.valid7996.narcicgeteway.domain.model.AppSettings

/** Routing-front Xray instance, as its own separated core process. */
object FrontCore {
    @Volatile
    private var appContext: Context? = null

    @Volatile
    var onLost: (() -> Unit)? = null

    private val process = XrayProcess("front") {
        onLost?.invoke()
    }

    val lastError: String?
        get() = process.lastError

    val isRunning: Boolean
        get() = process.isRunning

    @Synchronized
    fun start(
        context: Context,
        configJson: String,
        service: VpnService? = null,
        settings: AppSettings = AppSettings(),
    ): Boolean {
        appContext = context.applicationContext
        XrayController.init(context)
        return process.start(
            context = context,
            configJson = configJson,
            service = service,
            settings = settings,
        )
    }

    @Synchronized
    fun stop() {
        process.stop()
    }

    fun readTrafficDelta(): Pair<Long, Long> {
        val context = appContext ?: return 0L to 0L
        return XrayController.trafficDeltaOf(process.rawTrafficDelta(context))
    }
}
