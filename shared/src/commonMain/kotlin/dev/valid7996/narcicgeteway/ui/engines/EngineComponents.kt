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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
import dev.valid7996.narcicgeteway.domain.model.EnginesLayout
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.ic_arrow_back
import dev.valid7996.narcicgeteway.shared.resources.ic_chevron_right
import dev.valid7996.narcicgeteway.shared.resources.ic_settings
import dev.valid7996.narcicgeteway.shared.resources.ic_tune
import dev.valid7996.narcicgeteway.ui.theme.LocalLotusTheme
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.LocalNarcicTheme
import dev.valid7996.narcicgeteway.ui.theme.LocalShellTheme
import dev.valid7996.narcicgeteway.ui.theme.MotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import org.jetbrains.compose.resources.painterResource

private val BLACKDEY_CARD_RADIUS = 14.dp

internal fun NaturalPalette.onAccentColor(): Color =
    if (accent.luminance() > 0.45f) Color(0xFF0E2A20) else Color.White

@Composable
internal fun Modifier.blackdeyCard(
    palette: NaturalPalette,
    shape: Shape? = null,
    highlight: Boolean = false,
): Modifier {
    val motion = LocalMotionPolicy.current
    // Card styling dispatch by homeTheme: corner radius follows the theme
    // hero (Narges 22, Niloufar 26, Orb 28); Classic keeps the original
    // radius. Colours already come from the theme-aware NaturalPalette.
    val effectiveShape = shape ?: RoundedCornerShape(
        when {
            LocalNarcicTheme.current -> 22.dp
            LocalLotusTheme.current -> 26.dp
            LocalShellTheme.current -> 28.dp
            else -> BLACKDEY_CARD_RADIUS
        },
    )
    val bg by animateColorAsState(
        targetValue = if (highlight) lerp(palette.cardSurface, palette.accent, 0.08f) else palette.cardSurface,
        animationSpec = motion.easeSpec(),
        label = "cardBg",
    )
    return this
        .clip(effectiveShape)
        .background(bg)
        .then(
            when {
                highlight -> Modifier.border(1.dp, palette.accent.copy(alpha = 0.45f), effectiveShape)
                !palette.isDark -> Modifier.border(1.dp, palette.hairline.copy(alpha = 0.7f), effectiveShape)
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
        fontSize = 26.sp,
        lineHeight = 32.sp,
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
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Bold,
        color = palette.textPrimary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp, bottom = 10.dp, start = 4.dp, end = 4.dp)
            .semantics { heading() },
    )
}

@Composable
internal fun EngineManualHeader(
    title: String,
    palette: NaturalPalette,
    motion: MotionPolicy,
    layout: EnginesLayout,
    onLayoutChange: (EnginesLayout) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp, bottom = 10.dp, start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(10.dp))
        EnginesLayoutToggle(
            palette = palette,
            motion = motion,
            layout = layout,
            onLayoutChange = onLayoutChange,
        )
    }
}

@Composable
private fun EnginesLayoutToggle(
    palette: NaturalPalette,
    motion: MotionPolicy,
    layout: EnginesLayout,
    onLayoutChange: (EnginesLayout) -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(palette.cardSurface)
            .border(1.dp, palette.hairline.copy(alpha = 0.8f), shape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EnginesLayoutOption(
            columns = 1,
            label = dev.valid7996.narcicgeteway.domain.i18n.tr(
                en = "1 column",
                fa = "1 ستون",
                ar = "1 عمود",
                es = "1 columna",
                ru = "1 колонка",
                zh = "1 列",
            ),
            selected = layout == EnginesLayout.SingleColumn,
            palette = palette,
            motion = motion,
            onClick = { onLayoutChange(EnginesLayout.SingleColumn) },
        )
        EnginesLayoutOption(
            columns = 2,
            label = dev.valid7996.narcicgeteway.domain.i18n.tr(
                en = "2 columns",
                fa = "2 ستون",
                ar = "2 عمود",
                es = "2 columnas",
                ru = "2 колонки",
                zh = "2 列",
            ),
            selected = layout == EnginesLayout.TwoColumns,
            palette = palette,
            motion = motion,
            onClick = { onLayoutChange(EnginesLayout.TwoColumns) },
        )
    }
}

@Composable
private fun EnginesLayoutOption(
    columns: Int,
    label: String,
    selected: Boolean,
    palette: NaturalPalette,
    motion: MotionPolicy,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) palette.accent else Color.Transparent,
        animationSpec = motion.easeSpec(),
        label = "enginesLayoutOptionBg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) palette.onAccentColor() else palette.textSecondary,
        animationSpec = motion.easeSpec(),
        label = "enginesLayoutOptionFg",
    )
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .tactilePressClick(motion = motion, role = Role.RadioButton, onClick = onClick)
            .semantics {
                this.selected = selected
                contentDescription = label
            }
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(columns) {
                Box(
                    Modifier
                        .width(if (columns == 1) 13.dp else 6.dp)
                        .height(13.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .border(1.5.dp, fg, RoundedCornerShape(2.dp)),
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
internal fun EngineDividerLine(palette: NaturalPalette) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(palette.hairline),
    )
}

@Composable
internal fun EngineRowDivider(
    palette: NaturalPalette,
    inset: Dp = 56.dp,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = inset)
            .height(1.dp)
            .background(palette.hairline),
    )
}

@Composable
internal fun EngineTag(
    text: String,
    color: Color,
) {
    Box(
        Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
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
        targetValue = if (filled) tint else tint.copy(alpha = 0.14f),
        animationSpec = motion.easeSpec(),
        label = "iconBoxBg",
    )
    val fg by animateColorAsState(
        targetValue = if (filled) palette.onAccentColor() else tint,
        animationSpec = motion.easeSpec(),
        label = "iconBoxFg",
    )
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(BLACKDEY_CARD_RADIUS))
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
    val shape = RoundedCornerShape(BLACKDEY_CARD_RADIUS)
    val bg by animateColorAsState(
        targetValue = if (selected) lerp(palette.cardSurface, palette.accent, 0.08f) else palette.cardSurface,
        animationSpec = motion.easeSpec(),
        label = "autoCardBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) palette.accent.copy(alpha = 0.45f) else Color.Transparent,
        animationSpec = motion.easeSpec(),
        label = "autoCardBorder",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .then(
                when {
                    selected -> Modifier.border(1.dp, borderColor, shape)
                    !palette.isDark -> Modifier.border(1.dp, palette.hairline.copy(alpha = 0.7f), shape)
                    else -> Modifier
                },
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .tactilePressClick(motion = motion, role = Role.RadioButton, onClick = onPick)
                .semantics { this.selected = selected }
                .padding(start = 14.dp, end = 6.dp, top = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EngineRadio(selected = selected, palette = palette, motion = motion)
            Spacer(Modifier.width(12.dp))
            EngineIconBox(
                icon = EngineIcons.AutoAwesome,
                size = 40.dp,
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
                Text(
                    text = chain.ifEmpty {
                        dev.valid7996.narcicgeteway.domain.i18n.tr(
                            en = "No engines enabled in Auto",
                            fa = "هیچ موتوری در Auto نیست",
                            ar = "لا يوجد محرك مفعل في التلقائي",
                            es = "No hay motores activos en Auto",
                            ru = "В Авто нет активных движков",
                            zh = "自动模式下未启用引擎",
                        )
                    },
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = palette.textSecondary,
                    style = TextStyle(textDirection = TextDirection.Ltr),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    // Clear engine names inside the Auto chain from click-semantics lookup so row searches match manual engine rows cleanly.
                    modifier = Modifier.clearAndSetSemantics { },
                )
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
    needsSetup: Boolean = false,
    needsDownload: Boolean = false,
    downloadProgress: Int? = null,
    downloadError: String? = null,
) {
    val rowBg by animateColorAsState(
        targetValue = if (selected) lerp(palette.cardSurface, palette.accent, 0.06f) else Color.Transparent,
        animationSpec = motion.easeSpec(),
        label = "choiceRowBg",
    )
    val iconTint by animateColorAsState(
        targetValue = if (selected) palette.accent else palette.textSecondary,
        animationSpec = motion.easeSpec(),
        label = "choiceIconTint",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .tactilePressClick(motion = motion, role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EngineRadio(selected = selected, palette = palette, motion = motion)
        Spacer(Modifier.width(12.dp))
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = choice.localizedTitle(),
                    fontSize = 15.5.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                    style = TextStyle(textDirection = TextDirection.Ltr),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (needsDownload && !running) {
                    Spacer(Modifier.width(8.dp))
                    EngineTag(
                        text = if (downloadError != null && downloadProgress == null) {
                            dev.valid7996.narcicgeteway.domain.i18n.tr(
                                en = "Download failed - tap to retry",
                                fa = "دانلود نشد - بزن دوباره",
                                ar = "فشل التنزيل - اضغط للمحاولة",
                                es = "Descarga fallida - toca para reintentar",
                                ru = "Ошибка загрузки - нажмите ещё раз",
                                zh = "下载失败 - 点击重试",
                            )
                        } else if (downloadProgress != null) {
                            dev.valid7996.narcicgeteway.domain.i18n.tr(
                                en = "Downloading $downloadProgress%",
                                fa = "در حال دانلود $downloadProgress%",
                                ar = "جارٍ التنزيل $downloadProgress%",
                                es = "Descargando $downloadProgress%",
                                ru = "Загрузка $downloadProgress%",
                                zh = "下载中 $downloadProgress%",
                            )
                        } else {
                            dev.valid7996.narcicgeteway.domain.i18n.tr(
                                en = "Download needed",
                                fa = "نیاز به دانلود",
                                ar = "يلزم التنزيل",
                                es = "Requiere descarga",
                                ru = "Нужна загрузка",
                                zh = "需要下载",
                            )
                        },
                        color = palette.warning,
                    )
                }
                if (needsSetup && !needsDownload && !running) {
                    Spacer(Modifier.width(8.dp))
                    EngineTag(
                        text = dev.valid7996.narcicgeteway.domain.i18n.tr(
                            en = "Setup needed",
                            fa = "نیاز به راه‌اندازی",
                            ar = "يلزم الإعداد",
                            es = "Requiere configuración",
                            ru = "Нужна настройка",
                            zh = "需要设置",
                        ),
                        color = palette.warning,
                    )
                }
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
internal fun BlackdeyChoiceCard(
    choice: EngineChoiceKind,
    icon: ImageVector,
    accent: Color,
    selected: Boolean,
    running: Boolean,
    ready: Boolean,
    palette: NaturalPalette,
    motion: MotionPolicy,
    rtl: Boolean,
    twoColumns: Boolean,
    modifier: Modifier = Modifier,
    onSettings: () -> Unit,
    onClick: () -> Unit,
    needsSetup: Boolean = false,
    needsDownload: Boolean = false,
    downloadProgress: Int? = null,
    downloadError: String? = null,
) {
    val statusText = when {
        running -> dev.valid7996.narcicgeteway.domain.i18n.tr(
            en = "Connected",
            fa = "متصل",
            ar = "متصل",
            es = "Conectado",
            ru = "Подключено",
            zh = "已连接",
        )
        needsDownload && downloadError != null && downloadProgress == null -> dev.valid7996.narcicgeteway.domain.i18n.tr(
            en = "Download failed - tap to retry",
            fa = "دانلود نشد - بزن دوباره",
            ar = "فشل التنزيل - اضغط للمحاولة",
            es = "Descarga fallida - toca para reintentar",
            ru = "Ошибка загрузки - нажмите ещё раз",
            zh = "下载失败 - 点击重试",
        )
        needsDownload && downloadProgress != null -> dev.valid7996.narcicgeteway.domain.i18n.tr(
            en = "Downloading $downloadProgress%",
            fa = "در حال دانلود $downloadProgress%",
            ar = "جارٍ التنزيل $downloadProgress%",
            es = "Descargando $downloadProgress%",
            ru = "Загрузка $downloadProgress%",
            zh = "下载中 $downloadProgress%",
        )
        needsDownload -> dev.valid7996.narcicgeteway.domain.i18n.tr(
            en = "Download needed",
            fa = "نیاز به دانلود",
            ar = "يلزم التنزيل",
            es = "Requiere descarga",
            ru = "Нужна загрузка",
            zh = "需要下载",
        )
        needsSetup -> dev.valid7996.narcicgeteway.domain.i18n.tr(
            en = "Setup needed",
            fa = "نیاز به راه‌اندازی",
            ar = "يلزم الإعداد",
            es = "Requiere configuración",
            ru = "Нужна настройка",
            zh = "需要设置",
        )
        ready -> dev.valid7996.narcicgeteway.domain.i18n.tr(
            en = "Ready",
            fa = "آماده",
            ar = "جاهز",
            es = "Listo",
            ru = "Готово",
            zh = "就绪",
        )
        else -> dev.valid7996.narcicgeteway.domain.i18n.tr(
            en = "Not ready",
            fa = "آماده نیست",
            ar = "غير جاهز",
            es = "No listo",
            ru = "Не готово",
            zh = "未就绪",
        )
    }
    val statusColor = when {
        running -> palette.connectBeamGreen
        needsDownload || needsSetup || !ready -> palette.warning
        else -> palette.textSecondary
    }
    val settingsDescription = dev.valid7996.narcicgeteway.domain.i18n.tr(
        en = "${choice.title} settings",
        fa = "تنظیمات ${choice.title}",
        ar = "إعدادات ${choice.title}",
        es = "Ajustes de ${choice.title}",
        ru = "Настройки ${choice.title}",
        zh = "${choice.title} 设置",
    )

    if (twoColumns) {
        Column(
            modifier = modifier
                .blackdeyCard(palette = palette, highlight = selected)
                .tactilePressClick(motion = motion, role = Role.RadioButton, onClick = onClick)
                .semantics { this.selected = selected }
                .heightIn(min = 178.dp)
                .padding(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EngineIconBox(
                    icon = icon,
                    size = 48.dp,
                    tint = accent,
                    filled = selected,
                    palette = palette,
                    motion = motion,
                )
                Spacer(Modifier.weight(1f))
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
                        contentDescription = settingsDescription,
                        tint = palette.textSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                EngineRadio(selected = selected, palette = palette, motion = motion)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = choice.localizedTitle(),
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                    style = TextStyle(textDirection = TextDirection.Ltr),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(statusColor),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = statusText,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = choice.subtitle(rtl),
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = palette.textSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .blackdeyCard(palette = palette, highlight = selected)
                .tactilePressClick(motion = motion, role = Role.RadioButton, onClick = onClick)
                .semantics { this.selected = selected }
                .padding(start = 16.dp, end = 6.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EngineIconBox(
                icon = icon,
                size = 48.dp,
                tint = accent,
                filled = selected,
                palette = palette,
                motion = motion,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EngineRadio(selected = selected, palette = palette, motion = motion)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = choice.localizedTitle(),
                        fontSize = 16.sp,
                        lineHeight = 21.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        style = TextStyle(textDirection = TextDirection.Ltr),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    EngineTag(text = statusText, color = statusColor)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = choice.subtitle(rtl),
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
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
                    contentDescription = settingsDescription,
                    tint = palette.textSecondary,
                    modifier = Modifier.size(22.dp),
                )
            }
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
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tactilePressClick(motion = motion, role = Role.Button, enabled = !busy, onClick = onClick)
            .defaultMinSize(minHeight = 60.dp)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EngineIconBox(
            icon = icon,
            size = 38.dp,
            tint = palette.accent,
            filled = false,
            palette = palette,
            motion = motion,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                fontSize = 12.5.sp,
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
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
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
                color = palette.textTertiary,
                maxLines = 4,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp),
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
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 6.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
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
        Spacer(Modifier.width(2.dp))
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
            checkedThumbColor = Color.White,
            checkedTrackColor = palette.accent,
            checkedBorderColor = palette.accent,
            uncheckedThumbColor = palette.textSecondary,
            uncheckedTrackColor = palette.cardSecondary,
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
                .clip(RoundedCornerShape(BLACKDEY_CARD_RADIUS))
                .background(palette.textPrimary)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Text(
                text = message.orEmpty(),
                fontSize = 13.sp,
                color = palette.bgCanvas,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

