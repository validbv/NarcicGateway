package dev.valid7996.narcicgeteway.ui.tor

import dev.valid7996.narcicgeteway.domain.tor.TorPhase

object TorStatusCopy {
    private val batchPattern = Regex(
        """WebTunnel batch (\d+)/(\d+)\s*·\s*(\d+) bridge""",
    )

    fun bootstrapHint(percent: Int, persian: Boolean): String =
        if (persian) "راه‌اندازی Tor $percent%" else "Tor bootstrap $percent%"

    fun connectingHint(
        persian: Boolean,
        percent: Int,
        phase: TorPhase,
        detail: String,
    ): String = when {
        percent in 1..99 -> bootstrapHint(percent, persian)
        persian -> persianDetail(detail, phase)
        else -> englishDetail(detail, phase)
    }

    fun errorHint(persian: Boolean, detail: String): String? {
        if (detail.isBlank()) return null
        return if (persian) persianDetail(detail, TorPhase.FAILED) else detail
    }

    private fun englishDetail(detail: String, phase: TorPhase): String {
        val trimmed = detail.trim()
        if (trimmed.isNotEmpty()) return trimmed
        return if (phase == TorPhase.BRIDGING) "Applying WebTunnel bridge" else "Starting Tor / WebTunnel"
    }

    private fun persianDetail(detail: String, phase: TorPhase): String {
        val trimmed = detail.trim()
        batchPattern.find(trimmed)?.let { match ->
            val current = match.groupValues[1]
            val total = match.groupValues[2]
            val count = match.groupValues[3]
            return "دسته $current/$total · $count بریج WebTunnel"
        }
        return when {
            trimmed.startsWith("Checking WebTunnel") ->
                "در حال بررسی پل‌های WebTunnel"
            trimmed.startsWith("Starting Tor") ->
                "در حال شروع Tor"
            trimmed.startsWith("Routing device") ->
                "در حال عبور ترافیک از Tor"
            trimmed.startsWith("Bootstrapping Tor") ->
                bootstrapHint(percentFromDetail(trimmed), persian = true)
            trimmed.startsWith("Tor circuit is ready") || trimmed.startsWith("Tor / WebTunnel ready") ->
                "Tor آماده است"
            trimmed.isNotEmpty() -> trimmed
            phase == TorPhase.BRIDGING -> "در حال اعمال پل WebTunnel"
            else -> "در حال شروع Tor"
        }
    }

    private fun percentFromDetail(detail: String): Int =
        Regex("""(\d+)%""").find(detail)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 99) ?: 0
}
