package dev.valid7996.narcicgeteway.desktop.sys

import dev.valid7996.narcicgeteway.ui.platform.InstalledApp
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Discovers the apps a desktop user can pick for per-app routing.
 *
 * `InstalledApp.packageName` carries the identifier the selection is stored
 * under: on desktop that is the executable path when one is known (it becomes
 * a sing-box `process_path` rule, with the base name as a `process_name`
 * fallback), otherwise the bare process name.
 *
 * Sources, merged and de-duplicated by identifier:
 *  - running processes on every OS (what the user most likely wants to route),
 *  - Windows uninstall registry entries with an executable `DisplayIcon`,
 *  - macOS `.app` bundles in the Applications folders,
 *  - Linux `.desktop` entries.
 */
object DesktopInstalledApps {

    fun list(os: HostOs = HostOs.current): List<InstalledApp> {
        val byId = LinkedHashMap<String, InstalledApp>()
        fun add(app: InstalledApp) {
            val id = app.packageName.trim()
            if (id.isEmpty()) return
            val existing = byId[id.lowercase()]
            // Prefer the entry with a human label over a bare process name.
            if (existing == null || (existing.label == File(existing.packageName).name && app.label != File(app.packageName).name)) {
                byId[id.lowercase()] = app
            }
        }
        runCatching { runningProcesses(os) }.getOrDefault(emptyList()).forEach(::add)
        when (os) {
            HostOs.WINDOWS -> runCatching { windowsRegistryApps() }.getOrDefault(emptyList()).forEach(::add)
            HostOs.MACOS -> runCatching { macosApps() }.getOrDefault(emptyList()).forEach(::add)
            HostOs.LINUX -> runCatching { linuxDesktopApps() }.getOrDefault(emptyList()).forEach(::add)
        }
        return byId.values.sortedWith(
            compareBy<InstalledApp> { it.isSystem }.thenBy { it.label.lowercase() },
        )
    }

    // ---- running processes -------------------------------------------------

    internal fun runningProcesses(os: HostOs): List<InstalledApp> =
        ProcessHandle.allProcesses()
            .map { it.info().command().orElse("") }
            .filter { it.isNotBlank() }
            .distinct()
            .map { path ->
                InstalledApp(
                    packageName = path,
                    label = File(path).name.removeSuffix(".exe").removeSuffix(".EXE"),
                    isSystem = isSystemPath(path, os),
                )
            }
            .toList()

    internal fun isSystemPath(path: String, os: HostOs): Boolean {
        val p = path.replace('\\', '/').lowercase()
        return when (os) {
            HostOs.WINDOWS -> "/windows/" in p || p.endsWith("/system32") || "/windowsapps/" in p
            HostOs.MACOS -> p.startsWith("/system/") || p.startsWith("/usr/libexec/") || p.startsWith("/usr/sbin/")
            HostOs.LINUX -> p.startsWith("/usr/lib/systemd/") || p.startsWith("/usr/libexec/") ||
                p.startsWith("/sbin/") || p.startsWith("/usr/sbin/")
        }
    }

    // ---- Windows registry --------------------------------------------------

    private fun windowsRegistryApps(): List<InstalledApp> {
        val roots = listOf(
            "HKLM\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Uninstall",
            "HKLM\\SOFTWARE\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\Uninstall",
            "HKCU\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Uninstall",
        )
        return roots.flatMap { root ->
            val out = runCommand(listOf("reg", "query", root, "/s", "/v", "DisplayName"), timeoutSec = 8)
                .orEmpty()
            val icons = runCommand(listOf("reg", "query", root, "/s", "/v", "DisplayIcon"), timeoutSec = 8)
                .orEmpty()
            parseWindowsRegistry(out, icons)
        }
    }

    /**
     * Pairs `DisplayName` and `DisplayIcon` values from two `reg query /s`
     * dumps by their subkey path. Only entries whose icon is an executable
     * become selectable apps — that path is what process matching needs.
     */
    internal fun parseWindowsRegistry(displayNameDump: String, displayIconDump: String): List<InstalledApp> {
        fun values(dump: String, valueName: String): Map<String, String> {
            val result = LinkedHashMap<String, String>()
            var key = ""
            for (line in dump.lines()) {
                val trimmed = line.trim()
                when {
                    trimmed.startsWith("HKEY_") -> key = trimmed
                    trimmed.startsWith(valueName) -> {
                        val value = trimmed.removePrefix(valueName).trim()
                            .removePrefix("REG_SZ").removePrefix("REG_EXPAND_SZ").trim()
                        if (key.isNotEmpty() && value.isNotEmpty()) result[key] = value
                    }
                }
            }
            return result
        }
        val names = values(displayNameDump, "DisplayName")
        val icons = values(displayIconDump, "DisplayIcon")
        return names.mapNotNull { (key, label) ->
            val icon = icons[key] ?: return@mapNotNull null
            val exe = icon.substringBeforeLast(',').trim().trim('"')
                .takeIf { it.endsWith(".exe", ignoreCase = true) } ?: return@mapNotNull null
            InstalledApp(packageName = exe, label = label, isSystem = false)
        }
    }

    // ---- macOS .app bundles ------------------------------------------------

    private fun macosApps(): List<InstalledApp> {
        val home = System.getProperty("user.home").orEmpty()
        val dirs = listOf(
            File("/Applications") to false,
            File(home, "Applications") to false,
            File("/System/Applications") to true,
        )
        return dirs.flatMap { (dir, system) ->
            dir.listFiles { f -> f.extension.equals("app", ignoreCase = true) }
                .orEmpty()
                .mapNotNull { app ->
                    val exe = macosBundleExecutable(app) ?: return@mapNotNull null
                    InstalledApp(
                        packageName = exe.absolutePath,
                        label = app.nameWithoutExtension,
                        isSystem = system,
                    )
                }
        }
    }

    internal fun macosBundleExecutable(app: File): File? {
        val macosDir = File(app, "Contents/MacOS")
        val plist = File(app, "Contents/Info.plist")
        val declared = runCatching { parsePlistExecutable(plist.readText()) }.getOrNull()
        if (declared != null) {
            File(macosDir, declared).takeIf { it.isFile }?.let { return it }
        }
        return macosDir.listFiles { f -> f.isFile && f.canExecute() }?.firstOrNull()
            ?: macosDir.listFiles { f -> f.isFile }?.firstOrNull()
    }

    /** Reads CFBundleExecutable from an XML Info.plist (binary plists fall back to the folder scan). */
    internal fun parsePlistExecutable(plistXml: String): String? {
        val match = Regex(
            "<key>CFBundleExecutable</key>\\s*<string>([^<]+)</string>",
        ).find(plistXml) ?: return null
        return match.groupValues[1].trim().takeIf { it.isNotEmpty() }
    }

    // ---- Linux .desktop entries --------------------------------------------

    private fun linuxDesktopApps(): List<InstalledApp> {
        val home = System.getProperty("user.home").orEmpty()
        val xdgData = System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.local/share"
        val dirs = listOf(
            File(xdgData, "applications"),
            File("/usr/share/applications"),
            File("/usr/local/share/applications"),
            File("/var/lib/flatpak/exports/share/applications"),
            File(home, ".local/share/flatpak/exports/share/applications"),
        )
        return dirs.flatMap { dir ->
            dir.listFiles { f -> f.extension.equals("desktop", ignoreCase = true) }
                .orEmpty()
                .mapNotNull { file ->
                    runCatching { parseDesktopEntry(file.readText()) }.getOrNull()
                }
        }
    }

    internal fun parseDesktopEntry(content: String): InstalledApp? {
        var inEntry = false
        var name: String? = null
        var exec: String? = null
        var noDisplay = false
        var categories = ""
        for (raw in content.lines()) {
            val line = raw.trim()
            when {
                line.startsWith("[") -> inEntry = line == "[Desktop Entry]"
                !inEntry -> Unit
                line.startsWith("Name=") && name == null -> name = line.removePrefix("Name=").trim()
                line.startsWith("Exec=") && exec == null -> exec = line.removePrefix("Exec=").trim()
                line.startsWith("NoDisplay=") -> noDisplay = line.removePrefix("NoDisplay=").trim() == "true"
                line.startsWith("Categories=") -> categories = line.removePrefix("Categories=")
            }
        }
        if (noDisplay) return null
        val label = name?.takeIf { it.isNotEmpty() } ?: return null
        val command = exec?.let { desktopExecCommand(it) } ?: return null
        return InstalledApp(
            packageName = command,
            label = label,
            isSystem = "System;" in categories && "Settings;" in categories,
        )
    }

    /** First real command token of a desktop `Exec=` line, field codes and wrappers removed. */
    internal fun desktopExecCommand(exec: String): String? {
        var rest = exec.trim()
        // Strip leading env assignments: `env FOO=bar /usr/bin/app %U`
        while (true) {
            rest = when {
                rest.startsWith("env ") -> rest.removePrefix("env ").trimStart()
                Regex("""^[A-Za-z_][A-Za-z0-9_]*=\S+\s+""").containsMatchIn(rest) ->
                    rest.replaceFirst(Regex("""^[A-Za-z_][A-Za-z0-9_]*=\S+\s+"""), "")
                else -> break
            }
        }
        val token = if (rest.startsWith('"')) {
            rest.substring(1).substringBefore('"')
        } else {
            rest.substringBefore(' ').substringBefore('\t')
        }.trim()
        return token.takeIf { it.isNotEmpty() && !it.startsWith("%") }
    }

    private fun runCommand(cmd: List<String>, timeoutSec: Long): String? = runCatching {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val out = StringBuilder()
        val reader = Thread {
            runCatching { out.append(p.inputStream.bufferedReader().readText()) }
        }.apply { isDaemon = true; start() }
        if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) {
            p.destroyForcibly()
            return@runCatching null
        }
        reader.join(1000)
        out.toString()
    }.getOrNull()
}
