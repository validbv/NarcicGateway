package dev.valid7996.narcicgeteway

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.Settings as AndroidSettings
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ApplicationProvider
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.Subscription
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.model.AnimationMode
import dev.valid7996.narcicgeteway.domain.model.AppLanguage
import dev.valid7996.narcicgeteway.domain.model.ThemeMode
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = NrgSecureApp::class)
class InteractiveUiFlowRobolectricTest {

    @After
    fun tearDown() {
        VpnManager.onDisconnected()
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("nrg_settings", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("nrg_configs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun pumpAndDraw(activity: MainActivity, frames: Int = 4, w: Int = 1080, h: Int = 2400) {
        val decor = activity.window.decorView
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        repeat(frames) {
            Shadows.shadowOf(activity.mainLooper).idle()
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
            )
            decor.layout(0, 0, w, h)
            decor.draw(canvas)
        }
        bmp.recycle()
    }

    private fun collectSemanticsNodes(view: View): List<SemanticsNode> {
        val out = mutableListOf<SemanticsNode>()
        fun walkViews(v: View) {
            if (v is ViewRootForTest) {
                fun walkNode(node: SemanticsNode) {
                    out += node
                    node.children.forEach(::walkNode)
                }
                walkNode(v.semanticsOwner.rootSemanticsNode)
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) walkViews(v.getChildAt(i))
            }
        }
        walkViews(view)
        return out
    }

    private fun SemanticsNode.labelText(): String = buildString {
        config.getOrNull(SemanticsProperties.Text)?.forEach { append(it.text).append(' ') }
        config.getOrNull(SemanticsProperties.EditableText)?.let { append(it.text).append(' ') }
        config.getOrNull(SemanticsProperties.ContentDescription)?.forEach { append(it).append(' ') }
    }.trim()

    private fun clickNodeContaining(activity: MainActivity, vararg needles: String, w: Int = 1080, h: Int = 2400): Boolean {
        val nodes = collectSemanticsNodes(activity.window.decorView)
        val match = nodes.firstOrNull { node ->
            val txt = node.labelText()
            node.config.getOrNull(SemanticsActions.OnClick) != null &&
                needles.any { needle -> txt.contains(needle, ignoreCase = true) }
        } ?: return false
        val ok = match.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() ?: false
        pumpAndDraw(activity, frames = 4, w = w, h = h)
        return ok
    }

    private fun seedHeavyUpgrade(context: Context, onboardingVersion: Int, lang: AppLanguage, dark: ThemeMode) {
        val now = System.currentTimeMillis()
        val sub1 = Subscription(
            id = "sub_narcic",
            name = "Narcic Ultra Long Subscription Name Group RTL راست‌به‌چپ",
            url = "https://example.com/sub",
            lastUpdated = now - 60_000L,
            serverCount = 4,
            upload = 10L * 1024 * 1024 * 1024,
            download = 32L * 1024 * 1024 * 1024,
            total = 100L * 1024 * 1024 * 1024,
            expireAt = now + 14L * 86_400_000L,
            title = "Narcic",
        )
        val sub2 = Subscription(
            id = "sub_windscribe",
            name = "Windscribe OpenVPN TCP (1194)",
            url = "https://example.com/ws",
            serverCount = 205,
        )
        val profiles = buildList {
            for (i in 1..4) {
                add(
                    VpnProfile(
                        id = "narcic_$i",
                        name = "🇩🇪 آلمان · فرانکفورت فوق‌العاده طولانی برای تست سرریز متن شماره $i",
                        protocol = "VLESS",
                        address = "edge-$i.example.com",
                        port = 443,
                        transportLabel = "VLESS · Reality",
                        source = ProfileSource.Sealed("ZHVtbXk="),
                        addedAt = now - i * 1000L,
                        isLocked = true,
                        subscriptionId = sub1.id,
                        lastPingMs = 38 + i * 11,
                        countryCode = "de",
                    ),
                )
            }
            for (i in 1..205) {
                add(
                    VpnProfile(
                        id = "ws_$i",
                        name = "Windscribe Ultra Long Server Node #$i VeryLongHostnameWithoutSpaces.tunnel.example.org",
                        protocol = "OPENVPN",
                        address = "198.51.100.${(i % 250) + 1}",
                        port = 1194,
                        transportLabel = "OPENVPN · TCP",
                        source = ProfileSource.Sealed("ZHVtbXk="),
                        addedAt = now - i * 100L,
                        subscriptionId = sub2.id,
                        lastPingMs = if (i % 7 == 0) -1 else 60 + (i % 120),
                        countryCode = if (i % 2 == 0) "nl" else "us",
                    ),
                )
            }
        }
        val j = Json { ignoreUnknownKeys = true }
        context.getSharedPreferences("nrg_configs", Context.MODE_PRIVATE).edit().clear()
            .putString("subscriptions", j.encodeToString(ListSerializer(Subscription.serializer()), listOf(sub1, sub2)))
            .putString("profiles", j.encodeToString(ListSerializer(VpnProfile.serializer()), profiles))
            .putString("active_id", profiles.first().id)
            .commit()

        context.getSharedPreferences("nrg_settings", Context.MODE_PRIVATE).edit().clear()
            .putInt("onboarding_version", onboardingVersion)
            .putString("language", lang.name)
            .putString("theme_mode", dark.name)
            .putBoolean("show_connection_lines", true)
            .putString("animation_mode", AnimationMode.Normal.name)
            .putBoolean("animation_mode_explicit", true)
            .commit()
    }

    @Test
    fun onboardingThroughAllFourStepsAndIntoMainScreens() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        seedHeavyUpgrade(ctx, onboardingVersion = 0, lang = AppLanguage.Persian, dark = ThemeMode.Light)

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        pumpAndDraw(activity, frames = 5)

        // Advance onboarding 0 -> 1 -> 2 -> 3 -> Finish
        var advanced = 0
        repeat(4) {
            if (clickNodeContaining(activity, "بعدی", "شروع و ورود به برنامه", "Next", "Get Started", "ادامه", "شروع", "Finish")) {
                advanced++
            }
        }
        assertTrue("Expected onboarding steps to advance via clicks, got $advanced", advanced >= 3)

        // Should now be on Home; open Logs sheet and close via Back
        assertTrue(
            "Expected logs button on HomeScreen",
            clickNodeContaining(activity, "لاگ", "Logs", "گزارش"),
        )
        activity.onBackPressedDispatcher.onBackPressed()
        pumpAndDraw(activity, frames = 3)

        // Switch to Servers tab, open AutoSelect details sheet, close it
        assertTrue("Expected Servers tab", clickNodeContaining(activity, "سرورها", "Servers"))
        clickNodeContaining(activity, "جزئیات", "Details")
        activity.onBackPressedDispatcher.onBackPressed()
        pumpAndDraw(activity, frames = 3)

        // Switch to Settings tab and enter Appearance (ظاهر)
        assertTrue("Expected Settings tab", clickNodeContaining(activity, "تنظیمات", "Settings"))
        assertTrue(
            "Expected Appearance entry in Settings",
            clickNodeContaining(activity, "ظاهر", "Appearance"),
        )

        // Switch Animation Mode to Medium and Off, toggle lines, and navigate back to Home
        clickNodeContaining(activity, "متعادل", "Medium")
        clickNodeContaining(activity, "خاموش", "Off")
        clickNodeContaining(activity, "خطوط دکمه", "Connection Button Lines")
        activity.onBackPressedDispatcher.onBackPressed()
        pumpAndDraw(activity, frames = 3)
        assertTrue("Expected Home tab return", clickNodeContaining(activity, "خانه", "Home"))

        controller.pause().stop().destroy()
    }

    @Test
    fun compactPhoneWidthAndConnectedStatesAndEmptyServers() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        seedHeavyUpgrade(ctx, onboardingVersion = 1, lang = AppLanguage.Persian, dark = ThemeMode.Dark)
        AndroidSettings.Global.putFloat(ctx.contentResolver, AndroidSettings.Global.ANIMATOR_DURATION_SCALE, 0f)

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        pumpAndDraw(activity, frames = 4, w = 720, h = 1280)

        VpnManager.onStarting("Very Long Active Config Name راست‌به‌چپ")
        pumpAndDraw(activity, frames = 3, w = 720, h = 1280)

        VpnManager.onConnected("Very Long Active Config Name راست‌به‌چپ")
        VpnManager.onMetrics(
            durationSeconds = 270,
            downBps = 14_800_000L,
            upBps = 3_900_000L,
            totalDown = 312_000_000L,
            totalUp = 78_000_000L,
        )
        pumpAndDraw(activity, frames = 4, w = 720, h = 1280)

        // Navigate across tabs on compact viewport
        clickNodeContaining(activity, "سرورها", "Servers", w = 720, h = 1280)
        clickNodeContaining(activity, "تنظیمات", "Settings", w = 720, h = 1280)

        // Clear profiles to test empty Servers state cleanly
        (activity.application as NrgSecureApp).container.configRepository.removeAll { true }
        clickNodeContaining(activity, "سرورها", "Servers", w = 720, h = 1280)

        File(ctx.filesDir, "backgrounds").deleteRecursively()
        controller.pause().stop().destroy()
    }
}
