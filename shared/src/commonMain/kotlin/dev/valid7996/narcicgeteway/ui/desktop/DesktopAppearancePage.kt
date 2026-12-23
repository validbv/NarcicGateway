package dev.valid7996.narcicgeteway.ui.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.model.AnimationMode
import dev.valid7996.narcicgeteway.domain.model.AppLanguage
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.ImportTargetMode
import dev.valid7996.narcicgeteway.domain.model.ThemeMode
import dev.valid7996.narcicgeteway.domain.model.TrafficCardStyle
import dev.valid7996.narcicgeteway.domain.model.UiFontScale
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.appearance_traffic_styles_title
import dev.valid7996.narcicgeteway.shared.resources.ic_check
import dev.valid7996.narcicgeteway.shared.resources.ic_dark_mode
import dev.valid7996.narcicgeteway.shared.resources.ic_light_mode
import dev.valid7996.narcicgeteway.shared.resources.personalize_font_larger
import dev.valid7996.narcicgeteway.shared.resources.personalize_font_largest
import dev.valid7996.narcicgeteway.shared.resources.personalize_font_normal
import dev.valid7996.narcicgeteway.shared.resources.personalize_font_size
import dev.valid7996.narcicgeteway.shared.resources.personalize_font_smaller
import dev.valid7996.narcicgeteway.shared.resources.personalize_font_smallest
import dev.valid7996.narcicgeteway.shared.resources.personalize_reset_all
import dev.valid7996.narcicgeteway.shared.resources.settings_anim_normal
import dev.valid7996.narcicgeteway.shared.resources.settings_anim_off
import dev.valid7996.narcicgeteway.shared.resources.settings_anim_medium
import dev.valid7996.narcicgeteway.shared.resources.settings_animation_mode
import dev.valid7996.narcicgeteway.shared.resources.settings_import_mode_ask
import dev.valid7996.narcicgeteway.shared.resources.settings_import_mode_manual
import dev.valid7996.narcicgeteway.shared.resources.settings_import_target_mode
import dev.valid7996.narcicgeteway.shared.resources.settings_language
import dev.valid7996.narcicgeteway.shared.resources.settings_language_system
import dev.valid7996.narcicgeteway.shared.resources.settings_theme_dark
import dev.valid7996.narcicgeteway.shared.resources.settings_theme_light
import dev.valid7996.narcicgeteway.shared.resources.settings_theme_system
import dev.valid7996.narcicgeteway.shared.resources.summary_pref_amoled
import dev.valid7996.narcicgeteway.shared.resources.summary_ui_settings
import dev.valid7996.narcicgeteway.shared.resources.title_pref_amoled
import dev.valid7996.narcicgeteway.shared.resources.title_pref_ui_mode_night
import dev.valid7996.narcicgeteway.shared.resources.title_ui_settings
import dev.valid7996.narcicgeteway.shared.resources.traffic_style_cards_title
import dev.valid7996.narcicgeteway.shared.resources.traffic_style_duo_title
import dev.valid7996.narcicgeteway.shared.resources.traffic_style_gauges_title
import dev.valid7996.narcicgeteway.ui.theme.localizedSubtitle
import dev.valid7996.narcicgeteway.ui.theme.localizedTitle
import dev.valid7996.narcicgeteway.shared.resources.traffic_style_graph_title
import dev.valid7996.narcicgeteway.shared.resources.traffic_style_minimal_title
import dev.valid7996.narcicgeteway.shared.resources.traffic_style_neon_pills_title
import dev.valid7996.narcicgeteway.shared.resources.traffic_style_rings_title
import dev.valid7996.narcicgeteway.shared.resources.traffic_style_wave_title
import dev.valid7996.narcicgeteway.ui.components.PageHeader
import dev.valid7996.narcicgeteway.ui.platform.appVerticalScroll
import dev.valid7996.narcicgeteway.ui.settings.SettingsActionRow
import dev.valid7996.narcicgeteway.ui.settings.SettingsDivider
import dev.valid7996.narcicgeteway.ui.settings.SettingsGroup
import dev.valid7996.narcicgeteway.ui.settings.SettingsListRow
import dev.valid7996.narcicgeteway.ui.settings.SettingsSwitchRow
import dev.valid7996.narcicgeteway.ui.theme.DesktopPresetInfos
import dev.valid7996.narcicgeteway.ui.theme.HarmonizedThemePalette
import dev.valid7996.narcicgeteway.ui.theme.applyDesktopPreset
import dev.valid7996.narcicgeteway.ui.theme.canonicalPresetId
import dev.valid7996.narcicgeteway.ui.theme.harmonizedPaletteFor
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * Clean Desktop Appearance & Theme Settings Page.
 * Lets users pick Day/Night/System polarity and 6 dual-polarity harmonized preset themes
 * where Night and Day palettes match automatically.
 */
@Composable
fun DesktopAppearancePage(
    s: AppSettings,
    contentPadding: PaddingValues,
    modifier: Modifier,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onLanguage: (AppLanguage) -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val activePalette = harmonizedPaletteFor(
        profileId = s.themeProfileId,
        dark = isDark,
        amoled = s.amoledBlack,
    )
    val selectedPreset = canonicalPresetId(s.themeProfileId)
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(activePalette.bgTop, activePalette.bgBottom)))
            .appVerticalScroll(scrollState)
            .padding(contentPadding)
            .padding(horizontal = 24.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        PageHeader(
            title = stringResource(Res.string.title_ui_settings),
            subtitle = stringResource(Res.string.summary_ui_settings),
            accentLine = false,
        )

        // 1. Night / Day / System Polarity Cards
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = activePalette.dashBg,
            border = BorderStroke(1.dp, activePalette.subtleBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(Res.string.title_pref_ui_mode_night),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = activePalette.ink,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val modes = listOf(
                        Triple(ThemeMode.Dark, stringResource(Res.string.settings_theme_dark), Res.drawable.ic_dark_mode),
                        Triple(ThemeMode.Light, stringResource(Res.string.settings_theme_light), Res.drawable.ic_light_mode),
                        Triple(ThemeMode.System, stringResource(Res.string.settings_theme_system), Res.drawable.ic_dark_mode),
                    )
                    modes.forEach { (mode, label, iconRes) ->
                        val active = s.themeMode == mode
                        Surface(
                            onClick = { onUpdate { it.copy(themeMode = mode) } },
                            shape = RoundedCornerShape(14.dp),
                            color = if (active) activePalette.accent.copy(alpha = if (isDark) 0.18f else 0.11f) else activePalette.cardBg,
                            border = BorderStroke(if (active) 1.5.dp else 1.dp, if (active) activePalette.accent else activePalette.subtleBorder),
                            modifier = Modifier.weight(1f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    painter = painterResource(iconRes),
                                    contentDescription = null,
                                    tint = if (active) activePalette.accent else activePalette.subInk,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = activePalette.ink,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Harmonized Built-In Presets (Paired Night & Day swatch preview)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = tr(
                            "Harmonized Presets (Night & Day)",
                            "قالب‌های آماده هماهنگ (شب و روز)",
                            "السمات المنسّقة (الليل والنهار)",
                            "Temas predefinidos (Día y Noche)",
                            "Готовые темы (День и Ночь)",
                            "协调主题预设 (深色与浅色)",
                        ),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = activePalette.ink,
                    )
                    Text(
                        text = tr(
                            "Each preset automatically tunes matched colors for both dark and light mode",
                            "هر قالب به‌طور خودکار رنگ‌های هماهنگ حالت شب و روز را تنظیم می‌کند",
                            "يضبط كل قالب ألوانًا متناسقة تلقائيًا للوضعين الداكن والفاتح",
                            "Cada tema ajusta colores armonizados para modo oscuro y claro",
                            "Каждая тема подбирает цвета для тёмного и светлого режимов",
                            "每个预设都会自动搭配深色和浅色模式配色",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = activePalette.subInk,
                    )
                }
            }

            DesktopPresetInfos.chunked(3).forEach { rowPresets ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    rowPresets.forEach { info ->
                        val active = selectedPreset == info.id
                        val currentPalette = harmonizedPaletteFor(info.id, dark = isDark, amoled = s.amoledBlack)
                        val altPalette = harmonizedPaletteFor(info.id, dark = !isDark, amoled = false)
                        PresetPreviewCard(
                            current = currentPalette,
                            alternate = altPalette,
                            selected = active,
                            activeOutline = activePalette.accent,
                            onClick = { onUpdate { it.applyDesktopPreset(info.id) } },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(3 - rowPresets.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        // 3. Desktop Traffic Style Chooser
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = activePalette.dashBg,
            border = BorderStroke(1.dp, activePalette.subtleBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(Res.string.appearance_traffic_styles_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = activePalette.ink,
                )
                val styles = listOf(
                    TrafficCardStyle.Graph to stringResource(Res.string.traffic_style_graph_title),
                    TrafficCardStyle.Cards to stringResource(Res.string.traffic_style_cards_title),
                    TrafficCardStyle.CyberGauges to stringResource(Res.string.traffic_style_gauges_title),
                    TrafficCardStyle.Rings to stringResource(Res.string.traffic_style_rings_title),
                    TrafficCardStyle.Duo to stringResource(Res.string.traffic_style_duo_title),
                    TrafficCardStyle.WaveEqualizer to stringResource(Res.string.traffic_style_wave_title),
                    TrafficCardStyle.NeonPills to stringResource(Res.string.traffic_style_neon_pills_title),
                    TrafficCardStyle.Minimal to stringResource(Res.string.traffic_style_minimal_title),
                )
                styles.chunked(4).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        row.forEach { (style, label) ->
                            val isSel = s.trafficCardStyle == style
                            Surface(
                                onClick = { onUpdate { it.copy(trafficCardStyle = style) } },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSel) activePalette.accent.copy(alpha = if (isDark) 0.18f else 0.11f) else activePalette.cardBg,
                                border = BorderStroke(1.dp, if (isSel) activePalette.accent else activePalette.subtleBorder),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    color = activePalette.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                )
                            }
                        }
                        repeat(4 - row.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // 4. AMOLED + Language + Scale + Animation + Reset
        SettingsGroup {
            SettingsSwitchRow(
                title = stringResource(Res.string.title_pref_amoled),
                summary = stringResource(Res.string.summary_pref_amoled),
                checked = s.amoledBlack,
                onCheckedChange = { v -> onUpdate { it.copy(amoledBlack = v) } },
            )
            SettingsDivider(hasIcon = false)
            SettingsListRow(
                title = stringResource(Res.string.settings_language),
                options = listOf(
                    AppLanguage.System to stringResource(Res.string.settings_language_system),
                    AppLanguage.Persian to "فارسی",
                    AppLanguage.English to "English",
                    AppLanguage.Arabic to "العربية",
                    AppLanguage.Chinese to "中文",
                    AppLanguage.Russian to "Русский",
                    AppLanguage.Spanish to "Español",
                ),
                selected = s.language,
                onSelected = onLanguage,
            )
            SettingsDivider(hasIcon = false)
            SettingsListRow(
                title = stringResource(Res.string.personalize_font_size),
                options = listOf(
                    UiFontScale.Smallest to stringResource(Res.string.personalize_font_smallest),
                    UiFontScale.Smaller to stringResource(Res.string.personalize_font_smaller),
                    UiFontScale.Normal to stringResource(Res.string.personalize_font_normal),
                    UiFontScale.Larger to stringResource(Res.string.personalize_font_larger),
                    UiFontScale.Largest to stringResource(Res.string.personalize_font_largest),
                ),
                selected = s.uiFontScale,
                onSelected = { v -> onUpdate { it.copy(uiFontScale = v) } },
            )
            SettingsDivider(hasIcon = false)
            SettingsListRow(
                title = stringResource(Res.string.settings_animation_mode),
                options = listOf(
                    AnimationMode.Normal to stringResource(Res.string.settings_anim_normal),
                    AnimationMode.Medium to stringResource(Res.string.settings_anim_medium),
                    AnimationMode.Off to stringResource(Res.string.settings_anim_off),
                ),
                selected = s.animationMode,
                onSelected = { v ->
                    onUpdate {
                        it.copy(
                            animationMode = v,
                            animationModeExplicit = true,
                            reduceMotion = (v == AnimationMode.Off),
                        )
                    }
                },
            )
            SettingsDivider(hasIcon = false)
            SettingsListRow(
                title = stringResource(Res.string.settings_import_target_mode),
                options = listOf(
                    ImportTargetMode.Ask to stringResource(Res.string.settings_import_mode_ask),
                    ImportTargetMode.Manual to stringResource(Res.string.settings_import_mode_manual),
                ),
                selected = s.importTargetMode,
                onSelected = { v -> onUpdate { it.copy(importTargetMode = v) } },
            )
            SettingsDivider(hasIcon = false)
            SettingsActionRow(
                title = stringResource(Res.string.personalize_reset_all),
                summary = tr(
                    "Restore default Narcic preset without deleting servers",
                    "بازگردانی قالب پیش‌فرض نرسیس بدون حذف سرورها",
                    "استعادة السمة الافتراضية دون حذف الخوادم",
                    "Restaurar el tema predeterminado sin borrar servidores",
                    "Сбросить тему по умолчанию без удаления серверов",
                    "恢复默认主题（不删除服务器）",
                ),
                onClick = { onUpdate { it.applyDesktopPreset("obsidian_silver").copy(amoledBlack = false) } },
            )
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun PresetPreviewCard(
    current: HarmonizedThemePalette,
    alternate: HarmonizedThemePalette,
    selected: Boolean,
    activeOutline: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(current.cardBg)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) activeOutline else current.subtleBorder,
                shape = RoundedCornerShape(18.dp),
            )
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Dual-polarity swatches (active mode + paired counterpart)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(current.accent),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_check),
                            contentDescription = null,
                            tint = if (current.accent.luminance() > 0.6f) Color.Black else Color.White,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(17.dp)
                        .clip(CircleShape)
                        .background(current.download),
                )
                Box(
                    modifier = Modifier
                        .size(17.dp)
                        .clip(CircleShape)
                        .background(alternate.bgTop)
                        .border(1.dp, alternate.accent, CircleShape),
                )
            }

            if (selected) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(activeOutline.copy(alpha = 0.16f))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = tr("Active", "فعال", "نشط", "Activo", "Активна", "已启用"),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
                        color = activeOutline,
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = current.localizedTitle(),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = current.ink,
                maxLines = 1,
            )
            Text(
                text = current.localizedSubtitle(),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = current.subInk,
                maxLines = 2,
                lineHeight = 14.sp,
            )
        }
    }
}
