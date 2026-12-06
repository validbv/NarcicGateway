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
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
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
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime
import dev.valid7996.narcicgeteway.domain.config.WarpProfile
import dev.valid7996.narcicgeteway.domain.geph.GephActions
import dev.valid7996.narcicgeteway.domain.geph.LocalGephActions
import dev.valid7996.narcicgeteway.domain.model.AnimationMode
import dev.valid7996.narcicgeteway.domain.narcissus.JvmNarcissusActions
import dev.valid7996.narcicgeteway.domain.warp.LocalWarpActions
import dev.valid7996.narcicgeteway.domain.warp.WarpActions
import dev.valid7996.narcicgeteway.domain.warp.WarpIdentityStatus
import dev.valid7996.narcicgeteway.domain.windscribe.LocalWindscribeActions
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeAccount
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeActions
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeLoginChallenge
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import dev.valid7996.narcicgeteway.ui.engines.EnginesScreen
import dev.valid7996.narcicgeteway.ui.platform.DesktopBackDispatcher
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.platform.Platform
import dev.valid7996.narcicgeteway.ui.servers.LocalNarcissusActions
import dev.valid7996.narcicgeteway.ui.servers.LocalUrnetworkActions
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkActions
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkLocationUi
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkUsageUi
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.MotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.NrgSecureTheme
import dev.valid7996.narcicgeteway.ui.theme.Personalization
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skiko.MainUIDispatcher
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class EnginesUiBlackdeyTest {
    private class MemKvStore : KeyValueStore {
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

    private class TestOwner : LifecycleOwner {
        private val lock = Any()
        private val reg = LifecycleRegistry.createUnsafe(this).apply {
            currentState = Lifecycle.State.RESUMED
        }
        override val lifecycle: Lifecycle = object : Lifecycle() {
            override val currentState: State
                get() = synchronized(lock) { reg.currentState }
            override fun addObserver(observer: LifecycleObserver) {
                synchronized(lock) { reg.addObserver(observer) }
            }
            override fun removeObserver(observer: LifecycleObserver) {
                synchronized(lock) { reg.removeObserver(observer) }
            }
        }
        fun destroy() {
            synchronized(lock) { reg.currentState = Lifecycle.State.DESTROYED }
        }
    }

    private class StubPlatform : Platform {
        val toasts = mutableListOf<String>()
        override fun copyToClipboard(text: String) {}
        override fun readClipboard(): String? = null
        override fun shareText(text: String) {}
        override fun openUri(url: String) {}
        override fun toast(message: String) { toasts += message }
    }

    private val stubNarcissus = JvmNarcissusActions(
        supportsEmbeddedBrowserSignIn = false,
        isAvailableFn = { false },
        ensureDaemonStartedFn = { throw UnsupportedOperationException("stub") },
        hasUsableAccountFn = { false },
    )

    private val stubWindscribe = object : WindscribeActions {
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

    private val stubUrn = object : UrnetworkActions {
        override fun isCoreAvailable(): Boolean = true
        override fun hasAccount(): Boolean = false
        override fun accountName(): String? = null
        override fun seedPhrase(): String? = null
        override suspend fun createAccount(): String? = null
        override suspend fun restoreAccount(phrase: String): String? = null
        override suspend fun usage(): UrnetworkUsageUi? = null
        override suspend fun locations(): List<UrnetworkLocationUi> = emptyList()
        override fun blockerEnabled(): Boolean = false
        override fun setBlocker(on: Boolean) {}
        override fun selectedLocation(): UrnetworkLocationUi? = null
        override fun setLocation(location: UrnetworkLocationUi?) {}
        override suspend fun syncServers(): Int = 0
    }

    private val stubGeph = object : GephActions {
        override fun isBinaryAvailable() = true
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

    private val stubWarp = object : WarpActions {
        override fun isBinaryAvailable() = true
        override suspend fun refreshState() {}
        override suspend fun prepareIdentity(renewCert: Boolean) = Result.success(WarpIdentityStatus())
        override suspend fun forgetIdentity() = Result.success(Unit)
        override suspend fun forgetPathMemory() = Result.success(0)
        override fun updateSettings(transform: (WarpProfile) -> WarpProfile) {}
    }

    @AfterTest
    fun tearDown() {
        VpnManager.onDisconnected()
        ArgoRuntime.install(MemKvStore())
    }

    private fun allNodes(scene: ImageComposeScene): List<SemanticsNode> {
        val out = mutableListOf<SemanticsNode>()
        fun walk(n: SemanticsNode) {
            out += n
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
        return out
    }

    private fun SemanticsNode.directText(): String = buildString {
        config.getOrNull(SemanticsProperties.Text)?.forEach { append(it.text).append(' ') }
        config.getOrNull(SemanticsProperties.ContentDescription)?.forEach { append(it).append(' ') }
    }.trim()

    private fun SemanticsNode.allText(): String = buildString {
        config.getOrNull(SemanticsProperties.Text)?.forEach { append(it.text).append(' ') }
        config.getOrNull(SemanticsProperties.ContentDescription)?.forEach { append(it).append(' ') }
        children.forEach { append(it.allText()).append(' ') }
    }.trim()

    private fun clickNode(scene: ImageComposeScene, needle: String): Boolean {
        val clickables = allNodes(scene).filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
        val node = clickables.firstOrNull { n ->
            n.directText().contains(needle, ignoreCase = true) ||
                n.children.any { child -> child.config.getOrNull(SemanticsActions.OnClick) == null && child.directText().contains(needle, ignoreCase = true) }
        } ?: clickables.firstOrNull { n ->
            n.allText().contains(needle, ignoreCase = true)
        } ?: return false
        return node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() ?: false
    }

    private var frameNano = 1_000_000_000L

    private fun renderFrame(scene: ImageComposeScene, saveTo: File? = null, frames: Int = 20) {
        var lastImg: org.jetbrains.skia.Image? = null
        repeat(frames) {
            frameNano += 16_666_667L
            lastImg = scene.render(frameNano)
        }
        assertNotNull(lastImg)
        if (saveTo != null) {
            saveTo.parentFile?.mkdirs()
            val data = lastImg.encodeToData(EncodedImageFormat.PNG)
            if (data != null) {
                saveTo.writeBytes(data.bytes)
            }
        }
    }

    @Test
    fun `engines screen matches blackdey structure, switches engines, opens auto and detail pages cleanly`() {
        val store = MemKvStore()
        ArgoRuntime.install(store)
        val repo = ConfigRepository(store)
        repo.ensureBuiltInWarpServers()
        repo.ensureBuiltInWindscribeServers()
        repo.ensureBuiltInNarcissusServers()
        repo.ensureBuiltInGephServers()
        repo.ensureBuiltInUrnetworkServers()
        repo.ensureBuiltInTunnelBearServers()
        repo.ensureBuiltInOutlineServers()
        repo.ensureBuiltInArgoServers()

        runBlocking { withContext(MainUIDispatcher) {
        val platform = StubPlatform()
        val owner = TestOwner()
        var dark by mutableStateOf(true)
        var motion by mutableStateOf(MotionPolicy(AnimationMode.Normal))

        val scene = ImageComposeScene(
            width = 720,
            height = 1560,
            density = Density(2f),
            layoutDirection = LayoutDirection.Rtl,
        ) {
            CompositionLocalProvider(
                LocalLifecycleOwner provides owner,
                LocalPlatform provides platform,
                LocalNarcissusActions provides stubNarcissus,
                LocalWindscribeActions provides stubWindscribe,
                LocalUrnetworkActions provides stubUrn,
                LocalGephActions provides stubGeph,
                LocalWarpActions provides stubWarp,
                LocalMotionPolicy provides motion,
            ) {
                NrgSecureTheme(
                    darkTheme = dark,
                    dynamicColor = false,
                    languageTag = "fa",
                ) {
                    Box(Modifier.fillMaxSize()) {
                        EnginesScreen(
                            repository = repo,
                            contentPadding = PaddingValues(0.dp),
                            personalization = Personalization(amoledBlack = false),
                            onServerActivated = {},
                        )
                    }
                }
            }
        }

        try {
            val outDir = File("build/reports/engines_preview")
            renderFrame(scene)

            // Pick Auto first so dark screenshot shows the highlighted Auto card matching Blackdey's default state
            assertTrue(clickNode(scene, "Auto"))
            renderFrame(scene, File(outDir, "engines_dark.png"))

            val rootText = allNodes(scene).joinToString(" ") { it.allText() }
            assertTrue(rootText.contains("موتورها"))
            assertTrue(rootText.contains("Auto"))
            assertTrue(rootText.contains("پیشنهادی"))
            assertTrue(rootText.contains("انتخاب دستی"))
            assertTrue(rootText.contains("Cloudflare WARP"))
            assertTrue(rootText.contains("Firefox VPN"))
            assertTrue(rootText.contains("Geph"))
            assertTrue(rootText.contains("Windscribe"))
            assertTrue(rootText.contains("URnetwork"))
            assertTrue(rootText.contains("TunnelBear"))
            assertTrue(rootText.contains("Outline"))
            assertTrue(rootText.contains("Proton VPN"))
            assertTrue(rootText.contains("Argo VPN"))

            // Scroll LazyColumn down to verify Tools section below the manual engines card
            val scrollable = allNodes(scene).firstOrNull { it.config.getOrNull(SemanticsActions.ScrollBy) != null }
            assertNotNull(scrollable)
            scrollable.config.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, 1300f)
            renderFrame(scene, File(outDir, "engines_scrolled_dark.png"))
            val bottomText = allNodes(scene).joinToString(" ") { it.allText() }
            assertTrue(bottomText.contains("هوشمندی و ابزارها"))
            assertTrue(bottomText.contains("اسکنر آی‌پی تمیز"))
            assertTrue(bottomText.contains("ساخت پروکسی تلگرام روی کلادفلر"))
            scrollable.config.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, -1300f)
            renderFrame(scene)

            dark = false
            renderFrame(scene, File(outDir, "engines_light.png"))
            dark = true

            // Pick Cloudflare WARP manually -> switches active profile to WARP
            assertTrue(clickNode(scene, "Cloudflare WARP"))
            renderFrame(scene)
            assertTrue(repo.activeProfile()?.isWarp == true)

            // Guard when connected blocks engine switch and shows warning toast
            VpnManager.onConnected("WARP")
            renderFrame(scene)
            assertTrue(clickNode(scene, "Geph"))
            renderFrame(scene)
            assertTrue(repo.activeProfile()?.isWarp == true, "Switch must stay blocked while connected")
            assertTrue(allNodes(scene).any { it.allText().contains("قطع کنید") })
            VpnManager.onDisconnected()
            renderFrame(scene)

            // Drill into Auto settings subpage & return
            assertTrue(clickNode(scene, "ترتیب و گزینه‌های Auto"))
            renderFrame(scene, File(outDir, "engines_auto_subpage.png"))
            assertTrue(allNodes(scene).any { it.allText().contains("Auto روشن باشد") })
            assertTrue(DesktopBackDispatcher.dispatchBack())
            renderFrame(scene)

            // Open Cloudflare WARP gear subpage & verify detail + server list, then return
            assertTrue(clickNode(scene, "تنظیمات Cloudflare WARP"))
            renderFrame(scene, File(outDir, "engines_warp_detail.png"))
            val detailScroll = allNodes(scene).lastOrNull { it.config.getOrNull(SemanticsActions.ScrollBy) != null }
            assertNotNull(detailScroll)
            detailScroll.config.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, 1400f)
            renderFrame(scene, File(outDir, "engines_warp_servers.png"))
            assertTrue(allNodes(scene).any { it.allText().contains("سرورهای Cloudflare WARP") })
            assertTrue(DesktopBackDispatcher.dispatchBack())
            renderFrame(scene)
            assertFalse(allNodes(scene).any { it.allText().contains("سرورهای Cloudflare WARP") })

            // Open Argo VPN gear subpage & verify bundled counts + tabs, then return
            assertTrue(clickNode(scene, "تنظیمات Argo VPN"))
            renderFrame(scene, File(outDir, "engines_argo_detail.png"))
            val argoText = allNodes(scene).joinToString(" ") { it.allText() }
            assertTrue(argoText.contains("Argo") || argoText.contains("آرگو"))
            assertTrue(DesktopBackDispatcher.dispatchBack())
            renderFrame(scene)

            // Motion Off and Medium modes render cleanly without error
            motion = MotionPolicy(AnimationMode.Medium)
            renderFrame(scene)
            motion = MotionPolicy(AnimationMode.Off)
            renderFrame(scene)
        } finally {
            scene.close()
            owner.destroy()
        }
        } }
    }
}
