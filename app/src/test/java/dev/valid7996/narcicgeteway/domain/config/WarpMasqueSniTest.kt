package dev.valid7996.narcicgeteway.domain.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Carriers started filtering the built-in MASQUE SNI (`www.cloudflare.com`) on
 * IPv4 while other white names kept working, so the name is user-overridable.
 * Anything that is not a plausible host name must fall back to the built-in
 * name instead of breaking the handshake.
 */
class WarpMasqueSniTest {

    @Test
    fun emptyKeepsTheBuiltInName() {
        assertEquals("", WarpProfile.normalizeMasqueSni(""))
        assertEquals("", WarpProfile.normalizeMasqueSni(null))
        assertEquals("", WarpProfile.normalizeMasqueSni("   "))
    }

    @Test
    fun whiteNamesAreAcceptedAndLowercased() {
        assertEquals("chatgpt.com", WarpProfile.normalizeMasqueSni("chatgpt.com"))
        assertEquals("chatgpt.com", WarpProfile.normalizeMasqueSni("  ChatGPT.COM. "))
        assertEquals(
            "www.cloudflare.com",
            WarpProfile.normalizeMasqueSni("www.cloudflare.com"),
        )
    }

    @Test
    fun unusableValuesFallBackToTheBuiltInName() {
        assertEquals("", WarpProfile.normalizeMasqueSni("localhost"))
        assertEquals("", WarpProfile.normalizeMasqueSni("chatgpt com"))
        assertEquals("", WarpProfile.normalizeMasqueSni("https://chatgpt.com"))
        assertEquals("", WarpProfile.normalizeMasqueSni("a".repeat(300) + ".com"))
    }

    @Test
    fun aListOfNamesIsNormalizedAndDeduplicated() {
        val raw = "  TGJU.org, grok.com\nnot a host\nhttps://github.com\nGitHub.com, yahoo.com "
        assertEquals(
            listOf("tgju.org", "grok.com", "github.com", "yahoo.com"),
            WarpProfile.masqueSniCandidates(raw),
        )
        assertEquals(
            "tgju.org\ngrok.com\ngithub.com\nyahoo.com",
            WarpProfile.normalizeMasqueSniList(raw),
        )
    }

    @Test
    fun theProfileKeepsTheOldNameAsTheFullFallbackList() {
        val profile = WarpProfile(masqueSni = "ChatGPT.com").validated()
        assertEquals(WarpProfile.DEFAULT_MASQUE_SNI, profile.masqueSni)
        assertTrue(WarpProfile.MASQUE_SNI_SUGGESTIONS.contains("tgju.org"))
    }

    @Test
    fun theDefaultProfileUsesTheFullFallbackList() {
        assertEquals(
            WarpProfile.MASQUE_SNI_SUGGESTIONS.joinToString("\n"),
            WarpProfile.DEFAULT_MASQUE_SNI,
        )
        assertEquals(WarpProfile.DEFAULT_MASQUE_SNI, WarpProfile().masqueSni)
        assertTrue(WarpProfile.MASQUE_SNI_SUGGESTIONS.size >= 10)
    }
}
