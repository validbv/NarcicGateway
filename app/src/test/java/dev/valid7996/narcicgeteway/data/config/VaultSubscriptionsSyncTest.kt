package dev.valid7996.narcicgeteway.data.config

import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultSubscriptionsSyncTest {

    @After
    fun tearDown() {
        VaultSyncBridge.isAvailable = null
        VaultSyncBridge.fetcher = null
    }

    @Test
    fun sync_imports_locked_vault_packs_and_excludes_exports() = runBlocking {
        val repo = ConfigRepository(InMemoryKeyValueStore())
        repo.addSubscription(name = "User Custom", url = "https://example.com/sub.txt")

        val futureSec = (System.currentTimeMillis() / 1000L) + 86_400L
        val futureMs = System.currentTimeMillis() + 172_800_000L
        val expiredMs = System.currentTimeMillis() - 60_000L

        val json = """
            {
              "syncedAt": ${System.currentTimeMillis()},
              "count": 3,
              "subscriptions": [
                {
                  "id": "pack_alpha",
                  "name": "Alpha Pack",
                  "expireAt": $futureSec,
                  "configs": [
                    "vless://11111111-1111-4111-8111-111111111111@1.2.3.4:443?security=tls#Alpha-1",
                    "trojan://pass@5.6.7.8:443#Alpha-2"
                  ]
                },
                {
                  "id": "pack_beta",
                  "name": "Beta Pack",
                  "expireAt": $futureMs,
                  "configs": [
                    "vless://22222222-2222-4222-8222-222222222222@9.10.11.12:443?security=tls#Beta-1"
                  ]
                },
                {
                  "id": "pack_expired",
                  "name": "Expired Pack",
                  "expireAt": $expiredMs,
                  "configs": [
                    "vless://33333333-3333-4333-8333-333333333333@13.14.15.16:443?security=tls#Expired-1"
                  ]
                }
              ]
            }
        """.trimIndent()

        var receivedSecret: String? = null
        VaultSyncBridge.isAvailable = { true }
        VaultSyncBridge.fetcher = { secret ->
            receivedSecret = secret
            json
        }
        assertFalse(repo.hasRedeemedVaultSecret())
        assertTrue(repo.refreshVaultSubscriptions().isFailure)
        assertTrue(repo.redeemVaultSecret("   ").isFailure)

        val total = repo.redeemVaultSecret("  secret-code-123  ").getOrThrow()
        assertEquals("secret-code-123", receivedSecret)
        assertEquals("secret-code-123", repo.savedVaultSecret())
        assertTrue(repo.hasRedeemedVaultSecret())
        assertEquals(3, total)

        val alphaSub = repo.subscriptions.value.firstOrNull { it.id == "vault:pack_alpha" }
        val betaSub = repo.subscriptions.value.firstOrNull { it.id == "vault:pack_beta" }
        assertNotNull(alphaSub)
        assertNotNull(betaSub)
        assertTrue(repo.subscriptions.value.none { it.id == "vault:pack_expired" })
        assertTrue(repo.subscriptions.value.any { it.name == "User Custom" && it.url == "https://example.com/sub.txt" })

        assertEquals(ConfigRepository.VAULT_OPAQUE_URL, alphaSub!!.url)
        assertTrue(ConfigRepository.isDefaultSubscription(alphaSub.id))
        assertTrue(ConfigRepository.isVaultSubscription(alphaSub.id))
        assertEquals(futureSec * 1000L, alphaSub.expireAt)
        assertEquals(2, alphaSub.serverCount)

        val alphaProfiles = repo.profiles.value.filter { it.subscriptionId == "vault:pack_alpha" }
        assertEquals(2, alphaProfiles.size)
        assertTrue(
            alphaProfiles.all {
                it.isLocked &&
                    it.source is ProfileSource.Sealed &&
                    it.address == "•••" &&
                    it.port == 0 &&
                    it.rawPayload() == null &&
                    it.resolveUnsealed()?.standardLink != null &&
                    it.expiresAt == futureSec * 1000L
            },
        )

        val exported = repo.exportAllPayloads()
        assertFalse(exported.contains("1.2.3.4"))
        assertFalse(exported.contains("9.10.11.12"))

        val firstAlphaId = alphaProfiles.first().id
        repo.setActive(firstAlphaId)
        repo.setPing(firstAlphaId, 42)

        // Refresh drops pack_beta, updates pack_alpha, and preserves existing profile identity/ping.
        val refreshedJson = """
            {
              "syncedAt": ${System.currentTimeMillis()},
              "count": 1,
              "subscriptions": [
                {
                  "id": "pack_alpha",
                  "name": "Alpha Renamed",
                  "expireAt": $futureMs,
                  "configs": [
                    "vless://11111111-1111-4111-8111-111111111111@1.2.3.4:443?security=tls#Alpha-1"
                  ]
                }
              ]
            }
        """.trimIndent()
        VaultSyncBridge.fetcher = { secret ->
            assertEquals("secret-code-123", secret)
            refreshedJson
        }
        val refreshedCount = repo.updateSubscription("vault:pack_alpha").getOrThrow()
        assertEquals(1, refreshedCount)

        val updatedAlpha = repo.subscriptions.value.first { it.id == "vault:pack_alpha" }
        assertEquals("Alpha Renamed", updatedAlpha.name)
        assertTrue(repo.subscriptions.value.none { it.id == "vault:pack_beta" })
        assertTrue(repo.profiles.value.none { it.subscriptionId == "vault:pack_beta" })

        val keptProfile = repo.profiles.value.single { it.subscriptionId == "vault:pack_alpha" }
        assertEquals(firstAlphaId, keptProfile.id)
        assertEquals(42, keptProfile.lastPingMs)
        assertEquals(firstAlphaId, repo.activeId.value)

        // Failed redeem with wrong code must keep previous valid code & cached packs intact,
        // and propagate typed VaultFetchException codes cleanly for UI diagnostics.
        VaultSyncBridge.fetcher = { secret ->
            if (secret == "wrong-code") throw VaultFetchException("HTTP_401") else refreshedJson
        }
        val wrongRes = repo.redeemVaultSecret("wrong-code")
        assertTrue(wrongRes.isFailure)
        assertEquals("HTTP_401", (wrongRes.exceptionOrNull() as? VaultFetchException)?.code)
        assertEquals("secret-code-123", repo.savedVaultSecret())
        assertEquals(1, repo.profiles.value.count { it.subscriptionId == "vault:pack_alpha" })

        // Empty/failed native response must keep existing cached vault pack intact.
        VaultSyncBridge.fetcher = { "" }
        assertTrue(repo.updateSubscription("vault:pack_alpha").isFailure)
        assertEquals(1, repo.profiles.value.count { it.subscriptionId == "vault:pack_alpha" })

        // updateAllSubscriptions calls the vault fetcher once with the saved secret.
        var fetcherCalls = 0
        VaultSyncBridge.fetcher = { secret ->
            assertEquals("secret-code-123", secret)
            fetcherCalls++
            refreshedJson
        }
        repo.updateAllSubscriptions()
        assertEquals(1, fetcherCalls)
        assertEquals(1, repo.profiles.value.count { it.subscriptionId == "vault:pack_alpha" })

        // Clearing active code wipes vault subscriptions & servers while leaving user subs untouched.
        val cleared = repo.clearVaultSecret(removeVaultSubscriptions = true)
        assertEquals(1, cleared)
        assertFalse(repo.hasRedeemedVaultSecret())
        assertTrue(repo.subscriptions.value.none { ConfigRepository.isVaultSubscription(it.id) })
        assertTrue(repo.subscriptions.value.any { it.name == "User Custom" && it.url == "https://example.com/sub.txt" })
    }

    @Test
    fun sync_skips_unchanged_vault_packs_without_resealing_them() {
        val repo = ConfigRepository(InMemoryKeyValueStore())
        val futureSec = (System.currentTimeMillis() / 1000L) + 86_400L
        val json = """
            {
              "syncedAt": 1,
              "count": 2,
              "subscriptions": [
                {
                  "id": "pack_alpha",
                  "name": "Alpha Pack",
                  "expireAt": $futureSec,
                  "configs": [
                    "vless://11111111-1111-4111-8111-111111111111@1.2.3.4:443?security=tls#Alpha-1",
                    "trojan://pass@5.6.7.8:443#Alpha-2"
                  ]
                },
                {
                  "id": "pack_beta",
                  "name": "Beta Pack",
                  "expireAt": $futureSec,
                  "configs": [
                    "vless://22222222-2222-4222-8222-222222222222@9.10.11.12:443?security=tls#Beta-1"
                  ]
                }
              ]
            }
        """.trimIndent()

        assertEquals(3, repo.syncVaultSubscriptions(json).getOrThrow().values.sum())
        val before = repo.profiles.value.associate { profile ->
            profile.id to (profile.source as ProfileSource.Sealed).zsxBase64
        }

        // Re-syncing the same pack must not re-import/re-seal anything. A fresh nonce would
        // change every sealed payload, so equal payloads prove the cheap path was taken.
        assertEquals(3, repo.syncVaultSubscriptions(json).getOrThrow().values.sum())
        val after = repo.profiles.value.associate { profile ->
            profile.id to (profile.source as ProfileSource.Sealed).zsxBase64
        }
        assertEquals(before, after)
        assertEquals(2, repo.subscriptions.value.count { ConfigRepository.isVaultSubscription(it.id) })
    }

    @Test
    fun ensureDefaultSubscriptions_keeps_restored_catalog_and_purges_obsolete_ids() {
        val store = InMemoryKeyValueStore()
        val seed = ConfigRepository(store)
        seed.addSubscription("Legacy", "https://example.com/sub.txt")
        seed.addSubscription("SS", "https://example.com/ss.txt")
        seed.addSubscription("WS", "https://example.com/ws.txt")
        val ids = seed.subscriptions.value.map { it.id }
        val rawSubs = store.getString("subscriptions")!!
            .replace(ids[0], "default-narcic-irancell")
            .replace(ids[1], "surfshark-ikev2")
            .replace(ids[2], "default-windscribe-wg-443")
        store.putString("subscriptions", rawSubs)

        VaultSyncBridge.fetcher = { null }
        val upgraded = ConfigRepository(store)
        upgraded.ensureDefaultSubscriptions(autoFetch = false)
        if (dev.valid7996.narcicgeteway.BuildConfig.INCLUDE_DEFAULT_SUBSCRIPTIONS) {
            assertTrue(upgraded.subscriptions.value.none { it.id == "default-narcic-irancell" })
            assertTrue(upgraded.subscriptions.value.none { it.id == "surfshark-ikev2" })
            assertTrue(upgraded.subscriptions.value.none { it.id == "default-windscribe-wg-443" })
        }
        assertTrue(upgraded.subscriptions.value.none { ConfigRepository.isDefaultSubscription(it.id) })
    }
}
