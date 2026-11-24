package dev.valid7996.narcicgeteway.desktop.runtime

import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.assets.GeoAsset
import dev.valid7996.narcicgeteway.data.assets.GeoAssets
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.domain.model.GeoFilesSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

class DesktopGeoAssets(private val dir: File = HostOs.geoDir()) : GeoAssets {
    override fun allPresent(): Boolean = state().all { it.present }

    override fun state(): List<GeoAsset> = GeoAssets.FILES.map { name ->
        val f = File(dir, name)
        GeoAsset(
            name = name,
            present = f.exists() && f.length() > 0L,
            sizeBytes = if (f.exists()) f.length() else 0L,
            updatedAt = if (f.exists()) f.lastModified() else 0L,
        )
    }

    override suspend fun downloadAll(source: GeoFilesSource): Boolean = withContext(Dispatchers.IO) {
        dir.mkdirs()
        GeoAssets.FILES.all { name ->
            val url = "https://github.com/${source.repo}/releases/latest/download/$name"
            runCatching { downloadToFile(url, File(dir, name)) }.isSuccess
        }
    }

    override suspend fun importBytes(bytes: ByteArray, name: String): Boolean = withContext(Dispatchers.IO) {
        if (bytes.isEmpty()) return@withContext false
        if (name !in GeoAssets.FILES) return@withContext false
        dir.mkdirs()
        val target = File(dir, name)
        val tmp = File(dir, "$name.tmp")
        runCatching {
            tmp.writeBytes(bytes)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            true
        }.getOrElse {
            runCatching { tmp.delete() }
            false
        }
    }

    private fun downloadToFile(urlStr: String, target: File) {
        val socksPort = VpnManager.activeSocksPort
        var current = urlStr
        repeat(10) {
            val u = URL(current)
            val conn = (if (socksPort != null) {
                u.openConnection(Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved("127.0.0.1", socksPort)))
            } else {
                u.openConnection()
            }) as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = false
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")
                    if (!loc.isNullOrBlank()) {
                        current = URL(u, loc).toString()
                        return@repeat
                    }
                }
                if (code !in 200..299) error("HTTP $code")
                val tmp = File(target.parentFile, "${target.name}.dl")
                conn.inputStream.use { inp -> tmp.outputStream().use { out -> inp.copyTo(out) } }
                if (tmp.length() <= 0L) {
                    tmp.delete()
                    error("Downloaded empty file")
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                return
            } finally {
                conn.disconnect()
            }
        }
        error("Too many redirects downloading ${target.name}")
    }
}
