package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.data.net.PingService
import dev.valid7996.narcicgeteway.domain.argo.ArgoBuiltInServers
import dev.valid7996.narcicgeteway.domain.argo.ArgoProfile
import dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime
import dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers
import dev.valid7996.narcicgeteway.domain.i18n.AppI18n
import dev.valid7996.narcicgeteway.domain.i18n.AppLang
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.proton.JvmProtonActions
import dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime
import dev.valid7996.narcicgeteway.domain.tor.TorExitCountry
import dev.valid7996.narcicgeteway.domain.warp.WarpBuiltInServers
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import dev.valid7996.narcicgeteway.ui.format.localizedProfileNameRuntime
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecentFixesRegressionTest {
    private class MemoryKvStore : KeyValueStore {
        private val strings = linkedMapOf<String, String>()
        private val ints = linkedMapOf<String, Int>()
        private val bools = linkedMapOf<String, Boolean>()
        override fun getString(key: String): String? = strings[key]
        override fun putString(key: String, value: String?) {
            if (value == null) strings.remove(key) else strings[key] = value
        }
        override fun getInt(key: String, default: Int): Int = ints[key] ?: default
        override fun putInt(key: String, value: Int) { ints[key] = value }
        override fun getBoolean(key: String, default: Boolean): Boolean = bools[key] ?: default
        override fun putBoolean(key: String, value: Boolean) { bools[key] = value }
        override fun remove(key: String) { strings.remove(key); ints.remove(key); bools.remove(key) }
    }

    @AfterTest
    fun tearDown() {
        AppI18n.setLanguageTag(null)
        ArgoRuntime.probeBatchAction = null
    }

    @Test
    fun `i18n resolves all 6 languages independently for labels, countries, and built-in server names`() {
        val torProfile = VpnProfile.fromTor(
            id = ConfigRepository.BUILTIN_TOR_ID,
            addedAt = 1L,
            name = ConfigRepository.BUILTIN_TOR_DEFAULT_NAME,
        )
        val warpAuto = torProfile.copy(id = WarpBuiltInServers.AUTO_PROFILE_ID, name = "خودکار · WARP")
        val gephAuto = torProfile.copy(id = GephBuiltInServers.AUTO_PROFILE_ID, name = "خودکار (سریع‌ترین) · Geph")
        val gephDe = torProfile.copy(id = "geph-de", name = "آلمان · Geph")
        val urnetworkBest = torProfile.copy(id = UrnetworkBuiltInServers.BEST_PROFILE_ID, name = "بهترین سرور · URnetwork")

        val expectedTr = mapOf(
            AppLang.EN to "Connect",
            AppLang.FA to "اتصال",
            AppLang.AR to "اتصالًا",
            AppLang.ES to "Conectar",
            AppLang.RU to "Подключить",
            AppLang.ZH to "连接",
        )

        val countryByLang = linkedSetOf<String>()
        for (lang in AppLang.entries) {
            AppI18n.setLanguageTag(lang.code)
            assertEquals(lang, AppI18n.current())

            val resolved = trRuntime(
                en = expectedTr.getValue(AppLang.EN),
                fa = expectedTr.getValue(AppLang.FA),
                ar = expectedTr.getValue(AppLang.AR),
                es = expectedTr.getValue(AppLang.ES),
                ru = expectedTr.getValue(AppLang.RU),
                zh = expectedTr.getValue(AppLang.ZH),
            )
            assertEquals(expectedTr.getValue(lang), resolved)

            val germany = TorExitCountry.displayName("DE", lang)
            assertTrue(germany.isNotBlank() && germany != "DE", "Expected localized country for $lang, got $germany")
            countryByLang += germany

            val torDisplay = localizedProfileNameRuntime(torProfile)
            if (lang == AppLang.FA) {
                assertEquals("تور + وب تانل", torDisplay)
            } else {
                assertFalse(torDisplay.contains("وب تانل"), "Expected non-Persian Tor title for $lang, got $torDisplay")
            }

            if (lang != AppLang.FA) {
                assertFalse(localizedProfileNameRuntime(warpAuto).contains("خودکار"))
                assertFalse(localizedProfileNameRuntime(gephAuto).contains("خودکار"))
                assertFalse(localizedProfileNameRuntime(gephDe).contains("آلمان"))
                assertFalse(localizedProfileNameRuntime(urnetworkBest).contains("بهترین"))
            }
        }
        assertTrue(countryByLang.size >= 4, "Expected distinct country translations across locales, got $countryByLang")
    }

    @Test
    fun `ensureBuiltInTorServers seeds ready server without config and upgrades legacy Tor name`() {
        val repo = ConfigRepository(MemoryKvStore())
        val added = repo.ensureBuiltInTorServers()
        assertEquals(1, added)

        val torProfiles = repo.profiles.value.filter { it.isTor }
        assertEquals(1, torProfiles.size)
        val seeded = torProfiles.single()
        assertEquals(ConfigRepository.BUILTIN_TOR_ID, seeded.id)
        assertEquals(ConfigRepository.BUILTIN_TOR_DEFAULT_NAME, seeded.name)
        assertEquals("", seeded.subscriptionId)

        // Calling again must not duplicate the built-in entry
        assertEquals(0, repo.ensureBuiltInTorServers())
        assertEquals(1, repo.profiles.value.count { it.isTor })

        // Legacy profile named "Tor" is normalized to BUILTIN_TOR_DEFAULT_NAME
        val legacyStore = MemoryKvStore()
        val legacyRepo = ConfigRepository(legacyStore)
        val legacyTor = legacyRepo.addTor(name = "Tor")
        assertEquals(0, legacyRepo.ensureBuiltInTorServers())
        assertEquals(
            ConfigRepository.BUILTIN_TOR_DEFAULT_NAME,
            legacyRepo.profile(legacyTor.id)?.name,
        )
    }

    @Test
    fun `PingService measureAll runs batch probe for all Argo profiles instead of skipping them`() = runBlocking {
        ArgoRuntime.install(MemoryKvStore())
        val p1 = ArgoBuiltInServers.toVpnProfile(
            ArgoProfile(host = "bridge-a.example.org", port = 443, kind = ArgoProfile.KIND_BRIDGE, userAdded = false).normalized(),
        )
        val p2 = ArgoBuiltInServers.toVpnProfile(
            ArgoProfile(host = "falcon-b.example.org", port = 443, kind = ArgoProfile.KIND_FALCON, userAdded = true).normalized(),
        )

        var seenBatchIds: List<String> = emptyList()
        ArgoRuntime.probeBatchAction = { endpoints, onEach ->
            seenBatchIds = endpoints.map { it.endpointId }
            for (ep in endpoints) {
                val ms = if (ep.host == "bridge-a.example.org") 142L else 218L
                val cc = if (ep.host == "bridge-a.example.org") "DE" else "NL"
                onEach(ep.endpointId, ms, cc)
            }
        }

        val results = linkedMapOf<String, Pair<Int?, String?>>()
        var maxDone = 0
        var lastTotal = 0
        PingService.measureAll(
            profiles = listOf(p1, p2),
            useRealDelay = true,
            onProgress = { done, total ->
                maxDone = done
                lastTotal = total
            },
            onResult = { id, ms, cc ->
                results[id] = ms to cc
            },
        )

        assertEquals(2, seenBatchIds.size)
        assertEquals(2, lastTotal)
        assertEquals(2, maxDone)
        assertEquals(142 to "DE", results[p1.id])
        assertEquals(218 to "NL", results[p2.id])
    }

    @Test
    fun `Argo userAdded manual bridges and falcons stay strictly partitioned from public pool`() {
        val store = MemoryKvStore()
        ArgoRuntime.install(store)
        val customFalcon = ArgoProfile(
            host = "my-custom-falcon.example.org",
            port = 443,
            kind = ArgoProfile.KIND_FALCON,
            userAdded = true,
        ).normalized()
        val publicBridge = ArgoProfile(
            host = "public-scraped.example.org",
            port = 443,
            kind = ArgoProfile.KIND_BRIDGE,
            userAdded = false,
        ).normalized()

        val merged = ArgoBuiltInServers.buildVpnProfiles(existingCustom = listOf(customFalcon, publicBridge))
        val manual = merged.filter { it.argoSettings()?.userAdded == true }
        val pool = merged.filterNot { it.argoSettings()?.userAdded == true }

        assertEquals(1, manual.size)
        assertEquals("my-custom-falcon.example.org", manual.single().address)
        assertTrue(pool.any { it.address == "public-scraped.example.org" })
        assertFalse(pool.any { it.address == "my-custom-falcon.example.org" })
    }

    @Test
    fun `Proton cookieHeaderForUid scopes AUTH and REFRESH cookies without leaking other sessions`() {
        val store = MemoryKvStore()
        ProtonRuntime.install(store)
        val repo = ConfigRepository(store)
        val actions = JvmProtonActions(repo) { null }

        val rawCookies = "Session-Id=sid123; AUTH-uidFirst=tokFirst; REFRESH-uidFirst=refFirst; AUTH-uidSecond=tokSecond; REFRESH-uidSecond=refSecond; Tag=v1"
        val scoped = actions.cookieHeaderForUid(rawCookies, "uidFirst")

        assertTrue(scoped.contains("AUTH-uidFirst=tokFirst"))
        assertTrue(scoped.contains("REFRESH-uidFirst=refFirst"))
        assertTrue(scoped.contains("Session-Id=sid123"))
        assertTrue(scoped.contains("Tag=v1"))
        assertFalse(scoped.contains("AUTH-uidSecond"))
        assertFalse(scoped.contains("REFRESH-uidSecond"))
    }
}
