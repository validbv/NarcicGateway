package dev.valid7996.narcicgeteway.desktop.sys

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.DesktopBuildConfig
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object EngineWorkspace {
    private val locks = ConcurrentHashMap<String, Any>()

    fun extractBinary(name: String, destDir: File = HostOs.coresDir()): File? {
        val os = HostOs.current
        val fileName = os.exeName(name)
        val resourcePath = "/bin/${os.binDirName}/$fileName"
        return extractResource(resourcePath, File(destDir, fileName), executable = true)
    }

    fun extractCompanion(fileName: String, destDir: File = HostOs.coresDir()): File? {
        val resourcePath = "/bin/${HostOs.current.binDirName}/$fileName"
        return extractResource(resourcePath, File(destDir, fileName), executable = !fileName.endsWith(".dll") && !fileName.endsWith(".txt"))
    }

    fun ensureXraySet(destDir: File = HostOs.coresDir()): File? {
        val xray = extractBinary("xray", destDir) ?: return null
        when (HostOs.current) {
            HostOs.WINDOWS -> {
                extractCompanion("libcronet.dll", destDir)
            }
            HostOs.LINUX -> {
                extractCompanion("libcronet.so", destDir)
            }
            HostOs.MACOS -> Unit
        }
        return xray
    }

    fun ensureHevSet(destDir: File = HostOs.coresDir()): File? {
        val hev = extractBinary("hev-socks5-tunnel", destDir) ?: return null
        if (HostOs.current == HostOs.WINDOWS) {
            extractCompanion("msys-2.0.dll", destDir)
            extractCompanion("wintun.dll", destDir)
        }
        return hev
    }

    fun ensureZeptunSet(destDir: File = HostOs.coresDir()): File? {
        val z = extractBinary("zeptun", destDir) ?: return null
        if (HostOs.current == HostOs.WINDOWS) {
            extractCompanion("wintun.dll", destDir)
        }
        return z
    }

    fun ensureTorTree(destDir: File = File(HostOs.coresDir(), "tor")): File? {
        val os = HostOs.current
        val manifest = "/bin/${os.binDirName}/tor/files.txt"
        val stream = EngineWorkspace::class.java.getResourceAsStream(manifest) ?: return null
        val files = stream.bufferedReader().useLines { lines ->
            lines.map { it.trim() }.filter { it.isNotEmpty() }.toList()
        }
        if (files.isEmpty()) return null
        destDir.mkdirs()
        for (rel in files) {
            val target = File(destDir, rel)
            val exec = rel.startsWith("tor") || rel.startsWith("pt/") || rel.endsWith(".so") || rel.endsWith(".dylib") || rel.endsWith(".exe")
            extractResource("/bin/${os.binDirName}/tor/$rel", target, executable = exec)
        }
        val torBin = File(destDir, os.exeName("tor"))
        return torBin.takeIf { it.exists() }
    }

    fun extractCommonAsset(name: String, destDir: File = HostOs.dataDir()): File? =
        extractResource("/assets/$name", File(destDir, name), executable = false)

    fun extractResource(resourcePath: String, target: File, executable: Boolean): File? {
        val lock = locks.computeIfAbsent(target.absolutePath) { Any() }
        synchronized(lock) {
            val stream = EngineWorkspace::class.java.getResourceAsStream(resourcePath) ?: return null
            val bytes = stream.use { it.readBytes() }
            val stampFile = File(target.parentFile, "${target.name}.stamp")
            val wantStamp = "${DesktopBuildConfig.VERSION_CODE}:${bytes.size}"
            if (target.exists() && target.length() == bytes.size.toLong() && stampFile.exists() && stampFile.readText() == wantStamp) {
                if (executable && HostOs.current != HostOs.WINDOWS) target.setExecutable(true, false)
                return target
            }

            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.tmp.${System.nanoTime()}")
            runCatching {
                tmp.writeBytes(bytes)
                if (executable && HostOs.current != HostOs.WINDOWS) {
                    tmp.setExecutable(true, false)
                }
                if (target.exists() && !target.delete()) {
                    // Target binary might be running; try atomic replace or rename
                    tmp.delete()
                    return target
                }
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                if (executable && HostOs.current != HostOs.WINDOWS) {
                    target.setExecutable(true, false)
                }
                stampFile.writeText(wantStamp)
                return target
            }.onFailure {
                LogBus.append("W/EngineWorkspace failed to extract $resourcePath -> ${target.absolutePath}: ${it.message}")
                runCatching { tmp.delete() }
            }
            return target.takeIf { it.exists() }
        }
    }
}
