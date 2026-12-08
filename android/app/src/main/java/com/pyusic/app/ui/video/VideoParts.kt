package com.pyusic.app.ui.video

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.pyusic.app.R
import com.pyusic.app.ui.components.formatTime
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.isClassicStyle
import com.pyusic.app.ui.theme.isSoftStyle
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicShape
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiButton
import com.pyusic.app.ui.tui.TuiGlyphButton
import com.pyusic.app.ui.tui.rememberTuiIndication
import com.pyusic.app.video.ChannelItem
import com.pyusic.app.video.VideoEngine
import com.pyusic.app.video.VideoItem
import com.pyusic.app.video.VideoNav

internal fun compact(n: Long): String = android.icu.text.CompactDecimalFormat
    .getInstance(java.util.Locale.getDefault(), android.icu.text.CompactDecimalFormat.CompactStyle.SHORT).format(n)

/** "3 weeks ago". Dates of old videos are approximate, so nothing finer than the unit is shown. */
@Composable
internal fun ago(published: Long): String? {
    if (published <= 0) return null
    val days = ((System.currentTimeMillis() / 1000 - published) / 86_400).coerceAtLeast(0).toInt()
    return when {
        days < 1 -> stringResource(R.string.vd_today)
        days < 7 -> pluralStringResource(R.plurals.vd_days_ago, days, days)
        days < 30 -> pluralStringResource(R.plurals.vd_weeks_ago, days / 7, days / 7)
        days < 365 -> (days / 30).coerceIn(1, 11).let { pluralStringResource(R.plurals.vd_months_ago, it, it) }
        else -> pluralStringResource(R.plurals.vd_years_ago, days / 365, days / 365)
    }
}

/** "1.2M views · 3 weeks ago", with [lead] (the channel) first when given. */
@Composable
internal fun videoFacts(v: VideoItem, lead: String? = null): String = listOfNotNull(
    lead?.takeIf { it.isNotBlank() },
    if (v.views > 0) stringResource(R.string.vd_views, compact(v.views)) else null,
    ago(v.published),
).joinToString(" ${Glyphs.SEPARATOR} ")

/** 16:9 thumbnail with the duration in a corner and, for a video left halfway, how far it got. */
@Composable
fun VideoThumbnail(v: VideoItem, modifier: Modifier = Modifier, showDuration: Boolean = true) {
    val colors = MaterialTheme.pyusic
    val classic = isClassicStyle()
    val shape = pyusicShape(if (classic) 10.dp else 8.dp)
    Box(modifier.clip(shape).background(colors.panelDark).let { if (classic) it else it.border(1.dp, colors.frame, shape) }) {
        AsyncImage(model = v.thumbnailUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        val badge = if (v.live) stringResource(R.string.vd_live) else if (v.durationSec > 0) formatTime(v.durationSec.toLong()) else null
        if (showDuration && badge != null) Text(
            badge, style = MaterialTheme.pyusicText.label, color = Color.White, maxLines = 1,
            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color.Black.copy(alpha = 0.75f), pyusicShape(4.dp)).padding(horizontal = 4.dp),
        )
        val done = if (v.finished) 1f else if (v.durationSec > 0) v.positionSec.toFloat() / v.durationSec else 0f
        if (done > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.Black.copy(alpha = 0.6f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(done.coerceIn(0f, 1f)).background(colors.accent))
        }
    }
}

/** The channel's picture: round in soft and classic, square in pure; its initial while missing. */
@Composable
fun ChannelAvatar(c: ChannelItem, size: Dp) {
    val colors = MaterialTheme.pyusic
    val shape = if (isClassicStyle() || isSoftStyle()) CircleShape else pyusicShape()
    Box(Modifier.size(size).clip(shape).background(colors.panelDark).border(1.dp, colors.frame, shape), contentAlignment = Alignment.Center) {
        Text(c.name.take(1).uppercase(), style = MaterialTheme.pyusicText.rowTitle, color = colors.dim)
        if (c.avatar.isNotBlank()) AsyncImage(model = c.avatar, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
fun FavoriteButton(favorite: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) = TuiButton(
    stringResource(if (favorite) R.string.vd_in_favorites else R.string.vd_add_favorite), onClick, modifier,
    glyph = if (favorite) Glyphs.FAV_ON else Glyphs.FAV_OFF, primary = !favorite,
)

/** Compact row: thumbnail on the left. For history and channel pages. */
@Composable
fun VideoRow(v: VideoItem, showChannel: Boolean = true, onRemove: (() -> Unit)? = null) {
    val colors = MaterialTheme.pyusic
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f)
                .clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) { VideoEngine.play(v) }
                .padding(start = Dimens.ScreenMargin, end = if (onRemove != null) Dimens.Space4 else Dimens.ScreenMargin, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(Dimens.Space12),
        ) {
            VideoThumbnail(v, Modifier.size(width = 128.dp, height = 72.dp))
            Column(Modifier.weight(1f)) {
                Text(v.title, style = MaterialTheme.pyusicText.rowTitle, color = MaterialTheme.colorScheme.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(videoFacts(v, if (showChannel) v.channel else null), style = MaterialTheme.pyusicText.rowSub, color = colors.dim, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (onRemove != null) TuiGlyphButton(Glyphs.CLEAR, stringResource(R.string.vd_remove_cd, v.title), onClick = onRemove)
    }
}

/** Large card, as in a video feed: wide thumbnail, then title and facts. The channel line opens its page. */
@Composable
fun VideoCard(v: VideoItem) {
    val colors = MaterialTheme.pyusic
    Column(Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenMargin).padding(bottom = Dimens.Space12)) {
        Column(Modifier.clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) { VideoEngine.play(v) }) {
            VideoThumbnail(v, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            Text(v.title, style = MaterialTheme.pyusicText.rowTitle, color = MaterialTheme.colorScheme.onBackground, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            Text(videoFacts(v), style = MaterialTheme.pyusicText.rowSub, color = colors.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (v.channel.isNotBlank()) {
            val open = v.channelId.isNotBlank()
            Row(
                Modifier.heightIn(min = Dimens.MinTouch)
                    .let { m -> if (open) m.clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) { VideoNav.open(ChannelItem(v.channelId, v.channel)) } else m },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimens.Space8),
            ) {
                Text(v.channel, style = MaterialTheme.pyusicText.rowSub, color = if (open) colors.accent else colors.dim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                if (open) Text(Glyphs.OPEN, style = MaterialTheme.pyusicText.rowSub, color = colors.accent)
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    val classic = isClassicStyle()
    Text(
        text, style = MaterialTheme.pyusicText.rowTitle, fontWeight = if (classic) FontWeight.Bold else null,
        color = if (classic) MaterialTheme.colorScheme.onBackground else MaterialTheme.pyusic.accent,
        modifier = modifier.padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space8).semantics { heading() },
    )
}

@Composable
fun LoadMore(loading: Boolean, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = Dimens.Space12), contentAlignment = Alignment.Center) {
        TuiButton(stringResource(R.string.vd_load_more), onClick, loading = loading)
    }
}
