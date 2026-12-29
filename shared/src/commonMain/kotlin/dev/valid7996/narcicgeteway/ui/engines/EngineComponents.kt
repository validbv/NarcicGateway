package dev.valid7996.narcicgeteway.ui.engines

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.ic_arrow_back
import dev.valid7996.narcicgeteway.shared.resources.ic_chevron_right
import dev.valid7996.narcicgeteway.shared.resources.ic_settings
import dev.valid7996.narcicgeteway.shared.resources.ic_tune
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.MotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.NrgCardShape
import dev.valid7996.narcicgeteway.ui.theme.NrgTileShape
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import org.jetbrains.compose.resources.painterResource

/**
 * Engines building blocks (4.4.0). Every public signature from the previous version is kept so the
 * per-engine panels (Argo, SoftEther, Proton, Outline, TelegramProxy, TgProxyBuilder) keep compiling;
 * only the rendering moved onto the shared shape/color scale (20dp cards, 12dp tiles, hairlines).
 */
internal fun NaturalPalette.onAccentColor(): Color =
    if (accent.luminance() > 0.45f) Color(0xFF0E2A20) else Color.White

/** Ink that stays readable on [tint] regardless of theme. */
internal fun onTint(tint: Color): Color = if (tint.luminance() > 0.45f) Color(0xFF0E2A20) else Color.White

/** Soft container for [tint]: slightly stronger in dark mode so it reads on dark cards. */
internal fun softTint(tint: Color, palette: NaturalPalette, strength: Float = 0.14f): Color =
    tint.copy(alpha = if (palette.isDark) (strength + 0.04f) else strength)

@Composable
internal fun Modifier.blackdeyCard(
    palette: NaturalPalette,
    shape: Shape = NrgCardShape,
    highlight: Boolean = false,
): Modifier {
    val motion = LocalMotionPolicy.current
    val bg by animateColorAsState(
        targetValue = if (highlight) lerp(palette.cardSurface, palette.accent, 0.08f) else palette.cardSurface,
        animationSpec = motion.easeSpec(),
        label = "cardBg",
    )
    return this
        .clip(shape)
        .background(bg)
        .then(
            when {
                highlight -> Modifier.border(1.dp, palette.accent.copy(alpha = 0.45f), shape)
                !palette.isDark -> Modifier.border(1.dp, palette.hairline, shape)
                else -> Modifier
            },
        )
}

@Composable
internal fun Modifier.tactilePressClick(
    motion: MotionPolicy,
    pressedScale: Float = 0.97f,
    enabled: Boolean = true,
    role: Role? = null,
    hapticOnClick: Boolean = false,
    onClick: () -> Unit,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val haptics = LocalHapticFeedback.current
    val clampedPressed = pressedScale.coerceIn(0.94f, 0.995f)
    val targetScale = if (pressed && enabled && !motion.isOff) clampedPressed else 1f
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = if (motion.isOff) {
            snap()
        } else {
            tween(durationMillis = motion.pressDurationMs, easing = MotionPolicy.EaseOutExpo)
        },
        label = "pressScale",
    )
    val overlayAlpha by animateFloatAsState(
        targetValue = when {
            !enabled || motion.isOff -> 0f
            pressed -> if (pressedScale <= 0.92f) 0.11f else 0.05f
            hovered -> 0.03f
            else -> 0f
        },
        animationSpec = if (motion.isOff) {
            snap()
        } else {
            tween(durationMillis = motion.pressDurationMs, easing = MotionPolicy.EaseOutExpo)
        },
        label = "pressOverlay",
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interaction,
            indication = ripple(),
            enabled = enabled,
            role = role,
            onClick = {
                if (hapticOnClick) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            },
        )
        .background(Color.Gray.copy(alpha = overlayAlpha))
}

@Composable
internal fun EngineScreenTitle(
    title: String,
    palette: NaturalPalette,
) {
    Text(
        text = title,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold,
        color = palette.textPrimary,
        modifier = Modifier
            .padding(vertical = 8.dp)
            .semantics { heading() },
    )
}

@Composable
internal fun EngineSectionTitle(
    title: String,
    palette: NaturalPalette,
) {
    Text(
        text = title,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = palette.textSecondary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp, bottom = 8.dp, start = 6.dp, end = 6.dp)
            .semantics { heading() },
    )
}

@Composable
internal fun EngineDividerLine(palette: NaturalPalette) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(0.5.dp)
            .background(palette.divider),
    )
}

@Composable
internal fun EngineRowDivider(
    palette: NaturalPalette,
    inset: Dp = 56.dp,
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        Modifier
            .fillMaxWidth()
            .then(if (isRtl) Modifier.padding(end = inset) else Modifier.padding(start = inset))
            .height(0.5.dp)
            .background(palette.divider),
    )
}

@Composable
internal fun EngineTag(
    text: String,
    color: Color,
) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
internal fun EngineRadio(
    selected: Boolean,
    palette: NaturalPalette,
    motion: MotionPolicy,
) {
    val ringColor by animateColorAsState(
        targetValue = if (selected) palette.accent else palette.textTertiary,
        animationSpec = motion.easeSpec(),
        label = "radioBorder",
    )
    val dotScale by animateFloatAsState(
        targetValue = if (selected) 1f else 0.78f,
        animationSpec = motion.uiSpec(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "radioDotScale",
    )
    val dotAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = motion.easeSpec(normalMs = 160, mediumMs = 110),
        label = "radioDotAlpha",
    )
    Box(
        Modifier
            .size(22.dp)
            .clip(CircleShape)
            .border(2.dp, ringColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size((11f * dotScale).dp)
                .clip(CircleShape)
                .background(palette.accent.copy(alpha = dotAlpha)),
        )
    }
}

@Composable
internal fun EngineIconBox(
    icon: ImageVector,
    size: Dp = 40.dp,
    tint: Color,
    filled: Boolean,
    palette: NaturalPalette,
    motion: MotionPolicy,
) {
    val bg by animateColorAsState(
        targetValue = if (filled) tint else softTint(tint, palette),
        animationSpec = motion.easeSpec(),
        label = "iconBoxBg",
    )
    val fg by animateColorAsState(
        targetValue = if (filled) onTint(tint) else tint,
        animationSpec = motion.easeSpec(),
        label = "iconBoxFg",
    )
    Box(
        Modifier
            .size(size)
            .clip(NrgTileShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(size * 0.5f),
        )
    }
}

@Composable
internal fun BlackdeyAutoCard(
    selected: Boolean,
    running: Boolean,
    chain: String,
    palette: NaturalPalette,
    motion: MotionPolicy,
    rtl: Boolean,
    onPick: () -> Unit,
    onSettings: () -> Unit,
) {
    val shape = NrgCardShape
    val bg by animateColorAsState(
        targetValue = if (selected) lerp(palette.cardSurface, palette.accent, if (palette.isDark) 0.16f else 0.08f) else palette.cardSurface,
        animationSpec = motion.easeSpec(),
        label = "autoCardBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) palette.accent.copy(alpha = 0.45f) else if (palette.isDark) Color.Transparent else palette.hairline,
        animationSpec = motion.easeSpec(),
        label = "autoCardBorder",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(1.dp, borderColor, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .tactilePressClick(motion = motion, role = Role.RadioButton, onClick = onPick)
                .semantics { this.selected = selected }
                .padding(start = 16.dp, end = 6.dp, top = 16.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EngineRadio(selected = selected, palette = palette, motion = motion)
            Spacer(Modifier.width(12.dp))
            EngineIconBox(
                icon = EngineIcons.AutoAwesome,
                size = 42.dp,
                tint = palette.accent,
                filled = selected,
                palette = palette,
                motion = motion,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Auto",
                        fontSize = 17.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        style = TextStyle(textDirection = TextDirection.Ltr),
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(8.dp))
                    EngineTag(
                        text = dev.valid7996.narcicgeteway.domain.i18n.tr(
                            en = "Recommended",
                            fa = "پیشنهادی",
                            ar = "موصى به",
                            es = "Recomendado",
                            ru = "Рекомендуемый",
                            zh = "推荐",
                        ),
                        color = palette.accent,
                    )
                    if (running) {
                        Spacer(Modifier.width(6.dp))
                        EngineTag(
                            text = dev.valid7996.narcicgeteway.domain.i18n.tr(
                                en = "Connected",
                                fa = "متصل",
                                ar = "متصل",
                                es = "Conectado",
                                ru = "Подключено",
                                zh = "已连接",
                            ),
                            color = palette.connectBeamGreen,
                        )
                    }
                }
                Text(
                    text = dev.valid7996.narcicgeteway.domain.i18n.tr(
                        en = "Tries engines in order and remembers the best route per network",
                        fa = "موتورها را به ترتیب امتحان می‌کند و بهترین را برای هر شبکه به خاطر می‌سپارد",
                        ar = "يجرب المحركات بالترتيب ويحفظ أفضل مسار لكل شبكة",
                        es = "Prueba los motores en orden y recuerda la mejor ruta por red",
                        ru = "Пробует движки по порядку и запоминает лучший для каждой сети",
                        zh = "按顺序尝试引擎并记住每个网络的最佳路由",
                    ),
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        EngineDividerLine(palette)

        val settingsTitle = dev.valid7996.narcicgeteway.domain.i18n.tr(
            en = "Auto order & options",
            fa = "ترتیب و گزینه‌های Auto",
            ar = "ترتيب وخيارات التلقائي",
            es = "Orden y opciones Auto",
            ru = "Порядок и настройки Авто",
            zh = "自动顺序与选项",
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .tactilePressClick(motion = motion, role = Role.Button, onClick = onSettings)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_tune),
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = settingsTitle,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent,
                    maxLines = 1,
                )
                // Chain preview rendered as small "name ›" steps instead of one long LTR string.
                val steps = chain.split("→").map { it.trim() }.filter { it.isNotEmpty() }
                if (steps.isEmpty()) {
                    Text(
                        text = dev.valid7996.narcicgeteway.domain.i18n.tr(
                            en = "No engines enabled in Auto",
                            fa = "هیچ موتوری در Auto نیست",
                            ar = "لا يوجد محرك مفعل في التلقائي",
                            es = "No hay motores activos en Auto",
                            ru = "В Авто нет активных движков",
                            zh = "自动模式下未启用引擎",
                        ),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = palette.textSecondary,
                        maxLines = 2,
                    )
                } else {
                    Row(
                        modifier = Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        steps.forEachIndexed { index, step ->
                            if (index > 0) {
                                Text(
                                    text = "›",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textTertiary,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                            }
                            Text(
                                text = step,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.textSecondary,
                                style = TextStyle(textDirection = TextDirection.Ltr),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            ChevronEndIcon(tint = palette.textTertiary)
        }
    }
}

@Composable
internal fun BlackdeyChoiceRow(
    choice: EngineChoiceKind,
    icon: ImageVector,
    selected: Boolean,
    running: Boolean,
    palette: NaturalPalette,
    motion: MotionPolicy,
    rtl: Boolean,
    onSettings: () -> Unit,
    onClick: () -> Unit,
    accent: Color? = null,
    ready: Boolean? = null,
) {
    val tint = accent ?: palette.accent
    val rowBg by animateColorAsState(
        targetValue = if (selected) lerp(palette.cardSurface, palette.accent, if (palette.isDark) 0.12f else 0.06f) else Color.Transparent,
        animationSpec = motion.easeSpec(),
        label = "choiceRowBg",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .tactilePressClick(motion = motion, role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EngineRadio(selected = selected, palette = palette, motion = motion)
        Spacer(Modifier.width(12.dp))
        EngineIconBox(
            icon = icon,
            size = 40.dp,
            tint = tint,
            filled = selected,
            palette = palette,
            motion = motion,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = choice.localizedTitle(),
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                    style = TextStyle(textDirection = TextDirection.Ltr),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (running) {
                    Spacer(Modifier.width(8.dp))
                    EngineTag(
                        text = dev.valid7996.narcicgeteway.domain.i18n.tr(
                            en = "Connected",
                            fa = "متصل",
                            ar = "متصل",
                            es = "Conectado",
                            ru = "Подключено",
                            zh = "已连接",
                        ),
                        color = palette.connectBeamGreen,
                    )
                } else if (ready == false) {
                    Spacer(Modifier.width(8.dp))
                    EngineTag(
                        text = dev.valid7996.narcicgeteway.domain.i18n.tr(
                            en = "Setup needed",
                            fa = "نیاز به راه‌اندازی",
                            ar = "يحتاج إعدادًا",
                            es = "Requiere ajuste",
                            ru = "Нужна настройка",
                            zh = "需设置",
                        ),
                        color = palette.warning,
                    )
                }
            }
            Text(
                text = choice.subtitle(rtl),
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = palette.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .tactilePressClick(
                    motion = motion,
                    pressedScale = 0.90f,
                    role = Role.Button,
                    onClick = onSettings,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_settings),
                contentDescription = dev.valid7996.narcicgeteway.domain.i18n.tr(
                    en = "${choice.title} settings",
                    fa = "تنظیمات ${choice.title}",
                    ar = "إعدادات ${choice.title}",
                    es = "Ajustes de ${choice.title}",
                    ru = "Настройки ${choice.title}",
                    zh = "${choice.title} 设置",
                ),
                tint = palette.textSecondary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
internal fun BlackdeyToolRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    palette: NaturalPalette,
    motion: MotionPolicy,
    busy: Boolean = false,
    onClick: () -> Unit,
    tint: Color? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tactilePressClick(motion = motion, role = Role.Button, enabled = !busy, onClick = onClick)
            .defaultMinSize(minHeight = 60.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EngineIconBox(
            icon = icon,
            size = 38.dp,
            tint = tint ?: palette.accent,
            filled = false,
            palette = palette,
            motion = motion,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = palette.textSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = palette.accent,
            )
        } else {
            ChevronEndIcon(tint = palette.textTertiary)
        }
    }
}

@Composable
internal fun BlackdeyGroupCard(
    title: String? = null,
    footer: String? = null,
    palette: NaturalPalette,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        if (title != null) {
            Text(
                text = title,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textSecondary,
                modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 8.dp, top = 6.dp),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .blackdeyCard(palette),
            content = content,
        )
        if (footer != null) {
            Text(
                text = footer,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = palette.textTertiary,
                maxLines = 4,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp),
            )
        }
    }
}

@Composable
internal fun BlackdeySubPageHeader(
    title: String,
    subtitle: String? = null,
    palette: NaturalPalette,
    motion: MotionPolicy,
    rtl: Boolean,
    ltrTitle: Boolean = false,
    onBack: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(palette.chipBg)
                .tactilePressClick(motion = motion, pressedScale = 0.90f, role = Role.Button, onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_arrow_back),
                contentDescription = dev.valid7996.narcicgeteway.domain.i18n.tr("Back", "بازگشت", "رجوع", "Atrás", "Назад", "返回"),
                tint = palette.textPrimary,
                modifier = Modifier
                    .size(22.dp)
                    .graphicsLayer { scaleX = if (rtl) -1f else 1f },
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
                style = if (ltrTitle) TextStyle(textDirection = TextDirection.Ltr) else TextStyle.Default,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.5.sp,
                    color = palette.textSecondary,
                    maxLines = 2,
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

@Composable
internal fun BlackdeySwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    palette: NaturalPalette,
    enabled: Boolean = true,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = onTint(palette.accent),
            checkedTrackColor = palette.accent,
            checkedBorderColor = palette.accent,
            uncheckedThumbColor = palette.textSecondary,
            uncheckedTrackColor = palette.chipBg,
            uncheckedBorderColor = palette.hairline,
        ),
    )
}

@Composable
internal fun ChevronEndIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Icon(
        painter = painterResource(Res.drawable.ic_chevron_right),
        contentDescription = null,
        tint = tint,
        modifier = modifier
            .size(20.dp)
            .graphicsLayer { scaleX = if (isRtl) -1f else 1f },
    )
}

@Composable
internal fun BlackdeyToastBanner(
    message: String?,
    palette: NaturalPalette,
    motion: MotionPolicy,
    modifier: Modifier = Modifier,
) {
    val visible = message != null
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = if (motion.isOff) {
            fadeIn(snap())
        } else {
            slideInVertically(
                animationSpec = tween(durationMillis = 200, easing = MotionPolicy.EaseOutExpo),
                initialOffsetY = { it / 2 },
            ) + fadeIn(tween(durationMillis = 180, easing = MotionPolicy.EaseOutExpo))
        },
        exit = if (motion.isOff) {
            fadeOut(snap())
        } else {
            slideOutVertically(
                animationSpec = tween(durationMillis = 160, easing = MotionPolicy.EaseOutExpo),
                targetOffsetY = { it / 2 },
            ) + fadeOut(tween(durationMillis = 140, easing = MotionPolicy.EaseOutExpo))
        },
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(if (palette.isDark) Color(0xFFE2E8F0) else Color(0xFF111827))
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Text(
                text = message.orEmpty(),
                fontSize = 13.sp,
                color = if (palette.isDark) Color(0xFF0B0C0E) else Color(0xFFF8FAFC),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
