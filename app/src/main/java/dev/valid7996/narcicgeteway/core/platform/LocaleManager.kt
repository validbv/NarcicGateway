package dev.valid7996.narcicgeteway.core.platform

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import java.util.Locale

object LocaleManager {
    fun wrap(context: Context, languageTag: String?): Context {
        if (languageTag.isNullOrEmpty()) {
            restoreSystemDefault()
            return context
        }
        val locale = Locale.forLanguageTag(languageTag)
        pinProcessDefault(locale)
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        config.setLocales(LocaleList(locale))
        @Suppress("DEPRECATION")
        runCatching { context.resources.updateConfiguration(config, context.resources.displayMetrics) }
        return context.createConfigurationContext(config)
    }

    fun reassert(languageTag: String?) {
        dev.valid7996.narcicgeteway.domain.i18n.AppI18n.setLanguageTag(languageTag)
        if (languageTag.isNullOrEmpty()) restoreSystemDefault()
        else pinProcessDefault(Locale.forLanguageTag(languageTag))
    }

    fun applySystemLocale(context: Context, languageTag: String?) {
        reassert(languageTag)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val lm = context.getSystemService(android.app.LocaleManager::class.java)
                lm?.applicationLocales = if (languageTag.isNullOrEmpty()) {
                    LocaleList.getEmptyLocaleList()
                } else {
                    LocaleList.forLanguageTags(languageTag)
                }
            }
        }
    }

    private fun pinProcessDefault(locale: Locale) {
        Locale.setDefault(locale)
        LocaleList.setDefault(LocaleList(locale))
    }

    private fun restoreSystemDefault() {
        val systemLocales = Resources.getSystem().configuration.locales
        if (!systemLocales.isEmpty) {
            LocaleList.setDefault(systemLocales)
            Locale.setDefault(systemLocales[0])
        }
    }
}
