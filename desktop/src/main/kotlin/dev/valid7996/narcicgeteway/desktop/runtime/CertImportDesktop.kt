package dev.valid7996.narcicgeteway.desktop.runtime

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.WindowsNative
import dev.valid7996.narcicgeteway.domain.config.Ikev2Profile
import dev.valid7996.narcicgeteway.ui.servers.CertImport
import dev.valid7996.narcicgeteway.ui.servers.CertInspector
import dev.valid7996.narcicgeteway.ui.servers.Ikev2CertBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Wires desktop certificate inspection and Windows LocalMachine\Root trust management into shared UI bridges.
 */
object CertImportDesktop {
    private const val SURFSHARK_RESOURCE = "/certs/surfshark_ikev2.crt"

    @Volatile
    private var startupSyncStarted = false

    fun install() {
        CertImport.inspect = CertInspector::inspect
        CertImport.canInstallCaCert = { true }
        CertImport.builtInIkev2CaPem = ::builtInSurfsharkPem

        if (HostOs.current == HostOs.WINDOWS) {
            CertImport.isCaTrustedInSystem = ::isCaTrustedInWindowsRoot
            CertImport.installCaToSystem = ::installCaToWindowsRoot
        } else {
            CertImport.isCaTrustedInSystem = null
            CertImport.installCaToSystem = null
        }

        Ikev2CertBridge.readCaCertPem = CertInspector::readCaCertPem
        Ikev2CertBridge.supportsAdvancedIke = { false }
        Ikev2CertBridge.validateProposal = { _, _ -> true }
    }

    fun builtInSurfsharkPem(): String {
        val resourceBytes = runCatching {
            CertImportDesktop::class.java.getResourceAsStream(SURFSHARK_RESOURCE)?.use { it.readBytes() }
        }.getOrNull()
        if (resourceBytes != null) {
            CertInspector.readCaCertPem(resourceBytes)?.let { parsed ->
                return if (parsed.trim() == Ikev2Profile.SURFSHARK_ROOT_CA_PEM.trim()) {
                    Ikev2Profile.SURFSHARK_ROOT_CA_PEM
                } else {
                    parsed
                }
            }
        }
        return Ikev2Profile.SURFSHARK_ROOT_CA_PEM
    }

    fun isCaTrustedInWindowsRoot(pem: String): Boolean {
        if (HostOs.current != HostOs.WINDOWS) return false
        return WindowsNative.isPemTrustedInMachineRoot(pem)
    }

    suspend fun installCaToWindowsRoot(pem: String, suggestedName: String): Boolean =
        withContext(Dispatchers.IO) {
            if (HostOs.current != HostOs.WINDOWS) return@withContext false
            val normalizedPem = CertInspector.readCaCertPem(pem.toByteArray()) ?: pem.trim()
            val certs = CertInspector.readCertificates(normalizedPem.toByteArray())
            if (certs.isEmpty()) {
                LogBus.append("W/CertImportDesktop rejected empty or invalid X.509 certificate ($suggestedName)")
                return@withContext false
            }

            val baseName = suggestedName.substringBeforeLast('.')
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .trim('_')
                .ifBlank { "ikev2-ca" }
            val certDir = HostOs.workDir("certs").apply { mkdirs() }
            val caFile = File(certDir, "$baseName.cer")
            val ok = WindowsNative.ensureCaCertTrustedForMachine(normalizedPem, caFile)
            val label = CertInspector.subjectLabel(certs.first()) ?: suggestedName
            if (ok) {
                LogBus.append("I/CertImportDesktop trusted \"$label\" in Windows LocalMachine\\Root")
            } else {
                LogBus.append("W/CertImportDesktop could not install \"$label\" into Windows LocalMachine\\Root")
            }
            ok
        }

    /**
     * Silently installs the bundled Surfshark Root CA on startup when already running elevated,
     * avoiding unexpected UAC prompts on normal non-admin launches.
     */
    fun ensureBuiltInCaIfElevatedAsync() {
        if (HostOs.current != HostOs.WINDOWS || startupSyncStarted) return
        startupSyncStarted = true
        Thread({
            runCatching {
                val pem = builtInSurfsharkPem()
                if (!WindowsNative.isPemTrustedInMachineRoot(pem) && WindowsNative.isProcessElevated()) {
                    val certDir = HostOs.workDir("certs").apply { mkdirs() }
                    val ok = WindowsNative.ensureCaCertTrustedForMachine(pem, File(certDir, "surfshark_ikev2.cer"))
                    if (ok) {
                        LogBus.append("I/CertImportDesktop pre-installed built-in Surfshark Root CA into LocalMachine\\Root")
                    }
                }
            }
        }, "narcic-ca-sync").apply {
            isDaemon = true
            start()
        }
    }
}
