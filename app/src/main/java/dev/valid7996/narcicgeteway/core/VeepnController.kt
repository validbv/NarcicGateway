package dev.valid7996.narcicgeteway.core

import android.content.Context
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.veepn.VeepnClient
import dev.valid7996.narcicgeteway.domain.veepn.VeepnProfile
import dev.valid7996.narcicgeteway.domain.veepn.VeepnSocksServer
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.Volatile

/**
 * VeePN guest controller: loads the region's free HTTPS proxy servers
 * (encrypted cache first, direct API refresh when stale), verifies a real
 * CONNECT through one of them, then exposes the local SOCKS5 front that
 * `bridgeEngine()` routes the TUN through. No account, no native core.
 */
class VeepnController(
    @Suppress("UNUSED_PARAMETER") context: Context,
    private val profileJson: String,
    private val onEstablished: (socksPort: Int) -> Unit,
    private val onStopped: (String?) -> Unit,
) {
    private val stopped = AtomicBoolean(false)

    @Volatile
    private var socksServer: VeepnSocksServer? = null

    @Volatile
    private var worker: Thread? = null

    val isRunning: Boolean
        get() = !stopped.get() && socksServer?.isRunning == true

    fun start(): Boolean {
        val profile = runCatching {
            Json { ignoreUnknownKeys = true }
                .decodeFromString(VeepnProfile.serializer(), profileJson)
        }.getOrElse {
            onStopped("Invalid VeePN profile")
            return false
        }
        stopped.set(false)
        val thread = Thread({ runSession(profile) }, "veepn-worker").apply { isDaemon = true }
        worker = thread
        thread.start()
        return true
    }

    fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        socksServer?.stop()
        socksServer = null
        runCatching { worker?.interrupt() }
        worker = null
    }

    private fun runSession(profile: VeepnProfile) {
        try {
            VpnManager.onStage(dev.valid7996.narcicgeteway.core.ConnectStage.ConfigFetch)
            val servers = VeepnClient.ensureServers(profile.region, socksPort = null)
            if (stopped.get()) return
            VpnManager.onStage(dev.valid7996.narcicgeteway.core.ConnectStage.Dial)
            val ping = VeepnClient.measureRegion(profile.region)
            if (ping <= 0) {
                fail(
                    trRuntime(
                        en = "VeePN free servers for ${profile.locationName} did not answer. Sync as guest and try another country.",
                        fa = "سرورهای رایگان VeePN برای ${profile.locationName} جواب ندادند. به‌عنوان مهمان همگام کنید و کشور دیگری را امتحان کنید.",
                        ar = "لم تستجب خوادم VeePN المجانية لـ ${profile.locationName}. زامن كضيف وجرّب دولة أخرى.",
                        es = "Los servidores gratis de VeePN para ${profile.locationName} no respondieron. Sincroniza como invitado y prueba otro país.",
                        ru = "Бесплатные серверы VeePN для ${profile.locationName} не ответили. Синхронизируйтесь как гость и попробуйте другую страну.",
                        zh = "${profile.locationName} 的 VeePN 免费服务器无响应。以访客同步后换一个国家试试。",
                    ),
                )
                return
            }
            if (stopped.get()) return
            LogBus.append("I/Veepn region=${profile.region} servers=${servers.size} ping=${ping}ms")
            val server = VeepnSocksServer(
                region = profile.region,
                requestedPort = LocalPortPicker.pickPair(LocalPorts.VEEPN_SOCKS),
            )
            val port = server.start()
            socksServer = server
            VpnManager.onStage(dev.valid7996.narcicgeteway.core.ConnectStage.Listener)
            onEstablished(port)
        } catch (e: Exception) {
            if (!stopped.get()) {
                LogBus.append("E/Veepn start failed: ${e.javaClass.simpleName}: ${e.message}")
                fail(
                    trRuntime(
                        en = "VeePN guest could not load free servers. Open the VeePN panel and continue as guest first.",
                        fa = "مهمان VeePN نتوانست سرورهای رایگان را بگیرد. اول از پنل VeePN به‌عنوان مهمان ادامه دهید.",
                        ar = "تعذر على ضيف VeePN تحميل الخوادم المجانية. افتح لوحة VeePN وتابع كضيف أولاً.",
                        es = "El invitado de VeePN no pudo cargar servidores gratis. Abre el panel de VeePN y continúa como invitado primero.",
                        ru = "Гость VeePN не смог загрузить бесплатные серверы. Сначала откройте панель VeePN и продолжите как гость.",
                        zh = "VeePN 访客无法加载免费服务器。先打开 VeePN 面板以访客继续。",
                    ),
                )
            }
        }
    }

    private fun fail(message: String) {
        socksServer?.stop()
        socksServer = null
        onStopped(message)
    }
}
