package dev.valid7996.narcicgeteway.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.desktop.runtime.CertImportDesktop
import dev.valid7996.narcicgeteway.desktop.runtime.DesktopContainer
import dev.valid7996.narcicgeteway.desktop.sys.TunController
import dev.valid7996.narcicgeteway.desktop.ui.DesktopRenderConfig
import dev.valid7996.narcicgeteway.desktop.ui.DesktopToastHost
import dev.valid7996.narcicgeteway.desktop.ui.SingleInstanceGuard
import dev.valid7996.narcicgeteway.domain.model.AppLanguage
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.domain.model.RunMode
import dev.valid7996.narcicgeteway.domain.model.ThemeMode
import dev.valid7996.narcicgeteway.ui.MainScaffold
import dev.valid7996.narcicgeteway.ui.platform.DesktopBackDispatcher
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.servers.LocalAetherActions
import dev.valid7996.narcicgeteway.ui.theme.NrgSecureTheme
import java.awt.Dimension
import java.awt.SystemTray
import java.io.File
import java.util.Locale
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    if (args.size >= 2 && args[0] == "--tun-helper") {
        exitProcess(TunController.runWindowsTunHelper(File(args[1])))
    }
    if (args.size >= 2 && args[0] == "--hosts-helper") {
        exitProcess(dev.valid7996.narcicgeteway.desktop.sys.WindowsNative.runWindowsHostsHelper(File(args[1])))
    }
    if ("--version" in args || "-v" in args) {
        println("Narcic Getway ${DesktopBuildConfig.VERSION_NAME}")
        return
    }
    if ("--help" in args || "-h" in args) {
        println("Narcic Getway ${DesktopBuildConfig.VERSION_NAME}")
        println("Usage: narcic-getway [--version] [link-or-file]")
        return
    }

    val container = DesktopContainer()
    CertImportDesktop.install()
    CertImportDesktop.ensureBuiltInCaIfElevatedAsync()
    DesktopRenderConfig.configureBeforeApplication(container.settingsRepository.settings.value.renderingMode)

    Runtime.getRuntime().addShutdownHook(
        Thread({
            runCatching { container.shutdown() }
        }, "narcic-shutdown-hook"),
    )

    var restoreWindowFn: (() -> Unit)? = null
    val instanceGuard = SingleInstanceGuard(
        onActivateWindow = { restoreWindowFn?.invoke() },
    )
    if (!instanceGuard.tryClaimOrForward(args)) {
        container.shutdown()
        return
    }

    application {
        var windowVisible by remember { mutableStateOf(true) }
        val windowState = rememberWindowState(
            size = DpSize(1180.dp, 780.dp),
            position = WindowPosition.Aligned(Alignment.Center),
        )
        restoreWindowFn = {
            windowVisible = true
            windowState.isMinimized = false
        }

        val settings by container.settingsRepository.settings.collectAsState()
        val vpnStatus by VpnManager.status.collectAsState()
        val trayState = rememberTrayState()

        val appIcon = remember {
            val stream = DesktopContainer::class.java.getResourceAsStream("/assets/narcicgeteway.png")
            if (stream != null) BitmapPainter(stream.use { loadImageBitmap(it) }) else null
        }

        if (SystemTray.isSupported() && appIcon != null) {
            val statusLabel = when (vpnStatus.state) {
                ConnectionState.Connected -> "Connected: ${vpnStatus.serverName ?: "Active"}"
                ConnectionState.Connecting -> "Connecting..."
                ConnectionState.Reconnecting -> "Reconnecting..."
                ConnectionState.Disconnecting -> "Disconnecting..."
                ConnectionState.Error -> "Error: ${vpnStatus.error ?: "Failed"}"
                ConnectionState.Idle -> "Disconnected"
            }
            val toggleText = if (vpnStatus.state.isActive) "Disconnect" else "Connect"

            Tray(
                icon = appIcon,
                state = trayState,
                tooltip = "Narcic Getway — $statusLabel",
                onAction = {
                    windowVisible = true
                    windowState.isMinimized = false
                },
            ) {
                Item(statusLabel, enabled = false, onClick = {})
                Separator()
                Item(toggleText, onClick = { container.connectionManager.toggleConnection() })
                Item(if (windowVisible) "Hide Window" else "Show Window", onClick = {
                    windowVisible = !windowVisible
                    if (windowVisible) windowState.isMinimized = false
                })
                Separator()
                Item("Mode: System Proxy", enabled = !vpnStatus.state.isActive) {
                    container.settingsRepository.update { it.copy(runMode = RunMode.SystemProxy) }
                }
                Item("Mode: TUN VPN", enabled = !vpnStatus.state.isActive) {
                    container.settingsRepository.update { it.copy(runMode = RunMode.Vpn) }
                }
                Separator()
                Item("Quit Narcic Getway", onClick = {
                    container.shutdown()
                    instanceGuard.close()
                    exitApplication()
                })
            }
        }

        if (windowVisible) {
            Window(
                onCloseRequest = {
                    if (SystemTray.isSupported() && vpnStatus.state.isActive) {
                        windowVisible = false
                        container.platform.toast("Minimized to system tray while connected")
                    } else {
                        container.shutdown()
                        instanceGuard.close()
                        exitApplication()
                    }
                },
                state = windowState,
                title = "Narcic Getway",
                icon = appIcon,
                onPreviewKeyEvent = { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                        DesktopBackDispatcher.dispatchBack()
                    } else {
                        false
                    }
                },
            ) {
                DisposableEffect(window) {
                    window.minimumSize = Dimension(840, 580)
                    onDispose {}
                }

                LaunchedEffect(Unit) {
                    DesktopRenderConfig.markUiFrameRendered()
                }

                val isDark = when (settings.themeMode) {
                    ThemeMode.Dark -> true
                    ThemeMode.Light -> false
                    ThemeMode.System -> isSystemInDarkTheme()
                }
                val langTag = settings.language.tag ?: Locale.getDefault().language.ifBlank { "en" }

                NrgSecureTheme(
                    darkTheme = isDark,
                    dynamicColor = false,
                    accentColor = settings.accentColor,
                    amoledBlack = settings.amoledBlack,
                    themeProfileId = settings.themeProfileId,
                    languageTag = langTag,
                    fontScale = settings.uiFontScale.scale,
                ) {
                    CompositionLocalProvider(
                        LocalPlatform provides container.platform,
                        LocalAetherActions provides container.aetherActions,
                        dev.valid7996.narcicgeteway.ui.servers.LocalNarcissusActions provides container.narcissusActions,
                        dev.valid7996.narcicgeteway.domain.windscribe.LocalWindscribeActions provides container.windscribeActions,
                        dev.valid7996.narcicgeteway.domain.geph.LocalGephActions provides container.gephActions,
                        dev.valid7996.narcicgeteway.domain.warp.LocalWarpActions provides container.warpActions,
                        dev.valid7996.narcicgeteway.ui.servers.LocalUrnetworkActions provides container.urnetworkActions,
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            MainScaffold(
                                settings = settings,
                                configRepository = container.configRepository,
                                onToggleConnection = { container.connectionManager.toggleConnection() },
                                onActiveServerChanged = { container.connectionManager.switchActiveServer() },
                                onUpdateSettings = { transform -> container.settingsRepository.update(transform) },
                                onLanguage = { lang: AppLanguage ->
                                    container.settingsRepository.update { it.copy(language = lang) }
                                    val locale = lang.tag?.let { Locale.forLanguageTag(it) } ?: Locale.getDefault()
                                    Locale.setDefault(locale)
                                },
                                aiBridge = container.aiBridge,
                                appVersion = DesktopBuildConfig.VERSION_NAME,
                            )
                            DesktopToastHost()
                        }
                    }
                }
            }
        }
    }
}
