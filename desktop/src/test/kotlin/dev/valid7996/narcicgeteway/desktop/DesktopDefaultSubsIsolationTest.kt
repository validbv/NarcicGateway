package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.crypto.JvmVaultClient
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.data.config.VaultSyncBridge
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.Subscription
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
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

    @AfterTest
    fun tearDown() {
        VaultSyncBridge.isAvailable = null
        VaultSyncBridge.fetcher = null
    }

    @Test
    fun `desktop catalog never embeds GitHub subscriptions regardless of INCLUDE_DEFAULT_SUBSCRIPTIONS`() {
        val repo = ConfigRepository(FakeKeyValueStore())
        repo.ensureBuiltInNarcissusServers()
        repo.ensureDefaultSubscriptions(autoFetch = false)
        val subs = repo.subscriptions.value
        assertTrue(subs.any { it.id == ConfigRepository.DEFAULT_SUB_FIREFOX_VPN })
        assertEquals(1, subs.size, "desktop build must seed only Firefox VPN and zero GitHub subscriptions")
        assertFalse(ConfigRepository.isDefaultSubscription("surfshark-ikev2"))
        assertFalse(ConfigRepository.isDefaultSubscription("default-windscribe-wg-443"))
        assertTrue(subs.none { it.url.contains("nargesbv") || it.url.contains("Narcic_APK") || it.url.contains("hamedp-71") })
    }

    @Test
    fun `upgrading from legacy default subs prunes retired GitHub defaults and keeps custom subs`() {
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
        assertTrue(subs.none {
            it.id == "default-narcic-irancell" ||
                it.id == "default-windscribe-openvpn" ||
                it.id == "default-surfshark-ikev2" ||
                it.id == "surfshark-ikev2"
        })
        assertTrue(subs.any { it.id == "custom-user-sub" && it.url == "https://example.com/sub.txt" })
    }

    @Test
    fun `desktop JvmVaultClient encrypt and decrypt roundtrip uses v1 AES-GCM schema`() {
        val secret = "narcic-demo-code-2026"
        val plain = """{"syncedAt":1700000000000,"count":1,"subscriptions":[]}"""
        val envelope = JvmVaultClient.encryptEnvelopeForTest(plain, secret)
        assertTrue(envelope.contains("\"v\":1"))
        assertTrue(envelope.contains("\"iv\""))
        assertTrue(envelope.contains("\"d\""))
        assertEquals(plain, JvmVaultClient.decryptEnvelope(envelope, secret))
        assertNull(JvmVaultClient.decryptEnvelope(envelope, "wrong-secret"))
        val badDec = runCatching {
            val envObj = Json.parseToJsonElement(envelope)
            requireNotNull(envObj)
            JvmVaultClient.decryptEnvelope(envelope, "wrong-secret")
                ?: throw dev.valid7996.narcicgeteway.data.config.VaultFetchException("DEC")
        }.exceptionOrNull() as? dev.valid7996.narcicgeteway.data.config.VaultFetchException
        assertEquals("DEC", badDec?.code)
        val sigA = JvmVaultClient.hmacSha256Hex(secret, "1700000000")
        val sigB = JvmVaultClient.hmacSha256Hex("wrong-secret", "1700000000")
        assertEquals(64, sigA.length)
        assertFalse(sigA == sigB)
    }

    @Test
    fun `desktop redeemVaultSecret imports locked subscriptions and hides payloads from export`() = runBlocking {
        val repo = ConfigRepository(FakeKeyValueStore())
        val futureSec = (System.currentTimeMillis() / 1000L) + 86_400L
        val payload = """
            {
              "syncedAt": ${System.currentTimeMillis()},
              "count": 1,
              "subscriptions": [
                {
                  "id": "desk_pack",
                  "name": "Desktop Pack",
                  "expireAt": $futureSec,
                  "configs": [
                    "vless://44444444-4444-4444-8444-444444444444@198.51.100.7:443?security=tls#Desk-1"
                  ]
                }
              ]
            }
        """.trimIndent()
        VaultSyncBridge.isAvailable = { true }
        VaultSyncBridge.fetcher = { secret -> if (secret == "valid-code") payload else null }

        assertTrue(repo.isVaultCodeEntryAvailable())
        assertTrue(repo.redeemVaultSecret("bad-code").isFailure)
        assertFalse(repo.hasRedeemedVaultSecret())

        val count = repo.redeemVaultSecret(" valid-code ").getOrThrow()
        assertEquals(1, count)
        assertEquals("valid-code", repo.savedVaultSecret())
        assertTrue(repo.hasRedeemedVaultSecret())

        val profile = repo.profiles.value.single { it.subscriptionId == "vault:desk_pack" }
        assertTrue(profile.isLocked)
        assertTrue(profile.source is ProfileSource.Sealed)
        assertEquals("•••", profile.address)
        assertEquals(0, profile.port)
        assertFalse(repo.exportAllPayloads().contains("198.51.100.7"))

        assertEquals(1, repo.clearVaultSecret(removeVaultSubscriptions = true))
        assertFalse(repo.hasRedeemedVaultSecret())
        assertTrue(repo.subscriptions.value.none { ConfigRepository.isVaultSubscription(it.id) })
    }
}
