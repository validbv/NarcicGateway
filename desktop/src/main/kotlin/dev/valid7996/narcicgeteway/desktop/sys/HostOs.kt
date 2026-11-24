package dev.valid7996.narcicgeteway.desktop.sys

import java.io.File
import java.util.Locale

enum class HostOs {
    WINDOWS,
    LINUX,
    MACOS;

    val binDirName: String
        get() = when (this) {
            WINDOWS -> "windows"
            LINUX -> "linux"
            MACOS -> "macos"
        }

    fun exeName(base: String): String = if (this == WINDOWS) "$base.exe" else base

    companion object {
        val current: HostOs by lazy {
            val os = System.getProperty("os.name").orEmpty().lowercase(Locale.US)
            when {
                "win" in os -> WINDOWS
                "mac" in os || "darwin" in os -> MACOS
                else -> LINUX
            }
        }

        val arch: String by lazy {
            val a = System.getProperty("os.arch").orEmpty().lowercase(Locale.US)
            when {
                a == "aarch64" || a == "arm64" -> "arm64"
                else -> "x86_64"
            }
        }

        val isArm64: Boolean get() = arch == "arm64"

        fun dataDir(): File {
            val home = System.getProperty("user.home").orEmpty()
            val dir = when (current) {
                WINDOWS -> {
                    val base = System.getenv("APPDATA")?.takeIf { it.isNotBlank() } ?: "$home\\AppData\\Roaming"
                    File(base, "NarcicGetway")
                }
                MACOS -> File(home, "Library/Application Support/NarcicGetway")
                LINUX -> {
                    val base = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.config"
                    File(base, "narcicgeteway")
                }
            }
            return dir.apply { mkdirs() }
        }

        fun runtimeDir(): File {
            val home = System.getProperty("user.home").orEmpty()
            val dir = when (current) {
                WINDOWS -> {
                    val base = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() } ?: "$home\\AppData\\Local"
                    File(base, "NarcicGetway")
                }
                MACOS -> File(home, "Library/Caches/NarcicGetway")
                LINUX -> {
                    val base = System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.local/share"
                    File(base, "narcicgeteway")
                }
            }
            return dir.apply { mkdirs() }
        }

        fun coresDir(): File = File(runtimeDir(), "cores").apply { mkdirs() }
        fun geoDir(): File = File(dataDir(), "geo").apply { mkdirs() }
        fun logsDir(): File = File(dataDir(), "logs").apply { mkdirs() }
        fun workDir(name: String): File = File(runtimeDir(), "work/$name").apply { mkdirs() }
    }
}
