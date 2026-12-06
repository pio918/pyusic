package com.pyusic.app.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.pyusic.app.data.CoverFiles
import com.pyusic.app.data.PlaylistCover
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicShape
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs

/**
 * Square playlist cover: a gallery image, one song's cover, a 2x2 collage of four, or (no cover) a framed glyph.
 * Purely decorative: it is hidden from TalkBack because the row already names the playlist.
 */
@Composable
fun PlaylistCoverView(cover: PlaylistCover?, size: Dp, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val colors = MaterialTheme.pyusic
    val file = remember(cover?.file) { cover?.file?.takeIf { it.isNotEmpty() }?.let { CoverFiles.file(ctx, it) }?.takeIf { it.exists() } }
    val shape = pyusicShape((size / 8).coerceIn(4.dp, 14.dp))
    Box(modifier.size(size).clip(shape).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        when {
            file != null -> AsyncImage(file, null, Modifier.size(size).border(Dimens.Border, colors.frame, shape), contentScale = ContentScale.Crop)
            cover == null || cover.kind == "none" || cover.tracks.isEmpty() ->
                Box(Modifier.size(size).border(Dimens.Border, colors.frame, shape), contentAlignment = Alignment.Center) {
                    Text(Glyphs.QUEUE, style = MaterialTheme.pyusicText.rowTitle, color = colors.dim)
                }
            cover.tracks.size < 4 -> CoverImage(cover.tracks.first(), size)
            else -> Column {
                val half = size / 2
                for (r in 0..1) Row { for (c in 0..1) CoverImage(cover.tracks[r * 2 + c], half) }
            }
        }
    }
}
