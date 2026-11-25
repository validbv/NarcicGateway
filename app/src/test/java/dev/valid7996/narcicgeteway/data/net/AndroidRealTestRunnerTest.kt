package dev.valid7996.narcicgeteway.data.net

import dev.valid7996.narcicgeteway.core.AndroidRealTestRunner
import dev.valid7996.narcicgeteway.domain.config.Ikev2Profile
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

class AndroidRealTestRunnerTest {
    @Test
    fun `android runner classifies openvpn handshake and auth failures`() {
        val auth = AndroidRealTestRunner.classifyOpenVpnFailure(
            listOf("I/sing-box: connecting", "E/sing-box: AUTH_FAILED received"),
        )
        assertTrue(auth is RealTestResult.Failed && auth.reason == "Auth failed")

        val tls = AndroidRealTestRunner.classifyOpenVpnFailure(
            listOf("E/sing-box: TLS handshake failed: remote error"),
        )
        assertTrue(tls is RealTestResult.Failed && tls.reason == "TLS handshake failed")

        val cert = AndroidRealTestRunner.classifyOpenVpnFailure(
            listOf("E/sing-box: x509: certificate verify failed"),
        )
        assertTrue(cert is RealTestResult.Failed && cert.reason == "Cert failed")
    }

    @Test
    fun `android realTest enforces URL order and timeout on IKEv2`(): Unit = runBlocking {
        val ikeProfile = VpnProfile(
            id = "ike-1",
            name = "UAE",
            protocol = "IKEV2",
            address = "192.228.119.25",
            port = 0,
            transportLabel = "IKEv2",
            source = ProfileSource.Ikev2(
                Ikev2Profile(server = "192.228.119.25", remoteId = "ae-dxb.prod.surfshark.com", username = "u", password = "p"),
            ),
            addedAt = 0L,
        )

        val urls = mutableListOf<String>()
        val result = RealTestRunner.realTest(
            profile = ikeProfile,
            executor = TunnelTestExecutor { _, proto, runHttp ->
                assertEquals(TunnelProtocol.IKEV2, proto)
                runHttp(null)
            },
            httpChecker = { url, _, _ ->
                urls += url
                if (url == RealTestUrls.PRIMARY) throw SocketTimeoutException("esp blocked")
                64L
            },
        )

        assertTrue(result is RealTestResult.Success)
        assertEquals(listOf(RealTestUrls.PRIMARY, RealTestUrls.FALLBACK_1), urls)
    }
}
