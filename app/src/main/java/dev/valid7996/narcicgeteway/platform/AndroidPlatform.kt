package dev.valid7996.narcicgeteway.platform

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.core.graphics.drawable.toBitmap
import android.graphics.Bitmap
import dev.valid7996.narcicgeteway.core.platform.ZsxSharing
import dev.valid7996.narcicgeteway.data.assets.GeoAssets
import dev.valid7996.narcicgeteway.data.update.Distribution
import dev.valid7996.narcicgeteway.data.update.PlayStore
import dev.valid7996.narcicgeteway.data.assets.GeoAssetsRepository
import dev.valid7996.narcicgeteway.ui.platform.FilePick
import dev.valid7996.narcicgeteway.ui.platform.InstalledApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.valid7996.narcicgeteway.ui.platform.Platform
import java.io.ByteArrayOutputStream

class AndroidPlatform(
    private val context: Context,
    private val filePicker: suspend () -> FilePick?,
    private val qrScanner: ((String?) -> Unit) -> Unit = { it(null) },

    private val imagePicker: suspend () -> ByteArray? = { null },
    private val uiScope: kotlinx.coroutines.CoroutineScope =
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate),
) : Platform {
    override fun scanQrCode(onResult: (String?) -> Unit) = qrScanner(onResult)

    override fun rstaSpoofStatus(): String = dev.valid7996.narcicgeteway.core.RstaSpoofClient.statusSummary(context)

    override fun rstaSpoofLog(): List<String> = dev.valid7996.narcicgeteway.core.RstaSpoofClient.recentLog(context)

    override fun liveStats(): dev.valid7996.narcicgeteway.ui.platform.LiveStats {
        val cpu = cpuSample()
        val battery = batterySample()
        return dev.valid7996.narcicgeteway.ui.platform.LiveStats(
            cpuPercent = cpu?.first,
            coreCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
            memoryBytes = memorySample(),
            threads = runCatching { java.io.File("/proc/self/task").list()?.size }.getOrNull(),
            tempC = battery.tempC,
            batteryPercent = battery.percent,
            charging = battery.charging,
            currentMilliAmps = currentSample(),
            thermalStatus = thermalSample(),
            thermalHeadroom = headroomSample(),
            processUptimeMs = cpu?.second,
        )
    }

    private var lastCpuTicks: Long = -1
    private var lastCpuAtMs: Long = 0

    private fun cpuSample(): Pair<Float?, Long?>? = runCatching {
        val stat = java.io.File("/proc/self/stat").readText()

        val fields = stat.substring(stat.lastIndexOf(')') + 2).split(' ')
        val ticks = fields[11].toLong() + fields[12].toLong()
        val startTicks = fields[19].toLong()
        val hz = runCatching {
            android.system.Os.sysconf(android.system.OsConstants._SC_CLK_TCK)
        }.getOrDefault(100L).coerceAtLeast(1L)
        val now = android.os.SystemClock.elapsedRealtime()
        val uptimeMs = now - startTicks * 1000 / hz
        val percent = if (lastCpuTicks >= 0 && now > lastCpuAtMs) {
            val seconds = (now - lastCpuAtMs) / 1000f
            ((ticks - lastCpuTicks).toFloat() / hz / seconds * 100f).coerceAtLeast(0f)
        } else {
            null
        }
        lastCpuTicks = ticks
        lastCpuAtMs = now
        percent to uptimeMs
    }.getOrNull()

    private fun memorySample(): Long? = runCatching {
        val info = android.os.Debug.MemoryInfo()
        android.os.Debug.getMemoryInfo(info)
        val pssKb = info.totalPss
        if (pssKb > 0) {
            pssKb * 1024L
        } else {
            java.io.File("/proc/self/status").useLines { lines ->
                lines.firstOrNull { it.startsWith("VmRSS:") }
                    ?.filter { it.isDigit() }
                    ?.toLongOrNull()
                    ?.times(1024)
            }
        }
    }.getOrNull()

    private data class BatterySample(val tempC: Float?, val percent: Int?, val charging: Boolean)

    private fun batterySample(): BatterySample = runCatching {
        val intent = context.registerReceiver(
            null,
            android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED),
        ) ?: return@runCatching BatterySample(null, null, false)
        val tenths = intent.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val level = intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1)
        val status = intent.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
        BatterySample(
            tempC = if (tenths == Int.MIN_VALUE) null else tenths / 10f,
            percent = if (level >= 0 && scale > 0) level * 100 / scale else null,
            charging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING ||
                status == android.os.BatteryManager.BATTERY_STATUS_FULL,
        )
    }.getOrElse { BatterySample(null, null, false) }

    private fun currentSample(): Int? = runCatching {
        val bm = context.getSystemService(android.os.BatteryManager::class.java) ?: return@runCatching null
        val raw = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        if (raw == Int.MIN_VALUE || raw == 0) return@runCatching null
        val magnitude = if (raw < 0) -raw else raw
        if (magnitude >= 5_000) raw / 1000 else raw
    }.getOrNull()

    private var lastHeadroom: Float? = null
    private var lastHeadroomAtMs = 0L

    private fun headroomSample(): Float? = runCatching {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return@runCatching null
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastHeadroomAtMs < 3_000L) return@runCatching lastHeadroom
        lastHeadroomAtMs = now
        val pm = context.getSystemService(android.os.PowerManager::class.java) ?: return@runCatching null
        val value = pm.getThermalHeadroom(0)

        lastHeadroom = if (value.isNaN() || value.isInfinite()) null else value.coerceIn(0f, 2f)
        lastHeadroom
    }.getOrNull()

    private fun thermalSample(): Int? = runCatching {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return@runCatching null
        context.getSystemService(android.os.PowerManager::class.java)?.currentThermalStatus
    }.getOrNull()

    override fun cryptoAcceleration(): String =
        runCatching { dev.valid7996.narcicgeteway.core.XrayController.cryptoAcceleration() }.getOrDefault("")

    override fun scanQrFromImage(onResult: (String?) -> Unit) {
        uiScope.launch {
            val bytes = runCatching { imagePicker() }.getOrNull()
            if (bytes == null) {
                onResult(null)
                return@launch
            }
            val text = withContext(kotlinx.coroutines.Dispatchers.Default) {
                dev.valid7996.narcicgeteway.qr.QrImageDecoder.decode(bytes)
            }
            onResult(text)
        }
    }

    override val supportsDynamicColor: Boolean
        get() = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S

    override val supportsQrScan: Boolean
        get() = context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_ANY)

    override fun copyToClipboard(text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Narcic Getway", text))
    }

    override fun readClipboard(): String? {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        return runCatching {
            cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        }.getOrNull()
    }

    override fun shareText(text: String) {
        if (text.length > INLINE_SHARE_LIMIT) {
            ZsxSharing.shareText(context, "narcicgeteway-export.txt", text)
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(intent, null).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        runCatching { context.startActivity(chooser) }
            .onFailure { ZsxSharing.shareText(context, "narcicgeteway-export.txt", text) }
    }

    override fun openUri(url: String) {
        openExternalUri(url)
    }

    override fun openExternalUri(url: String): Boolean = runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    override fun toast(message: String) {
        mainHandler.post { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }

    override val supportsMhrvCa: Boolean get() = true

    override fun installMhrvCa(): String {
        // 1. Export / ensure nrg-ca certificate
        com.therealaleph.mhrv.CaInstall.export(context)

        // 2. Save PEM certificate directly to the Downloads folder
        val downloadPath = com.therealaleph.mhrv.CaInstall.saveToDownloads(context, "nrg-ca.crt")
            ?: return context.getString(dev.valid7996.narcicgeteway.R.string.mhrv_ca_install_failed)

        // 3. Verify if already trusted in AndroidCAStore (strictly recognizes nrg-ca)
        if (com.therealaleph.mhrv.CaInstall.isInstalled()) {
            return context.getString(dev.valid7996.narcicgeteway.R.string.mhrv_ca_already_installed, downloadPath)
        }

        // 4. On Android < 11 (API < 30, e.g. Samsung J5), launch KeyChain install intent inline
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) {
            val installIntent = com.therealaleph.mhrv.CaInstall.buildInstallIntent(context)
            if (installIntent != null) {
                installIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val ok = runCatching {
                    context.startActivity(installIntent)
                    true
                }.getOrDefault(false)
                if (ok) {
                    return context.getString(dev.valid7996.narcicgeteway.R.string.mhrv_ca_install_started_legacy, downloadPath)
                }
            }
        }

        // 5. On Android 11+ (API 30+), launch system Settings and guide user to pick the file from Downloads
        return runCatching {
            val settingsIntent = com.therealaleph.mhrv.CaInstall.buildSettingsIntent()
            context.startActivity(settingsIntent)
            context.getString(dev.valid7996.narcicgeteway.R.string.mhrv_ca_downloaded_settings, downloadPath)
        }.getOrElse {
            context.getString(dev.valid7996.narcicgeteway.R.string.mhrv_ca_downloaded_manual, downloadPath)
        }
    }

    override suspend fun testSni(googleIp: String, sni: String): String =
        withContext(Dispatchers.IO) {
            runCatching {
                com.therealaleph.mhrv.Native.testSni(googleIp, sni)
            }.getOrElse {
                """{"ok":false,"error":"${it.message ?: "Failed"}"}"""
            }
        }

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private val INLINE_SHARE_LIMIT = 64 * 1024

    override fun shareFiles(files: List<Pair<String, ByteArray>>) {
        ZsxSharing.shareMany(context, files)
    }

    override val supportsPerAppProxy: Boolean get() = true

    override fun lanIpv4Addresses(): List<String> = LanAddresses.ipv4()

    override fun installedApps(): List<InstalledApp> {
        val pm = context.packageManager
        val packages = runCatching {
            pm.getInstalledPackages(0)
        }.getOrElse { return emptyList() }

        val launchable = runCatching {
            pm.queryIntentActivities(
                android.content.Intent(android.content.Intent.ACTION_MAIN)
                    .addCategory(android.content.Intent.CATEGORY_LAUNCHER),
                0,
            ).mapNotNull { it.activityInfo?.packageName }.toHashSet()
        }.getOrDefault(hashSetOf())
        return packages.mapNotNull { pkg ->
            val info = pkg.applicationInfo ?: return@mapNotNull null

            if (pkg.packageName == context.packageName) return@mapNotNull null
            val system = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val updated = (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            InstalledApp(
                packageName = pkg.packageName,
                label = runCatching { pm.getApplicationLabel(info).toString() }
                    .getOrDefault(pkg.packageName),
                isSystem = system && !updated && pkg.packageName !in launchable,
            )
        }.sortedBy { it.label.lowercase() }
    }

    override fun appIcon(packageName: String): ByteArray? = runCatching {
        context.packageManager.getApplicationIcon(packageName)
            .toBitmap(width = ICON_PX, height = ICON_PX)
            .toPng()
    }.getOrNull()

    override val geoAssets: GeoAssets get() = GeoAssetsRepository(context)

    override suspend fun pickFileBytes(): FilePick? = filePicker()

    override suspend fun pickVisualMediaBytes(): ByteArray? = imagePicker()

    override suspend fun saveHeroBackground(bytes: ByteArray): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sample = 1
            while (maxDim / sample > HERO_BG_MAX_PX) sample *= 2

            val decoded = android.graphics.BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                android.graphics.BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                },
            ) ?: return@withContext null

            val rotated = applyExifOrientation(decoded, bytes)
            val dir = java.io.File(context.filesDir, "backgrounds").apply { mkdirs() }
            val outFile = java.io.File(dir, "hero_bg_${System.currentTimeMillis()}.jpg")
            java.io.FileOutputStream(outFile).use { fos ->
                rotated.compress(Bitmap.CompressFormat.JPEG, 88, fos)
            }
            if (rotated !== decoded) decoded.recycle()
            rotated.recycle()

            // Remove stale previous hero background files to keep app storage clean.
            dir.listFiles()?.forEach { old ->
                if (old.name != outFile.name) old.delete()
            }
            outFile.absolutePath
        }.getOrNull()
    }

    override suspend fun loadInternalFileBytes(path: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val file = java.io.File(path)
            val allowedRoot = java.io.File(context.filesDir, "backgrounds").canonicalPath
            if (!file.canonicalPath.startsWith(allowedRoot)) return@withContext null
            if (!file.exists() || !file.isFile) return@withContext null
            file.readBytes()
        }.getOrNull()
    }

    override fun deleteInternalFile(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching {
            val file = java.io.File(path)
            val allowedRoot = java.io.File(context.filesDir, "backgrounds").canonicalPath
            if (file.canonicalPath.startsWith(allowedRoot) && file.exists()) {
                file.delete()
            }
        }
    }

    override fun systemAnimatorScale(): Float = runCatching {
        AndroidSettings.Global.getFloat(
            context.contentResolver,
            AndroidSettings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
    }.getOrDefault(1f)

    private fun applyExifOrientation(bitmap: Bitmap, bytes: ByteArray): Bitmap {
        val orientation = runCatching {
            android.media.ExifInterface(java.io.ByteArrayInputStream(bytes))
                .getAttributeInt(
                    android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_NORMAL,
                )
        }.getOrDefault(android.media.ExifInterface.ORIENTATION_NORMAL)
        val matrix = android.graphics.Matrix()
        when (orientation) {
            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }

    override val supportsBatteryOptimization: Boolean get() = true

    override val isIgnoringBatteryOptimizations: Boolean
        get() = runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.isIgnoringBatteryOptimizations(context.packageName)
        }.getOrDefault(true)

    override fun openBatteryOptimizationSettings() {
        val candidates = listOf(
            Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            Intent(
                AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ),
            Intent(AndroidSettings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            val ok = runCatching {
                context.startActivity(intent.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            }.isSuccess
            if (ok) return
        }
    }

    override val distribution: Distribution by lazy {
        if (signingCertSha256() == PlayStore.SIGNING_CERT_SHA256) Distribution.PlayStore else Distribution.GitHub
    }

    override val deviceAbis: List<String> get() = android.os.Build.SUPPORTED_ABIS.toList()

    @Suppress("DEPRECATION")
    private fun signingCertSha256(): String? = runCatching {
        val pm = context.packageManager
        val cert = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            if (info == null) null
            else if (info.hasMultipleSigners()) info.apkContentsSigners.firstOrNull()
            else info.signingCertificateHistory.lastOrNull()
        } else {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()
        } ?: return@runCatching null
        java.security.MessageDigest.getInstance("SHA-256").digest(cert.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }.getOrNull()

    override fun openStorePage() {
        if (distribution != Distribution.PlayStore) {
            openUri("https://t.me/Narcic_team")
            return
        }
        val opened = runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(PlayStore.MARKET_URL)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        }.isSuccess
        if (!opened) openUri(PlayStore.WEB_URL)
    }

    private fun Bitmap.toPng(): ByteArray = ByteArrayOutputStream().use {
        compress(Bitmap.CompressFormat.PNG, 100, it); it.toByteArray()
    }

    private companion object {
        const val ICON_PX = 128
        const val HERO_BG_MAX_PX = 1440
    }
}
