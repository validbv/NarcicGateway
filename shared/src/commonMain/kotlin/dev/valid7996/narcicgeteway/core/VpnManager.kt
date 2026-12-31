package dev.valid7996.narcicgeteway.core

import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.platform.currentTimeMillis
import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One real, observable step of bringing an engine up. A stage is only ever
 * entered from the code that actually performs that step (planner, consent
 * flow, TUN builder, engine controller callback, readiness probe, ...), so
 * the percent derived from it is honest: completed stages / total stages of
 * that engine's plan. Nothing here advances on a timer.
 */
enum class ConnectStage {
    Prepare,
    Permission,
    Interface,
    CoreStart,
    Account,
    ConfigFetch,
    LocationSelect,
    Scan,
    Dial,
    Handshake,
    Providers,
    Listener,
    DataVerify,
    PingVerify,
    Front,
    Tunnel,
    Verify,
}

object VpnManager {
    data class Status(
        val state: ConnectionState = ConnectionState.Idle,
        val durationSeconds: Int = 0,
        val downloadBps: Long = 0,
        val uploadBps: Long = 0,
        val totalDownload: Long = 0,
        val totalUpload: Long = 0,
        val serverName: String? = null,
        val error: String? = null,
        val sessionId: Int = 0,
        // Real connection progress (see ConnectStage). stageStep is the
        // 1-based stage currently running; stages before it are completed.
        val engineKind: String? = null,
        val engineLabel: String? = null,
        val stage: ConnectStage? = null,
        val stageLabel: String? = null,
        val stageStep: Int = 0,
        val stageTotal: Int = 0,
        /** Real sub-progress inside the current stage (Tor bootstrap, Geph account), 0..100. */
        val stageSubPercent: Int? = null,
        /** Wall clock when this connect attempt started; drives the elapsed-seconds label only. */
        val connectingSinceMillis: Long = 0L,
    ) {
        /**
         * Percent of completed real stages. While a stage runs it counts as
         * not yet completed, plus its real sub-progress when the engine
         * reports one. Connected is exactly 100; no plan means no percent.
         */
        val connectPercent: Int?
            get() = when {
                state == ConnectionState.Connected -> 100
                stageTotal <= 0 || stageStep <= 0 -> null
                else -> {
                    val done = (stageStep - 1).coerceAtLeast(0)
                    val sub = (stageSubPercent ?: 0).coerceIn(0, 100) / 100f
                    (((done + sub) * 100f) / stageTotal).toInt().coerceIn(0, 99)
                }
            }
    }

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    @Volatile
    var activeSocksPort: Int? = null

    /**
     * The active engine core's own loopback SOCKS port (e.g. Lantern 10970),
     * before the routing front. [activeSocksPort] is the front port TUN
     * traffic uses; API syncs that must bypass front routing rules (Proton
     * guest, device-proven SSL closed via the front) dial this port instead.
     */
    @Volatile
    var engineSocksPort: Int? = null

    @Volatile
    var deviceVpnProbe: () -> Boolean = { false }

    fun deviceVpnActive(): Boolean = runCatching { deviceVpnProbe() }.getOrDefault(false)

    private val _activeKind = MutableStateFlow<String?>(null)
    val activeKind: StateFlow<String?> = _activeKind.asStateFlow()

    fun setActiveKind(kind: String?) {
        _activeKind.value = kind
    }

    const val EXTRA_COMMAND = "nrg.command"
    const val EXTRA_CONFIG = "nrg.config"

    const val EXTRA_CONFIG_PATH = "nrg.config.path"
    const val EXTRA_REMARK = "nrg.remark"
    const val EXTRA_SOCKS_PORT = "nrg.socksPort"
    const val EXTRA_KIND = "nrg.kind"

    const val EXTRA_PROXY_ONLY = "nrg.proxyOnly"
    const val EXTRA_ENGINE = "nrg.engine"
    const val CMD_START = "start"
    const val CMD_STOP = "stop"

    const val CMD_START_ACTIVE = "start_active"

    const val KIND_XRAY = "xray"
    const val KIND_PSIPHON = "psiphon"

    const val KIND_LANTERN = "lantern"

    const val KIND_DNS_TUNNEL = "dns_tunnel"

    const val KIND_MASTERDNS = "master_dns"

    const val KIND_WHITEDNS = "white_dns"

    const val KIND_MHRV = "mhrv_relay"

    const val KIND_TOR = "tor"

    const val KIND_SSH = "ssh"

    const val KIND_SNISPOOF = "sni_spoof"

    const val KIND_OPENCONNECT = "openconnect"


    const val KIND_IKEV2 = "ikev2"

    const val KIND_CROSS_CHAIN = "cross_chain"
    const val KIND_AETHER = "aether"

    const val KIND_SINGBOX = "sing_box"

    const val KIND_SSTP = "sstp"

    const val KIND_NARCISSUS = "narcissus"

    const val KIND_URNW = "urnetwork"

    const val KIND_GEPH = "geph"

    const val KIND_WARP = "warp"

    const val KIND_PROTON = "proton"

    const val KIND_ARGO = "argo"

    const val KIND_GOLE_NARGES = "gole_narges"

    const val KIND_SOFTETHER = "softether"

    const val KIND_NARCIC_TG = "narcic_tg"

    const val KIND_VEEPN = "veepn"

    const val KIND_MITM = "mitm"


    /**
     * Starts (or, when already connecting, refines) a connect attempt.
     * Called first by the UI before planning so the prepare stage is real,
     * then again by the service entry point with the resolved kind/engine;
     * the second call keeps the original start time and stage.
     */
    fun onStarting(remark: String, kind: String? = null, engineLabel: String? = null) {
        val current = _status.value
        val label = engineLabel?.takeIf { it.isNotBlank() } ?: kind?.let(::engineLabelOf)
        if (current.state == ConnectionState.Connecting || current.state == ConnectionState.Reconnecting) {
            val newKind = kind ?: current.engineKind
            val newLabel = label ?: current.engineLabel
            val plan = planFor(newKind, newLabel)
            val step = current.stage?.let { plan.indexOf(it) + 1 }?.takeIf { it > 0 }
                ?: current.stageStep.coerceIn(1, plan.size.coerceAtLeast(1))
            _status.value = current.copy(
                serverName = remark.ifBlank { current.serverName.orEmpty() },
                engineKind = newKind,
                engineLabel = newLabel,
                stageStep = step,
                stageTotal = plan.size,
                stageLabel = current.stageLabel
                    ?: current.stage?.let { stageLabelOf(newKind, newLabel, it) },
            )
            return
        }
        activeSocksPort = null
        engineSocksPort = null
        val plan = planFor(kind, label)
        val first = plan.firstOrNull()
        _status.value = Status(
            state = ConnectionState.Connecting,
            serverName = remark,
            sessionId = current.sessionId + 1,
            engineKind = kind,
            engineLabel = label,
            stage = first,
            stageLabel = first?.let { stageLabelOf(kind, label, it) },
            stageStep = if (first == null) 0 else 1,
            stageTotal = plan.size,
            connectingSinceMillis = currentTimeMillis(),
        )
    }

    /**
     * Enters a real stage. Stages outside this engine's plan (e.g. an inner
     * cross-chain controller reporting its own steps) and backward moves are
     * ignored, so percent never goes backwards or invents steps.
     */
    fun onStage(stage: ConnectStage, label: String? = null, subPercent: Int? = null) {
        val s = _status.value
        if (s.state != ConnectionState.Connecting && s.state != ConnectionState.Reconnecting) return
        val plan = planFor(s.engineKind, s.engineLabel)
        val index = plan.indexOf(stage)
        if (index < 0) return
        val step = index + 1
        if (step < s.stageStep) return
        _status.value = s.copy(
            stage = stage,
            stageLabel = label?.takeIf { it.isNotBlank() }
                ?: stageLabelOf(s.engineKind, s.engineLabel, stage),
            stageStep = step,
            stageTotal = plan.size,
            stageSubPercent = subPercent?.coerceIn(0, 100),
        )
    }

    /** Updates the current stage's real detail text / sub-progress (attempt, exit, bootstrap %). */
    fun onStageDetail(label: String? = null, subPercent: Int? = null) {
        val s = _status.value
        if (s.state != ConnectionState.Connecting && s.state != ConnectionState.Reconnecting) return
        if (s.stage == null) return
        _status.value = s.copy(
            stageLabel = label?.takeIf { it.isNotBlank() } ?: s.stageLabel,
            stageSubPercent = subPercent?.coerceIn(0, 100) ?: s.stageSubPercent,
        )
    }

    fun onStopping(): Boolean {
        if (_status.value.state == ConnectionState.Idle) return false
        _status.value = _status.value.copy(state = ConnectionState.Disconnecting)
        return true
    }

    fun onConnected(remark: String?) {
        val s = _status.value
        _status.value = s.copy(
            state = ConnectionState.Connected,
            serverName = remark ?: s.serverName,
            error = null,
            stageStep = s.stageTotal,
            stageSubPercent = null,
            stageLabel = trRuntime(
                en = "Connected",
                fa = "متصل شد",
                ar = "تم الاتصال",
                es = "Conectado",
                ru = "Подключено",
                zh = "已连接",
            ),
        )
    }

    fun onMetrics(durationSeconds: Int, downBps: Long, upBps: Long, totalDown: Long, totalUp: Long) {
        val s = _status.value
        if (s.state != ConnectionState.Connected) return
        _status.value = s.copy(
            durationSeconds = durationSeconds,
            downloadBps = downBps,
            uploadBps = upBps,
            totalDownload = totalDown,
            totalUpload = totalUp,
        )
    }

    fun onError(reason: String) {
        // Keep engine/stage/percent so the home screen can show which real
        // stage failed instead of a bare error.
        _status.value = _status.value.copy(
            state = ConnectionState.Error,
            error = reason,
        )
    }

    fun onDisconnected() {
        activeSocksPort = null
        engineSocksPort = null
        _activeKind.value = null
        val previous = _status.value
        // Teardown after a failure must not erase the failed stage; the next
        // connect attempt (onStarting) replaces it.
        if (previous.state == ConnectionState.Error) return
        _status.value = Status(
            state = ConnectionState.Idle,
            serverName = previous.serverName,
            sessionId = previous.sessionId,
        )
    }

    fun engineLabelOf(kind: String): String = when (kind) {
        KIND_PSIPHON -> "Psiphon"
        KIND_AETHER -> "Aether"
        KIND_DNS_TUNNEL -> "DNS Tunnel"
        KIND_MASTERDNS -> "MasterDNS"
        KIND_WHITEDNS -> "WhiteDNS"
        KIND_MHRV -> "MHRV Relay"
        KIND_TOR -> "Tor"
        KIND_SSH -> "SSH"
        KIND_OPENCONNECT -> "OpenConnect"
        KIND_SSTP -> "MS-SSTP"
        KIND_SOFTETHER -> "SoftEther"
        KIND_NARCISSUS -> "Firefox VPN"
        KIND_URNW -> "URnetwork"
        KIND_GEPH -> "Geph"
        KIND_LANTERN -> "Lantern"
        KIND_NARCIC_TG -> "Narcic TG"
        KIND_VEEPN -> "VeePN"
        KIND_MITM -> "MITM"
        KIND_WARP -> "Cloudflare WARP"
        KIND_GOLE_NARGES -> "Daffodil"
        KIND_SINGBOX -> "sing-box"
        KIND_IKEV2 -> "IKEv2"
        KIND_SNISPOOF -> "Xray · SNI"
        KIND_PROTON -> "Proton VPN"
        KIND_ARGO -> "Argo VPN"
        KIND_CROSS_CHAIN -> trRuntime(
            en = "Cross chain",
            fa = "زنجیره متقاطع",
            ar = "سلسلة متقاطعة",
            es = "Cadena cruzada",
            ru = "Кросс-цепочка",
            zh = "交叉链",
        )
        else -> "Xray"
    }

    /**
     * The real stages of each engine, in the order the app performs them.
     * Optional stages (first-run account, picked location, consent in
     * proxy-only mode) are simply skipped when they do not happen; the
     * percent then jumps over them, which is still completed/total.
     */
    private fun planFor(kind: String?, engineLabel: String?): List<ConnectStage> {
        val engine = engineLabel.orEmpty()
        return when (kind) {
            // Telegram-only gateway: no VPN permission, no TUN. Real stages:
            // prepare the profile, start the core, bind the local ports,
            // handshake the uplink (WsPool/Worker/direct), measure real DC
            // ping, then the gateway is up.
            KIND_NARCIC_TG -> listOf(
                ConnectStage.Prepare, ConnectStage.CoreStart, ConnectStage.Listener,
                ConnectStage.Dial, ConnectStage.PingVerify, ConnectStage.Tunnel,
            )
            KIND_PSIPHON -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.Dial, ConnectStage.Front, ConnectStage.Tunnel,
            )
            KIND_LANTERN -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.ConfigFetch, ConnectStage.LocationSelect, ConnectStage.Dial,
                ConnectStage.Listener, ConnectStage.Front, ConnectStage.Tunnel,
            )
            KIND_GEPH -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.Account, ConnectStage.Dial, ConnectStage.PingVerify,
                ConnectStage.Front, ConnectStage.Tunnel,
            )
            KIND_TOR -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.Scan, ConnectStage.Handshake,
                ConnectStage.Front, ConnectStage.Tunnel,
            )
            KIND_WARP -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.Dial, ConnectStage.Handshake,
                ConnectStage.Front, ConnectStage.Tunnel,
            )
            KIND_NARCISSUS -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.CoreStart, ConnectStage.LocationSelect, ConnectStage.Dial,
                ConnectStage.Listener, ConnectStage.Front, ConnectStage.Tunnel,
            )
            KIND_URNW -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.CoreStart,
                ConnectStage.Providers, ConnectStage.DataVerify, ConnectStage.Interface,
                ConnectStage.Front, ConnectStage.Tunnel,
            )
            KIND_AETHER -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.Account, ConnectStage.CoreStart, ConnectStage.Listener,
                ConnectStage.Tunnel,
            )
            KIND_GOLE_NARGES -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.CoreStart, ConnectStage.Listener,
                ConnectStage.Front, ConnectStage.Tunnel,
            )
            KIND_VEEPN -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.ConfigFetch, ConnectStage.Dial, ConnectStage.Listener,
                ConnectStage.Front, ConnectStage.Tunnel,
            )
            KIND_MITM -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.CoreStart, ConnectStage.Listener,
                ConnectStage.Tunnel,
            )
            KIND_OPENCONNECT, KIND_SSTP, KIND_SOFTETHER -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission,
                ConnectStage.Dial, ConnectStage.Tunnel,
            )
            KIND_IKEV2 -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission,
                ConnectStage.Dial, ConnectStage.Tunnel,
            )
            KIND_SINGBOX -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission,
                ConnectStage.CoreStart, ConnectStage.Tunnel,
            )
            KIND_SSH -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.Dial, ConnectStage.Front, ConnectStage.Tunnel,
            )
            KIND_DNS_TUNNEL -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.Dial, ConnectStage.Front,
                ConnectStage.Tunnel, ConnectStage.Verify,
            )
            KIND_MASTERDNS, KIND_WHITEDNS -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.Dial, ConnectStage.DataVerify,
                ConnectStage.Front, ConnectStage.Tunnel,
            )
            KIND_MHRV -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.CoreStart, ConnectStage.Listener,
                ConnectStage.Tunnel, ConnectStage.Verify,
            )
            KIND_SNISPOOF -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.CoreStart, ConnectStage.Dial,
                ConnectStage.Tunnel, ConnectStage.Verify,
            )
            // Account/ConfigFetch are the real guest-or-account session and
            // free-server fetch steps; they are skipped (percent jumps over
            // them) when servers were already synced before connecting.
            KIND_PROTON -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.Account, ConnectStage.ConfigFetch,
                ConnectStage.CoreStart, ConnectStage.Dial, ConnectStage.Tunnel,
            )
            KIND_CROSS_CHAIN -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.Dial, ConnectStage.Handshake,
                ConnectStage.Tunnel,
            )
            KIND_ARGO -> listOf(
                ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                ConnectStage.CoreStart, ConnectStage.Tunnel,
            )
            // Xray-family exits (plain Xray, Windscribe, TunnelBear, auto-select).
            else -> if (kind == null && engine.isBlank()) {
                listOf(ConnectStage.Prepare, ConnectStage.CoreStart, ConnectStage.Tunnel)
            } else {
                listOf(
                    ConnectStage.Prepare, ConnectStage.Permission, ConnectStage.Interface,
                    ConnectStage.CoreStart, ConnectStage.Tunnel,
                )
            }
        }
    }

    private fun stageLabelOf(kind: String?, engineLabel: String?, stage: ConnectStage): String {
        val engine = engineLabel?.takeIf { it.isNotBlank() }
            ?: kind?.let(::engineLabelOf) ?: "VPN"
        // Engine-specific wording for the stages that define each engine's habit.
        val special: String? = when {
            kind == KIND_NARCISSUS && stage == ConnectStage.CoreStart -> trRuntime(
                en = "Starting the Firefox VPN core and its local API…",
                fa = "راه‌اندازی هسته Firefox VPN و API محلی…",
                ar = "جارٍ تشغيل نواة Firefox VPN وواجهتها المحلية…",
                es = "Iniciando el núcleo de Firefox VPN y su API local…",
                ru = "Запуск ядра Firefox VPN и его локального API…",
                zh = "正在启动 Firefox VPN 内核及本地 API…",
            )
            kind == KIND_NARCISSUS && stage == ConnectStage.LocationSelect -> trRuntime(
                en = "Getting the Mozilla VPN entitlement and server list…",
                fa = "دریافت مجوز VPN و فهرست سرورهای موزیلا…",
                ar = "جارٍ الحصول على صلاحية VPN وقائمة خوادم Mozilla…",
                es = "Obteniendo el permiso VPN y la lista de servidores de Mozilla…",
                ru = "Получение права VPN и списка серверов Mozilla…",
                zh = "正在获取 Mozilla VPN 授权和服务器列表…",
            )
            kind == KIND_NARCISSUS && stage == ConnectStage.Dial -> trRuntime(
                en = "Connecting to a Mozilla server…",
                fa = "اتصال به سرور موزیلا…",
                ar = "جارٍ الاتصال بخادم Mozilla…",
                es = "Conectando a un servidor de Mozilla…",
                ru = "Подключение к серверу Mozilla…",
                zh = "正在连接 Mozilla 服务器…",
            )
            kind == KIND_NARCISSUS && stage == ConnectStage.Listener -> trRuntime(
                en = "Waiting for the Firefox VPN proxy to wake up…",
                fa = "در انتظار بیدارشدن پروکسی Firefox VPN…",
                ar = "بانتظار استيقاظ وكيل Firefox VPN…",
                es = "Esperando a que despierte el proxy de Firefox VPN…",
                ru = "Ожидание пробуждения прокси Firefox VPN…",
                zh = "等待 Firefox VPN 代理唤醒…",
            )
            kind == KIND_GEPH && stage == ConnectStage.Account -> trRuntime(
                en = "Creating the free Geph account…",
                fa = "ساخت حساب رایگان Geph…",
                ar = "جارٍ إنشاء حساب Geph المجاني…",
                es = "Creando la cuenta gratuita de Geph…",
                ru = "Создание бесплатного аккаунта Geph…",
                zh = "正在创建免费 Geph 账户…",
            )
            kind == KIND_GEPH && stage == ConnectStage.PingVerify -> trRuntime(
                en = "Measuring the real ping of the Geph exit…",
                fa = "اندازه‌گیری پینگ واقعی خروجی Geph…",
                ar = "جارٍ قياس البينغ الحقيقي لمخرج Geph…",
                es = "Midiendo el ping real de la salida Geph…",
                ru = "Измерение реального пинга выхода Geph…",
                zh = "正在测量 Geph 出口的真实延迟…",
            )
            kind == KIND_TOR && stage == ConnectStage.Scan -> trRuntime(
                en = "Probing Tor WebTunnel bridges…",
                fa = "آزمایش پل‌های WebTunnel تور…",
                ar = "جارٍ اختبار جسور WebTunnel الخاصة بـ Tor…",
                es = "Probando puentes WebTunnel de Tor…",
                ru = "Проверка мостов WebTunnel Tor…",
                zh = "正在探测 Tor WebTunnel 网桥…",
            )
            kind == KIND_TOR && stage == ConnectStage.Handshake -> trRuntime(
                en = "Bootstrapping the Tor network…",
                fa = "بوت‌استرپ شبکه Tor…",
                ar = "جارٍ إقلاع شبكة Tor…",
                es = "Iniciando la red Tor…",
                ru = "Бутстрап сети Tor…",
                zh = "正在引导 Tor 网络…",
            )
            kind == KIND_LANTERN && stage == ConnectStage.ConfigFetch -> trRuntime(
                en = "Fetching Lantern config and server list…",
                fa = "دریافت تنظیمات و فهرست سرورهای Lantern…",
                ar = "جارٍ جلب إعدادات Lantern وقائمة خوادمه…",
                es = "Obteniendo la configuración y servidores de Lantern…",
                ru = "Получение конфигурации и серверов Lantern…",
                zh = "正在获取 Lantern 配置和服务器列表…",
            )
            kind == KIND_LANTERN && stage == ConnectStage.LocationSelect -> trRuntime(
                en = "Connecting to the picked Lantern location…",
                fa = "اتصال به لوکیشن انتخاب‌شده Lantern…",
                ar = "جارٍ الاتصال بموقع Lantern المختار…",
                es = "Conectando a la ubicación elegida de Lantern…",
                ru = "Подключение к выбранной локации Lantern…",
                zh = "正在连接所选 Lantern 位置…",
            )
            kind == KIND_NARCIC_TG && stage == ConnectStage.CoreStart -> trRuntime(
                en = "Starting the Narcic TG gateway…",
                fa = "راه‌اندازی دروازه Narcic TG…",
                ar = "جارٍ تشغيل بوابة Narcic TG…",
                es = "Iniciando la puerta Narcic TG…",
                ru = "Запуск шлюза Narcic TG…",
                zh = "正在启动 Narcic TG 网关…",
            )
            kind == KIND_NARCIC_TG && stage == ConnectStage.Listener -> trRuntime(
                en = "Opening the local MTProto and SOCKS5 ports…",
                fa = "باز کردن پورت‌های محلی MTProto و SOCKS5…",
                ar = "جارٍ فتح منافذ MTProto و SOCKS5 المحلية…",
                es = "Abriendo los puertos locales MTProto y SOCKS5…",
                ru = "Открытие локальных портов MTProto и SOCKS5…",
                zh = "正在打开本地 MTProto 与 SOCKS5 端口…",
            )
            kind == KIND_NARCIC_TG && stage == ConnectStage.Dial -> trRuntime(
                en = "Handshaking the WebSocket uplink to Telegram DCs…",
                fa = "دست‌دهی آپلینک WebSocket با دیتاسنترهای تلگرام…",
                ar = "جارٍ مصافحة وصلة WebSocket مع مراكز بيانات تيليجرام…",
                es = "Handshake WebSocket con los centros de datos de Telegram…",
                ru = "WebSocket-хендшейк с дата-центрами Telegram…",
                zh = "正在与 Telegram 数据中心进行 WebSocket 握手…",
            )
            kind == KIND_NARCIC_TG && stage == ConnectStage.PingVerify -> trRuntime(
                en = "Measuring the real ping of Telegram DCs…",
                fa = "اندازه‌گیری پینگ واقعی دیتاسنترهای تلگرام…",
                ar = "جارٍ قياس البينغ الحقيقي لمراكز بيانات تيليجرام…",
                es = "Midiendo el ping real de los centros de datos de Telegram…",
                ru = "Измерение реального пинга дата-центров Telegram…",
                zh = "正在测量 Telegram 数据中心的真实延迟…",
            )
            kind == KIND_NARCIC_TG && stage == ConnectStage.Tunnel -> trRuntime(
                en = "Narcic TG gateway is up for Telegram…",
                fa = "دروازه Narcic TG برای تلگرام آماده شد…",
                ar = "بوابة Narcic TG جاهزة لتيليجرام…",
                es = "La puerta Narcic TG está lista para Telegram…",
                ru = "Шлюз Narcic TG готов для Telegram…",
                zh = "Narcic TG 网关已为 Telegram 就绪…",
            )
            kind == KIND_PSIPHON && stage == ConnectStage.Dial -> trRuntime(
                en = "Finding and connecting to a Psiphon server…",
                fa = "جست‌وجو و اتصال به سرورهای Psiphon…",
                ar = "جارٍ البحث عن خادم Psiphon والاتصال به…",
                es = "Buscando y conectando a un servidor Psiphon…",
                ru = "Поиск и подключение к серверу Psiphon…",
                zh = "正在查找并连接 Psiphon 服务器…",
            )
            kind == KIND_WARP && stage == ConnectStage.Dial -> trRuntime(
                en = "WireGuard handshake with Cloudflare WARP…",
                fa = "دست‌دهی WireGuard با Cloudflare WARP…",
                ar = "مصافحة WireGuard مع Cloudflare WARP…",
                es = "Handshake WireGuard con Cloudflare WARP…",
                ru = "WireGuard-хендшейк с Cloudflare WARP…",
                zh = "正在与 Cloudflare WARP 进行 WireGuard 握手…",
            )
            kind == KIND_WARP && stage == ConnectStage.Handshake -> trRuntime(
                en = "Connecting Psiphon through WARP…",
                fa = "اتصال Psiphon از روی WARP…",
                ar = "جارٍ توصيل Psiphon عبر WARP…",
                es = "Conectando Psiphon vía WARP…",
                ru = "Подключение Psiphon через WARP…",
                zh = "正在通过 WARP 连接 Psiphon…",
            )
            kind == KIND_URNW && stage == ConnectStage.Providers -> trRuntime(
                en = "Finding URnetwork providers…",
                fa = "یافتن ارائه‌دهنده‌های URnetwork…",
                ar = "جارٍ البحث عن مزوّدي URnetwork…",
                es = "Buscando proveedores de URnetwork…",
                ru = "Поиск провайдеров URnetwork…",
                zh = "正在查找 URnetwork 节点…",
            )
            kind == KIND_URNW && stage == ConnectStage.DataVerify -> trRuntime(
                en = "Testing the real URnetwork data path…",
                fa = "آزمایش مسیر واقعی داده URnetwork…",
                ar = "جارٍ اختبار مسار بيانات URnetwork الحقيقي…",
                es = "Probando la ruta de datos real de URnetwork…",
                ru = "Проверка реального канала данных URnetwork…",
                zh = "正在测试 URnetwork 真实数据通道…",
            )
            kind == KIND_AETHER && stage == ConnectStage.Account -> trRuntime(
                en = "Registering WARP keys for Aether…",
                fa = "ثبت کلیدهای WARP برای Aether…",
                ar = "جارٍ تسجيل مفاتيح WARP لـ Aether…",
                es = "Registrando claves WARP para Aether…",
                ru = "Регистрация ключей WARP для Aether…",
                zh = "正在为 Aether 注册 WARP 密钥…",
            )
            kind == KIND_PROTON && stage == ConnectStage.Account -> trRuntime(
                en = "Checking the Proton guest/account session…",
                fa = "بررسی نشست مهمان/حساب Proton…",
                ar = "جارٍ التحقق من جلسة ضيف/حساب Proton…",
                es = "Comprobando la sesión de invitado/cuenta Proton…",
                ru = "Проверка гостевой сессии/аккаунта Proton…",
                zh = "正在检查 Proton 访客/账户会话…",
            )
            kind == KIND_PROTON && stage == ConnectStage.ConfigFetch -> trRuntime(
                en = "Fetching free Proton servers…",
                fa = "دریافت سرورهای رایگان Proton…",
                ar = "جارٍ جلب خوادم Proton المجانية…",
                es = "Obteniendo servidores gratuitos de Proton…",
                ru = "Получение бесплатных серверов Proton…",
                zh = "正在获取 Proton 免费服务器…",
            )
            kind == KIND_PROTON && stage == ConnectStage.CoreStart -> trRuntime(
                en = "Starting the Proton Stealth relay…",
                fa = "راه‌اندازی رله Stealth پروتون…",
                ar = "جارٍ تشغيل مرحّل Proton Stealth…",
                es = "Iniciando el relé Stealth de Proton…",
                ru = "Запуск реле Proton Stealth…",
                zh = "正在启动 Proton Stealth 中继…",
            )
            kind == KIND_ARGO && stage == ConnectStage.Prepare -> trRuntime(
                en = "Preparing the Argo config and fallback servers…",
                fa = "آماده‌سازی پیکربندی Argo و سرورهای جایگزین…",
                ar = "جارٍ تجهيز إعدادات Argo والخوادم الاحتياطية…",
                es = "Preparando la configuración Argo y servidores alternativos…",
                ru = "Подготовка конфигурации Argo и запасных серверов…",
                zh = "正在准备 Argo 配置和备用服务器…",
            )
            engine.contains("Windscribe", ignoreCase = true) && stage == ConnectStage.Prepare -> trRuntime(
                en = "Getting the Windscribe session, server list and WireGuard key…",
                fa = "دریافت نشست، فهرست سرورها و کلید WireGuard از Windscribe…",
                ar = "جارٍ الحصول على جلسة Windscribe وقائمة الخوادم ومفتاح WireGuard…",
                es = "Obteniendo sesión, servidores y clave WireGuard de Windscribe…",
                ru = "Получение сессии, серверов и ключа WireGuard Windscribe…",
                zh = "正在获取 Windscribe 会话、服务器列表和 WireGuard 密钥…",
            )
            (kind == KIND_DNS_TUNNEL || kind == KIND_MASTERDNS || kind == KIND_WHITEDNS) &&
                stage == ConnectStage.DataVerify -> trRuntime(
                en = "Testing DNS resolvers…",
                fa = "آزمایش رزولورهای DNS…",
                ar = "جارٍ اختبار محلّلات DNS…",
                es = "Probando resolvedores DNS…",
                ru = "Проверка DNS-резолверов…",
                zh = "正在测试 DNS 解析器…",
            )
            kind == KIND_CROSS_CHAIN && stage == ConnectStage.Dial -> trRuntime(
                en = "Connecting the outer carrier…",
                fa = "اتصال حامل بیرونی زنجیره…",
                ar = "جارٍ توصيل الحامل الخارجي…",
                es = "Conectando el portador externo…",
                ru = "Подключение внешнего носителя…",
                zh = "正在连接外层载体…",
            )
            kind == KIND_CROSS_CHAIN && stage == ConnectStage.Handshake -> trRuntime(
                en = "Connecting the inner engine through the carrier…",
                fa = "اتصال موتور داخلی از روی حامل…",
                ar = "جارٍ توصيل المحرك الداخلي عبر الحامل…",
                es = "Conectando el motor interno vía el portador…",
                ru = "Подключение внутреннего движка через носитель…",
                zh = "正在通过载体连接内层引擎…",
            )
            else -> null
        }
        if (special != null) return special
        return when (stage) {
            ConnectStage.Prepare -> trRuntime(
                en = "Preparing the $engine config…",
                fa = "آماده‌سازی پیکربندی $engine…",
                ar = "جارٍ تجهيز إعدادات $engine…",
                es = "Preparando la configuración de $engine…",
                ru = "Подготовка конфигурации $engine…",
                zh = "正在准备 $engine 配置…",
            )
            ConnectStage.Permission -> trRuntime(
                en = "Getting VPN permission from Android…",
                fa = "دریافت مجوز VPN از اندروید…",
                ar = "جارٍ الحصول على إذن VPN من Android…",
                es = "Obteniendo permiso VPN de Android…",
                ru = "Получение разрешения VPN от Android…",
                zh = "正在获取 Android VPN 权限…",
            )
            ConnectStage.Interface -> trRuntime(
                en = "Creating the VPN tunnel interface…",
                fa = "ساخت رابط تونل VPN…",
                ar = "جارٍ إنشاء واجهة نفق VPN…",
                es = "Creando la interfaz del túnel VPN…",
                ru = "Создание интерфейса VPN-туннеля…",
                zh = "正在创建 VPN 隧道接口…",
            )
            ConnectStage.CoreStart -> trRuntime(
                en = "Starting the $engine core…",
                fa = "راه‌اندازی هسته $engine…",
                ar = "جارٍ تشغيل نواة $engine…",
                es = "Iniciando el núcleo de $engine…",
                ru = "Запуск ядра $engine…",
                zh = "正在启动 $engine 内核…",
            )
            ConnectStage.Account -> trRuntime(
                en = "Checking the $engine account…",
                fa = "بررسی حساب $engine…",
                ar = "جارٍ التحقق من حساب $engine…",
                es = "Comprobando la cuenta de $engine…",
                ru = "Проверка аккаунта $engine…",
                zh = "正在检查 $engine 账户…",
            )
            ConnectStage.ConfigFetch -> trRuntime(
                en = "Fetching the $engine server list…",
                fa = "دریافت فهرست سرورهای $engine…",
                ar = "جارٍ جلب قائمة خوادم $engine…",
                es = "Obteniendo la lista de servidores de $engine…",
                ru = "Получение списка серверов $engine…",
                zh = "正在获取 $engine 服务器列表…",
            )
            ConnectStage.LocationSelect -> trRuntime(
                en = "Applying the picked $engine location…",
                fa = "اعمال لوکیشن انتخاب‌شده $engine…",
                ar = "جارٍ تطبيق موقع $engine المختار…",
                es = "Aplicando la ubicación elegida de $engine…",
                ru = "Применение выбранной локации $engine…",
                zh = "正在应用所选 $engine 位置…",
            )
            ConnectStage.Scan -> trRuntime(
                en = "Probing $engine servers…",
                fa = "آزمایش سرورهای $engine…",
                ar = "جارٍ اختبار خوادم $engine…",
                es = "Probando servidores de $engine…",
                ru = "Проверка серверов $engine…",
                zh = "正在探测 $engine 服务器…",
            )
            ConnectStage.Dial -> trRuntime(
                en = "Connecting to the $engine server…",
                fa = "اتصال به سرور $engine…",
                ar = "جارٍ الاتصال بخادم $engine…",
                es = "Conectando al servidor de $engine…",
                ru = "Подключение к серверу $engine…",
                zh = "正在连接 $engine 服务器…",
            )
            ConnectStage.Handshake -> trRuntime(
                en = "Secure handshake with the server…",
                fa = "برقراری دست‌دهی امن با سرور…",
                ar = "مصافحة آمنة مع الخادم…",
                es = "Handshake seguro con el servidor…",
                ru = "Безопасный хендшейк с сервером…",
                zh = "正在与服务器进行安全握手…",
            )
            ConnectStage.Providers -> trRuntime(
                en = "Finding $engine providers…",
                fa = "یافتن ارائه‌دهنده‌های $engine…",
                ar = "جارٍ البحث عن مزوّدي $engine…",
                es = "Buscando proveedores de $engine…",
                ru = "Поиск провайдеров $engine…",
                zh = "正在查找 $engine 节点…",
            )
            ConnectStage.Listener -> trRuntime(
                en = "Waiting for the $engine local port…",
                fa = "در انتظار آماده‌شدن درگاه محلی $engine…",
                ar = "بانتظار منفذ $engine المحلي…",
                es = "Esperando el puerto local de $engine…",
                ru = "Ожидание локального порта $engine…",
                zh = "等待 $engine 本地端口…",
            )
            ConnectStage.DataVerify -> trRuntime(
                en = "Testing real traffic through the tunnel…",
                fa = "آزمایش عبور واقعی ترافیک از تونل…",
                ar = "جارٍ اختبار مرور البيانات الحقيقي عبر النفق…",
                es = "Probando tráfico real por el túnel…",
                ru = "Проверка реального трафика через туннель…",
                zh = "正在测试隧道真实流量…",
            )
            ConnectStage.PingVerify -> trRuntime(
                en = "Measuring the real server ping…",
                fa = "اندازه‌گیری پینگ واقعی سرور…",
                ar = "جارٍ قياس البينغ الحقيقي للخادم…",
                es = "Midiendo el ping real del servidor…",
                ru = "Измерение реального пинга сервера…",
                zh = "正在测量服务器真实延迟…",
            )
            ConnectStage.Front -> trRuntime(
                en = "Starting the internal routing front…",
                fa = "راه‌اندازی مسیریاب داخلی…",
                ar = "جارٍ تشغيل الموجّه الداخلي…",
                es = "Iniciando el enrutador interno…",
                ru = "Запуск внутреннего маршрутизирующего фронта…",
                zh = "正在启动内部路由前端…",
            )
            ConnectStage.Tunnel -> trRuntime(
                en = "Bringing the tunnel up…",
                fa = "برقراری تونل و اتصال رابط به موتور…",
                ar = "جارٍ إقامة النفق…",
                es = "Levantando el túnel…",
                ru = "Поднятие туннеля…",
                zh = "正在建立隧道…",
            )
            ConnectStage.Verify -> trRuntime(
                en = "Final connection check…",
                fa = "بررسی نهایی اتصال…",
                ar = "فحص أخير للاتصال…",
                es = "Comprobación final de la conexión…",
                ru = "Финальная проверка подключения…",
                zh = "正在做最终连接检查…",
            )
        }
    }
}
