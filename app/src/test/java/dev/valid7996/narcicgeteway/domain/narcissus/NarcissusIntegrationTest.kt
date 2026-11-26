package dev.valid7996.narcicgeteway.domain.narcissus

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.data.config.InMemoryKeyValueStore
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NarcissusIntegrationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `ensureBuiltInNarcissusServers seeds ready server list idempotently`() {
        val repo = ConfigRepository(InMemoryKeyValueStore())
        val inserted = repo.ensureBuiltInNarcissusServers()
        assertEquals(NarcissusBuiltInServers.CURATED.size, inserted)

        val subs = repo.subscriptions.value
        val fxSub = subs.firstOrNull { it.id == NarcissusBuiltInServers.SUBSCRIPTION_ID }
        assertNotNull(fxSub)
        assertEquals("Firefox VPN", fxSub?.name)
        assertEquals(NarcissusBuiltInServers.CURATED.size, fxSub?.serverCount)

        val profiles = repo.profiles.value
        assertEquals(NarcissusBuiltInServers.CURATED.size, profiles.size)
        assertTrue(profiles.all { it.source is ProfileSource.Narcissus && it.engineLabel == "Firefox VPN" })
        assertTrue(profiles.any { it.countryCode == "de" && it.address == "muc139.m1.fastly-masque.net" })

        val secondPass = repo.ensureBuiltInNarcissusServers()
        assertEquals(0, secondPass)
        assertEquals(NarcissusBuiltInServers.CURATED.size, repo.profiles.value.size)
    }

    @Test
    fun `remote settings parser filters quarantined and catchall entries`() {
        val sample = """
            {
              "data": [
                {
                  "code": "DE",
                  "name": "Germany",
                  "cities": [
                    {
                      "name": "Munich",
                      "code": "MUC",
                      "servers": [
                        {"hostname": "dead.example", "port": 2499, "quarantined": true},
                        {"hostname": "muc139.m1.fastly-masque.net", "port": 2499, "quarantined": false}
                      ]
                    }
                  ]
                },
                {
                  "code": "US",
                  "name": "CatchAll Anycast",
                  "filter_expression": "env.version|versionCompare(\"151.0a1\") < 0",
                  "cities": [{"name": "USA", "code": "US", "servers": [{"hostname": "p.m1.fastly-masque.net", "port": 2499}]}]
                },
                {
                  "code": "REC",
                  "name": "Recomended Location",
                  "cities": [{"name": "REC", "code": "REC", "servers": [{"hostname": "p.m1.fastly-masque.net", "port": 2499}]}]
                }
              ]
            }
        """.trimIndent()

        var seq = 0
        val parsed = NarcissusBuiltInServers.parseRemoteSettingsToProfiles(
            rawJson = sample,
            idGenerator = { "id-${++seq}" },
            addedAt = 100L,
        )
        assertEquals(3, parsed.size)
        assertEquals("fastest", parsed[0].narcissusSettings()?.countryCode)
        assertEquals("", parsed[1].narcissusSettings()?.countryCode)
        assertEquals("DE", parsed[2].narcissusSettings()?.countryCode)
        assertEquals("muc139.m1.fastly-masque.net", parsed[2].address)
    }

    @Test
    fun `reserved ports avoid shim collision`() {
        assertTrue(LocalPorts.isInternal(LocalPorts.NARCISSUS_SOCKS))
        assertTrue(LocalPorts.isInternal(LocalPorts.NARCISSUS_API))
        assertFalse(LocalPorts.NARCISSUS_API == LocalPorts.SHIM)
        assertFalse(LocalPorts.NARCISSUS_SOCKS == LocalPorts.SHIM)
    }

    @Test
    fun `runtime auth check reflects ready vs reauth accounts`() {
        NarcissusRuntime.updateAccounts(emptyList())
        assertTrue(NarcissusRuntime.needsAuthentication())

        NarcissusRuntime.updateAccounts(
            listOf(
                NarcissusAccount(
                    id = "acc-1",
                    email = "user@example.com",
                    enabled = true,
                    active = true,
                    status = NarcissusAccount.STATUS_REAUTH_REQUIRED,
                ),
            ),
        )
        assertTrue(NarcissusRuntime.needsAuthentication())

        NarcissusRuntime.updateAccounts(
            listOf(
                NarcissusAccount(
                    id = "acc-1",
                    email = "user@example.com",
                    enabled = true,
                    active = true,
                    status = NarcissusAccount.STATUS_READY,
                    usage = NarcissusAccountUsage(limitBytes = 50L * 1024 * 1024 * 1024, remainingBytes = 40L * 1024 * 1024 * 1024),
                ),
            ),
        )
        assertFalse(NarcissusRuntime.needsAuthentication())
        assertEquals("acc-1", NarcissusRuntime.activeAccount.value?.id)
        NarcissusRuntime.updateAccounts(emptyList())
    }

    @Test
    fun `status and signin json DTOs decode daemon payloads cleanly`() {
        val statusPayload = """
            {
              "state": {"phase": "running", "message": "Proxy running"},
              "proxy": {"listen": "127.0.0.1:10920", "country_code": "DE", "country_name": "Germany", "transport": "h2"},
              "selection": "DE",
              "traffic": {"up": 1024, "down": 4096, "up_rate": 128, "down_rate": 512}
            }
        """.trimIndent()
        val status = json.decodeFromString(NarcissusStatusView.serializer(), statusPayload)
        assertEquals(NarcissusEngineState.PHASE_RUNNING, status.state.phase)
        assertEquals("DE", status.selection)
        assertEquals(4096L, status.traffic?.down)
        assertEquals(512L, status.traffic?.downRate)

        val signInPayload = """
            {"id":"s1","email":"a@b.c","step":"need_email_code","message":"Enter code","password_accepted":true}
        """.trimIndent()
        val signIn = json.decodeFromString(NarcissusSignInState.serializer(), signInPayload)
        assertTrue(signIn.needsInput)
        assertFalse(signIn.isTerminal)
        assertTrue(signIn.passwordAccepted)
        assertNull(status.exit)
    }
}
