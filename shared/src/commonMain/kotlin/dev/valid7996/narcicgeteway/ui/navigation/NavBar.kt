package dev.valid7996.narcicgeteway.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.valid7996.narcicgeteway.domain.model.NavBarStyle
import dev.valid7996.narcicgeteway.ui.theme.LocalLotusTheme
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * Clean, flat minimal bottom tab bar shared across Connect, Servers, and Settings.
 * Highlights the active tab directly via `dest == current` (zero RTL slot inversion bugs)
 * and routes tint & press motion strictly through [LocalMotionPolicy].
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
                                if (lotus && isSelected) palette.navActiveIndicator else androidx.compose.ui.graphics.Color.Transparent,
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
