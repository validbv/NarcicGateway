package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.domain.cloud.CloudAccount
import dev.valid7996.narcicgeteway.domain.cloud.CloudAuth
import dev.valid7996.narcicgeteway.domain.cloud.CloudRuntime
import dev.valid7996.narcicgeteway.domain.tgproxy.TgFrames
import dev.valid7996.narcicgeteway.domain.tgproxy.TgLink
import dev.valid7996.narcicgeteway.domain.tgproxy.TgObfs2Client
import dev.valid7996.narcicgeteway.domain.tgproxy.TgProxyRuntime
import dev.valid7996.narcicgeteway.domain.tgproxy.TgWsProbe
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

class TgProxyBuilderTest {
    private class MemoryKvStore : KeyValueStore {
        private val map = linkedMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun getInt(key: String, default: Int): Int = map[key]?.toIntOrNull() ?: default
        override fun putInt(key: String, value: Int) { map[key] = value.toString() }
        override fun getBoolean(key: String, default: Boolean): Boolean = map[key]?.toBooleanStrictOrNull() ?: default
        override fun putBoolean(key: String, value: Boolean) { map[key] = value.toString() }
        override fun remove(key: String) { map.remove(key) }
    }

    @Test
    fun `cloud auth distinguishes API tokens from 37-hex global keys`() {
        val globalHeaders = CloudAuth.authHeaders(
            token = "0123456789abcdef0123456789abcdef01234",
            email = "user@example.com",
        )
        assertEquals("user@example.com", globalHeaders["X-Auth-Email"])
        assertEquals("0123456789abcdef0123456789abcdef01234", globalHeaders["X-Auth-Key"])
        assertFalse(globalHeaders.containsKey("Authorization"))

        val bearerHeaders = CloudAuth.authHeaders(
            token = "cfut_exampleTokenValue",
            email = "user@example.com",
        )
        assertEquals("Bearer cfut_exampleTokenValue", bearerHeaders["Authorization"])

        CloudRuntime.install(MemoryKvStore())
        val acc = CloudAccount(
            id = "acc-1",
            name = "My CF",
            token = "cfut_exampleTokenValue",
            accountId = "0123456789abcdef0123456789abcdef",
            workersSubdomain = "myzone",
        )
        CloudRuntime.upsertAccount(acc)
        assertEquals("acc-1", CloudRuntime.activeAccount()?.id)
    }

    @Test
    fun `tglink capability and telegram proxy links match protocol spec`() {
        val secret = TgLink.newSecret()
        assertTrue(TgLink.isSecret(secret))
        assertTrue(TgLink.isPadded(secret))
        assertEquals(16, TgLink.keyBytes(secret).size)

        val cap = TgLink.capability("proxy.example.workers.dev", secret)
        assertEquals(43, cap.length)
        assertEquals(cap, TgLink.capability("proxy.example.workers.dev", secret))
        assertEquals("tg://webproxy?server=proxy.example.workers.dev&secret=$secret", TgLink.appLink("proxy.example.workers.dev", secret))
        assertEquals("https://t.me/webproxy?server=proxy.example.workers.dev&secret=$secret", TgLink.webLink("proxy.example.workers.dev", secret))
        assertTrue(TgLink.isHost("sub.proxy.example.com"))
        assertFalse(TgLink.isHost("not a host"))
    }

    @Test
    fun `frames obfs2 handshake MTProto res_pq verification and worker bundle are valid`() {
        val open = TgFrames.encode(TgFrames.OPEN, stream = 7)
        val data = TgFrames.encode(TgFrames.DATA, stream = 7, payload = "hello".toByteArray())
        val parsed = TgFrames.parse(open + data)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.size)
        assertEquals(TgFrames.OPEN, parsed[0].type)
        assertEquals(7, parsed[0].stream)
        assertEquals(TgFrames.DATA, parsed[1].type)
        assertArrayEquals("hello".toByteArray(), parsed[1].payload)
        assertNull(TgFrames.parse(byteArrayOf(1, 2, 3)))

        val secret16 = ByteArray(16) { it.toByte() }
        val obfs = TgObfs2Client(secret16 = secret16, dc = 2, tag = 0xdddddddd.toInt(), random = SecureRandom())
        assertEquals(64, obfs.header.size)
        assertTrue(obfs.seal(byteArrayOf(1, 2, 3, 4)).size == 4)

        val nonce = ByteArray(16) { (it + 0x10).toByte() }
        val req = TgWsProbe.reqPqMulti(nonce, nowSeconds = 1_700_000_000L)
        assertEquals(44, req.size)

        val fakeResPq = ByteArray(48)
        // Little-endian constructor 0x05162463 at offset 24..27
        fakeResPq[24] = 0x63
        fakeResPq[25] = 0x24
        fakeResPq[26] = 0x16
        fakeResPq[27] = 0x05
        nonce.copyInto(fakeResPq, 28)
        assertTrue(TgWsProbe.isResPq(fakeResPq, nonce))
        assertFalse(TgWsProbe.isResPq(fakeResPq, ByteArray(16)))

        val workerJs = TgProxyRuntime.bundledWorkerScript()
        assertTrue(workerJs.contains("cloudflare:sockets"))
        assertTrue(workerJs.contains("export default"))
    }
}
