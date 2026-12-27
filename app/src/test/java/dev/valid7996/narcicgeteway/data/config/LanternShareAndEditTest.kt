package dev.valid7996.narcicgeteway.data.config

import dev.valid7996.narcicgeteway.domain.config.LanternProfile
import dev.valid7996.narcicgeteway.domain.config.parseLanternLocations
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.NrgLink
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanternShareAndEditTest {
    private val picked = LanternProfile(
        serverTag = "nl-ams-01",
        country = "NL",
        smartRouting = true,
        blockAds = true,
    )

    @Test
    fun `editing keeps the same server, with the new settings`() {
        val repo = ConfigRepository(InMemoryKeyValueStore())
        val added = repo.addLantern(LanternProfile(), "Lantern")
        repo.setActive(added.id)

        val edited = repo.addLantern(picked, "Lantern NL", id = added.id)

        assertEquals("the same profile, not a second one", 1, repo.profiles.value.size)
        assertEquals(added.id, edited.id)
        assertEquals(added.id, repo.activeId.value)
        assertEquals("Lantern NL", repo.profiles.value.single().name)
        assertEquals(picked, repo.profiles.value.single().lanternSettings())
        assertTrue(repo.profiles.value.single().isLantern)
    }

    @Test
    fun `a share link carries the server choice and the toggles`() {
        val repo = ConfigRepository(InMemoryKeyValueStore())
        val added = repo.addLantern(picked, "Lantern NL")

        val link = repo.shareLinkOf(added)
        assertNotNull("a Lantern profile is shareable", link)
        assertTrue(link!!.startsWith("narcicgeteway://"))
        assertTrue(NrgLink.handles(ProfileSource.Lantern(picked)))

        val other = ConfigRepository(InMemoryKeyValueStore())
        assertEquals(1, other.importText(link).getOrThrow())
        val received = other.profiles.value.single()
        assertEquals("Lantern NL", received.name)
        assertEquals(picked, received.lanternSettings())
        assertTrue(received.isLantern)
    }

    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun `a share link never carries a device id or a token`() {
        // The Radiance core keeps its anonymous account (device id, user token)
        // in its own data directory on the device; nothing of it may ride in
        // the profile or the link, or sharing a server would share the account.
        val link = NrgLink.build("Lantern NL", ProfileSource.Lantern(picked))!!
        val payload = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
            .decode(link.removePrefix(NrgLink.SCHEME))
            .decodeToString()
            .lowercase()

        for (secret in listOf("device", "token", "userid", "user_id", "password", "email")) {
            assertFalse("share link must not mention $secret: $payload", payload.contains(secret))
        }
        // ...while every real setting is in there.
        for (field in listOf("servertag", "country", "smartrouting", "blockads")) {
            assertTrue("share link is missing $field: $payload", payload.contains(field))
        }
    }

    @Test
    fun `profile serialization round-trips`() {
        val json = Json { ignoreUnknownKeys = true }

        val settingsBack = json.decodeFromString(
            LanternProfile.serializer(),
            json.encodeToString(LanternProfile.serializer(), picked),
        )
        assertEquals(picked, settingsBack)

        val profile = VpnProfile.fromLantern(
            settings = picked,
            id = "lantern-1",
            addedAt = 42L,
            name = "Lantern NL",
            subscriptionId = "sub-1",
        )
        val back = json.decodeFromString(
            VpnProfile.serializer(),
            json.encodeToString(VpnProfile.serializer(), profile),
        )
        assertEquals(profile, back)
        assertTrue(back.isLantern)
        assertEquals(picked, back.lanternSettings())
    }

    @Test
    fun `fromLantern defaults to an automatic Lantern profile`() {
        val profile = VpnProfile.fromLantern(
            settings = LanternProfile(),
            id = "lantern-auto",
            addedAt = 1L,
        )

        assertEquals("Lantern", profile.name)
        assertEquals("LANTERN", profile.protocol)
        assertEquals("lantern", profile.address)
        assertEquals(0, profile.port)
        assertEquals("Lantern", profile.transportLabel)
        assertEquals("", profile.subscriptionId)
        assertNull(profile.countryCode)
        assertTrue(profile.isLantern)
        assertEquals(LanternProfile(), profile.lanternSettings())
        // Automatic selection is the default: no pinned server tag.
        assertEquals("", profile.lanternSettings()!!.serverTag)

        val named = VpnProfile.fromLantern(
            settings = LanternProfile(country = "nl"),
            id = "lantern-nl",
            addedAt = 2L,
            name = "Mine",
            subscriptionId = "sub-2",
        )
        assertEquals("Mine", named.name)
        assertEquals("sub-2", named.subscriptionId)
        assertEquals("NL", named.countryCode)
    }

    @Test
    fun `the lantern socks port is internal and collides with nothing`() {
        assertEquals(10970, LocalPorts.LANTERN_SOCKS)
        assertTrue(LocalPorts.isInternal(LocalPorts.LANTERN_SOCKS))
        assertFalse(LocalPorts.isInternal(LocalPorts.LANTERN_SOCKS - 1))
        assertFalse(LocalPorts.isInternal(LocalPorts.LANTERN_SOCKS + 1))

        val others = listOf(
            Triple("xray-socks", LocalPorts.XRAY_SOCKS, LocalPorts.XRAY_SOCKS),
            Triple("xray-http", LocalPorts.XRAY_HTTP, LocalPorts.XRAY_HTTP),
            Triple("sni-spoof", LocalPorts.SNI_SPOOF, LocalPorts.SNI_SPOOF),
            Triple("desktop-metrics", LocalPorts.DESKTOP_METRICS, LocalPorts.DESKTOP_METRICS),
            Triple("shim", LocalPorts.SHIM, LocalPorts.SHIM),
            Triple("psiphon-socks", LocalPorts.PSIPHON_SOCKS, LocalPorts.PSIPHON_SOCKS),
            Triple("psiphon-http", LocalPorts.PSIPHON_HTTP, LocalPorts.PSIPHON_HTTP),
            Triple("ssh", LocalPorts.SSH, LocalPorts.SSH_MAX),
            Triple("dns-tunnel", LocalPorts.DNS_TUNNEL, LocalPorts.DNS_TUNNEL_MAX),
            Triple("master-dns", LocalPorts.MASTER_DNS, LocalPorts.MASTER_DNS_MAX),
            Triple("white-dns", LocalPorts.WHITE_DNS, LocalPorts.WHITE_DNS_MAX),
            Triple("mhrv-http", LocalPorts.MHRV_HTTP, LocalPorts.MHRV_HTTP),
            Triple("mhrv-socks", LocalPorts.MHRV_SOCKS, LocalPorts.MHRV_SOCKS),
            Triple("ssh-over-dns", LocalPorts.SSH_OVER_DNS, LocalPorts.SSH_OVER_DNS_MAX),
            Triple("tor", LocalPorts.TOR_SOCKS, LocalPorts.TOR_SOCKS),
            Triple("aether", LocalPorts.AETHER_SOCKS, LocalPorts.AETHER_EXIT),
            Triple("lan-socks", LocalPorts.LAN_SOCKS, LocalPorts.LAN_SOCKS),
            Triple("chain-carrier", LocalPorts.CHAIN_CARRIER, LocalPorts.CHAIN_CARRIER),
            Triple("narcissus-socks", LocalPorts.NARCISSUS_SOCKS, LocalPorts.NARCISSUS_SOCKS),
            Triple("narcissus-api", LocalPorts.NARCISSUS_API, LocalPorts.NARCISSUS_API),
            Triple("urnetwork", LocalPorts.URNWORK_SOCKS, LocalPorts.URNWORK_SOCKS),
            Triple("geph-socks", LocalPorts.GEPH_SOCKS, LocalPorts.GEPH_SOCKS),
            Triple("geph-control", LocalPorts.GEPH_CONTROL, LocalPorts.GEPH_CONTROL),
            Triple("warp-socks", LocalPorts.WARP_SOCKS, LocalPorts.WARP_SOCKS),
            Triple("warp-chain-socks", LocalPorts.WARP_CHAIN_SOCKS, LocalPorts.WARP_CHAIN_SOCKS),
            Triple("gole-narges-socks", LocalPorts.GOLE_NARGES_SOCKS, LocalPorts.GOLE_NARGES_SOCKS),
            Triple("gole-narges-http", LocalPorts.GOLE_NARGES_HTTP, LocalPorts.GOLE_NARGES_HTTP),
        )
        for ((name, from, to) in others) {
            assertTrue(
                "lantern (${LocalPorts.LANTERN_SOCKS}) overlaps $name ($from..$to)",
                LocalPorts.LANTERN_SOCKS !in from..to,
            )
        }
    }

    @Test
    fun `core server list parses into deduped locations`() {
        // Shape of Radiance IPC GET /servers (servers.Server JSON), trimmed
        // to the fields the picker reads; outbound options are present in
        // the real payload and must be ignored.
        val json = """
        [
          {"tag":"hysteria2x-out-linode-ams-1-ir-free-a","type":"hysteria2x","isLantern":true,
           "outbound":{"type":"hysteria2x","tag":"x","password":"secret"},
           "location":{"country":"Netherlands","city":"Amsterdam","country_code":"NL"}},
          {"tag":"hysteria2x-out-linode-ams-2-ir-free-b","type":"hysteria2x","isLantern":true,
           "location":{"country":"Netherlands","city":"Amsterdam","country_code":"NL"}},
          {"tag":"samizdat-out-lightsail-fra-ir-free-c","type":"samizdat","isLantern":true,
           "location":{"country":"Germany","city":"Frankfurt","country_code":"DE"}},
          {"tag":"shadowsocks-out-lightsail-lon-ir-free-d","type":"shadowsocks","isLantern":true,
           "location":{}},
          {"tag":"personal-1","type":"shadowsocks","isLantern":false,
           "location":{"city":"Home","country_code":"IR"}},
          {"tag":"auto","type":"urltest","isLantern":true,"location":{}}
        ]
        """.trimIndent()
        val locations = parseLanternLocations(json)
        assertEquals(3, locations.size)
        assertEquals("Amsterdam, Netherlands · Hysteria2", locations[0].label)
        assertEquals("Frankfurt, Germany · Samizdat", locations[1].label)
        // No location object fields: city falls back to the tag's city code.
        assertEquals("London · Shadowsocks", locations[2].label)
        assertTrue(locations.none { it.label.contains("secret") })
        assertEquals(emptyList<Any>(), parseLanternLocations("not json"))
        assertEquals(emptyList<Any>(), parseLanternLocations("{}"))
    }

    @Test
    fun `location profile ids are stable across tag rotation`() {
        // Tags carry a per-config uuid; the servers-list entry for a place
        // must keep its id (selection, ping) when the tag rotates, and
        // same-city entries on different protocols stay distinct.
        val first = parseLanternLocations(
            "[{\"tag\":\"hysteria2x-out-fra-ir-free-111\",\"type\":\"hysteria2x\",\"isLantern\":true," +
                "\"location\":{\"country\":\"Germany\",\"city\":\"Frankfurt\",\"country_code\":\"DE\"}}," +
                "{\"tag\":\"samizdat-out-fra-ir-free-222\",\"type\":\"samizdat\",\"isLantern\":true," +
                "\"location\":{\"country\":\"Germany\",\"city\":\"Frankfurt\",\"country_code\":\"DE\"}}]",
        )
        val rotated = parseLanternLocations(
            "[{\"tag\":\"hysteria2x-out-fra-ir-free-999\",\"type\":\"hysteria2x\",\"isLantern\":true," +
                "\"location\":{\"country\":\"Germany\",\"city\":\"Frankfurt\",\"country_code\":\"DE\"}}]",
        )
        assertEquals("lantern-loc-frankfurt-de-hysteria2x", first[0].profileId)
        assertEquals("lantern-loc-frankfurt-de-samizdat", first[1].profileId)
        assertEquals(first[0].profileId, rotated[0].profileId)
    }

    @Test
    fun `core probe ping parses from selection history`() {
        // selection_history is lantern-box TagHistory, written by the
        // core's own URL-test probe cycle; last_success_delay_ms is the
        // real per-location ping shown in the servers list.
        val json = """
        [
          {"tag":"hysteria2x-out-ams-slow","type":"hysteria2x","isLantern":true,
           "location":{"country":"Netherlands","city":"Amsterdam","country_code":"NL"},
           "selection_history":{"last_success_delay_ms":410,"updated_at":"2026-12-27T19:00:00Z"}},
          {"tag":"hysteria2x-out-ams-fast","type":"hysteria2x","isLantern":true,
           "location":{"country":"Netherlands","city":"Amsterdam","country_code":"NL"},
           "selection_history":{"last_success_delay_ms":237,"updated_at":"2026-12-27T19:00:00Z"}},
          {"tag":"samizdat-out-fra","type":"samizdat","isLantern":true,
           "location":{"country":"Germany","city":"Frankfurt","country_code":"DE"},
           "selection_history":{"consecutive_failures":2,"updated_at":"2026-12-27T19:00:00Z"}}
        ]
        """.trimIndent()
        val locations = parseLanternLocations(json)
        assertEquals(2, locations.size)
        // Duplicate place+protocol keeps the fastest probed server+ping.
        assertEquals("hysteria2x-out-ams-fast", locations[0].tag)
        assertEquals(237, locations[0].pingMs)
        // No successful probe yet: no ping, not a fake number.
        assertNull(locations[1].pingMs)
    }
}
