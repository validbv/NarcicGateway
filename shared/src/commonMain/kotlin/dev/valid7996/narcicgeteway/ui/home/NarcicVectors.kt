package dev.valid7996.narcicgeteway.ui.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Hand-authored vector assets for the Narcic dashboard.
 *
 * These paths are Kotlin ImageVector equivalents of clean, stroke-based SVG icons:
 * scalable at every density, theme-tintable, and independent of bitmap resources.
 */
internal object NarcicVectors {
    val ShieldCheck: ImageVector by lazy {
        ImageVector.Builder(
            name = "NarcicShieldCheck",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.65f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 2.7f)
                lineTo(20f, 5.8f)
                verticalLineTo(11.1f)
                curveTo(20f, 16.1f, 16.7f, 19.5f, 12f, 21.3f)
                curveTo(7.3f, 19.5f, 4f, 16.1f, 4f, 11.1f)
                verticalLineTo(5.8f)
                close()
                moveTo(8.4f, 11.9f)
                lineTo(10.7f, 14.2f)
                lineTo(15.8f, 9.1f)
            }
        }.build()
    }

    val Shield: ImageVector by lazy {
        ImageVector.Builder(
            name = "NarcicShield",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.7f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 2.7f)
                lineTo(20f, 5.8f)
                verticalLineTo(11.1f)
                curveTo(20f, 16.1f, 16.7f, 19.5f, 12f, 21.3f)
                curveTo(7.3f, 19.5f, 4f, 16.1f, 4f, 11.1f)
                verticalLineTo(5.8f)
                close()
            }
        }.build()
    }

    val ChevronRight: ImageVector by lazy {
        ImageVector.Builder(
            name = "NarcicChevronRight",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(9f, 5f)
                lineTo(16f, 12f)
                lineTo(9f, 19f)
            }
        }.build()
    }

    val Ping: ImageVector by lazy {
        ImageVector.Builder(
            name = "NarcicPing",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(2.5f, 12f)
                horizontalLineTo(6.2f)
                lineTo(9.1f, 5.2f)
                lineTo(13.1f, 18.8f)
                lineTo(16.1f, 9.2f)
                lineTo(18f, 12f)
                horizontalLineTo(21.5f)
            }
        }.build()
    }

    val Download: ImageVector by lazy {
        ImageVector.Builder(
            name = "NarcicDownload",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3f)
                verticalLineTo(15f)
                moveTo(7.5f, 10.8f)
                lineTo(12f, 15.3f)
                lineTo(16.5f, 10.8f)
                moveTo(4f, 19.5f)
                horizontalLineTo(20f)
            }
        }.build()
    }

    val Upload: ImageVector by lazy {
        ImageVector.Builder(
            name = "NarcicUpload",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 21f)
                verticalLineTo(9f)
                moveTo(7.5f, 13.2f)
                lineTo(12f, 8.7f)
                lineTo(16.5f, 13.2f)
                moveTo(4f, 4.5f)
                horizontalLineTo(20f)
            }
        }.build()
    }

    val Database: ImageVector by lazy {
        ImageVector.Builder(
            name = "NarcicDatabase",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.65f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(20f, 5.5f)
                curveTo(20f, 7.4f, 16.4f, 9f, 12f, 9f)
                curveTo(7.6f, 9f, 4f, 7.4f, 4f, 5.5f)
                curveTo(4f, 3.6f, 7.6f, 2f, 12f, 2f)
                curveTo(16.4f, 2f, 20f, 3.6f, 20f, 5.5f)
                verticalLineTo(18.5f)
                curveTo(20f, 20.4f, 16.4f, 22f, 12f, 22f)
                curveTo(7.6f, 22f, 4f, 20.4f, 4f, 18.5f)
                verticalLineTo(5.5f)
                moveTo(4f, 12f)
                curveTo(4f, 13.9f, 7.6f, 15.5f, 12f, 15.5f)
                curveTo(16.4f, 15.5f, 20f, 13.9f, 20f, 12f)
            }
        }.build()
    }
}
