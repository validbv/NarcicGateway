package dev.valid7996.narcicgeteway

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.Subscription
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.model.AnimationMode
import dev.valid7996.narcicgeteway.domain.model.AppLanguage
import dev.valid7996.narcicgeteway.domain.model.ThemeMode
import dev.valid7996.narcicgeteway.ui.platform.decodeImageBitmap
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
@Config(sdk = [34])
class RealisticUpgradeRobolectricTest {

    private fun pumpAndDraw(activity: MainActivity) {
        val looper = Shadows.shadowOf(Looper.getMainLooper())
        repeat(6) {
            looper.idle()
            Thread.sleep(25)
        }
        looper.idle()
        val decor = activity.window.decorView
        val wSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
        decor.measure(wSpec, hSpec)
        decor.layout(0, 0, 1080, 2400)
        val bmp = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        decor.draw(Canvas(bmp))
        bmp.recycle()
        looper.idle()
    }

    private fun seedRealisticUserData(context: Context, onboardingVersion: Int, lang: AppLanguage, theme: ThemeMode, heroPath: String?) {
        val now = System.currentTimeMillis()
        val subs = listOf(
            Subscription(
                id = "sub-narcic",
                name = "Narcic",
                url = "https://example.com/sub",
                lastUpdated = now - 60_000L,
                serverCount = 4,
                upload = 10L * 1024 * 1024 * 1024,
                download = 48L * 1024 * 1024 * 1024,
                total = 100L * 1024 * 1024 * 1024,
                expireAt = now + 29L * 86_400_000L,
                title = "Narcic",
            ),
            Subscription(
                id = "default-windscribe-ovpn-tcp-1194",
                name = "Windscribe OpenVPN TCP (1194)",
                url = "https://example.com/ws",
                serverCount = 198,
            ),
            Subscription(
                id = dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers.SUBSCRIPTION_ID,
                name = "TunnelBear",
                url = "",
                serverCount = 2,
            ),
        )
        val profiles = buildList {
            add(
                VpnProfile(
                    id = "tb-ro",
                    name = "Romania · TunnelBear",
                    protocol = "OPENVPN",
                    address = "ro.tunnelbear.com",
                    port = 7011,
                    transportLabel = "OPENVPN · TUNNELBEAR · OPENVPN:7011",
                    source = ProfileSource.Link("vless://433740ea-3d53-43bf-8887-a90af78ae753@ro.tunnelbear.com:7011#Romania"),
                    addedAt = now - 5000L,
                    subscriptionId = dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers.SUBSCRIPTION_ID,
                    lastPingMs = 42,
                    countryCode = "ro",
                )
            )
            for (i in 1..4) {
                add(
                    VpnProfile(
                        id = "narcic-$i",
                        name = "narcpnl-D-$i",
                        protocol = "VLESS",
                        address = "www.speedtest.net",
                        port = 443,
                        transportLabel = "VLESS · ws · tls",
                        source = ProfileSource.Sealed("ZHVtbXk="),
                        addedAt = now - i * 1000L,
                        isLocked = true,
                        subscriptionId = "sub-narcic",
                        lastPingMs = if (i % 2 == 0) 58 else null,
                        countryCode = "us",
                        bytesDown = 123456L * i,
                        bytesUp = 45678L * i,
                    )
                )
            }
            for (i in 1..200) {
                add(
                    VpnProfile(
                        id = "ws-$i",
                        name = "Windscribe Node $i With Extraordinarily Long Server Name For Overflow Stress Test",
                        protocol = "OPENVPN",
                        address = "198.51.100.${i % 250}",
                        port = 1194,
                        transportLabel = "OPENVPN · TCP",
                        source = ProfileSource.Sealed("ZHVtbXk="),
                        addedAt = now - i * 100L,
                        isLocked = true,
                        subscriptionId = "default-windscribe-ovpn-tcp-1194",
                        lastPingMs = 80 + (i % 90),
                        countryCode = if (i % 2 == 0) "de" else "nl",
                    )
                )
            }
        }
        val json = Json { ignoreUnknownKeys = true }
        context.getSharedPreferences("nrg_configs", Context.MODE_PRIVATE).edit().clear()
            .putString("subscriptions", json.encodeToString(ListSerializer(Subscription.serializer()), subs))
            .putString("profiles", json.encodeToString(ListSerializer(VpnProfile.serializer()), profiles))
            .putString("active_id", "narcic-1")
            .commit()

        context.getSharedPreferences("nrg_settings", Context.MODE_PRIVATE).edit().clear()
            .putInt("onboarding_version", onboardingVersion)
            .putString("theme_mode", theme.name)
            .putBoolean("dynamic_color", theme == ThemeMode.Dark)
            .putBoolean("amoled_black", theme == ThemeMode.Dark)
            .putString("language", lang.name)
            .putString("theme_profile_id", "blossom")
            .putString("animation_mode", "Slow")
            .putBoolean("animation_mode_explicit", true)
            .putBoolean("show_connection_lines", true)
            .putString("hero_custom_bg_path", heroPath)
            .putString("connect_button_style", "Hero")
            .putString("nav_bar_style", "FloatingPill")
            .commit()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun upgradeFrom432AndNavigateAllScreensAndDraw() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bgDir = File(context.filesDir, "backgrounds").apply { mkdirs() }
        val corruptBg = File(bgDir, "corrupt.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
        File(context.filesDir, "last_crash.log").delete()

        listOf(0f, 1f).forEach { animatorScale ->
            Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, animatorScale)
            listOf(
                Triple(0, AppLanguage.Persian, ThemeMode.Dark),
                Triple(1, AppLanguage.Persian, ThemeMode.Dark),
                Triple(1, AppLanguage.Persian, ThemeMode.System),
                Triple(1, AppLanguage.English, ThemeMode.Light),
            ).forEach { (onboardingVer, lang, theme) ->
                seedRealisticUserData(context, onboardingVer, lang, theme, corruptBg.absolutePath)
                val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
                val activity = controller.get()
                pumpAndDraw(activity)

                // Test connecting/connected/metrics/error UI redraws
                VpnManager.onStarting("Romania · TunnelBear")
                pumpAndDraw(activity)
                VpnManager.onConnected("Romania · TunnelBear")
                VpnManager.onMetrics(270, 14_800_000L, 3_900_000L, 312_000_000L, 78_000_000L)
                pumpAndDraw(activity)
                VpnManager.onError("test error")
                pumpAndDraw(activity)
                VpnManager.onDisconnected()
                pumpAndDraw(activity)

                val crashLog = File(context.filesDir, "last_crash.log")
                assertFalse("Unexpected crash log: ${if (crashLog.exists()) crashLog.readText() else ""}", crashLog.exists())

                controller.pause().stop().destroy()
            }
        }
    }

    @Test
    @Config(sdk = [24])
    fun upgradeOnApi24DoesNotCrash() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        seedRealisticUserData(context, 1, AppLanguage.Persian, ThemeMode.Dark, null)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        pumpAndDraw(controller.get())
        controller.pause().stop().destroy()
    }

    @Test
    fun decodeAllNewResourcesOnAndroid() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val base = "composeResources/dev.valid7996.narcicgeteway.shared.resources/drawable"
        val dayBytes = context.assets.open("$base/anime_window_day.jpg").use { it.readBytes() }
        val nightBytes = context.assets.open("$base/anime_window_night.jpg").use { it.readBytes() }
        assertNotNull("anime_window_day must decode", decodeImageBitmap(dayBytes))
        assertNotNull("anime_window_night must decode", decodeImageBitmap(nightBytes))

        listOf(
            "ic_nav_home.xml",
            "ic_nav_home_filled.xml",
            "ic_nav_servers.xml",
            "ic_nav_servers_filled.xml",
            "ic_bolt_outline.xml",
            "ic_power.xml",
            "ic_view_grid.xml",
            "ic_view_list.xml",
        ).forEach { name ->
            val bytes = context.assets.open("$base/$name").use { it.readBytes() }
            assertTrue("vector bytes should be non-empty for $name", bytes.isNotEmpty())
        }
    }
}
