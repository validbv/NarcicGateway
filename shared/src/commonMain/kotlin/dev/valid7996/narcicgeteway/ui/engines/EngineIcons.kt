package dev.valid7996.narcicgeteway.ui.engines

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Exact Material Outlined 24dp vector glyphs used by the Engines list matching Blackdey's
 * visual vocabulary without pulling in the heavy material-icons-extended artifact.
 */
internal object EngineIcons {

    val AutoAwesome: ImageVector by lazy {
        materialIcon("AutoAwesome") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(19f, 9f)
                lineTo(20.25f, 6.25f)
                lineTo(23f, 5f)
                lineTo(20.25f, 3.75f)
                lineTo(19f, 1f)
                lineTo(17.75f, 3.75f)
                lineTo(15f, 5f)
                lineTo(17.75f, 6.25f)
                close()
                moveTo(19f, 15f)
                lineTo(17.75f, 17.75f)
                lineTo(15f, 19f)
                lineTo(17.75f, 20.25f)
                lineTo(19f, 23f)
                lineTo(20.25f, 20.25f)
                lineTo(23f, 19f)
                lineTo(20.25f, 17.75f)
                close()
                moveTo(11.5f, 9.5f)
                lineTo(9f, 4f)
                lineTo(6.5f, 9.5f)
                lineTo(1f, 12f)
                lineTo(6.5f, 14.5f)
                lineTo(9f, 20f)
                lineTo(11.5f, 14.5f)
                lineTo(17f, 12f)
                close()
                moveTo(9.99f, 12.99f)
                lineTo(9f, 15.17f)
                lineTo(8.01f, 12.99f)
                lineTo(5.83f, 12f)
                lineTo(8.01f, 11.01f)
                lineTo(9f, 8.83f)
                lineTo(9.99f, 11.01f)
                lineTo(12.17f, 12f)
                close()
            }
        }
    }

    val FlightTakeoff: ImageVector by lazy {
        materialIcon("FlightTakeoff") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(2.5f, 19f)
                horizontalLineTo(21.5f)
                verticalLineTo(21f)
                horizontalLineTo(2.5f)
                verticalLineTo(19f)
                close()
                moveTo(22.07f, 9.64f)
                curveTo(21.86f, 8.84f, 21.03f, 8.36f, 20.23f, 8.58f)
                lineTo(14.92f, 10f)
                lineTo(8.02f, 3.57f)
                lineTo(6.09f, 4.08f)
                lineTo(10.23f, 11.25f)
                lineTo(5.26f, 12.58f)
                lineTo(3.29f, 11.04f)
                lineTo(1.84f, 11.43f)
                lineTo(4.43f, 15.92f)
                lineTo(21.0f, 11.47f)
                curveTo(21.81f, 11.26f, 22.28f, 10.44f, 22.07f, 9.64f)
                close()
            }
        }
    }

    val WbSunny: ImageVector by lazy {
        materialIcon("WbSunny") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(6.76f, 4.84f)
                lineTo(4.96f, 3.05f)
                lineTo(3.55f, 4.46f)
                lineTo(5.34f, 6.25f)
                close()
                moveTo(1f, 10.5f)
                horizontalLineTo(4f)
                verticalLineTo(12.5f)
                horizontalLineTo(1f)
                close()
                moveTo(11f, 0.55f)
                horizontalLineTo(13f)
                verticalLineTo(3.5f)
                horizontalLineTo(11f)
                close()
                moveTo(19.04f, 3.045f)
                lineTo(20.45f, 4.455f)
                lineTo(18.66f, 6.245f)
                lineTo(17.25f, 4.835f)
                close()
                moveTo(17.24f, 18.16f)
                lineTo(19.03f, 19.96f)
                lineTo(20.44f, 18.55f)
                lineTo(18.64f, 16.76f)
                close()
                moveTo(20f, 10.5f)
                horizontalLineTo(23f)
                verticalLineTo(12.5f)
                horizontalLineTo(20f)
                close()
                moveTo(12f, 5.5f)
                curveTo(8.69f, 5.5f, 6f, 8.19f, 6f, 11.5f)
                reflectiveCurveTo(8.69f, 17.5f, 12f, 17.5f)
                reflectiveCurveTo(18f, 14.81f, 18f, 11.5f)
                reflectiveCurveTo(15.31f, 5.5f, 12f, 5.5f)
                close()
                moveTo(12f, 15.5f)
                curveTo(9.79f, 15.5f, 8f, 13.71f, 8f, 11.5f)
                reflectiveCurveTo(9.79f, 7.5f, 12f, 7.5f)
                reflectiveCurveTo(16f, 9.29f, 16f, 11.5f)
                reflectiveCurveTo(14.21f, 15.5f, 12f, 15.5f)
                close()
                moveTo(11f, 19.5f)
                horizontalLineTo(13f)
                verticalLineTo(22.45f)
                horizontalLineTo(11f)
                close()
                moveTo(3.55f, 18.54f)
                lineTo(4.96f, 19.95f)
                lineTo(6.75f, 18.15f)
                lineTo(5.34f, 16.74f)
                close()
            }
        }
    }

    val Pets: ImageVector by lazy {
        materialIcon("Pets") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(4.5f, 11.5f)
                curveTo(3.12f, 11.5f, 2f, 10.38f, 2f, 9f)
                reflectiveCurveTo(3.12f, 6.5f, 4.5f, 6.5f)
                reflectiveCurveTo(7f, 7.62f, 7f, 9f)
                reflectiveCurveTo(5.88f, 11.5f, 4.5f, 11.5f)
                close()
                moveTo(9f, 8f)
                curveTo(7.62f, 8f, 6.5f, 6.88f, 6.5f, 5.5f)
                reflectiveCurveTo(7.62f, 3f, 9f, 3f)
                reflectiveCurveTo(11.5f, 4.12f, 11.5f, 5.5f)
                reflectiveCurveTo(10.38f, 8f, 9f, 8f)
                close()
                moveTo(15f, 8f)
                curveTo(13.62f, 8f, 12.5f, 6.88f, 12.5f, 5.5f)
                reflectiveCurveTo(13.62f, 3f, 15f, 3f)
                reflectiveCurveTo(17.5f, 4.12f, 17.5f, 5.5f)
                reflectiveCurveTo(16.38f, 8f, 15f, 8f)
                close()
                moveTo(19.5f, 11.5f)
                curveTo(18.12f, 11.5f, 17f, 10.38f, 17f, 9f)
                reflectiveCurveTo(18.12f, 6.5f, 19.5f, 6.5f)
                reflectiveCurveTo(22f, 7.62f, 22f, 9f)
                reflectiveCurveTo(20.88f, 11.5f, 19.5f, 11.5f)
                close()
                moveTo(17.34f, 14.86f)
                curveTo(16.47f, 13.84f, 15.74f, 12.97f, 14.85f, 11.97f)
                curveTo(14.39f, 11.46f, 13.79f, 11.1f, 13.11f, 10.97f)
                curveTo(12.99f, 10.94f, 12.88f, 10.94f, 12.76f, 10.93f)
                curveTo(12.51f, 10.91f, 12.26f, 10.91f, 12f, 10.91f)
                curveTo(11.74f, 10.91f, 11.49f, 10.91f, 11.24f, 10.94f)
                curveTo(11.12f, 10.95f, 11.01f, 10.95f, 10.89f, 10.98f)
                curveTo(10.21f, 11.12f, 9.61f, 11.47f, 9.15f, 11.98f)
                curveTo(8.27f, 12.98f, 7.53f, 13.85f, 6.66f, 14.87f)
                curveTo(5.35f, 16.18f, 3.74f, 17.6f, 4.05f, 19.72f)
                curveTo(4.34f, 20.74f, 5.12f, 21.74f, 6.38f, 22f)
                curveTo(7.11f, 22.15f, 9.44f, 21.56f, 11.88f, 21.56f)
                horizontalLineTo(12.13f)
                curveTo(14.57f, 21.56f, 16.9f, 22.15f, 17.63f, 22f)
                curveTo(18.89f, 21.74f, 19.67f, 20.74f, 19.96f, 19.72f)
                curveTo(20.26f, 17.6f, 18.65f, 16.18f, 17.34f, 14.86f)
                close()
            }
        }
    }

    val Cloud: ImageVector by lazy {
        materialIcon("CloudOutlined") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(19.35f, 10.04f)
                curveTo(18.67f, 6.59f, 15.64f, 4f, 12f, 4f)
                curveTo(9.11f, 4f, 6.6f, 5.64f, 5.35f, 8.04f)
                curveTo(2.34f, 8.36f, 0f, 10.91f, 0f, 14f)
                curveTo(0f, 17.31f, 2.69f, 20f, 6f, 20f)
                horizontalLineTo(19f)
                curveTo(21.76f, 20f, 24f, 17.76f, 24f, 15f)
                curveTo(24f, 12.36f, 21.95f, 10.22f, 19.35f, 10.04f)
                close()
                moveTo(19f, 18f)
                horizontalLineTo(6f)
                curveTo(3.79f, 18f, 2f, 16.21f, 2f, 14f)
                curveTo(2f, 11.95f, 3.53f, 10.24f, 5.56f, 10.03f)
                lineTo(6.63f, 9.92f)
                lineTo(7.13f, 8.97f)
                curveTo(8.08f, 7.14f, 9.94f, 6f, 12f, 6f)
                curveTo(14.62f, 6f, 16.88f, 7.86f, 17.39f, 10.43f)
                lineTo(17.69f, 11.93f)
                lineTo(19.22f, 12.04f)
                curveTo(20.78f, 12.14f, 22f, 13.45f, 22f, 15f)
                curveTo(22f, 16.65f, 20.65f, 18f, 19f, 18f)
                close()
            }
        }
    }

    val Hub: ImageVector by lazy {
        materialIcon("HubOutlined") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(8.5f, 12f)
                curveTo(8.5f, 10.07f, 10.07f, 8.5f, 12f, 8.5f)
                reflectiveCurveTo(15.5f, 10.07f, 15.5f, 12f)
                reflectiveCurveTo(13.93f, 15.5f, 12f, 15.5f)
                reflectiveCurveTo(8.5f, 13.93f, 8.5f, 12f)
                close()
                moveTo(12f, 10.25f)
                curveTo(11.03f, 10.25f, 10.25f, 11.03f, 10.25f, 12f)
                reflectiveCurveTo(11.03f, 13.75f, 12f, 13.75f)
                reflectiveCurveTo(13.75f, 12.97f, 13.75f, 12f)
                reflectiveCurveTo(12.97f, 10.25f, 12f, 10.25f)
                close()
                moveTo(12f, 2f)
                curveTo(10.62f, 2f, 9.5f, 3.12f, 9.5f, 4.5f)
                curveTo(9.5f, 5.54f, 10.14f, 6.42f, 11.05f, 6.8f)
                verticalLineTo(9.2f)
                horizontalLineTo(12.95f)
                verticalLineTo(6.8f)
                curveTo(13.86f, 6.42f, 14.5f, 5.54f, 14.5f, 4.5f)
                curveTo(14.5f, 3.12f, 13.38f, 2f, 12f, 2f)
                close()
                moveTo(5.5f, 16f)
                curveTo(4.12f, 16f, 3f, 17.12f, 3f, 18.5f)
                reflectiveCurveTo(4.12f, 21f, 5.5f, 21f)
                curveTo(6.88f, 21f, 8f, 19.88f, 8f, 18.5f)
                curveTo(8f, 18.08f, 7.89f, 17.69f, 7.71f, 17.34f)
                lineTo(10.2f, 14.85f)
                lineTo(8.85f, 13.5f)
                lineTo(6.36f, 15.99f)
                curveTo(6.09f, 16f, 5.8f, 16f, 5.5f, 16f)
                close()
                moveTo(18.5f, 16f)
                curveTo(18.2f, 16f, 17.91f, 16f, 17.64f, 15.99f)
                lineTo(15.15f, 13.5f)
                lineTo(13.8f, 14.85f)
                lineTo(16.29f, 17.34f)
                curveTo(16.11f, 17.69f, 16f, 18.08f, 16f, 18.5f)
                curveTo(16f, 19.88f, 17.12f, 21f, 18.5f, 21f)
                reflectiveCurveTo(21f, 19.88f, 21f, 18.5f)
                reflectiveCurveTo(19.88f, 16f, 18.5f, 16f)
                close()
            }
        }
    }

    val Layers: ImageVector by lazy {
        materialIcon("LayersOutlined") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(11.99f, 18.54f)
                lineTo(4.62f, 12.81f)
                lineTo(3f, 14.07f)
                lineTo(12f, 21.07f)
                lineTo(21f, 14.07f)
                lineTo(19.37f, 12.8f)
                close()
                moveTo(12f, 16f)
                lineTo(19.36f, 10.27f)
                lineTo(21f, 9f)
                lineTo(12f, 2f)
                lineTo(3f, 9f)
                lineTo(4.63f, 10.27f)
                close()
                moveTo(12f, 4.53f)
                lineTo(17.74f, 9f)
                lineTo(12f, 13.47f)
                lineTo(6.26f, 9f)
                close()
            }
        }
    }

    val Shield: ImageVector by lazy {
        materialIcon("ShieldOutlined") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 2f)
                lineTo(4f, 5f)
                verticalLineTo(11.09f)
                curveTo(4f, 16.14f, 7.41f, 20.85f, 12f, 22f)
                curveTo(16.59f, 20.85f, 20f, 16.14f, 20f, 11.09f)
                verticalLineTo(5f)
                lineTo(12f, 2f)
                close()
                moveTo(18f, 11.09f)
                curveTo(18f, 15.09f, 15.45f, 18.79f, 12f, 19.92f)
                curveTo(8.55f, 18.79f, 6f, 15.1f, 6f, 11.09f)
                verticalLineTo(6.39f)
                lineTo(12f, 4.14f)
                lineTo(18f, 6.39f)
                verticalLineTo(11.09f)
                close()
            }
        }
    }

    val CleaningServices: ImageVector by lazy {
        materialIcon("CleaningServicesOutlined") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(16f, 11f)
                horizontalLineTo(15f)
                verticalLineTo(3f)
                curveTo(15f, 1.9f, 14.1f, 1f, 13f, 1f)
                horizontalLineTo(11f)
                curveTo(9.9f, 1f, 9f, 1.9f, 9f, 3f)
                verticalLineTo(11f)
                horizontalLineTo(8f)
                curveTo(5.24f, 11f, 3f, 13.24f, 3f, 16f)
                verticalLineTo(22f)
                curveTo(3f, 22.55f, 3.45f, 23f, 4f, 23f)
                horizontalLineTo(20f)
                curveTo(20.55f, 23f, 21f, 22.55f, 21f, 22f)
                verticalLineTo(16f)
                curveTo(21f, 13.24f, 18.76f, 11f, 16f, 11f)
                close()
                moveTo(11f, 3f)
                horizontalLineTo(13f)
                verticalLineTo(11f)
                horizontalLineTo(11f)
                verticalLineTo(3f)
                close()
                moveTo(19f, 21f)
                horizontalLineTo(17f)
                verticalLineTo(18f)
                curveTo(17f, 17.45f, 16.55f, 17f, 16f, 17f)
                reflectiveCurveTo(15f, 17.45f, 15f, 18f)
                verticalLineTo(21f)
                horizontalLineTo(13f)
                verticalLineTo(18f)
                curveTo(13f, 17.45f, 12.55f, 17f, 12f, 17f)
                reflectiveCurveTo(11f, 17.45f, 11f, 18f)
                verticalLineTo(21f)
                horizontalLineTo(9f)
                verticalLineTo(18f)
                curveTo(9f, 17.45f, 8.55f, 17f, 8f, 17f)
                reflectiveCurveTo(7f, 17.45f, 7f, 18f)
                verticalLineTo(21f)
                horizontalLineTo(5f)
                verticalLineTo(16f)
                curveTo(5f, 14.35f, 6.35f, 13f, 8f, 13f)
                horizontalLineTo(16f)
                curveTo(17.65f, 13f, 19f, 14.35f, 19f, 16f)
                verticalLineTo(21f)
                close()
            }
        }
    }

    val SpeedGauge: ImageVector by lazy {
        materialIcon("SpeedOutlined") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(20.38f, 8.57f)
                lineTo(19.15f, 10.42f)
                curveTo(19.69f, 11.51f, 20f, 12.72f, 20f, 14f)
                curveTo(20f, 15.45f, 19.6f, 16.81f, 18.92f, 17.98f)
                lineTo(5.08f, 17.98f)
                curveTo(4.4f, 16.81f, 4f, 15.45f, 4f, 14f)
                curveTo(4f, 9.58f, 7.58f, 6f, 12f, 6f)
                curveTo(13.28f, 6f, 14.49f, 6.31f, 15.58f, 6.85f)
                lineTo(17.43f, 5.62f)
                curveTo(15.81f, 4.6f, 13.97f, 4f, 12f, 4f)
                curveTo(6.48f, 4f, 2f, 8.48f, 2f, 14f)
                curveTo(2f, 16.21f, 2.72f, 18.25f, 3.93f, 19.9f)
                curveTo(4.12f, 20.16f, 4.42f, 20.32f, 4.74f, 20.32f)
                horizontalLineTo(19.26f)
                curveTo(19.58f, 20.32f, 19.88f, 20.16f, 20.07f, 19.9f)
                curveTo(21.28f, 18.25f, 22f, 16.21f, 22f, 14f)
                curveTo(22f, 12.03f, 21.4f, 10.19f, 20.38f, 8.57f)
                close()
                moveTo(10.59f, 15.41f)
                curveTo(11.37f, 16.19f, 12.63f, 16.19f, 13.41f, 15.41f)
                lineTo(19.07f, 6.93f)
                lineTo(10.59f, 12.59f)
                curveTo(9.81f, 13.37f, 9.81f, 14.63f, 10.59f, 15.41f)
                close()
            }
        }
    }

    val ArrowUp: ImageVector by lazy {
        materialIcon("KeyboardArrowUp") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(7.41f, 15.41f)
                lineTo(12f, 10.83f)
                lineTo(16.59f, 15.41f)
                lineTo(18f, 14f)
                lineTo(12f, 8f)
                lineTo(6f, 14f)
                close()
            }
        }
    }

    val ArrowDown: ImageVector by lazy {
        materialIcon("KeyboardArrowDown") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(7.41f, 8.59f)
                lineTo(12f, 13.17f)
                lineTo(16.59f, 8.59f)
                lineTo(18f, 10f)
                lineTo(12f, 16f)
                lineTo(6f, 10f)
                close()
            }
        }
    }

    val VpnKey: ImageVector by lazy {
        materialIcon("VpnKeyOutlined") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(22f, 19f)
                horizontalLineTo(16f)
                verticalLineTo(15f)
                horizontalLineTo(13.32f)
                curveTo(12.18f, 17.42f, 9.72f, 19f, 7f, 19f)
                curveTo(3.14f, 19f, 0f, 15.86f, 0f, 12f)
                reflectiveCurveTo(3.14f, 5f, 7f, 5f)
                curveTo(9.72f, 5f, 12.18f, 6.58f, 13.32f, 9f)
                horizontalLineTo(24f)
                verticalLineTo(15f)
                horizontalLineTo(22f)
                verticalLineTo(19f)
                close()
                moveTo(18f, 17f)
                horizontalLineTo(20f)
                verticalLineTo(13f)
                horizontalLineTo(22f)
                verticalLineTo(11f)
                horizontalLineTo(11.94f)
                lineTo(11.71f, 10.33f)
                curveTo(11.01f, 8.34f, 9.11f, 7f, 7f, 7f)
                curveTo(4.24f, 7f, 2f, 9.24f, 2f, 12f)
                reflectiveCurveTo(4.24f, 17f, 7f, 17f)
                curveTo(9.11f, 17f, 11.01f, 15.66f, 11.71f, 13.67f)
                lineTo(11.94f, 13f)
                horizontalLineTo(18f)
                verticalLineTo(17f)
                close()
                moveTo(7f, 15f)
                curveTo(5.35f, 15f, 4f, 13.65f, 4f, 12f)
                reflectiveCurveTo(5.35f, 9f, 7f, 9f)
                reflectiveCurveTo(10f, 10.35f, 10f, 12f)
                reflectiveCurveTo(8.65f, 15f, 7f, 15f)
                close()
                moveTo(7f, 11f)
                curveTo(6.45f, 11f, 6f, 11.45f, 6f, 12f)
                reflectiveCurveTo(6.45f, 13f, 7f, 13f)
                reflectiveCurveTo(8f, 12.55f, 8f, 12f)
                reflectiveCurveTo(7.55f, 11f, 7f, 11f)
                close()
            }
        }
    }

    val PublicGlobe: ImageVector by lazy {
        materialIcon("PublicOutlined") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 2f)
                curveTo(6.48f, 2f, 2f, 6.48f, 2f, 12f)
                reflectiveCurveTo(6.48f, 22f, 12f, 22f)
                reflectiveCurveTo(22f, 17.52f, 22f, 12f)
                reflectiveCurveTo(17.52f, 2f, 12f, 2f)
                close()
                moveTo(4f, 12f)
                curveTo(4f, 11.39f, 4.08f, 10.79f, 4.21f, 10.21f)
                lineTo(8.99f, 15f)
                verticalLineTo(16f)
                curveTo(8.99f, 17.1f, 9.89f, 18f, 10.99f, 18f)
                verticalLineTo(19.93f)
                curveTo(7.06f, 19.43f, 4f, 16.07f, 4f, 12f)
                close()
                moveTo(17.89f, 17.4f)
                curveTo(17.63f, 16.59f, 16.89f, 16f, 15.99f, 16f)
                horizontalLineTo(14.99f)
                verticalLineTo(13f)
                curveTo(14.99f, 12.45f, 14.54f, 12f, 13.99f, 12f)
                horizontalLineTo(7.99f)
                verticalLineTo(10f)
                horizontalLineTo(9.99f)
                curveTo(10.54f, 10f, 10.99f, 9.55f, 10.99f, 9f)
                verticalLineTo(7f)
                horizontalLineTo(12.99f)
                curveTo(14.09f, 7f, 14.99f, 6.1f, 14.99f, 5f)
                verticalLineTo(4.59f)
                curveTo(17.92f, 5.77f, 20f, 8.64f, 20f, 12f)
                curveTo(20f, 14.08f, 19.2f, 15.97f, 17.89f, 17.4f)
                close()
            }
        }
    }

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
}
