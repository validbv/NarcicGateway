package dev.valid7996.narcicgeteway.ui.tor

import dev.valid7996.narcicgeteway.domain.i18n.AppI18n
import dev.valid7996.narcicgeteway.domain.i18n.AppLang
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.tor.TorPhase

object TorStatusCopy {
    private val batchPattern = Regex(
        """WebTunnel batch (\d+)/(\d+)\s*·\s*(\d+) bridge""",
    )

    fun bootstrapHint(percent: Int, persian: Boolean = AppI18n.isPersian): String {
        val lang = if (!persian && AppI18n.current() == AppLang.FA) AppLang.EN else AppI18n.current()
        return AppI18n.pick(
            lang = lang,
            en = "Tor bootstrap $percent%",
            fa = "راه‌اندازی Tor $percent%",
            ar = "تمهيد Tor $percent%",
            es = "Arranque Tor $percent%",
            ru = "Запуск Tor $percent%",
            zh = "Tor 启动中 $percent%",
        )
    }

    fun connectingHint(
        persian: Boolean = AppI18n.isPersian,
        percent: Int,
        phase: TorPhase,
        detail: String,
    ): String {
        val lang = if (!persian && AppI18n.current() == AppLang.FA) AppLang.EN else AppI18n.current()
        return when {
            percent in 1..99 -> bootstrapHint(percent, lang == AppLang.FA)
            else -> localizedDetail(detail, phase, lang)
        }
    }

    fun errorHint(persian: Boolean = AppI18n.isPersian, detail: String): String? {
        if (detail.isBlank()) return null
        val lang = if (!persian && AppI18n.current() == AppLang.FA) AppLang.EN else AppI18n.current()
        return localizedDetail(detail, TorPhase.FAILED, lang)
    }

    private fun localizedDetail(detail: String, phase: TorPhase, lang: AppLang): String {
        val trimmed = detail.trim()
        batchPattern.find(trimmed)?.let { match ->
            val current = match.groupValues[1]
            val total = match.groupValues[2]
            val count = match.groupValues[3]
            return AppI18n.pick(
                lang = lang,
                en = "WebTunnel batch $current/$total · $count bridge(s)",
                fa = "دسته $current/$total · $count بریج WebTunnel",
                ar = "دفعة WebTunnel $current/$total · $count جسور",
                es = "Lote WebTunnel $current/$total · $count puente(s)",
                ru = "Пакет WebTunnel $current/$total · $count мост(ов)",
                zh = "WebTunnel 批次 $current/$total · $count 个网桥",
            )
        }
        return when {
            trimmed.startsWith("Checking WebTunnel") ->
                AppI18n.pick(lang, "Checking WebTunnel bridges", "در حال بررسی پل‌های WebTunnel", "جارٍ فحص جسور WebTunnel", "Comprobando puentes WebTunnel", "Проверка мостов WebTunnel", "正在检查 WebTunnel 网桥")
            trimmed.startsWith("Starting Tor") ->
                AppI18n.pick(lang, "Starting Tor", "در حال شروع Tor", "جارٍ تشغيل Tor", "Iniciando Tor", "Запуск Tor", "正在启动 Tor")
            trimmed.startsWith("Routing device") ->
                AppI18n.pick(lang, "Routing device traffic through Tor", "در حال عبور ترافیک از Tor", "جارٍ تمرير حركة المرور عبر Tor", "Enrutando tráfico por Tor", "Маршрутизация трафика через Tor", "正通过 Tor 路由流量")
            trimmed.startsWith("Bootstrapping Tor") ->
                bootstrapHint(percentFromDetail(trimmed), lang == AppLang.FA)
            trimmed.startsWith("Tor circuit is ready") || trimmed.startsWith("Tor / WebTunnel ready") ->
                AppI18n.pick(lang, "Tor / WebTunnel is ready", "Tor آماده است", "Tor جاهز", "Tor listo", "Tor готов", "Tor 已就绪")
            trimmed.isNotEmpty() -> trimmed
            phase == TorPhase.BRIDGING ->
                AppI18n.pick(lang, "Applying WebTunnel bridge", "در حال اعمال پل WebTunnel", "جارٍ تطبيق جسر WebTunnel", "Aplicando puente WebTunnel", "Применение моста WebTunnel", "正在应用 WebTunnel 网桥")
            else ->
                AppI18n.pick(lang, "Starting Tor / WebTunnel", "در حال شروع Tor", "جارٍ تشغيل Tor", "Iniciando Tor / WebTunnel", "Запуск Tor / WebTunnel", "正在启动 Tor / WebTunnel")
        }
    }

    private fun percentFromDetail(detail: String): Int =
        Regex("""(\d+)%""").find(detail)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 99) ?: 0
}
