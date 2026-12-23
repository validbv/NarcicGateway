package dev.valid7996.narcicgeteway.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NrgSecureTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,

    accentColor: Int = 0,
    amoledBlack: Boolean = false,
    themeProfileId: String? = null,

    languageTag: String = "en",

    fontScale: Float = 1f,
    content: @Composable () -> Unit,
) {
    val base: ColorScheme =
        (if (dynamicColor) dynamicColorSchemeOrNull(darkTheme) else null)
            ?: if (darkTheme) DarkColors else LightColors

    val colorScheme = if (dynamicColor) {
        base.let { if (amoledBlack) it.amoled(darkTheme) else it }
    } else {
        base.withThemeProfile(themeProfileId, accentColor, darkTheme)
            .let { if (amoledBlack) it.amoled(darkTheme) else it }
    }

    val density = LocalDensity.current
    val scaled = remember(density, fontScale) {
        if (fontScale == 1f) density else Density(density.density, density.fontScale * fontScale)
    }
    val layoutDirection = if (languageTag.startsWith("fa") || languageTag.startsWith("ar")) {
        androidx.compose.ui.unit.LayoutDirection.Rtl
    } else {
        androidx.compose.ui.unit.LayoutDirection.Ltr
    }
    val appLang = remember(languageTag) {
        dev.valid7996.narcicgeteway.domain.i18n.AppI18n.setLanguageTag(languageTag)
        runCatching {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag(languageTag))
        }
        dev.valid7996.narcicgeteway.domain.i18n.AppI18n.parseTag(languageTag)
    }
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        shapes = NrgShapes,
        typography = typographyFor(languageTag),
    ) {
        androidx.compose.runtime.key(appLang) {
            CompositionLocalProvider(
                LocalDensity provides scaled,
                androidx.compose.ui.platform.LocalLayoutDirection provides layoutDirection,
                dev.valid7996.narcicgeteway.domain.i18n.LocalAppLang provides appLang,
                content = content,
            )
        }
    }
}

@Composable
expect fun dynamicColorSchemeOrNull(darkTheme: Boolean): ColorScheme?
