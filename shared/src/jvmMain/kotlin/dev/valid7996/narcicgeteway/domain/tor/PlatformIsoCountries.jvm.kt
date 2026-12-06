package dev.valid7996.narcicgeteway.domain.tor

import java.util.Locale

actual fun isoCountryCodes(): Set<String> =
    Locale.getISOCountries().map { it.lowercase(Locale.US) }.toSet()

actual fun isoCountryDisplayName(code: String, persian: Boolean): String {
    val locale = if (persian) Locale("fa") else Locale.ENGLISH
    return Locale("", code.uppercase(Locale.US)).getDisplayCountry(locale)
}
