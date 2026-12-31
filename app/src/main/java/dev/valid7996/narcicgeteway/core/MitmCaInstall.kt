package dev.valid7996.narcicgeteway.core

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.security.KeyChain
import dev.valid7996.narcicgeteway.domain.mitm.MitmCa
import dev.valid7996.narcicgeteway.domain.mitm.MitmCaStatus
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.X509Certificate

/**
 * Android side of the MITM CA: status from the user trust store, install
 * through the system dialog (KeyChain intent before Android 11, the
 * security settings screen after saving the PEM to Downloads), export,
 * regenerate and delete. The private key never leaves the app directory.
 */
object MitmCaInstall {
    fun dir(context: Context): File = File(context.filesDir, "mitm")

    fun status(context: Context): MitmCaStatus {
        val dir = dir(context)
        val base = MitmCa.status(dir, installed = false)
        if (!base.exists) return base
        val ca = runCatching { MitmCa.loadOrCreate(dir) }.getOrNull() ?: return base
        // loadOrCreate may have replaced an old-named CA; re-read so the
        // fingerprint/subject shown match the certificate now on disk.
        return MitmCa.status(dir, installed = isInstalled(ca))
    }

    fun isInstalled(ca: MitmCa): Boolean = runCatching {
        val store = KeyStore.getInstance("AndroidCAStore")
        store.load(null, null)
        val mine = MessageDigest.getInstance("SHA-256").digest(ca.certDer)
        store.aliases().toList().any { alias ->
            val cert = store.getCertificate(alias) as? X509Certificate ?: return@any false
            MessageDigest.getInstance("SHA-256").digest(cert.encoded)
                .contentEquals(mine)
        }
    }.getOrDefault(false)

    /** Opens the system install flow; the user confirms in Android's dialog.
     *  KeyChain intent first on every version (reference behaviour): on
     *  Android 11+ the old flow only saved to Downloads and opened generic
     *  security settings, so the CA stayed uninstalled. A Downloads copy is
     *  always saved too, as the manual fallback. */
    fun install(context: Context) {
        val ca = MitmCa.loadOrCreate(dir(context))
        exportToDownloads(context)
        val intent = KeyChain.createInstallIntent().apply {
            putExtra(KeyChain.EXTRA_CERTIFICATE, ca.certDer)
            putExtra(KeyChain.EXTRA_NAME, MitmCa.CA_CN)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching { context.startActivity(intent) }.isSuccess
        LogBus.append(
            "I/Mitm CA install intent opened=$opened; Downloads copy " +
                "${MitmCa.EXPORT_FILE} saved as fallback",
        )
        if (!opened) {
            val settings = Intent(Settings.ACTION_SECURITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settings) }
            LogBus.append(
                "I/Mitm CA saved to Downloads as ${MitmCa.EXPORT_FILE}; " +
                    "install it from Security settings > Encryption & credentials > " +
                    "Install a certificate > CA certificate",
            )
        }
    }

    fun exportToDownloads(context: Context): Boolean {
        val ca = MitmCa.loadOrCreate(dir(context))
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, MitmCa.EXPORT_FILE)
                    put(MediaStore.Downloads.MIME_TYPE, "application/x-x509-ca-cert")
                    put(
                        MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS,
                    )
                }
                val uri = context.contentResolver.insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    values,
                ) ?: return false
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(ca.certPem.toByteArray(Charsets.US_ASCII))
                } ?: return false
                true
            } else {
                @Suppress("DEPRECATION")
                val downloads = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS,
                )
                downloads.mkdirs()
                File(downloads, MitmCa.EXPORT_FILE)
                    .writeText(ca.certPem, Charsets.US_ASCII)
                true
            }
        }.getOrDefault(false)
    }

    fun regenerate(context: Context) {
        MitmCa.create(dir(context))
        LogBus.append("I/Mitm CA regenerated; reinstall it in Android settings")
    }

    fun delete(context: Context) {
        MitmCa.delete(dir(context))
        LogBus.append(
            "I/Mitm CA deleted from the app; remove it from Android user " +
                "credentials too if it was installed",
        )
    }
}
