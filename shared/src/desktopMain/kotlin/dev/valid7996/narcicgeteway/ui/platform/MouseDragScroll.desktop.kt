package dev.valid7996.narcicgeteway.ui.platform

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

actual fun Modifier.mouseDragScroll(state: ScrollableState): Modifier = composed {
    val scope = rememberCoroutineScope()
    pointerInput(state) {
        detectDragGestures { change, dragAmount ->
            change.consume()
            scope.launch { state.scrollBy(-dragAmount.x) }
        }
    }
}

actual fun Modifier.mouseWheelScroll(state: ScrollableState): Modifier = this

actual fun Modifier.mouseDragScrollVertical(state: ScrollableState, reverse: Boolean): Modifier = this

actual fun Modifier.desktopScrollbar(state: ScrollState, padding: PaddingValues): Modifier = composed {
    val thumbColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f)
    drawWithContent {
        drawContent()
        val maxScroll = state.maxValue.toFloat()
        if (maxScroll <= 0f) return@drawWithContent

        val topPad = padding.calculateTopPadding().toPx()
        val bottomPad = padding.calculateBottomPadding().toPx()
        val viewportHeight = size.height
        val trackHeight = (viewportHeight - topPad - bottomPad).coerceAtLeast(16f)
        val totalContent = viewportHeight + maxScroll
        val thumbHeight = ((viewportHeight / totalContent) * trackHeight).coerceIn(28f, trackHeight)
        val progress = (state.value / maxScroll).coerceIn(0f, 1f)
        val thumbY = topPad + progress * (trackHeight - thumbHeight)
        val widthPx = 5.dp.toPx()
        val marginPx = 3.dp.toPx()

        drawRoundRect(
            color = thumbColor,
            topLeft = Offset(size.width - widthPx - marginPx, thumbY),
            size = Size(widthPx, thumbHeight),
            cornerRadius = CornerRadius(widthPx / 2f, widthPx / 2f),
        )
    }
}
