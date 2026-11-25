package dev.valid7996.narcicgeteway.ui.servers

import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.cert_error_install_failed
import dev.valid7996.narcicgeteway.shared.resources.cert_error_not_certificate
import dev.valid7996.narcicgeteway.shared.resources.cert_import_use_server_sheet
import dev.valid7996.narcicgeteway.shared.resources.cert_installed_toast
import dev.valid7996.narcicgeteway.ui.platform.Platform
import org.jetbrains.compose.resources.getString

private val SKIP_CERT_EXTENSIONS = setOf("ovpn", "conf", "json", "nrg", "zsx")
private val EXPLICIT_CERT_EXTENSIONS = setOf("crt", "cer", "pem", "der", "p7b", "p7c")

internal object CertImportHelper {
    fun inspectStandaloneCertificate(fileName: String, bytes: ByteArray): CertFile? {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext in SKIP_CERT_EXTENSIONS) return null
        val info = CertImport.inspect?.invoke(bytes, fileName) ?: return null
        if (info.kind != CertKind.Certificate || info.pem.isNullOrBlank()) return null
        return info
    }

    /**
     * Handles an imported file when it is a standalone X.509 certificate (.crt / .cer / .pem / .der).
     * Returns true if the file was handled as a certificate so callers skip server-config parsing.
     */
    suspend fun tryHandleImportedCertificateFile(
        bytes: ByteArray,
        fileName: String,
        platform: Platform,
    ): Boolean {
        val info = inspectStandaloneCertificate(fileName, bytes)
        if (info == null) {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            if (ext in EXPLICIT_CERT_EXTENSIONS) {
                platform.toast(getString(Res.string.cert_error_not_certificate))
                return true
            }
            return false
        }
        val pem = info.pem ?: return false
        val label = info.description.ifBlank { fileName }
        val systemInstaller = CertImport.installCaToSystem
        if (systemInstaller != null) {
            val ok = systemInstaller(pem, fileName)
            platform.toast(
                if (ok) getString(Res.string.cert_installed_toast, label)
                else getString(Res.string.cert_error_install_failed),
            )
        } else {
            platform.toast(getString(Res.string.cert_import_use_server_sheet, label))
        }
        return true
    }
}
