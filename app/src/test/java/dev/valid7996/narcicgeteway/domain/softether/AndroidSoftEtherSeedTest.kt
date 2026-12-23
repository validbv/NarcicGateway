package dev.valid7996.narcicgeteway.domain.softether

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.valid7996.narcicgeteway.core.StartPlanner
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidSoftEtherSeedTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun bundledSeedLoadsAndPlansNativeSoftEtherOnAndroid() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val ovpnCacheDir = File(context.noBackupFilesDir, "vpngate-test").apply { mkdirs() }
        val repo = VpnGateRepository(
            dataDir = ovpnCacheDir,
            store = object : dev.valid7996.narcicgeteway.platform.KeyValueStore {
                private val s = mutableMapOf<String, String>()
                private val i = mutableMapOf<String, Int>()
                private val b = mutableMapOf<String, Boolean>()
                override fun getString(key: String): String? = s[key]
                override fun putString(key: String, value: String?) {
                    if (value == null) s.remove(key) else s[key] = value
                }
                override fun getInt(key: String, default: Int): Int = i[key] ?: default
                override fun putInt(key: String, value: Int) { i[key] = value }
                override fun getBoolean(key: String, default: Boolean): Boolean = b[key] ?: default
                override fun putBoolean(key: String, value: Boolean) { b[key] = value }
                override fun remove(key: String) { s.remove(key); i.remove(key); b.remove(key) }
            },
        )
        VpnGateRepository.install(repo)

        val count = repo.loadOfflineOnly().getOrThrow()
        assertEquals(100, count)
        val first = SoftEtherRuntime.servers.value.first()

        // Working port probed via handshake should override default SSL port in StartPlanner
        SoftEtherRuntime.putHandshake(first.hostName, SoftEtherProbeResult.Ok(ms = 42, port = 992))
        SoftEtherRuntime.setUdpAcceleration(true)

        val profile = VpnProfile.fromSoftEther(
            settings = first.toProfile(udpAcceleration = false, overridePort = 443),
            id = first.id,
            addedAt = 100L,
        )
        assertTrue(profile.isSoftEther)
        assertTrue(profile.isManagedTunnel)

        val planner = StartPlanner(context)
        val plan = planner.plan(profile, allowProxyOnly = true)
        assertTrue("expected StartPlanner.Plan.Start, got $plan", plan is StartPlanner.Plan.Start)
        val start = plan as StartPlanner.Plan.Start
        assertEquals(VpnManager.KIND_SOFTETHER, start.kind)
        assertEquals("SoftEther", start.engine)
        assertFalse(start.proxyOnly)

        val plannedProfile = json.decodeFromString(SoftEtherProfile.serializer(), start.configJson)
        assertEquals(first.ip, plannedProfile.ip)
        assertEquals(992, plannedProfile.sslPort)
        assertTrue(plannedProfile.udpAcceleration)
        assertNotNull(SoftEtherRuntime.ovpnTextFor(first.hostName))
    }
}
