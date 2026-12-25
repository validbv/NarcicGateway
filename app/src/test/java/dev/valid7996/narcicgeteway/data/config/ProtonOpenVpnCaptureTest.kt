package dev.valid7996.narcicgeteway.data.config

import dev.valid7996.narcicgeteway.domain.proton.ProtonBuiltInServers
import dev.valid7996.narcicgeteway.domain.proton.ProtonProfile
import dev.valid7996.narcicgeteway.domain.config.SingBoxJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        // The OpenVPN remote is a hostname; its resolver must not be sing-box
        // "local" DNS, which is broken on Android (no /etc/resolv.conf).
        assertTrue(core.contains("\"dns-direct\""))
        // Plain DNS on port 53 is filtered on the user's network; the direct
        // resolver must be DoH on 443 or hostname remotes never resolve.
        assertTrue(core.contains("\"type\": \"https\""))
        assertTrue(core.contains("cloudflare-dns.com"))
        // Endpoint session failures must be visible in the log.
        assertTrue(core.contains("\"level\": \"info\""))
        // The phone's raw DNS (1.1.1.1:53) must be hijacked into the
        // sing-box DNS module: protocol:dns only matches after sniff,
        // and port:53 matches without it. Without these the queries
        // flooded the OpenVPN endpoint as packet connections.
        val coreJson = Json.parseToJsonElement(core) as JsonObject
        val singBox = ((coreJson["outbounds"] as JsonArray)
            .map { it as JsonObject }
            .first { (it["protocol"] as? JsonPrimitive)?.content == "singbox" }
            ["settings"] as JsonObject)["config"] as JsonObject
        val routeRules = ((singBox["route"] as JsonObject)["rules"] as JsonArray)
            .map { it as JsonObject }
        assertTrue(routeRules.any {
            (it["action"] as? JsonPrimitive)?.content == "sniff"
        })
        assertTrue(routeRules.any {
            (it["action"] as? JsonPrimitive)?.content == "hijack-dns" &&
                (it["port"] as? JsonPrimitive)?.content == "53"
        })
        // dns-remote resolves through the tunnel over DoH/443, never
        // plain TCP DNS on filtered port 53.
        val dnsServers = ((singBox["dns"] as JsonObject)["servers"] as JsonArray)
            .map { it as JsonObject }
        val dnsRemote = dnsServers.first {
            (it["tag"] as? JsonPrimitive)?.content == "dns-remote"
        }
        assertEquals("https", (dnsRemote["type"] as JsonPrimitive).content)
        assertEquals("1.1.1.1", (dnsRemote["server"] as JsonPrimitive).content)
        assertEquals("443", (dnsRemote["server_port"] as JsonPrimitive).content)
        assertEquals("/dns-query", (dnsRemote["path"] as JsonPrimitive).content)
        assertTrue(dnsRemote.containsKey("detour"))
        assertFalse(dnsServers.any {
            (it["tag"] as? JsonPrimitive)?.content == "dns-remote" &&
                (it["type"] as? JsonPrimitive)?.content == "tcp"
        })
        assertFalse(core.contains("\"type\": \"local\""))
        assertFalse(core.contains("\"type\":\"local\""))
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
        // Credentials must live inside the endpoint; a root-level "password"
        // makes the core fail with: decode config > password: unknown field.
        val root = Json.parseToJsonElement(payload) as JsonObject
        assertFalse(root.containsKey("username"))
        assertFalse(root.containsKey("password"))
        val endpoint = (root["endpoints"] as JsonArray).single() as JsonObject
        assertEquals("openvpn-client", (endpoint["type"] as JsonPrimitive).content)
        assertEquals("bob", (endpoint["username"] as JsonPrimitive).content)
        assertEquals("hunter2", (endpoint["password"] as JsonPrimitive).content)
        val core = Json.parseToJsonElement(repo.profiles.value.single().toXrayConfigJson()) as JsonObject
        assertFalse(core.containsKey("password"))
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

    @Test
    fun `root level credentials are moved into the endpoint`() {
        val broken = """
            {
              "username": "bob",
              "password": "hunter2",
              "endpoints": [
                { "type": "openvpn-client", "tag": "NL", "server": "nl-free-01.protonvpn.net", "server_port": 443 }
              ]
            }
        """.trimIndent()
        val fixed = SingBoxJson.withOpenVpnCredentials(broken, null, null)!!
        val root = Json.parseToJsonElement(fixed) as JsonObject
        assertFalse(root.containsKey("username"))
        assertFalse(root.containsKey("password"))
        val endpoint = (root["endpoints"] as JsonArray).single() as JsonObject
        assertEquals("bob", (endpoint["username"] as JsonPrimitive).content)
        assertEquals("hunter2", (endpoint["password"] as JsonPrimitive).content)
    }
}
