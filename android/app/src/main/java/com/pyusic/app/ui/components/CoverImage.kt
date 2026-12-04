package com.pyusic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.pyusic.app.data.Track
import com.pyusic.app.ui.theme.pyusic

/**
 * Square cover. hqdefault is 4:3 with the 16:9 video in the middle, so we crop the centre square of the video
 * (Crop shows 360x360 incl. black bars; the 4/3 zoom leaves the 270x270 picture). "Topic" tracks are album art
 * pillar-boxed in the same frame, so there Crop alone already yields the art.
 */
@Composable
fun CoverImage(
    track: Track,
    size: Dp,
    shape: Shape,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
) = CoverImage(track.coverUrl, track.topic, size, shape, modifier, dimmed)

@Composable
fun CoverImage(url: String, topic: Boolean, size: Dp, shape: Shape, modifier: Modifier = Modifier, dimmed: Boolean = false) {
    val ctx = LocalContext.current
    val reduce = rememberReduceMotion()
    val request = androidx.compose.runtime.remember(url, reduce) {
        ImageRequest.Builder(ctx).data(url).crossfade(if (reduce) 0 else 200).build()
    }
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
                val z = if (topic) 1f else 4f / 3f
                scaleX = z; scaleY = z
            },
        )
    }
}
