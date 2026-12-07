package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.config.Subscription
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopDefaultSubsIsolationTest {
    private class FakeKeyValueStore : KeyValueStore {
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

    @Test
    fun `desktop catalog strictly matches INCLUDE_DEFAULT_SUBSCRIPTIONS`() {
        val repo = ConfigRepository(FakeKeyValueStore())
        repo.ensureBuiltInNarcissusServers()
        if (DesktopBuildConfig.INCLUDE_DEFAULT_SUBSCRIPTIONS) {
            repo.ensureDefaultSubscriptions(autoFetch = false)
        }
        val subs = repo.subscriptions.value
        assertTrue(subs.any { it.id == ConfigRepository.DEFAULT_SUB_FIREFOX_VPN })
        if (!DesktopBuildConfig.INCLUDE_DEFAULT_SUBSCRIPTIONS) {
            assertEquals(1, subs.size, "clean desktop build must seed only Firefox VPN")
            assertFalse(ConfigRepository.isDefaultSubscription("surfshark-ikev2"))
            repo.ensureDefaultSubscriptions(autoFetch = false)
            assertEquals(1, repo.subscriptions.value.size)
        } else {
            assertEquals(19, subs.size, "full desktop build should include Firefox VPN + 18 nargesbv/hew subs")
            assertTrue(subs.none { it.url.contains("Narcic_APK") || it.url.contains("hamedp-71") })
        }
    }

    @Test
    fun `upgrading from legacy default subs prunes retired defaults and updates kept URLs`() {
        if (!DesktopBuildConfig.INCLUDE_DEFAULT_SUBSCRIPTIONS) return
        val store = FakeKeyValueStore()
        val legacySubs = listOf(
            Subscription(id = "default-narcic-irancell", name = "ایرانسل", url = "https://old/irancell"),
            Subscription(id = "default-mci", name = "همراه اول", url = "https://old/mci"),
            Subscription(id = "default-windscribe-openvpn", name = "Windscribe OpenVPN", url = "https://old/ws"),
            Subscription(id = "default-surfshark-ikev2", name = "Surfshark IKEv2", url = "https://old/ss-ikev2"),
            Subscription(id = "surfshark-ikev2", name = "Surfshark IKEv2", url = "https://old/new-ss-ikev2"),
            Subscription(id = "custom-user-sub", name = "My Custom Sub", url = "https://example.com/sub.txt"),
        )
        store.putString("subscriptions", Json.encodeToString(legacySubs))
        val repo = ConfigRepository(store)
        repo.ensureDefaultSubscriptions(autoFetch = false)
        val subs = repo.subscriptions.value
        assertTrue(subs.none { it.id == "default-narcic-irancell" || it.id == "default-windscribe-openvpn" || it.id == "default-surfshark-ikev2" })
        assertTrue(subs.any { it.id == "custom-user-sub" && it.url == "https://example.com/sub.txt" })
        val updatedSurfshark = subs.first { it.id == "surfshark-ikev2" }
        assertTrue(updatedSurfshark.url.startsWith("https://raw.githubusercontent.com/nargesbv/hew/"))
    }
}
