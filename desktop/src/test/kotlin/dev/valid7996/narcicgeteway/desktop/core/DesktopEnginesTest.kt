package dev.valid7996.narcicgeteway.desktop.core

import dev.valid7996.narcicgeteway.domain.config.AetherProfile
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopEnginesTest {
    @Test
    fun aetherIdentityFilesFollowTheProtocol() {
        assertEquals(listOf("aether-wg.toml"), AetherIdentityFiles.filesOf(AetherProfile.PROTO_WG))
        assertEquals(listOf("aether-masque.toml"), AetherIdentityFiles.filesOf(AetherProfile.PROTO_MASQUE))
        assertEquals(listOf("aether-wg.toml", "aether-wg-secondary.toml"), AetherIdentityFiles.filesOf(AetherProfile.PROTO_GOOL))
        assertEquals(listOf("aether-masque.toml", "aether-masque-gool.toml"), AetherIdentityFiles.filesOf(AetherProfile.PROTO_WG_OVER_MASQUE))
    }

    @Test
    fun anIdentityFileCountsOnlyWithADeviceId() {
        val dir = Files.createTempDirectory("aether-test").toFile()
        try {
            val good = File(dir, "good.toml").apply { writeText("[account]\ndevice_id = \"abc-123\"\nipv4 = \"172.16.0.2\"\n") }
            val empty = File(dir, "empty.toml").apply { writeText("device_id = \"\"\n") }
            assertEquals("abc-123", AetherIdentityFiles.read(good))
            assertNull(AetherIdentityFiles.read(empty))
            assertNull(AetherIdentityFiles.read(File(dir, "missing.toml")))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aPortIsOnlyReadyWhenItAnswersSocks() {
        // A listener that answers the SOCKS greeting is ready.
        ServerSocket(0, 5, java.net.InetAddress.getLoopbackAddress()).use { server ->
            val t = thread(isDaemon = true) {
                runCatching {
                    server.accept().use { s ->
                        s.getInputStream().readNBytes(3)
                        s.getOutputStream().write(byteArrayOf(5, 0))
                    }
                }
            }
            assertTrue(XrayCore.answersSocks(server.localPort))
            t.join(2_000)
        }
        // One that accepts but never speaks SOCKS is not: alive is not connected.
        ServerSocket(0, 5, java.net.InetAddress.getLoopbackAddress()).use { server ->
            val t = thread(isDaemon = true) { runCatching { server.accept().use { it.getInputStream().readNBytes(3) } } }
            assertFalse(XrayCore.answersSocks(server.localPort))
            t.join(2_000)
        }
        // Nothing listening at all.
        val free = ServerSocket(0).use { it.localPort }
        assertFalse(XrayCore.answersSocks(free))
    }
}
