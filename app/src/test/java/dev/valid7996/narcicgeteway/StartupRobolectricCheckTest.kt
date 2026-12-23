package dev.valid7996.narcicgeteway

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ActivityScenario
import dev.valid7996.narcicgeteway.domain.model.AnimationMode
import dev.valid7996.narcicgeteway.domain.model.AppLanguage
import dev.valid7996.narcicgeteway.domain.model.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = NrgSecureApp::class)
class StartupRobolectricCheckTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Test
    fun inspectMainActivityTreeAndCrashLog() {
        val ctx = RuntimeEnvironment.getApplication()
        val app = ctx as NrgSecureApp

        val cfg = app.container.configRepository
        cfg.ensureBuiltInTunnelBearServers()
        cfg.ensureBuiltInNarcissusServers()
        cfg.ensureBuiltInUrnetworkServers()
        runBlocking {
            cfg.importPasted("vless://11111111-1111-1111-1111-111111111111@de.example.com:443?security=reality#Germany")
        }
        val firstTb = cfg.profiles.value.firstOrNull { it.isTunnelBear } ?: cfg.profiles.value.firstOrNull()
        if (firstTb != null) cfg.setActive(firstTb.id)

        app.container.settingsRepository.update {
            it.copy(
                language = AppLanguage.Persian,
                themeMode = ThemeMode.Dark,
                dynamicColor = true,
                amoledBlack = true,
                themeProfileId = "noir",
                animationMode = AnimationMode.Normal,
                onboardingVersion = 1,
            )
        }

        ActivityScenario.launch(MainActivity::class.java).use {
            ShadowLooper.idleMainLooper()
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(1_000L)
            composeRule.waitForIdle()
            val tree = runCatching { composeRule.onRoot(useUnmergedTree = true).printToString() }
                .getOrElse { "NO_ROOT: ${it.message}" }
            val crashFile = File(ctx.filesDir, "last_crash.log")
            val crashText = if (crashFile.exists()) crashFile.readText() else "<none>"
            println("=== TREE ===\n$tree\n=== CRASH LOG ===\n$crashText")
        }
    }
}
