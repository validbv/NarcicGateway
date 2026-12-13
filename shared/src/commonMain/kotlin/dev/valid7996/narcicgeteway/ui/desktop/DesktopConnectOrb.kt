package dev.valid7996.narcicgeteway.ui.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.ic_bolt
import dev.valid7996.narcicgeteway.shared.resources.ic_check
import dev.valid7996.narcicgeteway.shared.resources.ic_lock_open
import dev.valid7996.narcicgeteway.shared.resources.ic_sync
import dev.valid7996.narcicgeteway.ui.format.formatElapsed
import dev.valid7996.narcicgeteway.ui.theme.HarmonizedThemePalette
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionBudget
import dev.valid7996.narcicgeteway.ui.theme.MotionBudget
import org.jetbrains.compose.resources.painterResource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Lightweight, animated orbital planetary sphere connect element for Desktop.
 * Stops background orbital rotation timers cleanly when [ConnectionState.Idle] or
 * when [MotionBudget.Paused] to keep idle Desktop CPU and GPU usage near zero.
 */
@Composable
fun DesktopConnectOrb(
    state: ConnectionState,
    elapsedSeconds: Int,
    palette: HarmonizedThemePalette,
    isDark: Boolean,
    reduceMotion: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()

    val isTransitioning = state == ConnectionState.Connecting ||
        state == ConnectionState.Reconnecting ||
        state == ConnectionState.Disconnecting
    val isConnected = state == ConnectionState.Connected
    val isError = state == ConnectionState.Error

    val primaryCore by animateColorAsState(
        targetValue = when {
            isConnected -> palette.connected
            isTransitioning -> Color(0xFFF59E0B)
            isError -> Color(0xFFEF4444)
            else -> palette.connect
        },
        animationSpec = tween(420),
        label = "orb-core",
    )
    val secondaryCore by animateColorAsState(
        targetValue = when {
            isConnected -> palette.download
            isTransitioning -> palette.secondary
            isError -> Color(0xFFFB7185)
            else -> palette.secondary
        },
        animationSpec = tween(420),
        label = "orb-sec",
    )

    val budget = LocalMotionBudget.current
    val runOrbit = !reduceMotion && budget != MotionBudget.Paused && (isTransitioning || (isConnected && budget == MotionBudget.Full))

    val orbitAngle = if (runOrbit) {
        val transition = rememberInfiniteTransition(label = "desktop-orb-orbit")
        val anim by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (isTransitioning) 2600 else 9500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "orbit-deg",
        )
        anim
    } else {
        36f
    }

    val haloBreath = if (!reduceMotion && budget != MotionBudget.Paused && isTransitioning) {
        val pulse = rememberInfiniteTransition(label = "desktop-orb-pulse")
        val anim by pulse.animateFloat(
            initialValue = 0.95f,
            targetValue = 1.07f,
            animationSpec = infiniteRepeatable(
                animation = tween(900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "halo-scale",
        )
        anim
    } else {
        1f
    }

    val interactiveScale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.95f
            hovered -> 1.03f
            else -> 1f
        },
        animationSpec = tween(140),
        label = "orb-press",
    )

    val coreIconTint = if (primaryCore.luminance() > 0.62f) Color(0xFF0F172A) else Color.White

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(214.dp)
                .graphicsLayer {
                    val scale = interactiveScale * haloBreath
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onToggle,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val sphereR = size.minDimension * 0.31f

                // Soft radial halo behind orb (no blur filter overhead)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            primaryCore.copy(alpha = if (isDark) 0.34f else 0.22f),
                            secondaryCore.copy(alpha = if (isDark) 0.12f else 0.08f),
                            Color.Transparent,
                        ),
                        center = Offset(cx, cy),
                        radius = size.minDimension * 0.50f,
                    ),
                    radius = size.minDimension * 0.50f,
                    center = Offset(cx, cy),
                )

                // Outer dashed telemetry ring
                rotate(degrees = orbitAngle, pivot = Offset(cx, cy)) {
                    drawCircle(
                        color = primaryCore.copy(alpha = if (isDark) 0.42f else 0.36f),
                        radius = sphereR * 1.46f,
                        center = Offset(cx, cy),
                        style = Stroke(
                            width = 1.6.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f),
                            cap = StrokeCap.Round,
                        ),
                    )
                }

                // Back tilted planetary orbit ring
                val ringW = sphereR * 2.84f
                val ringH = sphereR * 0.92f
                rotate(degrees = -18f, pivot = Offset(cx, cy)) {
                    drawOval(
                        color = secondaryCore.copy(alpha = if (isDark) 0.48f else 0.40f),
                        topLeft = Offset(cx - ringW / 2f, cy - ringH / 2f),
                        size = Size(ringW, ringH),
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }

                // Main gradient sphere
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            primaryCore,
                            secondaryCore,
                            primaryCore.copy(alpha = 0.88f),
                        ),
                        center = Offset(cx - sphereR * 0.32f, cy - sphereR * 0.36f),
                        radius = sphereR * 1.75f,
                    ),
                    radius = sphereR,
                    center = Offset(cx, cy),
                )

                // Crisp rim highlight
                drawCircle(
                    color = Color.White.copy(alpha = if (isDark) 0.24f else 0.45f),
                    radius = sphereR - 1.dp.toPx(),
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.4.dp.toPx()),
                )

                // Front partial arc + orbiting moonlet dot
                val rad = (orbitAngle * PI / 180.0).toFloat()
                val satR = sphereR * 1.46f
                val sx = cx + cos(rad) * satR
                val sy = cy + sin(rad) * satR
                drawCircle(
                    color = primaryCore,
                    radius = 5.dp.toPx(),
                    center = Offset(sx, sy),
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.9f),
                    radius = 2.2.dp.toPx(),
                    center = Offset(sx, sy),
                )
            }

            // Center Icon + State / Timer overlay inside sphere
            AnimatedContent(
                targetState = state,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(180)) },
                label = "desktop-orb-glyph",
            ) { s ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val iconRes = when {
                        s == ConnectionState.Connected -> Res.drawable.ic_check
                        s == ConnectionState.Error -> Res.drawable.ic_lock_open
                        s.isTransitioning -> Res.drawable.ic_sync
                        else -> Res.drawable.ic_bolt
                    }
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = coreIconTint,
                        modifier = Modifier.size(34.dp),
                    )
                    Text(
                        text = when {
                            s == ConnectionState.Connected -> formatElapsed(elapsedSeconds)
                            s == ConnectionState.Connecting -> tr("Connecting", "در حال اتصال", "جارٍ الاتصال", "Conectando", "Подключение", "连接中")
                            s == ConnectionState.Reconnecting -> tr("Reconnecting", "تلاش مجدد", "إعادة الاتصال", "Reconectando", "Переподключение", "重连中")
                            s == ConnectionState.Disconnecting -> tr("Disconnecting", "قطع اتصال", "جارٍ القطع", "Desconectando", "Отключение", "断开中")
                            s == ConnectionState.Error -> tr("Retry", "تلاش دوباره", "أعد المحاولة", "Reintentar", "Повторить", "重试")
                            else -> tr("Connect", "اتصال امن", "اتصال آمن", "Conectar", "Подключить", "安全连接")
                        },
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 12.5.sp,
                        ),
                        color = coreIconTint,
                    )
                }
            }
        }

        // Clean pill hint below orb
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(primaryCore.copy(alpha = if (isDark) 0.14f else 0.10f))
                .padding(horizontal = 12.dp, vertical = 5.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(primaryCore),
                )
                Text(
                    text = when {
                        isConnected -> tr("Click to disconnect", "کلیک برای قطع اتصال", "انقر لقطع الاتصال", "Clic para desconectar", "Нажмите для отключения", "点击断开连接")
                        isTransitioning -> tr("Click to cancel", "کلیک برای لغو عملیات", "انقر للإلغاء", "Clic para cancelar", "Нажмите для отмены", "点击取消操作")
                        isError -> tr("Connection failed — try again", "اتصال ناموفق — دوباره امتحان کنید", "فشل الاتصال — حاول مجددًا", "Error de conexión — reintenta", "Ошибка — попробуйте снова", "连接失败 — 请重试")
                        else -> tr("Click to connect", "برای شروع کلیک کنید", "انقر للبدء", "Clic para iniciar", "Нажмите для подключения", "点击开始连接")
                    },
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                    ),
                    color = if (isDark) palette.ink else primaryCore,
                )
            }
        }
    }
}

private val ConnectionState.isTransitioning: Boolean
    get() = this == ConnectionState.Connecting ||
        this == ConnectionState.Reconnecting ||
        this == ConnectionState.Disconnecting
