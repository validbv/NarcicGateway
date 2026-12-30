package dev.valid7996.narcicgeteway.core

import android.content.Context
import android.telephony.TelephonyManager
import dev.valid7996.narcicgeteway.domain.warp.WarpEngineHost
import java.io.File
import java.util.Locale

object WarpSupport {
    private const val BINARY_NAME = "libwarp.so"

    fun binary(context: Context): File = EnginePacks.resolve(context, "warp", BINARY_NAME)

    fun workDir(context: Context): File = File(context.filesDir, "warp").apply { mkdirs() }

    fun isBinaryAvailable(context: Context): Boolean {
        return binary(context).isFile
    }

    fun detectCarrierClass(context: Context): String {
        val tm = runCatching {
            context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        }.getOrNull() ?: return "other"
        val labels = listOfNotNull(
            runCatching { tm.networkOperatorName }.getOrNull(),
            runCatching { tm.simOperatorName }.getOrNull(),
            runCatching { tm.networkOperator }.getOrNull(),
            runCatching { tm.simOperator }.getOrNull(),
        ).joinToString(" ").lowercase(Locale.US)
        return when {
            "irancell" in labels || "mtn" in labels || "43235" in labels -> "irancell"
            "mci" in labels || "hamrah" in labels || "ir-tci" in labels || "43211" in labels -> "mci"
            else -> "other"
        }
    }

    fun install(context: Context) {
        val app = context.applicationContext
        val env = buildMap<String, String> {
            put("HOME", workDir(app).absolutePath)
            put("TMPDIR", app.cacheDir.absolutePath)
            listOf("/system/etc/security/cacerts", "/apex/com.android.conscrypt/cacerts")
                .firstOrNull { File(it).isDirectory }
                ?.let { put("SSL_CERT_DIR", it) }
        }
        WarpEngineHost.install(
            binaryProvider = { binary(app) },
            workDirProvider = { workDir(app) },
            carrierClassProvider = { detectCarrierClass(app) },
            oobFetcher = { file -> WarpOobKeyFetch.tryFetch(file) },
            envProvider = { env },
            commandProvider = { bin, args -> EnginePacks.command(app, bin, args) },
        )
    }
}
