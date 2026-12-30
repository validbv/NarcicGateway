package dev.valid7996.narcicgeteway.core

import android.content.Context
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Build
import dev.valid7996.narcicgeteway.domain.geph.GephEngineHost
import dev.valid7996.narcicgeteway.domain.geph.GephPlatformHooks
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

/**
 * Android platform hooks for Geph5 (`libgeph.so`, AF_UNIX control socket in `noBackupFilesDir`,
 * and multi-process safe credential file shared between UI and `:vpn`).
 */
object GephSupport {
    const val BINARY_NAME = "libgeph.so"

    fun binary(context: Context): File =
        EnginePacks.resolve(context, "geph", BINARY_NAME)

    fun isBinaryAvailable(context: Context): Boolean = binary(context).isFile

    fun dataDir(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, "geph").apply { mkdirs() }

    private fun secretFile(context: Context): File =
        File(dataDir(context), "geph-account.json")

    fun install(context: Context) {
        val app = context.applicationContext
        GephEngineHost.install(
            GephPlatformHooks(
                findBinary = { binary(app).takeIf { it.isFile } },
                dataDir = { dataDir(app) },
                preferUnixControl = true,
                unixExchange = { socketPath, payload, timeoutMs ->
                    LocalSocket().use { sock ->
                        sock.connect(LocalSocketAddress(socketPath, LocalSocketAddress.Namespace.FILESYSTEM))
                        sock.soTimeout = timeoutMs
                        sock.outputStream.write(payload)
                        sock.outputStream.flush()
                        BufferedReader(InputStreamReader(sock.inputStream, Charsets.UTF_8)).readLine()
                    }
                },
                unixReachable = { socketPath ->
                    runCatching {
                        LocalSocket().use { sock ->
                            sock.connect(LocalSocketAddress(socketPath, LocalSocketAddress.Namespace.FILESYSTEM))
                        }
                    }.isSuccess
                },
                secretStoreRead = {
                    val f = secretFile(app)
                    if (f.isFile) runCatching { f.readText(Charsets.UTF_8) }.getOrNull() else null
                },
                secretStoreWrite = { text ->
                    val f = secretFile(app)
                    f.parentFile?.mkdirs()
                    f.writeText(text, Charsets.UTF_8)
                    runCatching {
                        Files.setPosixFilePermissions(
                            f.toPath(),
                            PosixFilePermissions.fromString("rw-------"),
                        )
                    }
                },
                secretStoreDelete = {
                    runCatching { secretFile(app).delete() }
                },
                linkerPath = {
                    // Downloaded pack cannot exec directly (W^X); bundled
                    // nativeLibraryDir copy can, so only then use linker.
                    val bin = binary(app)
                    val nativeDir = app.applicationInfo.nativeLibraryDir.orEmpty()
                    if (nativeDir.isNotEmpty() && bin.absolutePath.startsWith(nativeDir)) null
                    else detectLinker()
                },
                tempDir = { app.cacheDir },
            ),
        )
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
}

