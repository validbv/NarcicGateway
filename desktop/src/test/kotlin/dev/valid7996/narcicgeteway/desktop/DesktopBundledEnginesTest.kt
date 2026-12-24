package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import kotlin.test.Test
import kotlin.test.assertFalse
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
            HostOs.WINDOWS -> listOf(
                "xray.exe", "hev-socks5-tunnel.exe", "zeptun.exe", "zeddns.exe",
                "masterdns.exe", "stormdns.exe", "cottendns.exe", "soar.exe",
                "psiphon.exe", "narcissus.exe", "aether.exe", "geph.exe", "warp.exe", "gole-narges.exe", "urnetwork.exe",
                "wintun.dll", "libcronet.dll",
            )
            HostOs.LINUX -> listOf(
                "xray", "hev-socks5-tunnel", "zeddns",
                "masterdns", "stormdns", "cottendns", "soar",
                "psiphon", "narcissus", "aether", "geph", "warp", "gole-narges", "urnetwork", "libcronet.so",
            )
            HostOs.MACOS -> listOf(
                "xray", "hev-socks5-tunnel", "zeptun", "zeddns",
                "masterdns", "stormdns", "cottendns", "soar",
                "psiphon", "narcissus", "aether", "geph", "warp", "gole-narges", "urnetwork",
            )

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
        // The proprietary WhiteDNS shell from the Android app must never be bundled on desktop;
        // StormDNS/CottenDNS/Soar above are the pinned upstream clients.
        listOf(
            "libstormdns_client.so", "libcottendns_client.so", "libsoar_client.so",
            "whitedns", "whitedns.exe", "stormdns_client", "cottendns_client",
        ).forEach { file ->
            assertFalse(
                javaClass.getResourceAsStream("/bin/$osDir/$file") != null,
                "Proprietary WhiteDNS shell must not be bundled: /bin/$osDir/$file",
            )
        }
    }
}
