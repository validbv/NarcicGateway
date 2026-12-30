package dev.valid7996.narcicgeteway.core

import android.content.Context
import android.os.Build
import dev.valid7996.narcicgeteway.BuildConfig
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
 * A pack is a zip in the private validbv/NarcicEngines releases:
 *   engine-<id>-<abi>.zip  containing  <abi>/<libName>
 * manifest.json in the same release lists every pack file with its
 * SHA-256 and size; the download is verified against it before install.
 * The repo is private, so downloads go through the GitHub API release
 * asset endpoint with the read-only token CI injected into BuildConfig
 * (ENGINES_TOKEN secret). The token is only ever sent to api.github.com,
 * never to the redirect target, and never logged.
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
        // Downloaded pack in app storage: Android W^X/SELinux denies direct
        // exec (error=13) even with +x, so always go through the system
        // linker, which only needs the file readable.
        runCatching { bin.setReadable(true, false) }
        runCatching { bin.setExecutable(true, false) }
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
        return candidates.firstOrNull { File(it).exists() }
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
            val installed = pack.libNames.all { isAvailable(context, pack.id, it) }
            EnginePacksShared.update(
                pack.id,
                EnginePackState(
                    installed = installed,
                    progressPercent = if (installed) 100 else 0,
                    // Keep the last failure visible until a retry succeeds;
                    // refresh must not silently clear it back to a plain
                    // "download needed" badge (device log 2026-12-30).
                    error = if (installed) null else current?.error,
                ),
            )
        }
    }

    fun delete(context: Context, id: String) {
        packDir(context, id).deleteRecursively()
        refresh(context)
    }

    private fun download(context: Context, id: String, attempt: Int = 1) {
        val pack = EnginePacksShared.catalog.firstOrNull { it.id == id } ?: return
        if (EnginePacksShared.states.value[id]?.downloading == true) return
        EnginePacksShared.update(id, EnginePackState(downloading = true, progressPercent = 0))
        thread(name = "engine-pack-$id", isDaemon = true) {
            try {
                val abi = abi()
                val assets = latestReleaseAssets()
                val manifest = JSONObject(fetchText(assetUrl(assets, "manifest.json")))
                val entry = manifest.getJSONObject("packs").getJSONObject(id)
                    .getJSONObject(abi)
                val packName = entry.optString("name").ifBlank { "engine-$id-$abi.zip" }
                val sha256 = entry.getString("sha256").lowercase()
                val size = entry.optLong("size", -1L)
                val zipFile = File(context.cacheDir, "engine-$id-$abi.zip")
                downloadTo(assetUrl(assets, packName), zipFile, size) { percent ->
                    EnginePacksShared.update(
                        id,
                        EnginePackState(downloading = true, progressPercent = percent),
                    )
                }
                val actual = sha256Hex(zipFile)
                require(actual == sha256) { "SHA-256 mismatch for $id pack" }
                val dir = packDir(context, id).apply { mkdirs() }
                val found = mutableSetOf<String>()
                ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
                    var e = zip.nextEntry
                    while (e != null) {
                        val name = File(e.name).name
                        if (!e.isDirectory && name in pack.libNames) {
                            val target = File(dir, name)
                            val tmp = File(dir, name + ".tmp")
                            tmp.outputStream().use { out -> zip.copyTo(out) }
                            if (target.exists()) target.delete()
                            check(tmp.renameTo(target)) { "install rename failed" }
                            runCatching { target.setExecutable(true, false) }
                            found += name
                        }
                        e = zip.nextEntry
                    }
                }
                zipFile.delete()
                require(found.containsAll(pack.libNames)) {
                    "${pack.libNames - found} not in pack"
                }
                LogBus.append("I/engine-pack $id installed (${found.size} binaries)")
                EnginePacksShared.update(id, EnginePackState(installed = true, progressPercent = 100))
            } catch (t: Throwable) {
                val raw = t.message ?: t.javaClass.simpleName
                LogBus.append("E/engine-pack $id download failed (attempt $attempt): $raw")
                // One retry for transient network failures. A 404 means
                // the pack release is not published yet (or the token
                // cannot see it): retrying cannot fix that, so surface a
                // clear, tappable-to-retry error instead of spinning.
                val notPublished = raw.contains("HTTP 404") ||
                    raw.contains("not in latest NarcicEngines release") ||
                    raw.contains("no assets in latest NarcicEngines release")
                if (!notPublished && attempt < 2) {
                    EnginePacksShared.update(
                        id,
                        EnginePackState(downloading = false, error = null),
                    )
                    download(context, id, attempt + 1)
                    return@thread
                }
                EnginePacksShared.update(
                    id,
                    EnginePackState(
                        installed = pack.libNames.all { isAvailable(context, pack.id, it) },
                        downloading = false,
                        progressPercent = 0,
                        error = if (notPublished) {
                            "pack not published yet (HTTP 404) - tap to retry"
                        } else {
                            "$raw - tap to retry"
                        },
                    ),
                )
            }
        }
    }

    /**
     * Asset name -> GitHub API asset URL of the latest NarcicEngines
     * release. Falls back to the NarcicGateway release assets (CI uploads
     * the same dist/ packs there) when NarcicEngines has no published
     * release yet; that fallback only works if the token can also read
     * NarcicGateway, so the real fix is CI publishing to NarcicEngines
     * (see docs/ENGINE_MODULES.md, ENGINES_WRITE_TOKEN).
     */
    private fun latestReleaseAssets(): Map<String, String> {
        return runCatching { releaseAssets(EnginePacksShared.LATEST_RELEASE_API_URL) }
            .getOrElse { primary ->
                runCatching { releaseAssets(EnginePacksShared.FALLBACK_RELEASE_API_URL) }
                    .getOrElse { throw primary }
            }
    }

    private fun releaseAssets(apiUrl: String): Map<String, String> {
        val release = JSONObject(fetchText(apiUrl))
        val assets = release.getJSONArray("assets")
        val byName = mutableMapOf<String, String>()
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            byName[asset.getString("name")] = asset.getString("url")
        }
        require(byName.isNotEmpty()) { "no assets in latest NarcicEngines release" }
        return byName
    }

    private fun assetUrl(assets: Map<String, String>, name: String): String =
        assets[name] ?: error("$name not in latest NarcicEngines release")

    private fun open(url: String): HttpURLConnection {
        var current = url
        repeat(6) {
            val parsed = URL(current)
            val conn = parsed.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("User-Agent", "NarcicGateway")
            if (parsed.host == "api.github.com") {
                // Private-repo access. Only to api.github.com: the asset
                // endpoint redirects to signed storage, which must not
                // receive the token.
                conn.setRequestProperty(
                    "Accept",
                    if (parsed.path.contains("/releases/assets/")) {
                        "application/octet-stream"
                    } else {
                        "application/vnd.github+json"
                    },
                )
                conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                if (BuildConfig.ENGINES_TOKEN.isNotEmpty()) {
                    conn.setRequestProperty(
                        "Authorization",
                        "Bearer ${BuildConfig.ENGINES_TOKEN}",
                    )
                }
            }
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
