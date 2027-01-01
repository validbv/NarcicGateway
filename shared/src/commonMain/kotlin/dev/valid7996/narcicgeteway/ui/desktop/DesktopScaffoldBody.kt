package dev.valid7996.narcicgeteway.ui.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.core.AutoSelect
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.data.net.MtuServerHint
import dev.valid7996.narcicgeteway.domain.ai.AiAppBridge
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.model.AppLanguage
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.ThemeMode
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.auto_title_for
import dev.valid7996.narcicgeteway.ui.connection.ConnectionViewModel
import dev.valid7996.narcicgeteway.ui.navigation.NavConfig
import dev.valid7996.narcicgeteway.ui.navigation.TopDestination
import dev.valid7996.narcicgeteway.ui.servers.ServersScreen
import dev.valid7996.narcicgeteway.ui.servers.autoSelectGroupLabel
import dev.valid7996.narcicgeteway.ui.servers.autoSelectLiveLine
import dev.valid7996.narcicgeteway.ui.settings.AiSection
import dev.valid7996.narcicgeteway.ui.settings.LogSheet
import dev.valid7996.narcicgeteway.ui.settings.SettingsScreen
import dev.valid7996.narcicgeteway.ui.theme.Personalization
import dev.valid7996.narcicgeteway.ui.theme.harmonizedPaletteFor
import dev.valid7996.narcicgeteway.ui.theme.withDesktopThemeProfile
import org.jetbrains.compose.resources.stringResource

/**
 * Top-level Two-Pane Workstation Shell rendered exclusively on Desktop platforms (`isComputer`).
 * Hosts the synchronized Desktop Material3 ColorScheme, [DesktopSidebarRail], and active destination pane.
 */
@Composable
fun DesktopScaffoldBody(
    current: TopDestination,
    onSelectDestination: (TopDestination) -> Unit,
    settings: AppSettings,
    themeDark: Boolean,
    personalization: Personalization,
    reduceMotion: Boolean,
    configRepository: ConfigRepository,
    connectionVm: ConnectionViewModel,
    profiles: List<VpnProfile>,
    activeProfile: VpnProfile?,
    autoSession: AutoSelect.Session?,
    activeCountryCode: String?,
    mtuHint: MtuServerHint?,
    aiBridge: AiAppBridge?,
    appVersion: String,
    onToggleConnection: () -> Unit,
    onActiveServerChanged: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onLanguage: (AppLanguage) -> Unit,
    onSecretUnlocked: () -> Unit,
    languageEnglishName: (AppLanguage) -> String,
    languageNativeName: (AppLanguage) -> String,
) {
    val platform = dev.valid7996.narcicgeteway.ui.platform.LocalPlatform.current
    val ui by connectionVm.ui.collectAsStateWithLifecycle()
    var showLogs by rememberSaveable { mutableStateOf(false) }

    val palette = harmonizedPaletteFor(
        profileId = settings.themeProfileId,
        dark = themeDark,
        amoled = settings.amoledBlack,
    )
    val desktopScheme = MaterialTheme.colorScheme.withDesktopThemeProfile(
        profileId = settings.themeProfileId,
        dark = themeDark,
        amoled = settings.amoledBlack,
    )

    val activeConfigName = activeProfile?.let { p ->
        if (p.isAutoSelect) {
            stringResource(Res.string.auto_title_for, autoSelectGroupLabel(p))
        } else {
            dev.valid7996.narcicgeteway.ui.format.localizedProfileName(p)
        }
    }

    val activeConfigDetail = activeProfile?.takeIf { it.isAutoSelect }?.let { p ->
        autoSession?.takeIf { it.profileId == p.id }?.let { session ->
            autoSelectLiveLine(session) { id -> profiles.firstOrNull { it.id == id }?.name }
        }
    } ?: activeProfile?.let { p ->
        val proto = when (p.protocol.uppercase()) {
            "HYSTERIA" -> "Hysteria 2"
            "SHADOWSOCKS" -> "Shadowsocks"
            "WIREGUARD" -> "WireGuard"
            "AMNEZIAWG" -> "AmneziaWG"
            else -> p.protocol.uppercase().takeIf { it.isNotBlank() } ?: "VLESS"
        }
        val trans = p.transportLabel.uppercase().takeIf {
            it.isNotBlank() && it != "NONE" && it != "TCP" && it != "DEFAULT"
        }
        val portStr = if (p.port > 0) ":${p.port}" else ""
        if (trans != null) "$proto · $trans$portStr" else "$proto$portStr"
    }

    MaterialTheme(colorScheme = desktopScheme) {
        if (showLogs) {
            LogSheet(onDismiss = { showLogs = false })
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.bgTop),
        ) {
            DesktopSidebarRail(
                current = current,
                onSelect = onSelectDestination,
                connectionState = ui.state,
                settings = settings,
                serverCount = profiles.count { !ConfigRepository.isEngineProfile(it) },
                appVersion = appVersion,
                palette = palette,
                isDark = themeDark,
                onToggleDayNight = {
                    onUpdateSettings {
                        it.copy(themeMode = if (themeDark) ThemeMode.Light else ThemeMode.Dark)
                    }
                },
                onOpenLogs = { showLogs = true },
                onSecretUnlocked = onSecretUnlocked,
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(palette.bgTop),
            ) {
                AnimatedContent(
                    targetState = current,
                    transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) },
                    label = "desktop-destination",
                    modifier = Modifier.fillMaxSize(),
                ) { dest ->
                    when (dest) {
                        TopDestination.Home -> DesktopHomeScreen(
                            connectionVm = connectionVm,
                            activeProfile = activeProfile,
                            activeConfigName = activeConfigName,
                            activeConfigDetail = activeConfigDetail,
                            activeLocked = activeProfile?.isLocked == true,
                            activeCountryCode = activeCountryCode,
                            exitGeneration = autoSession?.takeIf { it.profileId == activeProfile?.id }?.exitGeneration ?: 0,
                            reduceMotion = reduceMotion,
                            settings = settings,
                            repository = configRepository,
                            palette = palette,
                            isDark = themeDark,
                            onToggleConnection = onToggleConnection,
                            onBrowseConfigs = {
                                if (activeProfile != null && ConfigRepository.isEngineProfile(activeProfile)) {
                                    onSelectDestination(TopDestination.Engines)
                                } else if (NavConfig.SHOW_SERVERS_TAB) {
                                    onSelectDestination(TopDestination.Servers)
                                }
                            },
                            onUpdateSettings = onUpdateSettings,
                        )

                        TopDestination.Servers -> ServersScreen(
                            repository = configRepository,
                            contentPadding = PaddingValues(0.dp),
                            twoColumns = settings.doubleColumnDisplay,
                            showAllGroup = settings.groupAllDisplay,
                            confirmRemove = settings.confirmRemove,
                            realPingConcurrency = settings.realPingConcurrency,
                            delayTestUrl = settings.delayTestUrl,
                            autoTestAfterUpdate = settings.autoTestAfterUpdate,
                            autoRemoveInvalidAfterTest = settings.autoRemoveInvalidAfterTest,
                            autoSortAfterTest = settings.autoSortAfterTest,
                            personalization = personalization,
                            settings = settings,
                            onUpdateSettings = onUpdateSettings,
                            onServerActivated = {
                                if (settings.homeAfterSelect) onSelectDestination(TopDestination.Home)
                                onActiveServerChanged()
                            },
                        )

                        TopDestination.Engines -> dev.valid7996.narcicgeteway.ui.engines.EnginesScreen(
                            repository = configRepository,
                            contentPadding = PaddingValues(0.dp),
                            personalization = personalization,
                            enginesLayout = settings.enginesLayout,
                            onEnginesLayoutChange = { layout ->
                                onUpdateSettings { it.copy(enginesLayout = layout) }
                            },
                            onServerActivated = {
                                if (settings.homeAfterSelect) onSelectDestination(TopDestination.Home)
                                onActiveServerChanged()
                            },
                        )

                        TopDestination.Settings -> SettingsScreen(
                            settings = settings,
                            contentPadding = PaddingValues(0.dp),
                            onUpdate = onUpdateSettings,
                            onLanguage = onLanguage,
                            configRepository = configRepository,
                            serverTargets = profiles
                                .filter { it.source is ProfileSource.Link }
                                .map { it.id to it.name },
                            mtuHint = mtuHint,
                            ai = aiBridge?.let { bridge ->
                                AiSection(
                                    settings = settings.ai,
                                    onUpdate = { next -> onUpdateSettings { it.copy(ai = next) } },
                                    bridge = bridge,
                                    onOpenUrl = { url -> platform.openUri(url) },
                                    languageName = languageEnglishName(settings.language),
                                    languageNative = languageNativeName(settings.language),
                                    platform = "Desktop",
                                    appVersion = appVersion,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}
