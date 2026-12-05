package com.pyusic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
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
import coil3.compose.AsyncImage
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.crossfade
import com.pyusic.app.data.Track
import com.pyusic.app.ui.theme.pyusic

/** YouTube answers 200 with a grey 120x90 placeholder when maxresdefault does not exist: anything narrower is a miss. */
private const val MIN_PRIMARY_WIDTH = 400

/**
 * Square cover. The primary is maxresdefault (16:9, no black bars): a centre Crop is already a square, so no zoom.
 * If it is missing, the fallback hqdefault (4:3 with black bars) is shown zoomed 4/3 so the picture fills the square.
 * "Topic" tracks are album art pillar-boxed in the frame, so there Crop alone already yields the art (no zoom).
 */
@Composable
fun CoverImage(
    track: Track,
    size: Dp,
    shape: Shape,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
) = CoverImage(track.coverUrl, track.coverFallbackUrl, track.topic, size, shape, modifier, dimmed)

@Composable
fun CoverImage(
    url: String,
    fallbackUrl: String?,
    topic: Boolean,
    size: Dp,
    shape: Shape,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
) {
    val ctx = LocalContext.current
    val reduce = rememberReduceMotion()
    val px = with(LocalDensity.current) { size.roundToPx() }
    var useFallback by remember(url, fallbackUrl) { mutableStateOf(false) }
    val showFallback = useFallback && fallbackUrl != null
    val current = if (useFallback && fallbackUrl != null) fallbackUrl else url
    val request = remember(current, px, reduce) {
        ImageRequest.Builder(ctx)
            .data(current)
            .size(px, px)
            .crossfade(if (reduce) 0 else 200)
            .listener(object : ImageRequest.Listener {
                override fun onError(request: ImageRequest, result: ErrorResult) {
                    if (!useFallback && fallbackUrl != null) useFallback = true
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
    Box(
        modifier.size(size).clip(shape).background(MaterialTheme.pyusic.coverPlaceholder).alpha(if (dimmed) 0.4f else 1f),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        Icon(Icons.Filled.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).graphicsLayer {
                scaleX = z; scaleY = z
            },
        )
    }
}
