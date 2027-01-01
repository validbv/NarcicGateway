package dev.valid7996.narcicgeteway

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.valid7996.narcicgeteway.data.settings.SettingsRepository
import dev.valid7996.narcicgeteway.domain.model.AnimationMode
import dev.valid7996.narcicgeteway.domain.model.AppLanguage
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.EnginesLayout
import dev.valid7996.narcicgeteway.domain.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StartupPermutationsRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun activityLaunchesAcrossAllPermutationsAndNavigatesTabs() {
        val app = ApplicationProvider.getApplicationContext<NrgSecureApp>()
        val repo = app.container.settingsRepository

        val activityCases = listOf(
            AppSettings(onboardingVersion = 0, themeMode = ThemeMode.System, dynamicColor = false, language = AppLanguage.System, animationMode = AnimationMode.Normal, animationModeExplicit = false),
            AppSettings(onboardingVersion = 0, themeMode = ThemeMode.Light, dynamicColor = false, language = AppLanguage.Persian, animationMode = AnimationMode.Medium, animationModeExplicit = true),
            AppSettings(onboardingVersion = 0, themeMode = ThemeMode.Dark, dynamicColor = false, amoledBlack = true, language = AppLanguage.English, animationMode = AnimationMode.Off, animationModeExplicit = true),
            AppSettings(onboardingVersion = 1, themeMode = ThemeMode.System, dynamicColor = false, amoledBlack = false, language = AppLanguage.System, animationMode = AnimationMode.Normal),
            AppSettings(onboardingVersion = 1, themeMode = ThemeMode.Light, dynamicColor = false, amoledBlack = false, language = AppLanguage.Persian, animationMode = AnimationMode.Off),
            AppSettings(onboardingVersion = 1, themeMode = ThemeMode.Dark, dynamicColor = true, amoledBlack = false, language = AppLanguage.English, animationMode = AnimationMode.Normal, showConnectionLines = false),
            AppSettings(onboardingVersion = 1, themeMode = ThemeMode.Dark, dynamicColor = false, amoledBlack = true, language = AppLanguage.Persian, animationMode = AnimationMode.Normal, heroCustomBackgroundPath = "/nonexistent/bg.jpg"),
        )

        for (c in activityCases) {
            repo.update { c }
            val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
            composeRule.waitForIdle()

            if (c.onboardingVersion == 1 && c.language == AppLanguage.Persian && c.themeMode == ThemeMode.Dark && c.amoledBlack) {
                composeRule.onNodeWithText("سرورها").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithText("تنظیمات").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithText("خانه").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithContentDescription("لاگ‌ها").performClick()
                composeRule.waitForIdle()
            }

            controller.pause().stop().destroy()
            val crashLog = File(app.filesDir, "last_crash.log")
            assertFalse("Crash log during MainActivity launch ($c): ${if (crashLog.exists()) crashLog.readText() else ""}", crashLog.exists())
        }
    }

    @Test
    @Config(sdk = [24])
    fun activityLaunchesOnMinSdk24() {
        val app = ApplicationProvider.getApplicationContext<NrgSecureApp>()
        val repo = app.container.settingsRepository
        repo.update {
            AppSettings(onboardingVersion = 0, themeMode = ThemeMode.System, dynamicColor = false, language = AppLanguage.Persian)
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        composeRule.waitForIdle()
        controller.pause().stop().destroy()

        repo.update {
            AppSettings(onboardingVersion = 1, themeMode = ThemeMode.Dark, dynamicColor = false, amoledBlack = true, language = AppLanguage.Persian)
        }
        val controller2 = Robolectric.buildActivity(MainActivity::class.java).setup()
        composeRule.waitForIdle()
        controller2.pause().stop().destroy()

        val crashLog = File(app.filesDir, "last_crash.log")
        assertFalse("Crash log on SDK 24: ${if (crashLog.exists()) crashLog.readText() else ""}", crashLog.exists())
    }

    @Test
    fun enginesLayoutPersistsAcrossFreshSettingsRepositoryInit() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("nrg_settings", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val repo = SettingsRepository(ctx)
        assertEquals(EnginesLayout.TwoColumns, repo.settings.value.enginesLayout)

        repo.update { it.copy(enginesLayout = EnginesLayout.SingleColumn) }
        assertEquals(
            EnginesLayout.SingleColumn,
            SettingsRepository(ctx).settings.value.enginesLayout,
        )

        repo.update { it.copy(enginesLayout = EnginesLayout.TwoColumns) }
        assertEquals(
            EnginesLayout.TwoColumns,
            SettingsRepository(ctx).settings.value.enginesLayout,
        )
    }

    @Test
    fun legacyPrefsAndAiSettingsPreservedAcrossFreshSettingsRepositoryInit() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("nrg_settings", Context.MODE_PRIVATE)
        prefs.edit().clear()
            .putString("animation_mode", "Slow")
            .putString("theme_profile_id", "blossom")
            .putString("hero_custom_bg_path", "/nonexistent/custom_bg.jpg")
            .putString("ai_settings", """{"enabled":true,"provider":"OPENAI","models":{"OPENAI":"gpt-4o"}}""")
            .commit()

        val repo = SettingsRepository(ctx)
        val s = repo.settings.value
        assertEquals(AnimationMode.Medium, s.animationMode)
        assertNull(s.heroCustomBackgroundPath)
        assertTrue(s.ai.enabled)
        assertEquals("gpt-4o", s.ai.model())
    }
}
