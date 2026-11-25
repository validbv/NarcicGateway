package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopGeoAssets
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopKeyValueStore
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopPlanner
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopSettingsRepository
import dev.valid7996.narcicgeteway.domain.config.Ikev2Profile
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

class DesktopPlannerTest {
    private fun planner(): DesktopPlanner {
        val tmp = Files.createTempDirectory("planner-test").toFile().apply { deleteOnExit() }
        val store = DesktopKeyValueStore(tmp.resolve("store.json"))
        val settings = DesktopSettingsRepository(store)
        val config = ConfigRepository(store)
        val geo = DesktopGeoAssets(tmp.resolve("geo"))
        return DesktopPlanner(config, settings, geo)
    }

    @Test
    fun `planner handles vless, singbox, ikev2, and tor identically to mobile`() {
        val p = planner()

        val vlessProfile = VpnProfile(
            id = "v1",
            name = "Test VLESS",
            protocol = "VLESS",
            address = "198.51.100.1",
            port = 443,
            transportLabel = "ws",
            source = ProfileSource.Link("vless://11111111-1111-1111-1111-111111111111@198.51.100.1:443?security=tls&type=ws#Test"),
            addedAt = 0L,
        )
        assertTrue(p.plan(vlessProfile) is DesktopPlanner.Plan.Xray)

        val sbProfile = VpnProfile(
            id = "s1",
            name = "Test SingBox",
            protocol = "OPENVPN",
            address = "85.204.70.113",
            port = 1443,
            transportLabel = "tcp",
            source = ProfileSource.SingBoxConfig("""{ "endpoints": [ { "type": "openvpn-client", "tag": "ovpn", "server": "85.204.70.113", "server_port": 1443 } ] }"""),
            addedAt = 0L,
        )
        assertTrue(p.plan(sbProfile) is DesktopPlanner.Plan.SingBox)

        val ikeProfile = VpnProfile(
            id = "i1",
            name = "Test IKEv2",
            protocol = "IKEV2",
            address = "45.136.155.55",
            port = 500,
            transportLabel = "",
            source = ProfileSource.Ikev2(Ikev2Profile(server = "45.136.155.55", username = "u", password = "p")),
            addedAt = 0L,
        )
        assertTrue(p.plan(ikeProfile) is DesktopPlanner.Plan.Ikev2)

        val torProfile = VpnProfile(
            id = "t1",
            name = "Tor",
            protocol = "TOR",
            address = "127.0.0.1",
            port = 9050,
            transportLabel = "",
            source = ProfileSource.Tor,
            addedAt = 0L,
        )
        assertTrue(p.plan(torProfile) is DesktopPlanner.Plan.Tor)

        val rstaSpoofProfile = VpnProfile(
            id = "r1",
            name = "Narcic irancell",
            protocol = "VLESS",
            address = "127.0.0.1",
            port = 40433,
            transportLabel = "ws",
            source = ProfileSource.Link("vless://11111111-1111-1111-1111-111111111111@127.0.0.1:40433?security=tls&sni=example.pages.dev&type=ws#Spoof"),
            addedAt = 0L,
        )
        assertTrue(p.plan(rstaSpoofProfile) is DesktopPlanner.Plan.SniSpoof)
    }
}
