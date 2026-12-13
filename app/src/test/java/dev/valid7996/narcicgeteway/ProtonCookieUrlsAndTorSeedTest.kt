package dev.valid7996.narcicgeteway

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import dev.valid7996.narcicgeteway.ui.PROTON_COOKIE_QUERY_URLS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtonCookieUrlsAndTorSeedTest {
    private class MemoryKvStore : KeyValueStore {
        private val map = linkedMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun getInt(key: String, default: Int): Int = map[key]?.toIntOrNull() ?: default
        override fun putInt(key: String, value: Int) { map[key] = value.toString() }
        override fun getBoolean(key: String, default: Boolean): Boolean = map[key]?.toBooleanStrictOrNull() ?: default
        override fun putBoolean(key: String, value: Boolean) { map[key] = value.toString() }
        override fun remove(key: String) { map.remove(key) }
    }

    @Test
    fun `PROTON_COOKIE_QUERY_URLS covers sub-path scoped API cookie URLs`() {
        assertTrue(PROTON_COOKIE_QUERY_URLS.contains("https://account.protonvpn.com/api"))
        assertTrue(PROTON_COOKIE_QUERY_URLS.contains("https://account.protonvpn.com/api/vpn/v2"))
        assertTrue(PROTON_COOKIE_QUERY_URLS.contains("https://account.protonvpn.com/api/auth/v4"))
        assertTrue(PROTON_COOKIE_QUERY_URLS.contains("https://account.protonvpn.com/api/core/v4"))
        assertTrue(PROTON_COOKIE_QUERY_URLS.contains("https://account.proton.me/api"))
        assertTrue(PROTON_COOKIE_QUERY_URLS.contains("https://vpn.proton.me/api"))
    }

    @Test
    fun `built-in Tor + WebTunnel seeds ready-to-connect with expected canonical name`() {
        val repo = ConfigRepository(MemoryKvStore())
        assertEquals(1, repo.ensureBuiltInTorServers())
        val seeded: VpnProfile = repo.profiles.value.first { it.isTor }
        assertEquals(ConfigRepository.BUILTIN_TOR_ID, seeded.id)
        assertEquals("تور + وب تانل", seeded.name)
    }
}
