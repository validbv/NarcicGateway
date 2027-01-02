package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.desktop.engines.DesktopVeepnSecureStore
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopGeoAssets
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopKeyValueStore
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopPlanner
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopSettingsRepository
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.mitm.MitmBuiltIn
import dev.valid7996.narcicgeteway.domain.veepn.VeepnBuiltInServers
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Engines added after the 4.3.9 desktop release must plan on desktop too,
 *  not fall through to the Android-only failure / Xray builder. */
class DesktopVeepnMitmParityTest {
    private fun planner(): DesktopPlanner {
        val tmp = Files.createTempDirectory("planner-parity-test").toFile().apply { deleteOnExit() }
        val store = DesktopKeyValueStore(tmp.resolve("store.json"))
        return DesktopPlanner(
            ConfigRepository(store),
            DesktopSettingsRepository(store),
            DesktopGeoAssets(tmp.resolve("geo")),
        )
    }

    @Test
    fun `veepn and mitm builtin profiles plan on desktop`() {
        val p = planner()
        val veepn = VeepnBuiltInServers.defaultProfiles(addedAt = 0L).first()
        val veepnPlan = p.plan(veepn)
        assertTrue(veepnPlan is DesktopPlanner.Plan.Veepn, "got $veepnPlan")
        assertEquals(veepn.veepnSettings()?.region, veepnPlan.profile.region)

        val mitmPlan = p.plan(MitmBuiltIn.toProfile(addedAt = 0L))
        assertTrue(mitmPlan is DesktopPlanner.Plan.Mitm, "got $mitmPlan")
    }

    @Test
    fun `veepn guest state storage roundtrips encrypted`() {
        val plain = """{"token":"secret-token","region":"nl"}"""
        val cipher = DesktopVeepnSecureStore.encrypt(plain)
        assertTrue(cipher != null && !cipher.contains("secret-token"))
        assertEquals(plain, DesktopVeepnSecureStore.decrypt(cipher!!))
    }

    @Test
    fun `decoy222 dialMode is refused with a reason on windows only`() {
        val profile = VpnProfile(
            id = "d1",
            name = "Decoy",
            protocol = "VLESS",
            address = "188.114.99.0",
            port = 443,
            transportLabel = "tcp",
            source = ProfileSource.Link(
                "vless://11111111-1111-1111-1111-111111111111@188.114.99.0:443" +
                    "?security=tls&type=tcp&dialMode=Decoy222.auto.chatgpt.com#Decoy",
            ),
            addedAt = 0L,
        )
        val plan = planner().plan(profile)
        if (HostOs.current == HostOs.WINDOWS) {
            assertTrue(plan is DesktopPlanner.Plan.Failure, "got $plan")
            assertTrue(plan.message.contains("Decoy222"), plan.message)
        } else {
            assertTrue(plan is DesktopPlanner.Plan.Xray, "got $plan")
        }
    }
}
