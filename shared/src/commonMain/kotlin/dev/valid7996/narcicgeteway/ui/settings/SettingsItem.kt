@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.valid7996.narcicgeteway.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.action_cancel
import dev.valid7996.narcicgeteway.shared.resources.action_save
import dev.valid7996.narcicgeteway.shared.resources.ic_chevron_right
import dev.valid7996.narcicgeteway.shared.resources.ic_visibility
import dev.valid7996.narcicgeteway.shared.resources.ic_visibility_off
import dev.valid7996.narcicgeteway.shared.resources.option_none
import dev.valid7996.narcicgeteway.ui.components.PageHeader
import dev.valid7996.narcicgeteway.ui.components.NrgInsetDivider
import dev.valid7996.narcicgeteway.ui.components.NrgSwitch
import dev.valid7996.narcicgeteway.ui.components.nrgPressScale
import dev.valid7996.narcicgeteway.ui.platform.draggableHorizontalScroll
import dev.valid7996.narcicgeteway.ui.theme.AccentPresets
import dev.valid7996.narcicgeteway.ui.theme.NrgCardShape
import dev.valid7996.narcicgeteway.ui.theme.NrgDialogShape
import dev.valid7996.narcicgeteway.ui.theme.NrgTileShape
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val DisabledAlpha = 0.38f
private val SettingsIconTileSize = 34.dp

/**
 * Settings rows & groups (4.4.0). Every color comes from [NaturalPalette] so the whole settings
 * tree — the 12 pages inside SettingsScreen.kt plus Routing, PerApp, Assets, LiveMonitor,
 * TelegramProxy, IpScanner, WhiteDns, Backup, Patt and friends — shares one look with Home and
 * Engines. Public signatures are unchanged.
 */
@Composable
private fun SettingsRow(
    title: String,
    description: String?,
    enabled: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val palette = rememberNaturalPalette()
    val interaction = remember { MutableInteractionSource() }
    val titleColor = if (enabled) palette.textPrimary else palette.textPrimary.copy(alpha = DisabledAlpha)
    val descColor = if (enabled) palette.textSecondary else palette.textSecondary.copy(alpha = DisabledAlpha)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .nrgPressScale(interaction, enabled = onClick != null && enabled)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        enabled = enabled,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!description.isNullOrEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = descColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

/** Colored rounded-square glyph shared by all settings rows. */
@Composable
private fun SettingsLeadingTile(
    icon: DrawableResource,
    tint: Color?,
) {
    val palette = rememberNaturalPalette()
    val color = tint ?: palette.accent
    Box(
        Modifier
            .size(SettingsIconTileSize)
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = if (palette.isDark) 0.20f else 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun SettingsTrailingChevron() {
    val palette = rememberNaturalPalette()
    val direction = LocalLayoutDirection.current
    Icon(
        painter = painterResource(Res.drawable.ic_chevron_right),
        contentDescription = null,
        tint = palette.textTertiary,
        modifier = Modifier
            .size(18.dp)
            .graphicsLayer {
                if (direction == LayoutDirection.Rtl) {
                    rotationY = 180f
                }
            },
    )
}

@Composable
private fun SettingsTextButton(label: String, onClick: () -> Unit) {
    val palette = rememberNaturalPalette()
    TextButton(onClick = onClick) {
        Text(
            label,
            color = palette.accent,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun SettingsDialogFrame(
    onDismiss: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
) {
    val palette = rememberNaturalPalette()
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = NrgDialogShape,
        containerColor = palette.cardElevated,
        title = title,
        text = text,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
    )
}

@Composable
fun SettingsActionRow(
    title: String,
    summary: String? = null,
    enabled: Boolean = true,
    leadingIcon: DrawableResource? = null,
    iconTint: Color? = null,
    onClick: () -> Unit,
) {
    SettingsRow(
        title = title,
        description = summary,
        enabled = enabled,
        onClick = onClick,
        leading = leadingIcon?.let { { SettingsLeadingTile(it, iconTint) } },
    )
}

@Composable
fun SettingsSwitchRow(
    title: String,
    summary: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    leadingIcon: DrawableResource? = null,
    iconTint: Color? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = rememberNaturalPalette()
    SettingsRow(
        title = title,
        description = summary,
        enabled = enabled,
        onClick = if (enabled) {
            { onCheckedChange(!checked) }
        } else null,
        leading = leadingIcon?.let { { SettingsLeadingTile(it, iconTint) } },
        trailing = {
            NrgSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                palette = palette,
            )
        },
    )
}

@Composable
fun SettingsEditRow(
    title: String,
    value: String,
    enabled: Boolean = true,
    isPassword: Boolean = false,
    numeric: Boolean = false,
    placeholder: String? = null,
    leadingIcon: DrawableResource? = null,
    iconTint: Color? = null,
    onValueChanged: (String) -> Unit,
) {
    val palette = rememberNaturalPalette()
    var showDialog by remember { mutableStateOf(false) }
    val description = when {
        isPassword && value.isNotEmpty() -> "••••••"
        value.isNotEmpty() -> value
        else -> placeholder
    }

    SettingsRow(
        title = title,
        description = description,
        enabled = enabled,
        onClick = if (enabled) {
            { showDialog = true }
        } else null,
        leading = leadingIcon?.let { { SettingsLeadingTile(it, iconTint) } },
    )

    if (showDialog) {
        var text by remember { mutableStateOf(value) }
        var reveal by remember { mutableStateOf(false) }
        SettingsDialogFrame(
            onDismiss = { showDialog = false },
            title = {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                )
            },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    shape = NrgTileShape,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text,
                    ),
                    visualTransformation = if (isPassword && !reveal) {
                        PasswordVisualTransformation()
                    } else {
                        VisualTransformation.None
                    },
                    trailingIcon = if (isPassword) {
                        {
                            Icon(
                                painterResource(
                                    if (reveal) Res.drawable.ic_visibility_off
                                    else Res.drawable.ic_visibility
                                ),
                                contentDescription = null,
                                modifier = Modifier
                                    .size(22.dp)
                                    .clickable { reveal = !reveal },
                            )
                        }
                    } else null,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = palette.chipBg,
                        unfocusedContainerColor = palette.chipBg,
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.hairline,
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary,
                        cursorColor = palette.accent,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                SettingsTextButton(stringResource(Res.string.action_save)) {
                    showDialog = false
                    onValueChanged(text.trim())
                }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text(
                        stringResource(Res.string.action_cancel),
                        color = palette.textSecondary,
                    )
                }
            },
        )
    }
}

@Composable
fun <T> SettingsListRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean = true,
    leadingIcon: DrawableResource? = null,
    iconTint: Color? = null,
    onSelected: (T) -> Unit,
) {
    val palette = rememberNaturalPalette()
    var showDialog by remember { mutableStateOf(false) }
    val selectedLabel = options.firstOrNull { it.first == selected }?.second
        ?: options.firstOrNull()?.second.orEmpty()

    SettingsRow(
        title = title,
        description = selectedLabel,
        enabled = enabled,
        onClick = if (enabled) {
            { showDialog = true }
        } else null,
        leading = leadingIcon?.let { { SettingsLeadingTile(it, iconTint) } },
        trailing = { SettingsTrailingChevron() },
    )

    if (showDialog) {
        SettingsDialogFrame(
            onDismiss = { showDialog = false },
            title = {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                )
            },
            text = {
                Column(
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    options.forEach { (value, label) ->
                        val isSelected = value == selected
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) palette.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
                                .selectable(
                                    selected = isSelected,
                                    onClick = {
                                        showDialog = false
                                        onSelected(value)
                                    },
                                )
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    showDialog = false
                                    onSelected(value)
                                },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = palette.accent,
                                    unselectedColor = palette.textTertiary,
                                ),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                label.ifBlank { stringResource(Res.string.option_none) },
                                style = MaterialTheme.typography.bodyLarge,
                                color = palette.textPrimary,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                SettingsTextButton(stringResource(Res.string.action_cancel)) { showDialog = false }
            },
        )
    }
}

@Composable
fun SettingsInfoRow(title: String, body: String) {
    val palette = rememberNaturalPalette()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
            lineHeight = MaterialTheme.typography.bodySmall.lineHeight * 1.25f,
        )
    }
}

@Composable
fun SettingsMenuRow(
    title: String,
    subtitle: String? = null,
    leadingIcon: DrawableResource? = null,
    iconTint: Color? = null,
    iconTile: Boolean = true,
    trailingText: String? = null,
    onClick: () -> Unit,
) {
    val palette = rememberNaturalPalette()
    SettingsRow(
        title = title,
        description = subtitle,
        enabled = true,
        onClick = onClick,
        leading = leadingIcon?.let {
            {
                if (iconTile) {
                    SettingsLeadingTile(it, iconTint)
                } else {
                    Icon(
                        painterResource(it),
                        contentDescription = null,
                        tint = iconTint ?: palette.accent,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!trailingText.isNullOrEmpty()) {
                    Text(
                        trailingText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 140.dp).padding(end = 4.dp),
                    )
                }
                SettingsTrailingChevron()
            }
        },
    )
}

@Composable
fun SettingsDivider(
    modifier: Modifier = Modifier,
    hasIcon: Boolean = true,
) {
    NrgInsetDivider(
        modifier = modifier,
        insetStart = if (hasIcon) 64.dp else 16.dp,
        insetEnd = 16.dp,
    )
}

@Composable
fun SettingsGroup(
    title: String? = null,
    modifier: Modifier = Modifier,
    sectionTitle: Boolean = false,
    content: @Composable ColumnScopeAlias.() -> Unit,
) {
    val palette = rememberNaturalPalette()
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = palette.textSecondary,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp),
            )
        }
        Surface(
            shape = NrgCardShape,
            color = palette.cardSurface,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (palette.isDark) Modifier else Modifier.border(1.dp, palette.hairline, NrgCardShape)),
        ) {
            Column(
                Modifier.fillMaxWidth(),
                content = content,
            )
        }
    }
}

typealias ColumnScopeAlias = androidx.compose.foundation.layout.ColumnScope

@Composable
fun SettingsPageScaffold(
    title: String,
    subtitle: String? = null,
    contentPadding: androidx.compose.foundation.layout.PaddingValues,
    modifier: Modifier = Modifier,
    titleIcon: DrawableResource? = null,
    accentLine: Boolean = false,
    content: @Composable ColumnScopeAlias.() -> Unit,
) {
    val palette = rememberNaturalPalette()
    val layoutDir = LocalLayoutDirection.current
    val topInset = contentPadding.calculateTopPadding()
    val topBarMod = if (topInset > 0.dp) Modifier.padding(top = topInset) else Modifier.statusBarsPadding()

    Box(
        modifier
            .fillMaxSize()
            .background(palette.bgCanvas),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .then(topBarMod)
                .verticalScroll(rememberScrollState())
                .padding(
                    start = contentPadding.calculateStartPadding(layoutDir),
                    end = contentPadding.calculateEndPadding(layoutDir),
                    bottom = contentPadding.calculateBottomPadding(),
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Spacer(Modifier.height(6.dp))
            PageHeader(
                title = title,
                subtitle = subtitle,
                titleIcon = titleIcon,
                accentLine = accentLine,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
            )
            Spacer(Modifier.height(4.dp))
            content()
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
fun AccentColorRow(label: String, selected: Int, onSelect: (Int) -> Unit) {
    val palette = rememberNaturalPalette()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().draggableHorizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AccentPresets.forEachIndexed { i, preset ->
                val isSelected = selected == i
                Box(
                    Modifier
                        .size(if (isSelected) 40.dp else 36.dp)
                        .clip(CircleShape)
                        .background(preset.light)
                        .border(
                            width = if (isSelected) 3.dp else 1.dp,
                            color = if (isSelected) palette.textPrimary else palette.hairline,
                            shape = CircleShape,
                        )
                        .clickable { onSelect(i) },
                )
            }
        }
    }
}
