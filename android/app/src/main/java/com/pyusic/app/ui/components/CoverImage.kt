package com.pyusic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import com.pyusic.app.ui.theme.pyusicText
import coil3.compose.AsyncImage
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.crossfade
import com.pyusic.app.data.Track
import com.pyusic.app.ui.theme.PyusicRect
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicShape
import com.pyusic.app.ui.tui.Glyphs

/** YouTube answers 200 with a grey 120x90 placeholder when maxresdefault does not exist: anything narrower is a miss. */
private const val MIN_PRIMARY_WIDTH = 400

/**
 * Square cover with a 1 dp `frame` border and sharp corners. The primary is maxresdefault (16:9, no black bars): a centre
 * Crop is already a square, so no zoom. If it is missing, the fallback hqdefault (4:3 with black bars) is shown zoomed 4/3.
 * "Topic" tracks are album art pillar-boxed in the frame, so there Crop alone already yields the art (no zoom).
 * While loading it shows four rows of `░` (`muted`); if both sources fail, a centred `!`.
 * [shape] is kept for old callers and defaults to a rectangle: use the default.
 */
@Composable
fun CoverImage(
    track: Track,
    size: Dp,
    shape: Shape? = null,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
) = CoverImage(track.coverUrl, track.coverFallbackUrl, track.topic, size, shape, modifier, dimmed)

@Composable
fun CoverImage(
    url: String,
    fallbackUrl: String?,
    topic: Boolean,
    size: Dp,
    shape: Shape? = null,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
) {
    val ctx = LocalContext.current
    val reduce = rememberReduceMotion()
    val density = LocalDensity.current
    val px = with(density) { size.roundToPx() }
    var useFallback by remember(url, fallbackUrl) { mutableStateOf(false) }
    var failed by remember(url, fallbackUrl) { mutableStateOf(false) }
    val showFallback = useFallback && fallbackUrl != null
    val current = if (showFallback) fallbackUrl else url
    val request = remember(current, px, reduce) {
        ImageRequest.Builder(ctx)
            .data(current)
            .size(px, px)
            .crossfade(if (reduce) 0 else 150)
            .listener(object : ImageRequest.Listener {
                override fun onError(request: ImageRequest, result: ErrorResult) {
                    if (!useFallback && fallbackUrl != null) useFallback = true else failed = true
                }

                override fun onSuccess(request: ImageRequest, result: SuccessResult) {
                    if (!useFallback && fallbackUrl != null && result.image.width < minOf(MIN_PRIMARY_WIDTH, px)) {
                        useFallback = true
                    }
                }
            })
            .build()
    }
    val z = if (topic || !showFallback) 1f else 4f / 3f
    val colors = MaterialTheme.pyusic
    val classic = com.pyusic.app.ui.theme.isClassicStyle()
    val shape = shape ?: if (classic) androidx.compose.foundation.shape.RoundedCornerShape((size / 10).coerceIn(6.dp, 24.dp)) else pyusicShape((size / 8).coerceIn(4.dp, 14.dp))          // sharp in the pure style, rounded in the soft one
    Box(
        modifier.size(size).clip(shape).background(colors.panelDark).let { if (classic) it else it.border(1.dp, colors.frame, shape) }.alpha(if (dimmed) 0.4f else 1f),
        contentAlignment = Alignment.Center,
    ) {
        if (failed) {
            Text(Glyphs.ERROR, style = MaterialTheme.pyusicText.body, color = colors.dim, textAlign = TextAlign.Center, modifier = Modifier.clearAndSetSemantics { })
        } else {
            if (!classic) {
            // four rows of blocks: the font size is size/4.6 (in dp), a block is 0.6 em wide
            val fontDp = size.value / 4.6f
            val cols = (size.value / (fontDp * 0.6f)).toInt().coerceAtLeast(1)
            val fs = with(density) { fontDp.dp.toSp() }
            Text(
                List(4) { Glyphs.SKELETON.repeat(cols) }.joinToString("\n"),
                color = colors.frame, maxLines = 4, softWrap = false,
                style = MaterialTheme.pyusicText.rowSub.copy(fontSize = fs, lineHeight = fs * 1.1f),
                modifier = Modifier.clearAndSetSemantics { },
            )
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size).graphicsLayer { scaleX = z; scaleY = z },
            )
        }
    }
}
