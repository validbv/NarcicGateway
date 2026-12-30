package dev.valid7996.narcicgeteway.desktop.runtime

import dev.valid7996.narcicgeteway.data.assets.GeoAssets
import dev.valid7996.narcicgeteway.desktop.engines.SniSpoofDriver
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.platform.LanAddresses
import dev.valid7996.narcicgeteway.ui.platform.AutomaticRendering
import dev.valid7996.narcicgeteway.ui.platform.FilePick
import dev.valid7996.narcicgeteway.ui.platform.LiveStats
import dev.valid7996.narcicgeteway.ui.platform.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.File
import java.lang.management.ManagementFactory
import java.net.URI
import javax.swing.SwingUtilities

object DesktopToastBus {
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    fun show(msg: String) {
        if (msg.isNotBlank()) _messages.tryEmit(msg)
    }
}

class DesktopPlatform(
    override val geoAssets: GeoAssets,
) : Platform {
    override val isComputer: Boolean = true
    override val supportsSystemProxy: Boolean = true
    override val supportsTun: Boolean = true
    override val choosesTunEngine: Boolean = true

    // Per-app routing runs on the sing-box TUN (process_name/process_path);
    // it applies in VPN/TUN mode only, never to system-proxy mode.
    override val supportsPerAppProxy: Boolean = true

    override fun installedApps(): List<dev.valid7996.narcicgeteway.ui.platform.InstalledApp> =
        dev.valid7996.narcicgeteway.desktop.sys.DesktopInstalledApps.list()

    // GPU acceleration avoids sluggish CPU Skia rendering on Windows/macOS/Linux
    override val automaticRendering: AutomaticRendering = AutomaticRendering.Gpu

    override fun rstaSpoofStatus(): String = SniSpoofDriver.statusSummary()
    override fun rstaSpoofLog(): List<String> = SniSpoofDriver.recentLog()

    override val deviceAbis: List<String> = listOf(HostOs.arch)

    override fun copyToClipboard(text: String) {
        runCatching {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
        }
    }

    override fun readClipboard(): String? = runCatching {
        val cb = Toolkit.getDefaultToolkit().systemClipboard
        if (cb.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
            cb.getData(DataFlavor.stringFlavor) as? String
        } else null
    }.getOrNull()

    override fun shareText(text: String) {
        copyToClipboard(text)
        toast("Copied to clipboard")
    }

    override fun openUri(url: String) { openExternalUri(url) }

    override fun openExternalUri(url: String): Boolean = runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI(url))
            } else {
                when (HostOs.current) {
                    HostOs.WINDOWS -> ProcessBuilder("cmd", "/c", "start", "", url).start()
                    HostOs.MACOS -> ProcessBuilder("open", url).start()
                    HostOs.LINUX -> ProcessBuilder("xdg-open", url).start()
                }
            }
        true
    }.getOrDefault(false)

    override fun toast(message: String) {
        DesktopToastBus.show(message)
    }

    override fun saveFile(name: String, mime: String, bytes: ByteArray) {
        SwingUtilities.invokeLater {
            runCatching {
                val dlg = FileDialog(null as Frame?, "Save File", FileDialog.SAVE).apply {
                    file = name
                    isVisible = true
                }
                val dir = dlg.directory
                val chosen = dlg.file
                if (dir != null && chosen != null) {
                    File(dir, chosen).writeBytes(bytes)
                    toast("Saved $chosen")
                }
            }
        }
    }

    override suspend fun pickFileBytes(): FilePick? = withContext(Dispatchers.Swing) {
        runCatching {
            val owner = java.awt.Frame.getFrames().firstOrNull { it.isShowing && it.isVisible }
            val dlg = FileDialog(owner, "Select Configuration or Certificate File", FileDialog.LOAD).apply {
                isMultipleMode = false
                isVisible = true
            }
            val selected = dlg.files?.firstOrNull() ?: run {
                val dir = dlg.directory ?: return@runCatching null
                val name = dlg.file ?: return@runCatching null
                File(dir, name)
            }
            if (selected.isFile && selected.canRead()) {
                val bytes = selected.readBytes()
                dev.valid7996.narcicgeteway.core.LogBus.append(
                    "I/DesktopPlatform picked file=${selected.name} (${bytes.size} bytes)",
                )
                FilePick(selected.name, bytes)
            } else {
                dev.valid7996.narcicgeteway.core.LogBus.append(
                    "W/DesktopPlatform selected path unreadable: ${selected.absolutePath}",
                )
                null
            }
        }.onFailure { err ->
            dev.valid7996.narcicgeteway.core.LogBus.append(
                "E/DesktopPlatform file dialog failed: ${err.message}",
            )
        }.getOrNull()
    }

    override fun lanIpv4Addresses(): List<String> = LanAddresses.ipv4()

    override fun liveStats(): LiveStats {
        val osBean = ManagementFactory.getOperatingSystemMXBean()
        val runtimeBean = ManagementFactory.getRuntimeMXBean()
        val rt = Runtime.getRuntime()
        val cpuLoad = runCatching {
            val m = osBean.javaClass.getMethod("getProcessCpuLoad")
            val v = (m.invoke(osBean) as? Double) ?: -1.0
            if (v >= 0.0) (v * 100.0).toFloat() else null
        }.getOrNull()
        val usedMem = rt.totalMemory() - rt.freeMemory()
        val threads = Thread.activeCount()
        return LiveStats(
            cpuPercent = cpuLoad,
            coreCount = rt.availableProcessors(),
            memoryBytes = usedMem,
            threads = threads,
            processUptimeMs = runtimeBean.uptime,
        )
    }
}
