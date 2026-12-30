package dev.valid7996.narcicgeteway.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.valid7996.narcicgeteway.domain.model.NavBarStyle
import dev.valid7996.narcicgeteway.ui.theme.LocalLotusTheme
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.LocalNarcicTheme
import dev.valid7996.narcicgeteway.ui.theme.estedadFamily
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Clean, flat minimal bottom tab bar shared across Connect, Servers, Engines, and Settings.
 * When [LocalNarcicTheme] is active, renders the obsidian-black & gold bottom navigation
 * bar with custom matching icons (house, stacked servers, dual gears, single gear) and a
 * silky sliding golden underline indicator.
 */
@Composable
fun NrgNavBar(
    @Suppress("UNUSED_PARAMETER") style: NavBarStyle,
    current: TopDestination,
    onSelect: (TopDestination) -> Unit,
    amoledBlack: Boolean = false,
) {
    val destinations = remember {
        TopDestination.entries.filter { destination ->
            NavConfig.SHOW_SERVERS_TAB || destination != TopDestination.Servers
        }
    }
    if (LocalNarcicTheme.current) {
        NarcicNavBar(
            destinations = destinations,
            current = current,
            onSelect = onSelect,
        )
        return
    }

    val palette = rememberNaturalPalette(amoledBlack)
    val lotus = LocalLotusTheme.current
    val motion = LocalMotionPolicy.current
    val haptics = LocalHapticFeedback.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.navBg)
            .zIndex(50f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .height(56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                destinations.forEach { dest ->
                    val isSelected = dest == current
                    val interaction = remember { MutableInteractionSource() }
                    val pressed by interaction.collectIsPressedAsState()
                    val pressScale by animateFloatAsState(
                        targetValue = if (pressed && !motion.isOff) 0.94f else 1f,
                        animationSpec = motion.easeSpec(normalMs = motion.pressDurationMs, mediumMs = 95),
                        label = "nav-press-scale",
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (isSelected) (if (lotus) palette.accent else palette.onAccentSoft) else palette.textSecondary,
                        animationSpec = motion.easeSpec(normalMs = 150, mediumMs = 110),
                        label = "nav-tint",
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .graphicsLayer {
                                scaleX = pressScale
                                scaleY = pressScale
                            }
                            .padding(horizontal = 6.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (lotus && isSelected) palette.navActiveIndicator else Color.Transparent,
                            )
                            .clickable(
                                interactionSource = interaction,
                                indication = null,
                            ) {
                                if (!isSelected) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(dest)
                                }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            painter = painterResource(if (isSelected) dest.selectedIcon else dest.icon),
                            contentDescription = stringResource(dest.labelRes),
                            tint = contentColor,
                            modifier = Modifier.size(21.dp),
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stringResource(dest.labelRes),
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = contentColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Narcic (obsidian black & gold) bottom navigation bar matching the photo
// ---------------------------------------------------------------------------

private val NarcicNavBg = Color(0xFF060605)
private val NarcicNavHairline = Color(0xFF1F1D17)
private val NarcicNavGold = Color(0xFFD9B066)
private val NarcicNavGoldGlow = Color(0xFFF3D592)
private val NarcicNavMuted = Color(0xFF8C887D)

@Composable
private fun NarcicNavBar(
    destinations: List<TopDestination>,
    current: TopDestination,
    onSelect: (TopDestination) -> Unit,
) {
    val motion = LocalMotionPolicy.current
    val haptics = LocalHapticFeedback.current
    val estedad = estedadFamily()
    val selectedIndex = destinations.indexOf(current).coerceAtLeast(0)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(NarcicNavBg)
            .zIndex(50f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HorizontalDivider(thickness = 0.8.dp, color = NarcicNavHairline)

        // Forced LTR row so order matches the approved photo: خانه | سرورها | موتورها | تنظیمات
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .widthIn(max = 560.dp)
                    .height(62.dp),
                contentAlignment = Alignment.Center,
            ) {
                val slotWidth = maxWidth / destinations.size.coerceAtLeast(1)
                val indicatorWidth = 26.dp
                val targetIndicatorX = slotWidth * selectedIndex + (slotWidth - indicatorWidth) / 2f
                val indicatorX by animateDpAsState(
                    targetValue = targetIndicatorX,
                    animationSpec = if (motion.isOff) {
                        spring(stiffness = Spring.StiffnessHigh)
                    } else {
                        spring(
                            dampingRatio = Spring.DampingRatioLowBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        )
                    },
                    label = "narcic-nav-indicator-x",
                )

                Row(
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    destinations.forEach { dest ->
                        val isSelected = dest == current
                        val interaction = remember { MutableInteractionSource() }
                        val pressed by interaction.collectIsPressedAsState()
                        val pressScale by animateFloatAsState(
                            targetValue = if (pressed && !motion.isOff) 0.91f else 1f,
                            animationSpec = motion.easeSpec(normalMs = motion.pressDurationMs, mediumMs = 95),
                            label = "narcic-nav-press",
                        )
                        val iconScale by animateFloatAsState(
                            targetValue = if (isSelected && !motion.isOff) 1.07f else 1f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium,
                            ),
                            label = "narcic-nav-icon-scale",
                        )
                        val tint by animateColorAsState(
                            targetValue = if (isSelected) NarcicNavGold else NarcicNavMuted,
                            animationSpec = motion.easeSpec(normalMs = 220, mediumMs = 130),
                            label = "narcic-nav-tint",
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    scaleX = pressScale
                                    scaleY = pressScale
                                }
                                .clickable(
                                    interactionSource = interaction,
                                    indication = null,
                                ) {
                                    if (!isSelected) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelect(dest)
                                    }
                                }
                                .padding(bottom = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSelected) {
                                    Canvas(Modifier.size(34.dp)) {
                                        drawCircle(
                                            brush = Brush.radialGradient(
                                                listOf(
                                                    NarcicNavGold.copy(alpha = 0.20f),
                                                    Color.Transparent,
                                                ),
                                            ),
                                        )
                                    }
                                }
                                NarcicNavIcon(
                                    destination = dest,
                                    selected = isSelected,
                                    color = tint,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = stringResource(dest.labelRes),
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                fontFamily = estedad,
                                color = tint,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Smoothly sliding golden underline indicator anchored under the active tab.
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .offset(x = indicatorX)
                        .padding(bottom = 6.dp)
                        .width(indicatorWidth)
                        .height(2.4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    NarcicNavGold.copy(alpha = 0.72f),
                                    NarcicNavGoldGlow,
                                    NarcicNavGold.copy(alpha = 0.72f),
                                ),
                            ),
                        ),
                )
            }
        }
    }
}

@Composable
private fun NarcicNavIcon(
    destination: TopDestination,
    selected: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        when (destination) {
            TopDestination.Home -> {
                if (selected) {
                    // Filled rounded golden house with doorway cutout (matches photo!).
                    val house = Path().apply {
                        fillType = PathFillType.EvenOdd
                        moveTo(w * 0.50f, h * 0.10f)
                        lineTo(w * 0.90f, h * 0.42f)
                        lineTo(w * 0.90f, h * 0.80f)
                        cubicTo(w * 0.90f, h * 0.88f, w * 0.84f, h * 0.92f, w * 0.76f, h * 0.92f)
                        lineTo(w * 0.24f, h * 0.92f)
                        cubicTo(w * 0.16f, h * 0.92f, w * 0.10f, h * 0.88f, w * 0.10f, h * 0.80f)
                        lineTo(w * 0.10f, h * 0.42f)
                        close()
                        // Rounded doorway cutout
                        moveTo(w * 0.40f, h * 0.92f)
                        lineTo(w * 0.40f, h * 0.62f)
                        cubicTo(w * 0.40f, h * 0.54f, w * 0.60f, h * 0.54f, w * 0.60f, h * 0.62f)
                        lineTo(w * 0.60f, h * 0.92f)
                        close()
                    }
                    drawPath(house, color)
                } else {
                    val sw = w * 0.075f
                    val roof = Path().apply {
                        moveTo(w * 0.12f, h * 0.44f)
                        lineTo(w * 0.50f, h * 0.12f)
                        lineTo(w * 0.88f, h * 0.44f)
                        lineTo(w * 0.88f, h * 0.84f)
                        cubicTo(w * 0.88f, h * 0.89f, w * 0.84f, h * 0.92f, w * 0.78f, h * 0.92f)
                        lineTo(w * 0.22f, h * 0.92f)
                        cubicTo(w * 0.16f, h * 0.92f, w * 0.12f, h * 0.89f, w * 0.12f, h * 0.84f)
                        close()
                    }
                    drawPath(roof, color, style = Stroke(sw, join = StrokeJoin.Round, cap = StrokeCap.Round))
                    val door = Path().apply {
                        moveTo(w * 0.41f, h * 0.92f)
                        lineTo(w * 0.41f, h * 0.64f)
                        cubicTo(w * 0.41f, h * 0.57f, w * 0.59f, h * 0.57f, w * 0.59f, h * 0.64f)
                        lineTo(w * 0.59f, h * 0.92f)
                    }
                    drawPath(door, color, style = Stroke(sw, join = StrokeJoin.Round, cap = StrokeCap.Round))
                }
            }
            TopDestination.Servers -> {
                // Stacked two-tier server rack icon matching the photo precisely.
                val sw = w * 0.072f
                val r = CornerRadius(w * 0.10f, w * 0.10f)
                val unitH = h * 0.31f
                if (selected) {
                    drawRoundRect(color, Offset(w * 0.12f, h * 0.14f), Size(w * 0.76f, unitH), r)
                    drawRoundRect(color, Offset(w * 0.12f, h * 0.55f), Size(w * 0.76f, unitH), r)
                    // Dark indicator cutouts
                    drawCircle(NarcicNavBg, w * 0.048f, Offset(w * 0.27f, h * 0.295f))
                    drawCircle(NarcicNavBg, w * 0.048f, Offset(w * 0.705f, h * 0.295f))
                    drawLine(NarcicNavBg, Offset(w * 0.40f, h * 0.295f), Offset(w * 0.58f, h * 0.295f), sw, StrokeCap.Round)
                    drawCircle(NarcicNavBg, w * 0.048f, Offset(w * 0.27f, h * 0.705f))
                    drawLine(NarcicNavBg, Offset(w * 0.40f, h * 0.705f), Offset(w * 0.72f, h * 0.705f), sw, StrokeCap.Round)
                } else {
                    drawRoundRect(color, Offset(w * 0.12f, h * 0.14f), Size(w * 0.76f, unitH), r, style = Stroke(sw))
                    drawRoundRect(color, Offset(w * 0.12f, h * 0.55f), Size(w * 0.76f, unitH), r, style = Stroke(sw))
                    drawCircle(color, w * 0.045f, Offset(w * 0.27f, h * 0.295f))
                    drawLine(color, Offset(w * 0.42f, h * 0.295f), Offset(w * 0.72f, h * 0.295f), sw, StrokeCap.Round)
                    drawCircle(color, w * 0.045f, Offset(w * 0.27f, h * 0.705f))
                    drawLine(color, Offset(w * 0.42f, h * 0.705f), Offset(w * 0.72f, h * 0.705f), sw, StrokeCap.Round)
                }
            }
            TopDestination.Engines -> {
                // Dual interlocking gears icon matching the photo precisely.
                drawGear(
                    center = Offset(w * 0.37f, h * 0.62f),
                    outerR = w * 0.26f,
                    innerR = w * 0.19f,
                    holeR = w * 0.09f,
                    teeth = 7,
                    color = color,
                    strokeWidth = w * 0.062f,
                    filled = selected,
                )
                drawGear(
                    center = Offset(w * 0.69f, h * 0.32f),
                    outerR = w * 0.22f,
                    innerR = w * 0.16f,
                    holeR = w * 0.075f,
                    teeth = 6,
                    color = color,
                    strokeWidth = w * 0.060f,
                    filled = selected,
                    angleOffset = 0.25f,
                )
            }
            TopDestination.Settings -> {
                // Crisp single gear icon matching the photo precisely.
                drawGear(
                    center = Offset(w * 0.50f, h * 0.50f),
                    outerR = w * 0.40f,
                    innerR = w * 0.30f,
                    holeR = w * 0.15f,
                    teeth = 8,
                    color = color,
                    strokeWidth = w * 0.068f,
                    filled = selected,
                )
            }
        }
    }
}

private fun DrawScope.drawGear(
    center: Offset,
    outerR: Float,
    innerR: Float,
    holeR: Float,
    teeth: Int,
    color: Color,
    strokeWidth: Float,
    filled: Boolean,
    angleOffset: Float = 0f,
) {
    val path = Path()
    val step = (2.0 * PI) / teeth
    for (i in 0 until teeth) {
        val a0 = i * step + angleOffset
        val a1 = a0 + step * 0.18
        val a2 = a0 + step * 0.42
        val a3 = a0 + step * 0.60
        val a4 = a0 + step * 0.84
        fun pt(r: Float, a: Double) = Offset(
            center.x + (r * cos(a)).toFloat(),
            center.y + (r * sin(a)).toFloat(),
        )
        val p0 = pt(innerR, a0)
        val p1 = pt(outerR, a1)
        val p2 = pt(outerR, a2)
        val p3 = pt(innerR, a3)
        val p4 = pt(innerR, a4)
        if (i == 0) path.moveTo(p0.x, p0.y) else path.lineTo(p0.x, p0.y)
        path.lineTo(p1.x, p1.y)
        path.lineTo(p2.x, p2.y)
        path.lineTo(p3.x, p3.y)
        path.lineTo(p4.x, p4.y)
    }
    path.close()
    if (filled) {
        drawPath(path, color)
        drawCircle(NarcicNavBg, radius = holeR, center = center)
    } else {
        drawPath(path, color, style = Stroke(strokeWidth, join = StrokeJoin.Round, cap = StrokeCap.Round))
        drawCircle(color, radius = holeR, center = center, style = Stroke(strokeWidth))
    }
}
