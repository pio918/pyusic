package com.pyusic.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pyusic.app.R
import com.pyusic.app.playback.PlayerController
import com.pyusic.app.playback.PlayerState
import com.pyusic.app.ui.components.CoverImage
import com.pyusic.app.ui.components.formatTime
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiGlyphButton
import kotlin.math.abs

/**
 * Persistent mini player (56 dp + 2 dp progress line on top). Tap or swipe up opens the player, swipe left/right = next/previous
 * (also offered as TalkBack custom actions). Buttons are 48 dp.
 */
@Composable
fun MiniPlayer(state: PlayerState, player: PlayerController, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val track = state.current ?: return
    val colors = MaterialTheme.pyusic
    val duration = state.durationMs.takeIf { it > 0 } ?: (track.durationSec * 1000L)
    val progress = if (duration > 0) (state.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val swipeThreshold = with(LocalDensity.current) { 48.dp.toPx() }
    val openPlayer = stringResource(R.string.player_open_player)
    val nextTrack = stringResource(R.string.player_next_track)
    val previousTrack = stringResource(R.string.player_previous_track)
    val sub = buildString {
        append(track.channel)
        if (duration > 0) {
            if (isNotEmpty()) append(" ${Glyphs.SEPARATOR} ")
            append(formatTime(state.positionMs / 1000)).append('/').append(formatTime(duration / 1000))
        }
    }
    val soft = com.pyusic.app.ui.theme.isSoftStyle()
    val classic = com.pyusic.app.ui.theme.isClassicStyle()
    val barShape = if (soft) androidx.compose.foundation.shape.RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp) else androidx.compose.ui.graphics.RectangleShape
    Column(modifier.fillMaxWidth().let { if (classic) it.shadow(8.dp, barShape) else it }.clip(barShape).background(colors.panelDark)) {
        if (!soft) Box(Modifier.fillMaxWidth().height(Dimens.Border).background(colors.frame))
        Box(Modifier.fillMaxWidth().height(Dimens.MiniProgressHeight).background(if (classic) colors.frame.copy(alpha = 0.5f) else colors.frame).clearAndSetSemantics { }) {
            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(colors.accent))
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (classic) 64.dp else Dimens.MiniPlayerHeight).height(androidx.compose.foundation.layout.IntrinsicSize.Min)
                .pointerInput(Unit) {
                    var dx = 0f; var dy = 0f
                    detectDragGestures(
                        onDragStart = { dx = 0f; dy = 0f },
                        onDrag = { c, d -> c.consume(); dx += d.x; dy += d.y },
                        onDragEnd = {
                            when {
                                dy < -swipeThreshold && abs(dy) > abs(dx) -> onOpen()
                                dx > swipeThreshold && abs(dx) > abs(dy) -> player.previous()
                                dx < -swipeThreshold && abs(dx) > abs(dy) -> player.next()
                            }
                        },
                    )
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).fillMaxHeight()
                    .clickable(onClickLabel = openPlayer, onClick = onOpen)
                    .semantics { customActions = listOf(
                        CustomAccessibilityAction(nextTrack) { player.next(); true },
                        CustomAccessibilityAction(previousTrack) { player.previous(); true },
                    ) }
                    .padding(start = Dimens.ScreenMargin),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverImage(track, if (classic) 48.dp else Dimens.MiniCover)
                Spacer(Modifier.width(Dimens.Space12))
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.pyusicText.rowTitle, fontWeight = if (classic) androidx.compose.ui.text.font.FontWeight.Bold else null, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(sub, style = MaterialTheme.pyusicText.rowSub, color = colors.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            PlayPauseButton(state, player::toggle)
            TuiGlyphButton(Glyphs.NEXT, nextTrack, onClick = player::next)
        }
    }
}

/** Play/pause glyph button (48 dp); while loading the glyph becomes `…`. */
@Composable
fun PlayPauseButton(state: PlayerState, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val loading = stringResource(R.string.player_loading)
    val desc = when {
        state.loading -> loading
        state.isPlaying -> stringResource(R.string.player_pause)
        else -> stringResource(R.string.player_play)
    }
    TuiGlyphButton(
        when { state.loading -> Glyphs.ELLIPSIS; state.isPlaying -> Glyphs.PAUSE; else -> Glyphs.PLAY },
        desc, onClick = onToggle, modifier = modifier,
    )
}
