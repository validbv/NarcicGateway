@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package dev.valid7996.narcicgeteway.desktop

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.dp
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.model.AnimationMode
import dev.valid7996.narcicgeteway.domain.model.AppLanguage
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.ThemeMode
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import dev.valid7996.narcicgeteway.ui.MainScaffold
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.platform.Platform
import dev.valid7996.narcicgeteway.ui.servers.ServersScreen
import dev.valid7996.narcicgeteway.ui.settings.SettingsScreen
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.MotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.NrgSecureTheme
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.skiko.MainUIDispatcher
import kotlin.test.Test

class UiStartupRenderSmokeTest {
    private class MemStore : KeyValueStore {
        private val s = mutableMapOf<String, String>()
        private val i = mutableMapOf<String, Int>()
        private val b = mutableMapOf<String, Boolean>()
        override fun getString(key: String): String? = s[key]
        override fun putString(key: String, value: String?) {
            if (value == null) s.remove(key) else s[key] = value
        }
        override fun getInt(key: String, default: Int): Int = i[key] ?: default
        override fun putInt(key: String, value: Int) { i[key] = value }
        override fun getBoolean(key: String, default: Boolean): Boolean = b[key] ?: default
        override fun putBoolean(key: String, value: Boolean) { b[key] = value }
        override fun remove(key: String) { s.remove(key); i.remove(key); b.remove(key) }
    }

    private val phonePlatform = object : Platform {
        override val isComputer: Boolean = false
        override fun copyToClipboard(text: String) {}
        override fun readClipboard(): String? = null
        override fun shareText(text: String) {}
        override fun openUri(url: String) {}
        override fun toast(message: String) {}
    }

    private fun renderPhoneScene(
        settings: AppSettings,
        withServers: Boolean,
        screen: String = "scaffold",
    ) {
        val repo = ConfigRepository(MemStore())
        if (withServers) {
            repo.ensureBuiltInNarcissusServers()
            repo.ensureBuiltInUrnetworkServers()
            repo.ensureBuiltInTunnelBearServers()
            runBlocking {
                repo.importPasted("vless://11111111-1111-1111-1111-111111111111@example.com:443?security=reality#TestServer")
            }
        }
        runBlocking { withContext(MainUIDispatcher) {
        val scene = ImageComposeScene(width = 1080, height = 2400) {
            val dark = settings.themeMode != ThemeMode.Light
            val langTag = settings.language.tag ?: "fa"
            NrgSecureTheme(
                darkTheme = dark,
                dynamicColor = settings.dynamicColor,
                accentColor = settings.accentColor,
                amoledBlack = settings.amoledBlack,
                themeProfileId = settings.themeProfileId,
                languageTag = langTag,
                fontScale = settings.uiFontScale.scale,
            ) {
                CompositionLocalProvider(
                    LocalPlatform provides phonePlatform,
                    LocalMotionPolicy provides MotionPolicy(settings.animationMode),
                ) {
                    when (screen) {
                        "servers" -> ServersScreen(
                            repository = repo,
                            contentPadding = PaddingValues(bottom = 80.dp),
                            settings = settings,
                            onUpdateSettings = {},
                            onServerActivated = {},
                        )
                        "settings" -> SettingsScreen(
                            settings = settings,
                            contentPadding = PaddingValues(bottom = 80.dp),
                            onUpdate = {},
                            onLanguage = {},
                            configRepository = repo,
                        )
                        else -> MainScaffold(
                            settings = settings,
                            configRepository = repo,
                            onToggleConnection = {},
                            onActiveServerChanged = {},
                            onUpdateSettings = {},
                            onLanguage = {},
                            aiBridge = null,
                            appVersion = "4.3.3",
                        )
                    }
                }
            }
        }
        try {
            scene.render(0L).close()
            scene.render(50_000_000L).close()
        } finally {
            scene.close()
        }
        } }
    }

    @Test
    fun `fresh install onboarding and all screens render without crash`() {
        val configs = listOf(
            AppSettings(onboardingVersion = 0, language = AppLanguage.Persian, themeMode = ThemeMode.Dark),
            AppSettings(onboardingVersion = 0, language = AppLanguage.English, themeMode = ThemeMode.Light),
            AppSettings(onboardingVersion = 1, language = AppLanguage.Persian, themeMode = ThemeMode.Dark, animationMode = AnimationMode.Normal),
            AppSettings(onboardingVersion = 1, language = AppLanguage.Persian, themeMode = ThemeMode.Light, animationMode = AnimationMode.Medium),
            AppSettings(onboardingVersion = 1, language = AppLanguage.English, themeMode = ThemeMode.Dark, animationMode = AnimationMode.Off, heroCustomBackgroundPath = "/nonexistent/bg.jpg"),
        )
        for (cfg in configs) {
            renderPhoneScene(cfg, withServers = false, screen = "scaffold")
            renderPhoneScene(cfg, withServers = true, screen = "scaffold")
            renderPhoneScene(cfg, withServers = true, screen = "servers")
            renderPhoneScene(cfg, withServers = true, screen = "settings")
        }
    }
}
