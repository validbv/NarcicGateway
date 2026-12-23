package dev.valid7996.narcicgeteway.domain.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The 6 explicitly supported application languages.
 */
enum class AppLang(val code: String) {
    EN("en"),
    FA("fa"),
    AR("ar"),
    ES("es"),
    RU("ru"),
    ZH("zh"),
    ;

    val isRtl: Boolean get() = this == FA || this == AR
}

val LocalAppLang = staticCompositionLocalOf { AppLang.EN }

expect fun systemLanguageCode(): String

object AppI18n {
    @kotlin.concurrent.Volatile
    private var activeLang: AppLang? = null

    fun setLanguageTag(tag: String?) {
        activeLang = tag?.takeIf { it.isNotBlank() }?.let(::parseTag)
    }

    fun parseTag(tag: String): AppLang {
        val code = tag.trim().lowercase().substringBefore('-').substringBefore('_')
        return when (code) {
            "fa", "pes", "prs" -> AppLang.FA
            "ar" -> AppLang.AR
            "es" -> AppLang.ES
            "ru" -> AppLang.RU
            "zh" -> AppLang.ZH
            else -> AppLang.EN
        }
    }

    fun current(): AppLang = activeLang ?: parseTag(systemLanguageCode())

    val isPersian: Boolean get() = current() == AppLang.FA

    fun pick(
        lang: AppLang,
        en: String,
        fa: String,
        ar: String,
        es: String,
        ru: String,
        zh: String,
    ): String = when (lang) {
        AppLang.EN -> en
        AppLang.FA -> fa
        AppLang.AR -> ar
        AppLang.ES -> es
        AppLang.RU -> ru
        AppLang.ZH -> zh
    }
}

@Composable
fun tr(
    en: String,
    fa: String,
    ar: String,
    es: String,
    ru: String,
    zh: String,
): String = AppI18n.pick(LocalAppLang.current, en = en, fa = fa, ar = ar, es = es, ru = ru, zh = zh)

fun trRuntime(
    en: String,
    fa: String,
    ar: String,
    es: String,
    ru: String,
    zh: String,
): String = AppI18n.pick(AppI18n.current(), en = en, fa = fa, ar = ar, es = es, ru = ru, zh = zh)
