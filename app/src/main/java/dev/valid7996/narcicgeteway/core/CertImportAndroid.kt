package dev.valid7996.narcicgeteway.core

import android.os.Build
import dev.valid7996.narcicgeteway.ui.servers.CertImport
import dev.valid7996.narcicgeteway.ui.servers.CertInspector
import dev.valid7996.narcicgeteway.ui.servers.CertInstallResult

object CertImportAndroid {
    var installer: (suspend (bytes: ByteArray, suggestedName: String) -> CertInstallResult)? = null

    fun install() {
        CertImport.installToKeyChain = { bytes, name ->
            installer?.invoke(bytes, name) ?: CertInstallResult.Unsupported
        }
        CertImport.inspect = CertInspector::inspect

        CertImport.canInstallCaCert = { Build.VERSION.SDK_INT < Build.VERSION_CODES.R }
    }
}
