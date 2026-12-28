package dev.valid7996.narcicgeteway.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette

/**
 * Country flag badge. Loads `files/flags/<cc>.svg` from compose-resources and falls back to the
 * two-letter code on a neutral tile. 4.4.0 adds an optional hairline so flags stay legible on
 * white cards; the original three-parameter call shape is unchanged.
 */
@Composable
fun FlagBadge(
    countryCode: String?,
    modifier: Modifier = Modifier,
    size: Dp = 30.dp,
    bordered: Boolean = false,
) {
    val code = countryCode?.trim()?.uppercase()
    val assetName = code?.lowercase()

    var bytes by remember(assetName) { mutableStateOf<ByteArray?>(null) }
    LaunchedEffect(assetName) {
        bytes = if (assetName == null) null
        else runCatching { Res.readBytes("files/flags/$assetName.svg") }.getOrNull()
    }

    val palette = rememberNaturalPalette()
    val shape: Shape = RoundedCornerShape(size.value * 0.22f)
    val flagBytes = bytes
    val platformContext = LocalPlatformContext.current
    val stroke = if (bordered) BorderStroke(0.5.dp, palette.hairline) else null
    val sizeMod = modifier.size(width = size * 1.4f, height = size)
    when {
        flagBytes != null -> Surface(
            shape = shape,
            border = stroke,
            modifier = sizeMod,
        ) {
            AsyncImage(
                model = remember(flagBytes) {
                    ImageRequest.Builder(platformContext).data(flagBytes).build()
                },
                contentDescription = code,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        code != null -> CodeBadge(code, sizeMod, size, shape, stroke)
        else -> CodeBadge("··", sizeMod, size, shape, stroke)
    }
}

@Composable
private fun CodeBadge(
    text: String,
    modifier: Modifier,
    size: Dp,
    shape: Shape,
    border: BorderStroke?,
) {
    val palette = rememberNaturalPalette()
    Surface(
        color = palette.chipBg,
        shape = shape,
        border = border,
        modifier = modifier.size(width = size * 1.4f, height = size),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 1.dp)) {
            Text(
                text = text,
                fontSize = (size.value * 0.42f).sp,
                fontWeight = FontWeight.Bold,
                color = palette.textSecondary,
                maxLines = 1,
            )
        }
    }
}
