package dev.valid7996.narcicgeteway.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Small set of hand-drawn 24dp Material-outlined glyphs added in 4.4.0 for the organizer
 * (favorites / manual groups) and the Lantern engine. Built the same way as
 * `ui.engines.EngineIcons` so no material-icons-extended artifact is pulled in.
 */
internal object NrgIcons {

    private inline fun materialIcon(
        name: String,
        block: ImageVector.Builder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply(block).build()

    /** Material "star" (filled). */
    val Star: ImageVector by lazy {
        materialIcon("NrgStar") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 17.27f)
                lineTo(18.18f, 21f)
                lineTo(16.54f, 13.97f)
                lineTo(22f, 9.24f)
                lineTo(14.81f, 8.63f)
                lineTo(12f, 2f)
                lineTo(9.19f, 8.63f)
                lineTo(2f, 9.24f)
                lineTo(7.46f, 13.97f)
                lineTo(5.82f, 21f)
                close()
            }
        }
    }

    /** Material "star" (outlined). */
    val StarOutline: ImageVector by lazy {
        materialIcon("NrgStarOutline") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(22f, 9.24f)
                lineTo(14.81f, 8.62f)
                lineTo(12f, 2f)
                lineTo(9.19f, 8.63f)
                lineTo(2f, 9.24f)
                lineTo(7.46f, 13.97f)
                lineTo(5.82f, 21f)
                lineTo(12f, 17.27f)
                lineTo(18.18f, 21f)
                lineTo(16.54f, 13.97f)
                close()
                moveTo(12f, 15.4f)
                lineTo(8.24f, 17.67f)
                lineTo(9.23f, 13.39f)
                lineTo(5.91f, 10.51f)
                lineTo(10.29f, 10.13f)
                lineTo(12f, 6.1f)
                lineTo(13.71f, 10.14f)
                lineTo(18.09f, 10.52f)
                lineTo(14.77f, 13.4f)
                lineTo(15.76f, 17.68f)
                close()
            }
        }
    }

    /** Material "folder" (outlined). */
    val Folder: ImageVector by lazy {
        materialIcon("NrgFolder") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(20f, 6f)
                lineTo(12f, 6f)
                lineTo(10f, 4f)
                lineTo(4f, 4f)
                curveTo(2.9f, 4f, 2.01f, 4.9f, 2.01f, 6f)
                lineTo(2f, 18f)
                curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f)
                lineTo(20f, 20f)
                curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f)
                lineTo(22f, 8f)
                curveTo(22f, 6.9f, 21.1f, 6f, 20f, 6f)
                close()
                moveTo(20f, 18f)
                lineTo(4f, 18f)
                lineTo(4f, 6f)
                lineTo(9.17f, 6f)
                lineTo(11.17f, 8f)
                lineTo(20f, 8f)
                verticalLineTo(18f)
                close()
            }
        }
    }

    /** Material "create_new_folder" (outlined). */
    val FolderPlus: ImageVector by lazy {
        materialIcon("NrgFolderPlus") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(20f, 6f)
                lineTo(12f, 6f)
                lineTo(10f, 4f)
                lineTo(4f, 4f)
                curveTo(2.89f, 4f, 2.01f, 4.89f, 2.01f, 6f)
                lineTo(2f, 18f)
                curveTo(2f, 19.11f, 2.89f, 20f, 4f, 20f)
                lineTo(20f, 20f)
                curveTo(21.11f, 20f, 22f, 19.11f, 22f, 18f)
                lineTo(22f, 8f)
                curveTo(22f, 6.89f, 21.11f, 6f, 20f, 6f)
                close()
                moveTo(20f, 18f)
                lineTo(4f, 18f)
                lineTo(4f, 6f)
                lineTo(9.17f, 6f)
                lineTo(11.17f, 8f)
                lineTo(20f, 8f)
                verticalLineTo(18f)
                close()
                moveTo(14f, 10f)
                verticalLineTo(13f)
                horizontalLineTo(11f)
                verticalLineTo(15f)
                horizontalLineTo(14f)
                verticalLineTo(18f)
                horizontalLineTo(16f)
                verticalLineTo(15f)
                horizontalLineTo(19f)
                verticalLineTo(13f)
                horizontalLineTo(16f)
                verticalLineTo(10f)
                horizontalLineTo(14f)
                close()
            }
        }
    }

    /** Lantern free-engine glyph: handle, cap, glass body and base. */
    val Lantern: ImageVector by lazy {
        materialIcon("NrgLantern") {
            path(fill = SolidColor(Color.Black)) {
                // handle
                moveTo(12f, 1.5f)
                curveTo(9.5f, 1.5f, 7.5f, 3.5f, 7.5f, 6f)
                verticalLineTo(7f)
                horizontalLineTo(9.25f)
                verticalLineTo(6f)
                curveTo(9.25f, 4.48f, 10.48f, 3.25f, 12f, 3.25f)
                curveTo(13.52f, 3.25f, 14.75f, 4.48f, 14.75f, 6f)
                verticalLineTo(7f)
                horizontalLineTo(16.5f)
                verticalLineTo(6f)
                curveTo(16.5f, 3.5f, 14.5f, 1.5f, 12f, 1.5f)
                close()
                // cap
                moveTo(8.5f, 7.75f)
                horizontalLineTo(15.5f)
                curveTo(16.05f, 7.75f, 16.5f, 8.2f, 16.5f, 8.75f)
                verticalLineTo(9.5f)
                horizontalLineTo(7.5f)
                verticalLineTo(8.75f)
                curveTo(7.5f, 8.2f, 7.95f, 7.75f, 8.5f, 7.75f)
                close()
                // glass body
                moveTo(9f, 10.5f)
                horizontalLineTo(15f)
                curveTo(15.55f, 10.5f, 16f, 10.95f, 16f, 11.5f)
                verticalLineTo(17.5f)
                curveTo(16f, 18.05f, 15.55f, 18.5f, 15f, 18.5f)
                horizontalLineTo(9f)
                curveTo(8.45f, 18.5f, 8f, 18.05f, 8f, 17.5f)
                verticalLineTo(11.5f)
                curveTo(8f, 10.95f, 8.45f, 10.5f, 9f, 10.5f)
                close()
                // base
                moveTo(7.5f, 19.5f)
                horizontalLineTo(16.5f)
                verticalLineTo(21f)
                curveTo(16.5f, 21.55f, 16.05f, 22f, 15.5f, 22f)
                horizontalLineTo(8.5f)
                curveTo(7.95f, 22f, 7.5f, 21.55f, 7.5f, 21f)
                verticalLineTo(19.5f)
                close()
            }
        }
    }
}
