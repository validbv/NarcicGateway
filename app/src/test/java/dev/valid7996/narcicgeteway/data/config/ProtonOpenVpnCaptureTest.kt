package dev.valid7996.narcicgeteway.data.config

import dev.valid7996.narcicgeteway.domain.proton.ProtonBuiltInServers
import dev.valid7996.narcicgeteway.domain.proton.ProtonProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtonOpenVpnCaptureTest {
    private val ovpn = """
        client
        dev tun
        proto tcp
        remote nl-free-01.protonvpn.net 443
        remote nl-free-01.protonvpn.net 7770
        auth-user-pass
        remote-cert-tls server
        cipher AES-256-GCM
        <ca>
        -----BEGIN CERTIFICATE-----
        MIIBexample
        -----END CERTIFICATE-----
        </ca>
        <tls-auth>
        -----BEGIN OpenVPN Static key V1-----
        abcdef
        -----END OpenVPN Static key V1-----
        </tls-auth>
        key-direction 1
    """.trimIndent()

    @Test
    fun `captured ovpn lands under proton subscription labelled openvpn`() {
        val repo = ConfigRepository(InMemoryKeyValueStore())
        val added = repo.addProtonOpenVpn(
            ovpn,
            fileName = "NL-FREE_1.protonvpn.tcp.ovpn",
            username = "alice",
            password = "secret",
        ).getOrThrow()
        assertEquals("NL-FREE 1.protonvpn.tcp", added.name)
        assertEquals(ProtonBuiltInServers.SUBSCRIPTION_ID, added.subscriptionId)
        assertEquals("Proton · OpenVPN TCP", added.transportLabel)
        assertEquals("OPENVPN", added.protocol)
        assertTrue(added.isOpenVpn)
        assertTrue(ProtonBuiltInServers.isProtonOpenVpnProfile(added))
        val core = added.toXrayConfigJson()
        assertTrue(core.contains("\"openvpn-client\""))
        assertTrue(added.rawPayload().orEmpty().contains("\"username\": \"alice\""))
    }

    @Test
    fun `recapture refreshes same profile and credentials apply later`() {
        val repo = ConfigRepository(InMemoryKeyValueStore())
        val first = repo.addProtonOpenVpn(ovpn, fileName = "NL-FREE_1.ovpn").getOrThrow()
        val second = repo.addProtonOpenVpn(ovpn, fileName = "NL-FREE_1.ovpn").getOrThrow()
        assertEquals(first.id, second.id)
        assertEquals(1, repo.profiles.value.count { ProtonBuiltInServers.isProtonOpenVpnProfile(it) })
        assertEquals(1, repo.applyProtonOpenVpnCredentials("bob", "hunter2"))
        val payload = repo.profiles.value.single().rawPayload().orEmpty()
        assertTrue(payload.contains("\"username\": \"bob\""))
        assertTrue(payload.contains("\"password\": \"hunter2\""))
    }

    @Test
    fun `wireguard resync keeps captured openvpn profiles`() {
        val repo = ConfigRepository(InMemoryKeyValueStore())
        repo.addProtonOpenVpn(ovpn, fileName = "NL-FREE_1.ovpn").getOrThrow()
        repo.upsertProtonServers(
            listOf(
                ProtonProfile(
                    logicalName = "NL-FREE#1",
                    countryCode = "NL",
                    entryIp = "198.51.100.7",
                    wgPublicKey = "pub",
                    privateKey = "priv",
                ),
            ),
            replaceExisting = true,
        )
        assertEquals(1, repo.profiles.value.count { ProtonBuiltInServers.isProtonOpenVpnProfile(it) })
        assertEquals(1, repo.profiles.value.count { it.isProton })
    }

    @Test
    fun `name and country come from file name or host`() {
        assertEquals(
            "US-FREE 2",
            ProtonBuiltInServers.openVpnName("US-FREE_2.ovpn", ovpn),
        )
        assertEquals("NL", ProtonBuiltInServers.openVpnCountryCode("NL-FREE 1", "x.protonvpn.net"))
        assertEquals("NL", ProtonBuiltInServers.openVpnCountryCode("Free server", "nl-free-01.protonvpn.net"))
    }
}
