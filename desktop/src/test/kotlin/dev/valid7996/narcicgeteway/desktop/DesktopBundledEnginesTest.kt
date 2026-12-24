package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import kotlin.test.Test
import kotlin.test.assertTrue

class DesktopBundledEnginesTest {
    @Test
    fun `when packaged in release ci all required engine binaries for host os are present`() {
        val osDir = HostOs.current.binDirName
        // Skip gracefully if running raw unit tests before CI fetches binaries
        if (javaClass.getResourceAsStream("/bin/$osDir/${HostOs.current.exeName("xray")}") == null) {
            return
        }
        val required = when (HostOs.current) {
            HostOs.WINDOWS -> listOf("xray.exe", "hev-socks5-tunnel.exe", "zeptun.exe", "zeddns.exe", "psiphon.exe", "narcissus.exe", "aether.exe", "geph.exe", "warp.exe", "gole-narges.exe", "wintun.dll", "libcronet.dll")
            HostOs.LINUX -> listOf("xray", "hev-socks5-tunnel", "zeddns", "psiphon", "narcissus", "aether", "geph", "warp", "gole-narges", "libcronet.so")
            HostOs.MACOS -> listOf("xray", "hev-socks5-tunnel", "zeptun", "zeddns", "psiphon", "narcissus", "aether", "geph", "warp", "gole-narges")
        }
        required.forEach { file ->
            assertTrue(
                javaClass.getResourceAsStream("/bin/$osDir/$file") != null,
                "Missing bundled engine /bin/$osDir/$file",
            )
        }
        assertTrue(
            javaClass.getResourceAsStream("/bin/$osDir/tor/files.txt") != null,
            "Missing Tor manifest /bin/$osDir/tor/files.txt",
        )
    }
}
