package dev.valid7996.narcicgeteway.ui.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Lotus mark built entirely from Kotlin vector paths (no bitmap, SVG runtime,
 * or external drawable). The petal geometry is symmetrical and scales crisply.
 */
internal fun lotusFlowerImageVector(
    isDark: Boolean,
): ImageVector {
    val outerColors = if (isDark) {
        listOf(Color(0xFF0F766E), Color(0xFF2FBFA5), Color(0xFF6EE7C8), Color(0xFFA7F3D0))
    } else {
        listOf(Color(0xFF176B55), Color(0xFF249875), Color(0xFF63C99D), Color(0xFFB9EBD0))
    }
    val innerColors = if (isDark) {
        listOf(Color(0xFF14B8A6), Color(0xFF5EEAD4), Color(0xFFCCFBF1))
    } else {
        listOf(Color(0xFF168A68), Color(0xFF64C99D), Color(0xFFE2F6E9))
    }
    val edge = if (isDark) Color(0xFF063F37) else Color(0xFF1B654B)
    val gold = if (isDark) Color(0xFFD9B45B) else Color(0xFFB58A43)

    // Viewport is larger than the 256-unit artwork and the whole flower is
    // translated so its pivot (128, 140) sits at the viewport centre
    // (150, 150). The outer petal tip is ~135 units from the pivot, so in a
    // 256 viewport rotated petals clipped at the sides/bottom
    // (128 + 135 = 263, 140 + 135 = 275); in 300 units every rotation fits
    // with ~15 units of margin. Callers fade the flower with graphicsLayer
    // alpha instead of rebuilding this vector.
    return ImageVector.Builder(
        name = "LotusFlower",
        defaultWidth = 256.dp,
        defaultHeight = 256.dp,
        viewportWidth = 300f,
        viewportHeight = 300f,
    ).apply {
        group(
            name = "lotus-flower",
            translationX = 22f,
            translationY = 10f,
        ) {
            // Outer eight petals.
            for (index in 0 until 8) {
                group(
                    name = "outer-petal-$index",
                    rotate = index * 45f,
                    pivotX = 128f,
                    pivotY = 140f,
                ) {
                    path(
                        fill = SolidColor(outerColors[index % outerColors.size]),
                        stroke = SolidColor(edge.copy(alpha = 0.38f)),
                        strokeLineWidth = 1.15f,
                    ) {
                        moveTo(128f, 145f)
                        curveTo(91f, 117f, 75f, 67f, 113f, 23f)
                        quadTo(128f, 5f, 143f, 23f)
                        curveTo(181f, 67f, 165f, 117f, 128f, 145f)
                        close()
                    }
                }
            }

            // Inner eight petals, slightly shorter and rotated between the outer ones.
            for (index in 0 until 8) {
                group(
                    name = "inner-petal-$index",
                    rotate = index * 45f + 22.5f,
                    pivotX = 128f,
                    pivotY = 140f,
                ) {
                    path(
                        fill = SolidColor(innerColors[index % innerColors.size].copy(alpha = 0.96f)),
                        stroke = SolidColor(edge.copy(alpha = 0.26f)),
                        strokeLineWidth = 0.9f,
                    ) {
                        moveTo(128f, 145f)
                        curveTo(99f, 124f, 94f, 88f, 117f, 53f)
                        quadTo(128f, 39f, 139f, 53f)
                        curveTo(162f, 88f, 157f, 124f, 128f, 145f)
                        close()
                    }
                }
            }

            // Soft centre rosette and fine gold seed ring.
            path(fill = SolidColor(if (isDark) Color(0xFF0D7564) else Color(0xFF2B9A70))) {
                moveTo(128f, 105f)
                curveTo(145f, 105f, 158f, 118f, 158f, 135f)
                curveTo(158f, 152f, 145f, 165f, 128f, 165f)
                curveTo(111f, 165f, 98f, 152f, 98f, 135f)
                curveTo(98f, 118f, 111f, 105f, 128f, 105f)
                close()
            }
            for (index in 0 until 24) {
                group(
                    name = "seed-$index",
                    rotate = index * 15f,
                    pivotX = 128f,
                    pivotY = 135f,
                ) {
                    path(fill = SolidColor(gold.copy(alpha = 0.78f))) {
                        moveTo(127f, 100f)
                        curveTo(128.7f, 98.5f, 130.4f, 100f, 130.4f, 102f)
                        curveTo(130.4f, 104f, 128.7f, 105f, 127f, 103.5f)
                        close()
                    }
                }
            }
        }
    }.build()
}
