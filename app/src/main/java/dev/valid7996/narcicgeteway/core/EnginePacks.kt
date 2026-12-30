package dev.valid7996.narcicgeteway.core

import android.content.Context
import android.os.Build
import dev.valid7996.narcicgeteway.domain.enginepack.EnginePackState
import dev.valid7996.narcicgeteway.domain.enginepack.EnginePacksShared
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

/**
 * Android side of downloadable engine packs.
 *
 * A pack is a zip in the validbv/NarcicEngines releases:
 *   engine-<id>-<abi>.zip  containing  <abi>/<libName>
 * manifest.json in the same release lists every pack file with its
 * SHA-256 and size; the download is verified against it before install.
 * Installed packs live in filesDir/engine-packs/<id>/<libName>.
 * Downloaded binaries cannot be exec'd directly from app storage on
 * modern Android (W^X), so [command] runs them through the system
 * linker, the same fallback Geph already used for its bundled binary.
 */
object EnginePacks {
    private fun packDir(context: Context, id: String): File =
        File(context.applicationContext.filesDir, "engine-packs/$id")

    fun installedBinary(context: Context, id: String, libName: String): File? =
        File(packDir(context, id), libName).takeIf { it.isFile && it.length() > 0L }

    /** Downloaded pack first, bundled nativeLibraryDir copy as fallback. */
    fun resolve(context: Context, id: String, libName: String): File {
        installedBinary(context, id, libName)?.let { return it }
        return File(context.applicationInfo.nativeLibraryDir.orEmpty(), libName)
    }

    fun isAvailable(context: Context, id: String, libName: String): Boolean =
        resolve(context, id, libName).isFile

    /** argv for a core binary: direct when bundled, via linker when downloaded. */
    fun command(context: Context, bin: File, args: List<String>): List<String> {
        val nativeDir = context.applicationInfo.nativeLibraryDir.orEmpty()
        if (nativeDir.isNotEmpty() && bin.absolutePath.startsWith(nativeDir)) {
            return listOf(bin.absolutePath) + args
        }
        val linker = detectLinker()
        return if (linker != null) listOf(linker, bin.absolutePath) + args
        else listOf(bin.absolutePath) + args
    }

    private fun detectLinker(): String? {
        val is64 = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
        val candidates = if (is64) {
            listOf("/system/bin/linker64", "/apex/com.android.runtime/bin/linker64", "/system/bin/linker")
        } else {
            listOf("/system/bin/linker", "/apex/com.android.runtime/bin/linker")
        }
        return candidates.firstOrNull { File(it).canExecute() }
    }

    fun abi(): String = Build.SUPPORTED_ABIS.firstOrNull { it in KNOWN_ABIS }
        ?: Build.SUPPORTED_ABIS.firstOrNull().orEmpty()

    private val KNOWN_ABIS = setOf("arm64-v8a", "armeabi-v7a", "x86_64")

    fun install(context: Context) {
        val app = context.applicationContext
        EnginePacksShared.installer = { id -> download(app, id) }
        EnginePacksShared.deleter = { id ->
            packDir(app, id).deleteRecursively()
            refresh(app)
        }
        EnginePacksShared.refresher = { refresh(app) }
        refresh(app)
    }

    fun refresh(context: Context) {
        for (pack in EnginePacksShared.catalog) {
            val current = EnginePacksShared.states.value[pack.id]
            if (current?.downloading == true) continue
            EnginePacksShared.update(
                pack.id,
                EnginePackState(installed = isAvailable(context, pack.id, pack.libName)),
            )
        }
    }

    fun delete(context: Context, id: String) {
        packDir(context, id).deleteRecursively()
        refresh(context)
    }

    private fun download(context: Context, id: String) {
        val pack = EnginePacksShared.catalog.firstOrNull { it.id == id } ?: return
        if (EnginePacksShared.states.value[id]?.downloading == true) return
        EnginePacksShared.update(id, EnginePackState(downloading = true, progressPercent = 0))
        thread(name = "engine-pack-$id", isDaemon = true) {
            try {
                val abi = abi()
                val manifest = JSONObject(fetchText(EnginePacksShared.MANIFEST_URL))
                val entry = manifest.getJSONObject("packs").getJSONObject(id)
                    .getJSONObject(abi)
                val url = entry.getString("url")
                val sha256 = entry.getString("sha256").lowercase()
                val size = entry.optLong("size", -1L)
                val zipFile = File(context.cacheDir, "engine-$id-$abi.zip")
                downloadTo(url, zipFile, size) { percent ->
                    EnginePacksShared.update(
                        id,
                        EnginePackState(downloading = true, progressPercent = percent),
                    )
                }
                val actual = sha256Hex(zipFile)
                require(actual == sha256) { "SHA-256 mismatch for $id pack" }
                val dir = packDir(context, id).apply { mkdirs() }
                val target = File(dir, pack.libName)
                var found = false
                ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
                    var e = zip.nextEntry
                    while (e != null) {
                        if (!e.isDirectory && File(e.name).name == pack.libName) {
                            val tmp = File(dir, pack.libName + ".tmp")
                            tmp.outputStream().use { out -> zip.copyTo(out) }
                            if (target.exists()) target.delete()
                            check(tmp.renameTo(target)) { "install rename failed" }
                            found = true
                            break
                        }
                        e = zip.nextEntry
                    }
                }
                zipFile.delete()
                require(found && target.length() > 0L) { "${pack.libName} not in pack" }
                runCatching { target.setExecutable(true, false) }
                LogBus.append("I/engine-pack $id installed (${target.length()} bytes)")
                EnginePacksShared.update(id, EnginePackState(installed = true, progressPercent = 100))
            } catch (t: Throwable) {
                LogBus.append("E/engine-pack $id download failed: ${t.message}")
                EnginePacksShared.update(
                    id,
                    EnginePackState(
                        installed = isAvailable(context, pack.id, pack.libName),
                        error = t.message ?: t.javaClass.simpleName,
                    ),
                )
            }
        }
    }

    private fun open(url: String): HttpURLConnection {
        var current = url
        repeat(6) {
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("User-Agent", "NarcicGateway")
            val code = conn.responseCode
            if (code in 300..399) {
                val next = conn.getHeaderField("Location") ?: error("redirect without Location")
                conn.disconnect()
                current = URL(URL(current), next).toString()
            } else {
                require(code in 200..299) { "HTTP $code" }
                return conn
            }
        }
        error("too many redirects")
    }

    private fun fetchText(url: String): String =
        open(url).inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }

    private fun downloadTo(url: String, dest: File, expectedSize: Long, onProgress: (Int) -> Unit) {
        val conn = open(url)
        val total = if (expectedSize > 0) expectedSize else conn.contentLengthLong
        conn.inputStream.buffered().use { input ->
            dest.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                var lastPercent = -1
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (total > 0) {
                        val percent = ((done * 100) / total).toInt().coerceIn(0, 100)
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent)
                        }
                    }
                }
            }
        }
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
