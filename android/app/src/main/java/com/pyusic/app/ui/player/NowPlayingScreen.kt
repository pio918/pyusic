package com.pyusic.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.pyusic.app.R
import com.pyusic.app.playback.PlayerController
import com.pyusic.app.playback.PlayerState
import com.pyusic.app.playback.RepeatMode
import com.pyusic.app.ui.TrackActions
import com.pyusic.app.ui.components.CoverImage
import com.pyusic.app.ui.components.MenuItem
import com.pyusic.app.ui.components.PyusicMenu
import com.pyusic.app.ui.components.formatTime
import com.pyusic.app.ui.isFav
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.PyusicRect
import com.pyusic.app.ui.theme.pyusicShape
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiButton
import com.pyusic.app.ui.tui.TuiGlyphButton
import com.pyusic.app.ui.tui.TuiProgress
import com.pyusic.app.ui.tui.rememberTuiIndication
import kotlin.math.roundToInt

private const val SEEK_STEP_MS = 10_000L

/**
 * Full-screen player in TUI-touch style (docs/DESIGN-ANDROID.md 7.4). Swipe down or `⌄` collapses it. Queue, timer and
 * stream-mode sheets are drawn in this same window, above the content and below the snackbar.
 */
@Composable
fun NowPlayingScreen(
    state: PlayerState,
    player: PlayerController,
    actions: TrackActions,
    streamMode: String,
    onStreamMode: (String) -> Unit,
    snackbar: SnackbarHostState,
    onCollapse: () -> Unit,
) {
    val track = state.current
    val colors = MaterialTheme.pyusic
    val favs by actions.favOverrides.collectAsState()
    val downloads by actions.downloadStates.collectAsState()
    var showQueue by remember { mutableStateOf(false) }
    var showTimer by remember { mutableStateOf(false) }
    var showStream by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    // Dragging down follows the finger; on release it either slides the rest of the way out and THEN collapses, or
    // springs back. (Resetting the offset to 0 at release made the sheet jump up before the exit animation.)
    val dragY = remember { androidx.compose.animation.core.Animatable(0f) }
    val dragScope = rememberCoroutineScope()
    val reduceMotion = com.pyusic.app.ui.components.rememberReduceMotion()
    val closeAt = with(LocalDensity.current) { 120.dp.toPx() }
    val screenHeightPx = with(LocalDensity.current) { androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp.toPx() }
    if (track == null) { LaunchedEffect(Unit) { onCollapse() }; return }
    LaunchedEffect(track.id) { actions.watchDownloads(listOf(track.id)) }
    val isFav = track.isFav(favs)
    val downloaded = downloads[track.id] == "done"
    val durationMs = state.durationMs.takeIf { it > 0 } ?: (track.durationSec * 1000L)
    val known = durationMs > 0

    val win = com.pyusic.app.ui.adaptive.LocalWindowInfo.current
    val controls: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).padding(top = Dimens.Space8)) {
                    Text(track.title, style = MaterialTheme.pyusicText.nowTitle, color = MaterialTheme.colorScheme.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(track.channel, style = MaterialTheme.pyusicText.nowSub, color = colors.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TuiGlyphButton(
                    if (isFav) Glyphs.FAV_ON else Glyphs.FAV_OFF,
                    stringResource(if (isFav) R.string.cd_fav_on else R.string.cd_fav_off),
                    onClick = { actions.toggleFav(track) }, active = isFav,
                )
                TuiGlyphButton(Glyphs.ADD, stringResource(R.string.track_add_to_playlist), onClick = { actions.addToPlaylist(track) })
            }
            Spacer(Modifier.height(Dimens.Space8))
            SeekArea(state.positionMs, durationMs, known, player)
            Spacer(Modifier.height(Dimens.Space4))
            Controls(state, player)
            Spacer(Modifier.height(Dimens.Space12))
            Row(Modifier.fillMaxWidth().padding(bottom = Dimens.Space32), horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
                TuiButton(stringResource(R.string.player_radio), { actions.radio(track) }, Modifier.weight(1f))
                val timerText = if (state.sleepLeftMin > 0) stringResource(R.string.player_minutes, state.sleepLeftMin) else stringResource(R.string.player_off)
                val timerCd = stringResource(R.string.sb_timer_cd, timerText)
                TuiButton(timerText, { showTimer = true }, Modifier.weight(1f).semantics { contentDescription = timerCd }, glyph = Glyphs.SLEEP)
                val queueCd = pluralStringResource(R.plurals.player_queue_count, state.queue.size, state.queue.size)
                TuiButton(state.queue.size.toString(), { showQueue = true }, Modifier.weight(1f).semantics { contentDescription = queueCd }, glyph = Glyphs.QUEUE)
            }
            }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).offset { IntOffset(0, dragY.value.roundToInt().coerceAtLeast(0)) }) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = Dimens.Space24).draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { d -> dragScope.launch { dragY.snapTo((dragY.value + d).coerceAtLeast(0f)) } },
                onDragStopped = { velocity ->
                    dragScope.launch {
                        if (dragY.value > closeAt || velocity > 1800f) {
                            dragY.animateTo(screenHeightPx, androidx.compose.animation.core.tween(if (reduceMotion) 0 else 140))
                            onCollapse()
                        } else {
                            dragY.animateTo(0f, androidx.compose.animation.core.tween(if (reduceMotion) 0 else 160))
                        }
                    }
                },
            ),
        ) {
            // header: panel title, menu, collapse
            Row(Modifier.fillMaxWidth().height(Dimens.HeaderHeight), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    (if (com.pyusic.app.ui.theme.isClassicStyle()) "" else "┌ ") + stringResource(R.string.sb_now_playing_title) + (if (com.pyusic.app.ui.theme.isClassicStyle()) "" else " ┐"), style = MaterialTheme.pyusicText.panelTitle, color = colors.dim,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                Box {
                    TuiGlyphButton(Glyphs.MENU, stringResource(R.string.cd_menu), onClick = { menu = true })
                    PyusicMenu(
                        menu, { menu = false },
                        listOf(
                            MenuItem(stringResource(R.string.track_add_to_playlist), { actions.addToPlaylist(track) }, glyph = Glyphs.ADD),
                            if (downloaded) MenuItem(stringResource(R.string.track_remove_download), { actions.removeDownload(track) }, glyph = Glyphs.DOWNLOADED)
                            else MenuItem(stringResource(R.string.track_download), { actions.download(track) }, enabled = !track.dead, glyph = Glyphs.DOWNLOADING),
                            MenuItem(stringResource(R.string.sb_menu_timer), { showTimer = true }, glyph = Glyphs.SLEEP),
                            MenuItem(stringResource(R.string.sb_menu_stream), { showStream = true }),
                        ),
                    )
                }
                TuiGlyphButton(Glyphs.COLLAPSE, stringResource(R.string.cd_collapse), onClick = onCollapse)
            }
            if (win.sideBySidePlayer) {
                // landscape / wide: cover on the left, title, seek bar and controls on the right (scrolls if the window is short)
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.Space24)) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        CoverImage(track, minOf(maxWidth, maxHeight, Dimens.NowPlayingMaxCover), modifier = classicCoverShadow(), dimmed = track.dead)
                    }
                    Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) { controls() }
                }
            } else {
                // cover takes the flexible space: square, up to 360 dp, never below 200 dp
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val side = minOf(maxWidth, maxHeight, Dimens.NowPlayingMaxCover).coerceAtLeast(minOf(200.dp, maxWidth))
                CoverImage(track, side, modifier = classicCoverShadow(), dimmed = track.dead)
            }
                Spacer(Modifier.height(Dimens.Space16))
                controls()
            }
}
        QueueSheet(showQueue, state, player, actions) { showQueue = false }
        TimerSheet(showTimer, state.sleepLeftMin, player::setSleepTimer) { showTimer = false }
        StreamModeSheet(showStream, streamMode, onStreamMode) { showStream = false }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}

/** Classic style: soft shadow under the big cover (nothing in the TUI styles). */
@Composable
private fun classicCoverShadow(): Modifier =
    if (com.pyusic.app.ui.theme.isClassicStyle()) Modifier.shadow(12.dp, androidx.compose.foundation.shape.RoundedCornerShape(24.dp)) else Modifier

/** Character progress bar (seek on tap/drag, applied on release) with elapsed and remaining time under it. */
@Composable
private fun SeekArea(positionMs: Long, durationMs: Long, known: Boolean, player: PlayerController) {
    val colors = MaterialTheme.pyusic
    var drag by remember { mutableStateOf<Float?>(null) }
    val fraction = drag ?: if (known) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val curMs = if (known) (fraction * durationMs).toLong() else positionMs
    val desc = if (known) stringResource(R.string.cd_position, formatTime(curMs / 1000), formatTime(durationMs / 1000))
        else stringResource(R.string.player_duration_unknown)
    val back = stringResource(R.string.sb_back10)
    val forward = stringResource(R.string.sb_fwd10)
    TuiProgress(
        fraction, desc,
        Modifier.semantics {
            if (known) customActions = listOf(
                CustomAccessibilityAction(back) { player.seekTo((curMs - SEEK_STEP_MS).coerceAtLeast(0)); true },
                CustomAccessibilityAction(forward) { player.seekTo((curMs + SEEK_STEP_MS).coerceAtMost(durationMs)); true },
            )
        },
        interactive = known,
        onSeek = { drag = it },
        onSeekFinished = { drag?.let { f -> player.seekTo((f * durationMs).toLong()) }; drag = null },
    )
    Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
        Text(formatTime(curMs / 1000), style = MaterialTheme.pyusicText.time, color = colors.dim)
        Spacer(Modifier.weight(1f))
        Text(if (known) "-" + formatTime((durationMs - curMs) / 1000) else "--:--", style = MaterialTheme.pyusicText.time, color = colors.dim)
    }
}

@Composable
private fun Controls(state: PlayerState, player: PlayerController) {
    val colors = MaterialTheme.pyusic
    val on = stringResource(R.string.player_on)
    val off = stringResource(R.string.player_off)
    val repeatState = when (state.repeat) {
        RepeatMode.OFF -> off
        RepeatMode.ALL -> stringResource(R.string.player_repeat_all)
        RepeatMode.ONE -> stringResource(R.string.player_repeat_one)
    }
    val playDesc = when {
        state.loading -> stringResource(R.string.player_loading)
        state.isPlaying -> stringResource(R.string.cd_pause)
        else -> stringResource(R.string.cd_play)
    }
    Row(Modifier.fillMaxWidth().padding(vertical = Dimens.Space12), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        ControlButton(Glyphs.SHUFFLE, stringResource(R.string.cd_shuffle), player::toggleShuffle, active = state.shuffle, stateText = if (state.shuffle) on else off)
        ControlButton(Glyphs.PREV, stringResource(R.string.cd_prev), player::previous)
        ControlButton(
            if (state.loading) Glyphs.ELLIPSIS else if (state.isPlaying) Glyphs.PAUSE else Glyphs.PLAY, playDesc, player::toggle,
            width = Dimens.PlayButtonWidth, height = 56.dp, style = MaterialTheme.pyusicText.glyphLarge, color = colors.accent, border = Dimens.Border, borderColor = colors.accent,
        )
        ControlButton(Glyphs.NEXT, stringResource(R.string.cd_next), player::next)
        ControlButton(
            if (state.repeat == RepeatMode.ONE) Glyphs.REPEAT_ONE else Glyphs.REPEAT, stringResource(R.string.cd_repeat), player::cycleRepeat,
            active = state.repeat != RepeatMode.OFF, stateText = repeatState,
        )
    }
}

/** Bordered glyph control. Active toggles get a 2 dp accent border (not colour alone). */
@Composable
private fun ControlButton(
    glyph: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 56.dp,
    height: Dp = Dimens.MinTouch,
    style: TextStyle = MaterialTheme.pyusicText.glyphMid,
    active: Boolean = false,
    stateText: String? = null,
    color: Color = Color.Unspecified,
    border: Dp = 0.dp,
    borderColor: Color = Color.Unspecified,
) {
    val colors = MaterialTheme.pyusic
    val tint = when { color != Color.Unspecified -> color; active -> colors.accent; else -> MaterialTheme.colorScheme.onBackground }
    val classic = com.pyusic.app.ui.theme.isClassicStyle()
    if (classic) {
        // classic: plain icons, the play button is a big filled round one
        val icon = com.pyusic.app.ui.classic.classicIconFor(glyph)
        val big = border > 0.dp
        val bg = if (big) Modifier.size(72.dp).background(colors.accent, androidx.compose.foundation.shape.CircleShape) else Modifier.size(width.coerceAtMost(56.dp), height.coerceAtLeast(Dimens.MinTouch))
        Box(
            modifier.size(if (big) 72.dp else maxOf(width, Dimens.MinTouch), if (big) 72.dp else maxOf(height, Dimens.MinTouch)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                bg.clip(androidx.compose.foundation.shape.CircleShape)
                    .clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null, onClick = onClick)
                    .semantics { contentDescription = description; if (stateText != null) stateDescription = stateText },
                contentAlignment = Alignment.Center,
            ) {
                val ic = if (big) colors.onAccent else tint
                if (icon != null) com.pyusic.app.ui.classic.ClassicIconView(icon, ic, Modifier.clearAndSetSemantics { }, if (big) 36.dp else 28.dp)
                else Text(glyph, style = style, color = ic, maxLines = 1, softWrap = false, modifier = Modifier.clearAndSetSemantics { })
            }
        }
        return
    }
    val btnShape = pyusicShape(10.dp)
    val frame = when { active -> Dimens.FocusBorder to colors.accent; border > 0.dp -> border to borderColor; else -> 0.dp to Color.Transparent }
    Box(
        modifier.size(width, height)
            .let { if (frame.first > 0.dp) it.border(frame.first, frame.second, btnShape) else it }
            .clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null, onClick = onClick)
            .semantics { contentDescription = description; if (stateText != null) stateDescription = stateText },
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, style = style, color = tint, maxLines = 1, softWrap = false, modifier = Modifier.clearAndSetSemantics { })
    }
}
