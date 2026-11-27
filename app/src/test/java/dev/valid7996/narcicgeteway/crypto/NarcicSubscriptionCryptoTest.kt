package dev.valid7996.narcicgeteway.crypto

import dev.valid7996.narcicgeteway.BuildConfig
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.data.config.InMemoryKeyValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NarcicSubscriptionCryptoTest {

    @Test
    fun default_subscriptions_match_build_flag() {
        val repo = ConfigRepository(InMemoryKeyValueStore())
        repo.ensureDefaultSubscriptions(autoFetch = false)
        val subs = repo.subscriptions.value

        if (!BuildConfig.INCLUDE_DEFAULT_SUBSCRIPTIONS) {
            assertTrue("clean build must ship zero default subscriptions", subs.isEmpty())
            assertFalse(ConfigRepository.isDefaultSubscription("default-surfshark-ikev2"))
            return
        }

        val expected = listOf(
            "default-surfshark-ikev2" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/surfshark_ikev2_locked.txt",
            "default-surfshark-ovpn-tcp" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/surfshark_openvpn_tcp_locked.json",
            "default-surfshark-ovpn-udp" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/surfshark_openvpn_udp_locked.json",
            "default-surfshark-wireguard" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/surfshark_wireguard_locked.json",
            "default-windscribe-ikev2" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_ikev2_locked.txt",
            "default-windscribe-wg-443" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribewg_443_locked.txt",
            "default-windscribe-wg-80" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribewg_80_locked.txt",
            "default-windscribe-wg-53" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribewg_53_locked.txt",
            "default-windscribe-wg-1194" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribewg_1194_locked.txt",
            "default-windscribe-wg-65142" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribewg_65142_locked.txt",
            "default-windscribe-ovpn-udp-443" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_openvpn_udp_443_locked.json",
            "default-windscribe-ovpn-udp-80" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_openvpn_udp_80_locked.json",
            "default-windscribe-ovpn-udp-53" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_openvpn_udp_53_locked.json",
            "default-windscribe-ovpn-udp-1194" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_openvpn_udp_1194_locked.json",
            "default-windscribe-ovpn-udp-54783" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_openvpn_udp_54783_locked.json",
            "default-windscribe-ovpn-tcp-443" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_openvpn_tcp_443_locked.json",
            "default-windscribe-ovpn-tcp-80" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_openvpn_tcp_80_locked.json",
            "default-windscribe-ovpn-tcp-1194" to "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_openvpn_tcp_1194_locked.json",
        )
        assertEquals(expected.size, subs.size)
        expected.forEach { (id, url) ->
            val match = subs.firstOrNull { it.id == id }
            assertEquals("URL mismatch for $id", url, match?.url)
            assertTrue(ConfigRepository.isDefaultSubscription(id))
        }
        assertFalse(subs.any { it.url.contains("Narcic_APK") || it.url.contains("hamedp-71") })
    }

    @Test
    fun encrypt_and_decrypt_subscription_roundtrip_with_multiline_content() {
        val configs = listOf(
            "vless://433740ea-3d53-43bf-8887-a90af78ae753@172.67.217.240:443?security=tls#Server1",
            "wireguard://abc@5.6.7.8:51820?publickey=xyz#Server2",
            "vmess://eyJ2IjoiMiIsInBzIjoiVGVzdCJ9"
        ).joinToString("\n")

        val encrypted = NarcicSubscriptionCrypto.encryptSubscription(configs)
        assertTrue(encrypted.startsWith("NRGSUB1:"))
        assertTrue(NarcicSubscriptionCrypto.isEncryptedSubscription(encrypted))
        assertFalse(NarcicSubscriptionCrypto.isEncryptedSubscription("vless://normal-link"))

        val decrypted = NarcicSubscriptionCrypto.decryptSubscription(encrypted)
        assertEquals(configs, decrypted)
    }
}
