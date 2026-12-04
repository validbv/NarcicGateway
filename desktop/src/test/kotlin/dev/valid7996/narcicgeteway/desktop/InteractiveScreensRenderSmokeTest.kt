@file:OptIn(
    androidx.compose.ui.ExperimentalComposeUiApi::class,
    androidx.compose.ui.InternalComposeUiApi::class,
)

package dev.valid7996.narcicgeteway.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.assets.GeoAsset
import dev.valid7996.narcicgeteway.data.assets.GeoAssets
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.ai.AppAiBridge
import dev.valid7996.narcicgeteway.domain.config.AetherCommands
import dev.valid7996.narcicgeteway.domain.config.AetherProfile
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.Subscription
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.model.AnimationMode
import dev.valid7996.narcicgeteway.domain.model.AppLanguage
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.GeoFilesSource
import dev.valid7996.narcicgeteway.domain.model.ThemeMode
import dev.valid7996.narcicgeteway.domain.narcissus.JvmNarcissusActions
import dev.valid7996.narcicgeteway.domain.windscribe.LocalWindscribeActions
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeAccount
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeActions
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeLoginChallenge
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import dev.valid7996.narcicgeteway.ui.MainScaffold
import dev.valid7996.narcicgeteway.ui.platform.DesktopBackDispatcher
import dev.valid7996.narcicgeteway.ui.platform.InstalledApp
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.platform.Platform
import dev.valid7996.narcicgeteway.ui.servers.AetherActions
import dev.valid7996.narcicgeteway.ui.servers.AetherCoreInfo
import dev.valid7996.narcicgeteway.ui.servers.AetherKeyUiEntry
import dev.valid7996.narcicgeteway.ui.servers.AetherScanUiResult
import dev.valid7996.narcicgeteway.ui.servers.LocalAetherActions
import dev.valid7996.narcicgeteway.ui.servers.LocalNarcissusActions
import dev.valid7996.narcicgeteway.ui.servers.ServersScreen
import dev.valid7996.narcicgeteway.ui.theme.NrgSecureTheme
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.jetbrains.skiko.MainUIDispatcher
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class InteractiveScreensRenderSmokeTest {

    private class MemoryStore : KeyValueStore {
        private val strings = mutableMapOf<String, String>()
        private val ints = mutableMapOf<String, Int>()
        private val bools = mutableMapOf<String, Boolean>()
        override fun getString(key: String): String? = strings[key]
        override fun putString(key: String, value: String?) {
            if (value == null) strings.remove(key) else strings[key] = value
        }
        override fun getInt(key: String, default: Int): Int = ints[key] ?: default
        override fun putInt(key: String, value: Int) { ints[key] = value }
        override fun getBoolean(key: String, default: Boolean): Boolean = bools[key] ?: default
        override fun putBoolean(key: String, value: Boolean) { bools[key] = value }
        override fun remove(key: String) {
            strings.remove(key); ints.remove(key); bools.remove(key)
        }
    }

    private class TestLifecycleOwner : LifecycleOwner {
        private val lock = Any()
        private val registry = LifecycleRegistry.createUnsafe(this).apply {
            currentState = Lifecycle.State.RESUMED
        }
        override val lifecycle: Lifecycle = object : Lifecycle() {
            override val currentState: State
                get() = synchronized(lock) { registry.currentState }
            override fun addObserver(observer: LifecycleObserver) {
                synchronized(lock) { registry.addObserver(observer) }
            }
            override fun removeObserver(observer: LifecycleObserver) {
                synchronized(lock) { registry.removeObserver(observer) }
            }
        }
        fun destroy() {
            synchronized(lock) { registry.currentState = Lifecycle.State.DESTROYED }
        }
    }

    private class FakeGeoAssets : GeoAssets {
        override fun allPresent(): Boolean = true
        override fun state(): List<GeoAsset> = GeoAssets.FILES.map {
            GeoAsset(name = it, present = true, sizeBytes = 1024L, updatedAt = 1_700_000_000_000L)
        }
        override suspend fun downloadAll(source: GeoFilesSource): Boolean = true
        override suspend fun importBytes(bytes: ByteArray, name: String): Boolean = true
    }

    private class FakePlatform(
        override val isComputer: Boolean,
        private val heroFile: File,
        private val pngBytes: ByteArray,
    ) : Platform {
        override val supportsPerAppProxy: Boolean = true
        override val supportsSystemProxy: Boolean = isComputer
        override val supportsTun: Boolean = true
        override val geoAssets: GeoAssets = FakeGeoAssets()
        val toasts = mutableListOf<String>()

        override fun copyToClipboard(text: String) {}
        override fun readClipboard(): String? = null
        override fun shareText(text: String) {}
        override fun openUri(url: String) {}
        override fun toast(message: String) { toasts += message }
        override fun installedApps(): List<InstalledApp> = listOf(
            InstalledApp("com.example.browser", "Example Browser", isSystem = false),
            InstalledApp("com.android.systemui", "System UI", isSystem = true),
        )
        override fun lanIpv4Addresses(): List<String> = listOf("192.168.1.42")
        override suspend fun pickVisualMediaBytes(): ByteArray = pngBytes
        override suspend fun saveHeroBackground(bytes: ByteArray): String {
            heroFile.writeBytes(bytes)
            return heroFile.absolutePath
        }
        override suspend fun loadInternalFileBytes(path: String): ByteArray? =
            File(path).takeIf { it.exists() }?.readBytes()
        override fun deleteInternalFile(path: String?) {
            path?.let { File(it).delete() }
        }
    }

    private val stubAetherActions = object : AetherActions {
        override suspend fun scan(profile: AetherProfile, onOutput: (String) -> Unit): AetherScanUiResult? = null
        override fun cancelScan() {}
        override suspend fun registerKeys(request: AetherCommands.KeysRequest, onOutput: (String) -> Unit): Boolean = false
        override suspend fun keys(): List<AetherKeyUiEntry> = emptyList()
        override suspend fun clearPsiphonData(): Boolean = true
        override suspend fun psiphonRegions(): List<String> = listOf("DE", "US")
        override suspend fun coreInfo(): AetherCoreInfo = AetherCoreInfo("1.0", masqueSni = true, wgOverMasque = true)
        override fun isCoreAvailable(): Boolean = false
        override fun isPsiphonAvailable(): Boolean = false
        override fun isTorTransportsAvailable(): Boolean = false
    }

    private val stubNarcissusActions = JvmNarcissusActions(
        supportsEmbeddedBrowserSignIn = false,
        isAvailableFn = { false },
        ensureDaemonStartedFn = { throw UnsupportedOperationException("stub") },
        hasUsableAccountFn = { false },
    )

    private val stubWindscribeActions = object : WindscribeActions {
        override suspend fun login(username: String, password: String, twoFa: String): Result<WindscribeAccount> =
            Result.failure(UnsupportedOperationException("stub"))
        override suspend fun submitCaptcha(answer: String): Result<WindscribeAccount> =
            Result.failure(UnsupportedOperationException("stub"))
        override suspend fun refreshCaptcha(): Result<WindscribeLoginChallenge?> = Result.success(null)
        override fun cancelChallenge() {}
        override suspend fun refreshActiveAccountAndServers(): Result<Int> = Result.success(0)
        override suspend fun refreshSessionOnly(): Result<WindscribeAccount?> = Result.success(null)
        override suspend fun syncPublicFreeServers(): Result<Int> = Result.success(0)
        override suspend fun importWireGuardConf(text: String, nameHint: String?): Result<Int> = Result.success(0)
        override suspend fun switchAccount(accountId: String): Result<Unit> = Result.success(Unit)
        override suspend fun logoutAccount(accountId: String): Result<Unit> = Result.success(Unit)
        override suspend fun resendVerificationEmail(): Result<Unit> = Result.success(Unit)
        override suspend fun addEmailAddress(email: String): Result<Unit> = Result.success(Unit)
        override suspend fun pingServer(profileId: String): Result<Int> = Result.success(42)
        override suspend fun pingAllServers(onProgress: (done: Int, total: Int) -> Unit): Result<Map<String, Int>> = Result.success(emptyMap())
        override fun refreshProtocolLabels() {}
    }

    private val stubGephActions = object : dev.valid7996.narcicgeteway.domain.geph.GephActions {
        override fun isBinaryAvailable(): Boolean = true
        override suspend fun registerFreeAccount(onProgress: (Int) -> Unit) = Result.success(null)
        override suspend fun signInWithSecret(secretInput: String) = Result.success(null)
        override suspend fun signInLegacy(username: String, password: String) = Result.success(null)
        override suspend fun refreshAccountInfo() = Result.success(null)
        override suspend fun logoutAccount() = Result.success(Unit)
        override fun currentSecret(): String? = null
        override suspend fun syncExits() = Result.success(0)
        override suspend fun pingCountry(countryCode: String) = Result.success(55)
        override suspend fun pingAllCountries(onProgress: (done: Int, total: Int) -> Unit) = Result.success(emptyMap<String, Int>())
    }

    private val stubWarpActions = object : dev.valid7996.narcicgeteway.domain.warp.WarpActions {
        override fun isBinaryAvailable(): Boolean = true
        override suspend fun refreshState() {}
        override suspend fun prepareIdentity(renewCert: Boolean) =
            Result.success(dev.valid7996.narcicgeteway.domain.warp.WarpIdentityStatus())
        override suspend fun forgetIdentity() = Result.success(Unit)
        override suspend fun forgetPathMemory() = Result.success(0)
        override fun updateSettings(transform: (dev.valid7996.narcicgeteway.domain.config.WarpProfile) -> dev.valid7996.narcicgeteway.domain.config.WarpProfile) {}
    }

    @AfterTest
    fun cleanup() {
        VpnManager.onDisconnected()
    }

    private fun tinyPngBytes(): ByteArray {
        val img = java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val out = ByteArrayOutputStream()
        ImageIO.write(img, "png", out)
        return out.toByteArray()
    }

    private fun seed209Profiles(store: KeyValueStore) {
        val now = System.currentTimeMillis()
        val sub1 = Subscription(
            id = "sub_narcic",
            name = "Narcic Ultra Long Subscription Name Group",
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
            id = "sub_ws",
            name = "Windscribe OpenVPN TCP (1194)",
            url = "https://example.com/ws",
            serverCount = 205,
        )
        val profiles = buildList {
            add(VpnProfile.fromAutoSelect(subscriptionId = sub1.id, groupName = sub1.name, members = 6))
            for (i in 1..4) {
                add(
                    VpnProfile(
                        id = "narcic_$i",
                        name = "آلمان · فرانکفورت فوق‌العاده طولانی شماره $i",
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
            for (i in 1..2) {
                add(
                    VpnProfile(
                        id = "narcic_open_$i",
                        name = "هلند · آمستردام آزاد $i",
                        protocol = "VLESS",
                        address = "open-$i.example.com",
                        port = 443,
                        transportLabel = "VLESS · Reality",
                        source = ProfileSource.Link("vless://11111111-1111-1111-1111-111111111111@open-$i.example.com:443?type=tcp#Open-$i"),
                        addedAt = now - 5000L - i * 100L,
                        isLocked = false,
                        subscriptionId = sub1.id,
                        lastPingMs = 25 + i * 7,
                        countryCode = "nl",
                    ),
                )
            }
            for (i in 1..205) {
                add(
                    VpnProfile(
                        id = "ws_$i",
                        name = "Windscribe Ultra Long Server Node #$i VeryLongHostnameWithoutSpaces.tunnel.example.org",
                        protocol = "VLESS",
                        address = "198.51.100.${(i % 250) + 1}",
                        port = 443,
                        transportLabel = "VLESS · TCP",
                        source = ProfileSource.Link("vless://11111111-1111-1111-1111-111111111111@198.51.100.${(i % 250) + 1}:443?type=tcp#WS-$i"),
                        addedAt = now - i * 100L,
                        subscriptionId = sub2.id,
                        lastPingMs = if (i % 7 == 0) -1 else 60 + (i % 120),
                        countryCode = if (i % 2 == 0) "nl" else "us",
                    ),
                )
            }
        }
        val j = Json { ignoreUnknownKeys = true }
        store.putString("subscriptions", j.encodeToString(ListSerializer(Subscription.serializer()), listOf(sub1, sub2)))
        store.putString("profiles", j.encodeToString(ListSerializer(VpnProfile.serializer()), profiles))
        store.putString("active_id", profiles.first().id)
    }

    private var frameClockNs = 1_000_000_000L

    private fun pumpFrames(scene: ImageComposeScene, count: Int = 4, stepNs: Long = 16_666_667L) {
        repeat(count) {
            frameClockNs += stepNs
            val img = scene.render(frameClockNs)
            assertNotNull(img)
        }
    }

    private fun allNodes(scene: ImageComposeScene): List<SemanticsNode> {
        val out = mutableListOf<SemanticsNode>()
        fun walk(node: SemanticsNode) {
            out += node
            node.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { owner -> walk(owner.rootSemanticsNode) }
        return out
    }

    private fun SemanticsNode.labelText(): String = buildString {
        config.getOrNull(SemanticsProperties.Text)?.forEach { append(it.text).append(' ') }
        config.getOrNull(SemanticsProperties.EditableText)?.let { append(it.text).append(' ') }
        config.getOrNull(SemanticsProperties.ContentDescription)?.forEach { append(it).append(' ') }
    }.trim()

    private fun SemanticsNode.subtreeText(): String = buildString {
        fun walkText(n: SemanticsNode) {
            val t = n.labelText()
            if (t.isNotBlank()) append(t).append(' ')
            n.children.forEach(::walkText)
        }
        walkText(this@subtreeText)
    }.trim()

    private fun clickByNeedle(scene: ImageComposeScene, vararg needles: String): Boolean {
        val nodes = allNodes(scene)
        val match = nodes.firstOrNull { node ->
            val txt = node.labelText()
            val sub = if (txt.isBlank()) node.subtreeText() else txt
            node.config.getOrNull(SemanticsActions.OnClick) != null &&
                needles.any { needle -> sub.contains(needle, ignoreCase = true) }
        } ?: return false
        val invoked = match.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() ?: false
        pumpFrames(scene, 4)
        return invoked
    }

    private fun requireClick(scene: ImageComposeScene, vararg needles: String) {
        if (!clickByNeedle(scene, *needles)) {
            val available = allNodes(scene)
                .filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
                .map { it.subtreeText().ifBlank { "<empty>" } }
                .distinct()
            val allText = allNodes(scene).mapNotNull { it.labelText().takeIf(String::isNotBlank) }.distinct()
            throw AssertionError(
                "Could not click ${needles.joinToString()}. Clickables=$available AllTexts=$allText",
            )
        }
    }

    private fun scrollDown(scene: ImageComposeScene, pixels: Float = 520f): Boolean {
        val scrollable = allNodes(scene).firstOrNull {
            it.config.getOrNull(SemanticsActions.ScrollBy) != null
        } ?: return false
        val ok = scrollable.config.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, pixels) ?: false
        pumpFrames(scene, 2)
        return ok
    }

    @Test
    fun `mobile interactive flow renders onboarding home motion servers and settings subpages cleanly`() {
        val tempHero = File.createTempFile("hero_test_", ".png")
        tempHero.deleteOnExit()
        val pngBytes = tinyPngBytes()
        val store = MemoryStore()
        seed209Profiles(store)
        val repo = ConfigRepository(store)
        runBlocking { withContext(MainUIDispatcher) {
        val platform = FakePlatform(isComputer = false, heroFile = tempHero, pngBytes = pngBytes)
        val lifecycleOwner = TestLifecycleOwner()

        Locale.setDefault(Locale.forLanguageTag("fa"))
        var currentSettings by mutableStateOf(
            AppSettings(
                onboardingVersion = 0,
                language = AppLanguage.Persian,
                themeMode = ThemeMode.Dark,
                animationMode = AnimationMode.Normal,
                animationModeExplicit = true,
            ),
        )
        val aiBridge = AppAiBridge(
            repository = repo,
            readSettings = { currentSettings },
            writeSettings = { currentSettings = it },
            connectFn = { "Connecting" },
            disconnectFn = { "Disconnected" },
            mtuHintFn = { null },
        )

        val scene = ImageComposeScene(
            width = 720,
            height = 1280,
            density = Density(2f),
            layoutDirection = LayoutDirection.Rtl,
        ) {
            val isDark = currentSettings.themeMode == ThemeMode.Dark
            CompositionLocalProvider(
                LocalLifecycleOwner provides lifecycleOwner,
                LocalPlatform provides platform,
                LocalAetherActions provides stubAetherActions,
                LocalNarcissusActions provides stubNarcissusActions,
                LocalWindscribeActions provides stubWindscribeActions,
                dev.valid7996.narcicgeteway.domain.geph.LocalGephActions provides stubGephActions,
                dev.valid7996.narcicgeteway.domain.warp.LocalWarpActions provides stubWarpActions,
            ) {
                NrgSecureTheme(
                    darkTheme = isDark,
                    dynamicColor = false,
                    accentColor = currentSettings.accentColor,
                    amoledBlack = currentSettings.amoledBlack,
                    themeProfileId = currentSettings.themeProfileId,
                    languageTag = "fa",
                    fontScale = currentSettings.uiFontScale.scale,
                ) {
                    MainScaffold(
                        settings = currentSettings,
                        configRepository = repo,
                        onToggleConnection = {},
                        onActiveServerChanged = {},
                        onUpdateSettings = { transform -> currentSettings = transform(currentSettings) },
                        onLanguage = { lang -> currentSettings = currentSettings.copy(language = lang) },
                        aiBridge = aiBridge,
                        appVersion = "4.3.3",
                    )
                }
            }
        }

        try {
            // 1. Onboarding 0..3
            pumpFrames(scene, 4)
            requireClick(scene, "بعدی", "Next")
            requireClick(scene, "بعدی", "Next")
            requireClick(scene, "بعدی", "Next")
            requireClick(scene, "شروع و ورود به برنامه", "Get started")
            pumpFrames(scene, 4)

            // 2. Home: Normal / Medium / Off + Light / Dark + VpnManager states + LogSheet
            VpnManager.onStarting("آلمان · فرانکفورت")
            pumpFrames(scene, 3)
            VpnManager.onConnected("آلمان · فرانکفورت")
            VpnManager.onMetrics(95, 1_500_000L, 420_000L, 48_000_000L, 12_000_000L)
            pumpFrames(scene, 3)

            requireClick(scene, "لاگ", "Logs")
            pumpFrames(scene, 4)
            DesktopBackDispatcher.dispatchBack()
            pumpFrames(scene, 3)

            for (mode in listOf(AnimationMode.Medium, AnimationMode.Off, AnimationMode.Normal)) {
                for (theme in listOf(ThemeMode.Light, ThemeMode.Dark)) {
                    currentSettings = currentSettings.copy(
                        animationMode = mode,
                        animationModeExplicit = true,
                        reduceMotion = (mode == AnimationMode.Off),
                        themeMode = theme,
                    )
                    pumpFrames(scene, 3)
                }
            }
            VpnManager.onDisconnected()
            pumpFrames(scene, 2)

            // 3. Servers: All group + locked Narcic sub + AutoSelect sheet
            requireClick(scene, "سرورها", "Servers")
            pumpFrames(scene, 5)
            requireClick(scene, "Narcic")
            pumpFrames(scene, 4)
            requireClick(scene, "جزئیات", "Details")
            pumpFrames(scene, 4)
            DesktopBackDispatcher.dispatchBack()
            pumpFrames(scene, 3)

            // Toggle list/grid via view icon if clickable
            allNodes(scene).firstOrNull { node ->
                val desc = node.labelText()
                node.config.getOrNull(SemanticsActions.OnClick) != null &&
                    (desc.contains("ستونه") || desc.contains("Grid view") || desc.contains("List view"))
            }?.config?.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
            pumpFrames(scene, 3)

            // 4. Settings: switch to Settings tab and walk all SettingsRoot rows into subpages
            requireClick(scene, "تنظیمات", "Settings")
            pumpFrames(scene, 4)

            val visitedSubpages = linkedSetOf<String>()
            val ignoredLabels = setOf(
                "خانه", "سرورها", "موتورها", "تنظیمات", "Home", "Servers", "Engines", "Settings",
                "همه", "All",
            )
            fun onSettingsRoot(): Boolean = allNodes(scene).any {
                val t = it.labelText()
                t.contains("جستجو تنظیمات") || t.contains("Search settings")
            }

            for (scrollStep in 0..8) {
                while (true) {
                    if (!onSettingsRoot()) {
                        DesktopBackDispatcher.dispatchBack()
                        pumpFrames(scene, 3)
                        if (!onSettingsRoot()) {
                            clickByNeedle(scene, "تنظیمات", "Settings")
                        }
                    }
                    val nextTarget = allNodes(scene)
                        .asSequence()
                        .mapNotNull { node ->
                            val action = node.config.getOrNull(SemanticsActions.OnClick)?.action ?: return@mapNotNull null
                            val label = node.subtreeText()
                            if (label.isBlank()) return@mapNotNull null
                            if (label.contains("جستجو") || label.contains("Search")) return@mapNotNull null
                            if (label in ignoredLabels || label.split(' ').firstOrNull().orEmpty() in ignoredLabels) return@mapNotNull null
                            label to action
                        }
                        .firstOrNull { (label, _) -> label !in visitedSubpages }
                        ?: break

                    val (label, action) = nextTarget
                    visitedSubpages += label
                    action.invoke()
                    pumpFrames(scene, 4)

                    // If we entered Appearance page, exercise connection lines toggle + motion modes + custom hero gallery
                    if (label.contains("ظاهر") || label.contains("Appearance")) {
                        clickByNeedle(scene, "خطوط", "Lines")
                        clickByNeedle(scene, "متوسط", "Medium")
                        clickByNeedle(scene, "خاموش", "Off")
                        clickByNeedle(scene, "عادی", "Normal")
                        pumpFrames(scene, 3)
                    }
                    // If we entered Tor page, drill into Tor bridges subpage if visible
                    if (label.contains("تور") || label.contains("Tor")) {
                        if (clickByNeedle(scene, "پل", "bridge")) {
                            pumpFrames(scene, 3)
                            DesktopBackDispatcher.dispatchBack()
                            pumpFrames(scene, 2)
                        }
                    }

                    // Return ONLY if we actually left SettingsRoot into a subpage/dialog; otherwise restore "همه" filter if a chip was clicked
                    if (!onSettingsRoot()) {
                        if (!DesktopBackDispatcher.dispatchBack()) {
                            clickByNeedle(scene, "بازگشت", "بستن", "انصراف", "Back", "Close", "Cancel")
                        }
                        pumpFrames(scene, 3)
                    } else {
                        clickByNeedle(scene, "همه", "All")
                    }
                }
                if (!scrollDown(scene, 480f)) break
            }
            assertTrue(
                visitedSubpages.size >= 12,
                "Expected >= 12 settings subpages/rows visited, got (${visitedSubpages.size}): $visitedSubpages",
            )

            // 5. Engines tab between Servers & Settings: switch across all 4 engines without crashing
            repo.ensureBuiltInWindscribeServers()
            repo.ensureBuiltInNarcissusServers()
            repo.ensureBuiltInUrnetworkServers()
            repo.ensureBuiltInTunnelBearServers()
            val enginesNavNode = allNodes(scene).last { node ->
                val txt = node.labelText().trim()
                val sub = node.subtreeText().trim()
                node.config.getOrNull(SemanticsActions.OnClick) != null &&
                    (txt == "موتورها" || txt == "Engines" || sub == "موتورها موتورها" || sub == "Engines Engines")
            }
            enginesNavNode.config.getOrNull(SemanticsActions.OnClick)!!.action!!.invoke()
            pumpFrames(scene, 5)
            requireClick(scene, "Firefox VPN")
            pumpFrames(scene, 3)
            requireClick(scene, "URnetwork")
            pumpFrames(scene, 3)
            requireClick(scene, "TunnelBear")
            pumpFrames(scene, 3)
            requireClick(scene, "Windscribe")
            pumpFrames(scene, 20)
        } finally {
            scene.close()
            lifecycleOwner.destroy()
            tempHero.delete()
        }
        } }
    }

    @Test
    fun `servers screen renders grid list autoSelect and empty state without crashing`() {
        val tempHero = File.createTempFile("hero_srv_", ".png")
        tempHero.deleteOnExit()
        val store = MemoryStore()
        seed209Profiles(store)
        val repo = ConfigRepository(store)
        runBlocking { withContext(MainUIDispatcher) {
        val platform = FakePlatform(isComputer = false, heroFile = tempHero, pngBytes = tinyPngBytes())
        val lifecycleOwner = TestLifecycleOwner()

        var settings by mutableStateOf(
            AppSettings(
                onboardingVersion = 1,
                language = AppLanguage.English,
                themeMode = ThemeMode.Light,
                doubleColumnDisplay = true,
            ),
        )

        val scene = ImageComposeScene(
            width = 720,
            height = 1280,
            density = Density(2f),
            layoutDirection = LayoutDirection.Ltr,
        ) {
            CompositionLocalProvider(
                LocalLifecycleOwner provides lifecycleOwner,
                LocalPlatform provides platform,
                LocalAetherActions provides stubAetherActions,
                LocalNarcissusActions provides stubNarcissusActions,
                LocalWindscribeActions provides stubWindscribeActions,
                dev.valid7996.narcicgeteway.domain.geph.LocalGephActions provides stubGephActions,
                dev.valid7996.narcicgeteway.domain.warp.LocalWarpActions provides stubWarpActions,
            ) {
                NrgSecureTheme(
                    darkTheme = false,
                    dynamicColor = false,
                    accentColor = settings.accentColor,
                    amoledBlack = false,
                    themeProfileId = settings.themeProfileId,
                    languageTag = "en",
                    fontScale = settings.uiFontScale.scale,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        ServersScreen(
                            repository = repo,
                            contentPadding = PaddingValues(0.dp),
                            onServerActivated = {},
                            twoColumns = settings.doubleColumnDisplay,
                            settings = settings,
                            onUpdateSettings = { transform -> settings = transform(settings) },
                        )
                    }
                }
            }
        }

        try {
            // 2-column grid with 211 servers + switch to subscription group for quota & AutoSelect
            pumpFrames(scene, 4)
            requireClick(scene, "Narcic")
            pumpFrames(scene, 4)
            requireClick(scene, "Details", "جزئیات")
            pumpFrames(scene, 3)
            DesktopBackDispatcher.dispatchBack()
            pumpFrames(scene, 2)

            // 1-column list
            settings = settings.copy(doubleColumnDisplay = false)
            pumpFrames(scene, 3)

            // Empty server list
            repo.removeAll { true }
            pumpFrames(scene, 20)
        } finally {
            scene.close()
            lifecycleOwner.destroy()
            tempHero.delete()
        }
        } }
    }
}
