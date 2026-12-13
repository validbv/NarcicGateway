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

        assertTrue(subs.isEmpty())
        assertFalse(ConfigRepository.isDefaultSubscription("surfshark-ikev2"))
        assertFalse(ConfigRepository.isDefaultSubscription("default-windscribe-wg-443"))
        assertFalse(ConfigRepository.isDefaultSubscription("default-surfshark-ikev2"))
        assertFalse(subs.any { it.url.contains("nargesbv") || it.url.contains("Narcic_APK") || it.url.contains("hamedp-71") })
        if (BuildConfig.INCLUDE_DEFAULT_SUBSCRIPTIONS) {
            assertFalse(repo.hasRedeemedVaultSecret())
        }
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
