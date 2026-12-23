package dev.valid7996.narcicgeteway.domain.tor

import java.util.Locale

actual fun isoCountryCodes(): Set<String> =
    Locale.getISOCountries().map { it.lowercase(Locale.US) }.toSet()

actual fun isoCountryDisplayName(code: String, langCode: String): String {
    val locale = Locale.forLanguageTag(langCode.ifBlank { "en" })
    return Locale("", code.uppercase(Locale.US)).getDisplayCountry(locale)
}
