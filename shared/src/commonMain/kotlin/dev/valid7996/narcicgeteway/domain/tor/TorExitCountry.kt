package dev.valid7996.narcicgeteway.domain.tor

import dev.valid7996.narcicgeteway.domain.i18n.AppI18n
import dev.valid7996.narcicgeteway.domain.i18n.AppLang

expect fun isoCountryCodes(): Set<String>
expect fun isoCountryDisplayName(code: String, langCode: String): String

object TorExitCountry {
    const val AUTOMATIC = ""

    val FAST_EXIT_CODES = listOf("de", "nl", "ch", "at", "fr", "se", "pl", "gb")
    val FAST_EXIT_NODES: String = FAST_EXIT_CODES.joinToString(",") { "{$it}" }

    val RECOMMENDED: List<String> = listOf(
        "de", "nl", "us", "fr", "gb", "ch", "se", "ca", "at", "pl",
        "fi", "ro", "bg", "cz", "es", "it", "ua", "sg", "jp", "au",
    )

    private val isoCodes: Set<String> by lazy { isoCountryCodes() }
    val allCodes: List<String> by lazy { isoCodes.sorted() }

    fun normalize(code: String?): String {
        val trimmed = code?.trim()?.lowercase().orEmpty()
        return if (trimmed.length == 2 && trimmed in isoCodes) trimmed else AUTOMATIC
    }

    fun isAutomatic(code: String?): Boolean = normalize(code).isEmpty()

    fun displayName(code: String, persian: Boolean): String {
        val lang = if (persian) AppLang.FA else AppLang.EN
        return displayName(code, lang)
    }

    fun displayName(code: String, lang: AppLang = AppI18n.current()): String {
        val normalized = normalize(code)
        if (normalized.isEmpty()) return ""
        return isoCountryDisplayName(normalized, lang.code).ifBlank { normalized.uppercase() }
    }

    fun matches(code: String, query: String): Boolean {
        val needle = query.trim()
        if (needle.isBlank()) return true
        if (code.contains(needle, ignoreCase = true)) return true
        val current = AppI18n.current()
        return displayName(code, AppLang.EN).contains(needle, ignoreCase = true) ||
            displayName(code, AppLang.FA).contains(needle, ignoreCase = true) ||
            (current != AppLang.EN && current != AppLang.FA && displayName(code, current).contains(needle, ignoreCase = true))
    }

    fun controlCommands(countryCode: String, strict: Boolean, fastExit: Boolean = false): List<String> {
        val normalized = normalize(countryCode)
        if (normalized.isEmpty() && fastExit) {
            return listOf(
                """SETCONF ExitNodes="$FAST_EXIT_NODES"""",
                "SETCONF StrictNodes=0",
                "SIGNAL NEWNYM",
            )
        }
        return if (normalized.isEmpty()) {
            listOf("RESETCONF ExitNodes StrictNodes", "SIGNAL NEWNYM")
        } else {
            val strictBit = if (strict) 1 else 0
            listOf(
                """SETCONF ExitNodes="{$normalized}"""",
                "SETCONF StrictNodes=$strictBit",
                "SIGNAL NEWNYM",
            )
        }
    }

    fun exitNodesConfigured(getConfBody: String, countryCode: String, fastExit: Boolean = false): Boolean {
        val normalized = normalize(countryCode)
        val body = getConfBody.lowercase()
        if (normalized.isEmpty() && fastExit) {
            return FAST_EXIT_CODES.all { body.contains("{$it}") }
        }
        if (normalized.isEmpty()) {
            return !body.contains("exitnodes={") && !Regex("exitnodes=.+").containsMatchIn(body)
        }
        return body.contains("{$normalized}")
    }
}
