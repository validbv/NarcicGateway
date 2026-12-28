package dev.valid7996.narcicgeteway.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * 4.4.0 shape scale. One ramp for the whole app: every card, sheet, chip and tile picks a
 * named step here instead of an ad-hoc `RoundedCornerShape(n.dp)`.
 */
val NrgShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    largeIncreased = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
    extraLargeIncreased = RoundedCornerShape(32.dp),
    extraExtraLarge = RoundedCornerShape(36.dp),
)

/** Standard grouped card / list container. */
val NrgCardShape: Shape = RoundedCornerShape(20.dp)

/** Inner tiles, icon boxes, inputs. */
val NrgTileShape: Shape = RoundedCornerShape(12.dp)

/** Small controls inside cards (badges, inline buttons). */
val NrgControlShape: Shape = RoundedCornerShape(10.dp)

/** Bottom sheets and full-screen dialogs. */
val NrgSheetShape: Shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

/** Dialogs. */
val NrgDialogShape: Shape = RoundedCornerShape(24.dp)

/** Small square badge (flags, counters). */
val NrgBadgeShape: Shape = RoundedCornerShape(6.dp)
