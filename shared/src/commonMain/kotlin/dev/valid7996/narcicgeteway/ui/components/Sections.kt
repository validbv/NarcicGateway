package dev.valid7996.narcicgeteway.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.ic_arrow_back
import dev.valid7996.narcicgeteway.shared.resources.ic_chevron_right
import dev.valid7996.narcicgeteway.shared.resources.ic_close
import dev.valid7996.narcicgeteway.shared.resources.ic_search
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.NrgCardShape
import dev.valid7996.narcicgeteway.ui.theme.NrgTileShape
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

val LocalPageBack: ProvidableCompositionLocal<(() -> Unit)?> = compositionLocalOf { null }

@Composable
fun ProvidePageBack(onBack: (() -> Unit)?, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPageBack provides onBack, content = content)
}

// ──────────────────────────────────────────────────────────────────────────────────────
//  4.4.0 shared primitives — the building blocks every redesigned screen composes from.
// ──────────────────────────────────────────────────────────────────────────────────────

/** Press-scale on the GPU layer; pair with a `clickable` that shares the same interaction source. */
@Composable
fun Modifier.nrgPressScale(
    interaction: MutableInteractionSource,
    pressedScale: Float = 0.97f,
    enabled: Boolean = true,
): Modifier {
    val motion = LocalMotionPolicy.current
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !motion.isOff) pressedScale.coerceIn(0.90f, 0.995f) else 1f,
        animationSpec = motion.easeSpec(normalMs = motion.pressDurationMs, mediumMs = 95),
        label = "nrg-press-scale",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** True when the active color scheme is dark — used by the few components that need a raw flag. */
@Composable
fun isDarkScheme(): Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f

/**
 * Grouped card container. Light: white surface + 1dp hairline. Dark: card surface, no border.
 * Pass [highlight] for an accent-tinted selected card.
 */
@Composable
fun NrgCard(
    modifier: Modifier = Modifier,
    palette: NaturalPalette = rememberNaturalPalette(),
    highlight: Boolean = false,
    highlightColor: Color? = null,
    shape: Shape = NrgCardShape,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val motion = LocalMotionPolicy.current
    val tint = highlightColor ?: palette.accent
    val bg by animateColorAsState(
        targetValue = if (highlight) androidx.compose.ui.graphics.lerp(palette.cardSurface, tint, if (palette.isDark) 0.14f else 0.08f) else palette.cardSurface,
        animationSpec = motion.easeSpec(),
        label = "nrg-card-bg",
    )
    val border by animateColorAsState(
        targetValue = if (highlight) tint.copy(alpha = if (palette.isDark) 0.55f else 0.45f) else if (palette.isDark) Color.Transparent else palette.hairline,
        animationSpec = motion.easeSpec(),
        label = "nrg-card-border",
    )
    val interaction = remember { MutableInteractionSource() }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .nrgPressScale(interaction, enabled = onClick != null)
            .then(if (border.alpha > 0.01f) Modifier.border(1.dp, border, shape) else Modifier)
            .clip(shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            ),
        shape = shape,
        color = bg,
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

/** Rounded-square icon tile: soft tinted background with a colored glyph. [filled] = solid tint + onAccent glyph. */
@Composable
fun NrgIconTile(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    filled: Boolean = false,
    palette: NaturalPalette = rememberNaturalPalette(),
) {
    val motion = LocalMotionPolicy.current
    val bg by animateColorAsState(
        targetValue = if (filled) tint else tint.copy(alpha = if (palette.isDark) 0.18f else 0.14f),
        animationSpec = motion.easeSpec(),
        label = "nrg-tile-bg",
    )
    val fg by animateColorAsState(
        targetValue = if (filled) (if (tint.luminance() > 0.45f) Color(0xFF0E2A20) else Color.White) else tint,
        animationSpec = motion.easeSpec(),
        label = "nrg-tile-fg",
    )
    Box(
        modifier = modifier
            .size(size)
            .clip(NrgTileShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(size * 0.52f))
    }
}

/** Drawable-resource variant of [NrgIconTile] for the settings tree. */
@Composable
fun NrgIconTileRes(
    icon: DrawableResource,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    filled: Boolean = false,
    palette: NaturalPalette = rememberNaturalPalette(),
) {
    val motion = LocalMotionPolicy.current
    val bg by animateColorAsState(
        targetValue = if (filled) tint else tint.copy(alpha = if (palette.isDark) 0.18f else 0.14f),
        animationSpec = motion.easeSpec(),
        label = "nrg-tile-res-bg",
    )
    val fg by animateColorAsState(
        targetValue = if (filled) (if (tint.luminance() > 0.45f) Color(0xFF0E2A20) else Color.White) else tint,
        animationSpec = motion.easeSpec(),
        label = "nrg-tile-res-fg",
    )
    Box(
        modifier = modifier
            .size(size)
            .clip(NrgTileShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painter = painterResource(icon), contentDescription = null, tint = fg, modifier = Modifier.size(size * 0.52f))
    }
}

/** Pill chip. Selected = filled [selectedBg]; unselected = neutral [palette.chipBg] with hairline. */
@Composable
fun NrgChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    palette: NaturalPalette = rememberNaturalPalette(),
    leading: (@Composable RowScope.() -> Unit)? = null,
    selectedBg: Color? = null,
    contentColor: Color? = null,
) {
    val motion = LocalMotionPolicy.current
    val fill = selectedBg ?: palette.chipBgSelected
    val bg by animateColorAsState(
        targetValue = if (selected) fill else palette.chipBg,
        animationSpec = motion.easeSpec(160, 120),
        label = "nrg-chip-bg",
    )
    val fg by animateColorAsState(
        targetValue = contentColor ?: if (selected) palette.onChipSelected else palette.textSecondary,
        animationSpec = motion.easeSpec(160, 120),
        label = "nrg-chip-fg",
    )
    val interaction = remember { MutableInteractionSource() }
    Surface(
        shape = CircleShape,
        color = bg,
        modifier = modifier
            .nrgPressScale(interaction, pressedScale = 0.94f)
            .clip(CircleShape)
            .then(if (!selected) Modifier.border(1.dp, palette.hairline, CircleShape) else Modifier)
            .clickable(interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            leading?.invoke(this)
            Text(
                text = label,
                fontSize = 12.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Small counter / status badge. */
@Composable
fun NrgBadge(
    text: String,
    modifier: Modifier = Modifier,
    color: Color,
    soft: Color? = null,
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(soft ?: color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(text = text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
    }
}

/** Filled search field used by Engines, Servers and Settings. */
@Composable
fun NrgSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    palette: NaturalPalette = rememberNaturalPalette(),
    accent: Color = palette.accent,
) {
    Surface(
        shape = NrgTileShape,
        color = palette.chipBg,
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_search),
                contentDescription = null,
                tint = palette.textSecondary,
                modifier = Modifier.size(17.dp),
            )
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        color = palette.textTertiary,
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.5.sp),
                    cursorBrush = SolidColor(accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                Icon(
                    painter = painterResource(Res.drawable.ic_close),
                    contentDescription = null,
                    tint = palette.textSecondary,
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .clickable { onQueryChange("") }
                        .padding(1.dp),
                )
            }
        }
    }
}

/** App-wide switch: accent track, no M3 defaults leaking. */
@Composable
fun NrgSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    palette: NaturalPalette = rememberNaturalPalette(),
    enabled: Boolean = true,
    trackColor: Color = palette.accent,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = if (trackColor.luminance() > 0.45f) Color(0xFF0E2A20) else Color.White,
            checkedTrackColor = trackColor,
            checkedBorderColor = trackColor,
            uncheckedThumbColor = palette.textSecondary,
            uncheckedTrackColor = palette.chipBg,
            uncheckedBorderColor = palette.hairline,
        ),
    )
}

/** Inset divider used between rows of a grouped card. */
@Composable
fun NrgInsetDivider(
    modifier: Modifier = Modifier,
    insetStart: Dp = 62.dp,
    insetEnd: Dp = 14.dp,
    palette: NaturalPalette = rememberNaturalPalette(),
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    androidx.compose.material3.HorizontalDivider(
        modifier = modifier.then(
            if (isRtl) Modifier.padding(end = insetStart, start = insetEnd)
            else Modifier.padding(start = insetStart, end = insetEnd),
        ),
        thickness = 0.5.dp,
        color = palette.divider,
    )
}

/** Small uppercase-style section header above a grouped card. */
@Composable
fun NrgSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    palette: NaturalPalette = rememberNaturalPalette(),
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

/** Chevron pointing "forward" in the current layout direction. */
@Composable
fun NrgChevronEnd(tint: Color, modifier: Modifier = Modifier) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Icon(
        painter = painterResource(Res.drawable.ic_chevron_right),
        contentDescription = null,
        tint = tint,
        modifier = modifier
            .size(18.dp)
            .graphicsLayer { scaleX = if (isRtl) -1f else 1f },
    )
}

// ──────────────────────────────────────────────────────────────────────────────────────
//  Page header & section title (kept API-compatible with every existing caller).
// ──────────────────────────────────────────────────────────────────────────────────────

/**
 * 4.4.0 page header: optional back button, title, subtitle, optional trailing slot.
 * Existing positional/named parameters are unchanged; [trailing] is new and optional.
 */
@Composable
fun PageHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    titleIcon: DrawableResource? = null,
    titleIconTint: Color? = null,
    singleLine: Boolean = false,
    accentLine: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = 22.dp),
    trailing: (@Composable () -> Unit)? = null,
) {
    val palette = rememberNaturalPalette()
    val back = LocalPageBack.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(modifier.fillMaxWidth().padding(contentPadding)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (back != null) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = back, role = Role.Button)
                        .semantics { },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_arrow_back),
                        contentDescription = null,
                        tint = palette.textPrimary,
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer { scaleX = if (isRtl) -1f else 1f },
                    )
                }
                Spacer(Modifier.width(4.dp))
            }
            androidx.compose.foundation.layout.BoxWithConstraints(modifier = Modifier.weight(1f)) {
                val room = maxWidth
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        style = when {
                            !singleLine -> MaterialTheme.typography.headlineMedium
                            room < 160.dp -> MaterialTheme.typography.titleLarge
                            room < 220.dp -> MaterialTheme.typography.headlineSmall
                            else -> MaterialTheme.typography.headlineMedium
                        },
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = if (singleLine) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .semantics { heading() },
                    )
                    if (titleIcon != null) {
                        Icon(
                            painter = painterResource(titleIcon),
                            contentDescription = null,
                            tint = titleIconTint ?: palette.accent,
                            modifier = Modifier
                                .padding(start = 10.dp)
                                .size(26.dp),
                        )
                    }
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing()
            }
        }
        if (subtitle != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary,
            )
        }
        if (accentLine) {
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .size(width = 44.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(palette.accent),
            )
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    val palette = rememberNaturalPalette()
    Row(
        modifier = modifier.padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .padding(end = 8.dp)
                .width(3.5.dp)
                .height(16.dp)
                .clip(CircleShape)
                .background(palette.accent),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> SegmentedToggle(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = rememberNaturalPalette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(NrgTileShape)
            .background(palette.chipBg)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = selected == value
            ToggleButton(
                checked = isSelected,
                onCheckedChange = { if (it) onSelect(value) },
                modifier = Modifier.weight(1f),
                shape = NrgTileShape,
                colors = ToggleButtonDefaults.toggleButtonColors(
                    containerColor = Color.Transparent,
                    contentColor = palette.textSecondary,
                    checkedContainerColor = palette.cardSurface,
                    checkedContentColor = palette.textPrimary,
                ),
            ) {
                Text(
                    label,
                    maxLines = 1,
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                )
            }
        }
    }
}
