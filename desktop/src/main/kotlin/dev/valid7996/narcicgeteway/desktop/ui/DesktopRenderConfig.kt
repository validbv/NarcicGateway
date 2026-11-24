package dev.valid7996.narcicgeteway.desktop.ui

import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.domain.model.RenderingMode
import java.io.File

object DesktopRenderConfig {
    private val crashGuardFile: File get() = File(HostOs.runtimeDir(), "skiko-gpu.guard")

    fun configureBeforeApplication(mode: RenderingMode) {
        if (System.getProperty("skiko.renderApi") != null) return

        when (mode) {
            RenderingMode.Software -> {
                System.setProperty("skiko.renderApi", "SOFTWARE")
            }
            RenderingMode.Gpu -> {
                System.setProperty("skiko.renderApi", preferredGpuApi())
            }
            RenderingMode.Auto -> {
                if (crashGuardFile.exists()) {
                    // Previous GPU initialization aborted early; use software fallback safely
                    System.setProperty("skiko.renderApi", "SOFTWARE")
                    runCatching { crashGuardFile.delete() }
                } else {
                    runCatching { crashGuardFile.writeText("init") }
                    System.setProperty("skiko.renderApi", preferredGpuApi())
                }
            }
        }
        // Enable sharp high-DPI scaling on Windows and Linux
        if (HostOs.current == HostOs.WINDOWS) {
            System.setProperty("sun.java2d.dpiaware", "true")
        }
    }

    fun markUiFrameRendered() {
        if (crashGuardFile.exists()) {
            runCatching { crashGuardFile.delete() }
        }
    }

    internal fun preferredGpuApi(): String = when (HostOs.current) {
        HostOs.WINDOWS -> "DIRECT3D"
        HostOs.MACOS -> "METAL"
        HostOs.LINUX -> "OPENGL"
    }
}
