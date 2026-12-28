package dev.valid7996.narcicgeteway.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.valid7996.narcicgeteway.domain.model.NavBarStyle
import dev.valid7996.narcicgeteway.ui.components.nrgPressScale
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * Clean, flat bottom tab bar shared across Connect, Servers, Engines and Settings.
 * 4.4.0: active tab gets a soft pill indicator behind the icon, direct `dest == current`
 * selection (no RTL slot inversion bugs), and every tint/motion goes through [LocalMotionPolicy].
 */
@Composable
fun NrgNavBar(
    style: NavBarStyle,
    current: TopDestination,
    onSelect: (TopDestination) -> Unit,
    amoledBlack: Boolean = false,
) {
    val destinations = remember {
        TopDestination.entries.filter { destination ->
            NavConfig.SHOW_SERVERS_TAB || destination != TopDestination.Servers
        }
    }
    val palette = rememberNaturalPalette(amoledBlack)
    val motion = LocalMotionPolicy.current
    val haptics = LocalHapticFeedback.current

    val floating = style in listOf(NavBarStyle.Island, NavBarStyle.Capsule, NavBarStyle.Arc, NavBarStyle.FloatingPill, NavBarStyle.ExpressivePill, NavBarStyle.CompactDock, NavBarStyle.Dock)
    val barShape = when (style) {
        NavBarStyle.Island, NavBarStyle.Capsule, NavBarStyle.FloatingPill, NavBarStyle.ExpressivePill -> RoundedCornerShape(28.dp)
        NavBarStyle.Arc -> RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
        NavBarStyle.Cradle -> RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        NavBarStyle.Tabs -> RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
        NavBarStyle.Rail -> RoundedCornerShape(24.dp)
        else -> RoundedCornerShape(0.dp)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (floating) 16.dp else 0.dp, vertical = if (floating) 8.dp else 0.dp)
            .shadow(if (floating) 10.dp else 0.dp, barShape)
            .clip(barShape)
            .background(palette.navBg)
            .border(0.5.dp, palette.hairline, barShape)
            .zIndex(50f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!floating) HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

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
                    .height(60.dp)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                destinations.forEach { dest ->
                    val isSelected = dest == current
                    val interaction = remember { MutableInteractionSource() }
                    val contentColor by animateColorAsState(
                        targetValue = if (isSelected) palette.onAccentSoft else palette.textSecondary,
                        animationSpec = motion.easeSpec(normalMs = 150, mediumMs = 110),
                        label = "nav-tint",
                    )
                    val pillColor by animateColorAsState(
                        targetValue = if (isSelected) palette.accentSoft else androidx.compose.ui.graphics.Color.Transparent,
                        animationSpec = motion.easeSpec(normalMs = 180, mediumMs = 120),
                        label = "nav-pill",
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .nrgPressScale(interaction, pressedScale = 0.94f)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                            .clickable(interactionSource = interaction, indication = null) {
                                if (!isSelected) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(dest)
                                }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // Pill indicator hugs the icon only, so the label stays on the bare bar.
                        Box(
                            modifier = Modifier
                                .padding(top = if (isSelected && (style == NavBarStyle.Island || style == NavBarStyle.Arc || style == NavBarStyle.Cradle)) 0.dp else 2.dp)
                                .height(if (isSelected && style == NavBarStyle.Tabs) 34.dp else 30.dp)
                                .widthIn(min = if (style == NavBarStyle.Rail) 44.dp else 56.dp)
                                .clip(when (style) {
                                    NavBarStyle.Tabs -> RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
                                    NavBarStyle.Underline, NavBarStyle.Minimal -> RoundedCornerShape(2.dp)
                                    else -> CircleShape
                                })
                                .background(when {
                                    !isSelected -> Color.Transparent
                                    style == NavBarStyle.Underline -> palette.accent
                                    style == NavBarStyle.Tabs || style == NavBarStyle.Island || style == NavBarStyle.Arc -> palette.accent
                                    else -> pillColor
                                }),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(if (isSelected) dest.selectedIcon else dest.icon),
                                contentDescription = stringResource(dest.labelRes),
                                tint = if (isSelected && (style == NavBarStyle.Tabs || style == NavBarStyle.Island || style == NavBarStyle.Arc)) palette.onAccent else contentColor,
                                modifier = Modifier.size(21.dp),
                            )
                        }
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
