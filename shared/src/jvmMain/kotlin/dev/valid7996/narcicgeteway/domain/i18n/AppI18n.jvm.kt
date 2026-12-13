package dev.valid7996.narcicgeteway.domain.i18n

import java.util.Locale

actual fun systemLanguageCode(): String = Locale.getDefault().language.ifBlank { "en" }
