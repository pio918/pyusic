package com.pyusic.app.ui.video

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import com.pyusic.app.ui.components.rememberReduceMotion
import com.pyusic.app.video.VideoItem
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import com.pyusic.app.AppGraph
import com.pyusic.app.R
import com.pyusic.app.video.ChannelItem
import com.pyusic.app.video.VideoNav
import com.pyusic.app.ui.components.PyusicSheet
import com.pyusic.app.ui.components.formatTime
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.isClassicStyle
import com.pyusic.app.ui.theme.isSoftStyle
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicShape
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiButton
import com.pyusic.app.ui.tui.TuiCheckbox
import com.pyusic.app.ui.tui.TuiGlyphButton
import com.pyusic.app.ui.tui.TuiProgress
import com.pyusic.app.ui.tui.rememberTuiIndication
import com.pyusic.app.video.VideoEngine
import com.pyusic.app.video.VideoSheet
import com.pyusic.app.video.VideoUi

private val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
private const val STEP_MS = 10_000L

private fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

private fun speedLabel(speed: Float) = (if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()) + "x"

/** The picture itself, or the thumbnail and a word about what is going on. */
@Composable
private fun Picture(ui: VideoUi, modifier: Modifier) {
    val player by VideoEngine.player.collectAsStateWithLifecycle()
    val item = ui.current ?: return
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        if (!ui.audioOnly && !ui.loading && ui.error == null) AndroidView(
            factory = { PlayerView(it).apply { useController = false; setShutterBackgroundColor(android.graphics.Color.BLACK) } },
            update = { it.player = player; it.keepScreenOn = ui.playing },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        ).also { Box(Modifier.fillMaxSize().pointerInput(Unit) {}) } else {
            VideoThumbnail(item, Modifier.fillMaxSize(), showDuration = false)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)))
        }
        val message = when {
            ui.error != null -> stringResource(R.string.vd_cannot_play)
            ui.loading || ui.buffering -> stringResource(R.string.vd_loading)
            ui.audioOnly -> stringResource(R.string.vd_audio_only_note)
            else -> null
        }
        if (message != null) Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(Dimens.Space16)) {
            Text(message, style = MaterialTheme.pyusicText.body, color = Color.White, textAlign = TextAlign.Center)
            if (ui.error != null) TuiButton(stringResource(R.string.sc_retry), onClick = { VideoEngine.retry() }, primary = true, modifier = Modifier.padding(top = Dimens.Space8))
        }
    }
}

@Composable
private fun SeekBar(ui: VideoUi) {
    var drag by remember { mutableFloatStateOf(-1f) }
    val duration = ui.durationMs.coerceAtLeast(0)
    val fraction = if (drag >= 0f) drag else if (duration > 0) ui.positionMs.toFloat() / duration else 0f
    val position = formatTime((if (drag >= 0f) (drag * duration).toLong() else ui.positionMs) / 1000)
    val total = if (duration > 0) formatTime(duration / 1000) else "--:--"
    Column {
        TuiProgress(
            fraction, stringResource(R.string.vd_position_cd, position, total), interactive = duration > 0,
            onSeek = { drag = it },
            onSeekFinished = { if (drag >= 0f) VideoEngine.seekTo((drag * duration).toLong()); drag = -1f },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(position, style = MaterialTheme.pyusicText.label, color = MaterialTheme.pyusic.dim)
            Text(total, style = MaterialTheme.pyusicText.label, color = MaterialTheme.pyusic.dim)
        }
    }
}

@Composable
private fun Transport(ui: VideoUi) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.Space12, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        TuiButton(stringResource(R.string.vd_back10), onClick = { VideoEngine.seekBy(-STEP_MS) })
        TuiGlyphButton(
            if (ui.playing) Glyphs.PAUSE else Glyphs.PLAY,
            stringResource(if (ui.playing) R.string.player_pause else R.string.player_play),
            onClick = { VideoEngine.toggle() }, size = 64.dp, style = MaterialTheme.pyusicText.glyphMid,
        )
        TuiButton(stringResource(R.string.vd_forward10), onClick = { VideoEngine.seekBy(STEP_MS) })
    }
}

@Composable
private fun qualityLabel(ui: VideoUi): String = when {
    ui.chosen > 0 -> stringResource(R.string.vd_quality_fixed, ui.qualities.filter { it.lines <= ui.chosen }.maxOfOrNull { it.lines } ?: ui.chosen)
    ui.playingLines > 0 && !ui.audioOnly -> stringResource(R.string.vd_quality_auto_at, ui.playingLines)
    else -> stringResource(R.string.vd_quality_auto)
}

/** The expanded player, over the whole app. */
@Composable
fun VideoPlayerScreen() {
    val ui by VideoEngine.state.collectAsStateWithLifecycle()
    val expanded by VideoEngine.expanded.collectAsStateWithLifecycle()
    val fullscreen by VideoEngine.fullscreen.collectAsStateWithLifecycle()
    val sheet by VideoEngine.sheet.collectAsStateWithLifecycle()
    val item = ui.current
    FullscreenEffect(expanded && fullscreen && item != null)
    val reduce = rememberReduceMotion()
    // same movement as the music player: up from the bottom, and back down
    AnimatedVisibility(
        visible = expanded && item != null,
        enter = if (reduce) fadeIn(tween(200)) else slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it },
        exit = if (reduce) fadeOut(tween(200)) else slideOutVertically(tween(300, easing = FastOutSlowInEasing)) { it },
    ) {
        if (item != null) Expanded(ui, item, fullscreen, sheet, reduce)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Expanded(ui: VideoUi, item: VideoItem, fullscreen: Boolean, sheet: VideoSheet?, reduce: Boolean) {
    BackHandler { if (VideoEngine.fullscreen.value) VideoEngine.fullscreen.value = false else VideoEngine.expanded.value = false }
    val colors = MaterialTheme.pyusic
    // dragging down follows the finger; on release it slides the rest of the way out and collapses, or springs back
    val dragY = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val closeAt = with(LocalDensity.current) { 120.dp.toPx() }
    val screenPx = with(LocalDensity.current) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    val swipeDown = Modifier.draggable(
        orientation = Orientation.Vertical,
        state = rememberDraggableState { d -> scope.launch { dragY.snapTo((dragY.value + d).coerceAtLeast(0f)) } },
        onDragStopped = { velocity ->
            scope.launch {
                if (dragY.value > closeAt || velocity > 1800f) {
                    dragY.animateTo(screenPx, tween(if (reduce) 0 else 140))
                    VideoEngine.expanded.value = false
                } else dragY.animateTo(0f, tween(if (reduce) 0 else 160))
            }
        },
    )
    Box(
        Modifier.fillMaxSize().offset { IntOffset(0, dragY.value.roundToInt()) }
            .clickable(indication = null, interactionSource = null, onClick = {}),   // nothing below gets taps
    ) {
        val scroll = rememberScrollState()
        if (fullscreen) Fullscreen(ui) else Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding().then(swipeDown),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TuiGlyphButton(Glyphs.COLLAPSE, stringResource(R.string.cd_collapse), onClick = { VideoEngine.expanded.value = false })
                Box(Modifier.weight(1f))
                TuiGlyphButton(Glyphs.CLEAR, stringResource(R.string.vd_stop), onClick = { VideoEngine.stop() })
            }
            // the picture keeps its place while the controls below scroll; vertical videos are letterboxed
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Picture(ui, Modifier.widthIn(max = 640.dp).fillMaxWidth().aspectRatio(ui.aspect.coerceIn(1.4f, 2.4f)))
            }
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll, enabled = scroll.maxValue > 0).padding(horizontal = Dimens.Space16, vertical = Dimens.Space12),
                verticalArrangement = Arrangement.spacedBy(Dimens.Space12),
            ) {
                Column {
                    Text(item.title, style = MaterialTheme.pyusicText.rowTitle, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                    val facts = videoFacts(item)
                    if (facts.isNotEmpty()) Text(facts, style = MaterialTheme.pyusicText.rowSub, color = colors.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val open = item.channelId.isNotBlank()
                    if (item.channel.isNotBlank()) Row(
                        Modifier.heightIn(min = Dimens.MinTouch).let { m ->
                            if (open) m.clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) {
                                VideoNav.open(ChannelItem(item.channelId, item.channel))
                                AppGraph.setVideoMode(true)
                                VideoEngine.expanded.value = false
                            } else m
                        },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Dimens.Space8),
                    ) {
                        Text(item.channel, style = MaterialTheme.pyusicText.body, color = if (open) colors.accent else colors.dim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false))
                        if (open) Text(Glyphs.OPEN, style = MaterialTheme.pyusicText.body, color = colors.accent)
                    }
                }
                SeekBar(ui)
                Transport(ui)
                FlowRow(
                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.Space8, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(Dimens.Space8),
                ) {
                    TuiButton(qualityLabel(ui), onClick = { VideoEngine.sheet.value = VideoSheet.Quality }, enabled = !ui.audioOnly)
                    TuiButton(stringResource(R.string.vd_speed, speedLabel(ui.speed)), onClick = { VideoEngine.sheet.value = VideoSheet.Speed })
                    TuiButton(stringResource(R.string.vd_fullscreen), onClick = { VideoEngine.fullscreen.value = true }, enabled = !ui.audioOnly)
                }
                Column {
                    TuiCheckbox(ui.audioOnly, { VideoEngine.setAudioOnly(it) }, stringResource(R.string.vd_audio_only),
                        description = stringResource(R.string.vd_audio_only_desc))
                    if (ui.audioOnly && item.channel.isNotBlank()) TuiCheckbox(
                        ui.channelAudioOnly, { VideoEngine.setChannelAudioOnly(it) }, stringResource(R.string.vd_always_channel, item.channel),
                    )
                }
            }
        }
        QualitySheet(ui, sheet == VideoSheet.Quality)
        SpeedSheet(ui, sheet == VideoSheet.Speed)
    }
}

/** Landscape, no system bars; a tap shows or hides the controls. */
@Composable
private fun Fullscreen(ui: VideoUi) {
    var controls by remember { mutableStateOf(true) }
    LaunchedEffect(controls, ui.playing) { if (controls && ui.playing) { kotlinx.coroutines.delay(4_000); controls = false } }
    Box(Modifier.fillMaxSize().background(Color.Black).clickable(indication = null, interactionSource = null) { controls = !controls }) {
        Picture(ui, Modifier.fillMaxSize())
        if (controls) Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(MaterialTheme.colorScheme.background.copy(alpha = 0.88f))
                .safeDrawingPadding().padding(horizontal = Dimens.Space16, vertical = Dimens.Space8),
        ) {
            Text(ui.current?.title.orEmpty(), style = MaterialTheme.pyusicText.rowSub, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SeekBar(ui)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.Space12), verticalAlignment = Alignment.CenterVertically) {
                TuiButton(qualityLabel(ui), onClick = { VideoEngine.sheet.value = VideoSheet.Quality })
                Box(Modifier.weight(1f)) { Transport(ui) }
                TuiButton(stringResource(R.string.vd_exit_fullscreen), onClick = { VideoEngine.fullscreen.value = false })
            }
        }
    }
}

@Composable
private fun FullscreenEffect(on: Boolean) {
    val activity = LocalContext.current.activity() ?: return
    DisposableEffect(on) {
        val window = activity.window
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (on && !activity.isChangingConfigurations) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                bars.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}

/**
 * One choice of a sheet: marker, name (with an optional tag such as HD) and a note on the right; the chosen row is
 * filled. Pure draws `(•)`, soft and classic a rounded row.
 */
@Composable
private fun ChoiceRow(selected: Boolean, name: String, onSelect: () -> Unit, tag: String? = null, note: String? = null) {
    val colors = MaterialTheme.pyusic
    val classic = isClassicStyle()
    val shape = if (classic) RoundedCornerShape(14.dp) else pyusicShape(10.dp)
    val fill = if (selected) colors.accent.copy(alpha = if (classic || isSoftStyle()) 0.22f else 0.14f) else Color.Transparent
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).background(fill, shape)
            .let { if (selected && !classic) it.border(Dimens.Border, colors.accent, shape) else it }
            .selectable(selected, role = Role.RadioButton, indication = rememberTuiIndication(), interactionSource = null, onClick = onSelect)
            .heightIn(min = 52.dp).padding(horizontal = Dimens.Space12, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Space12),
    ) {
        if (classic) Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            if (selected) com.pyusic.app.ui.classic.ClassicIconView(com.pyusic.app.ui.classic.ClassicIcon.Check, colors.accent, size = 22.dp)
        } else com.pyusic.app.ui.classic.GlyphText(if (selected) Glyphs.RADIO_ON else Glyphs.RADIO_OFF, MaterialTheme.pyusicText.body, if (selected) colors.accent else colors.dim)
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
            Text(name, style = MaterialTheme.pyusicText.body, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onBackground, maxLines = 1)
            if (tag != null) Text(tag, style = MaterialTheme.pyusicText.label, color = colors.accent, maxLines = 1,
                modifier = Modifier.border(Dimens.Border, colors.accent.copy(alpha = 0.6f), pyusicShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
        }
        if (note != null) Text(note, style = MaterialTheme.pyusicText.rowSub, color = colors.dim, textAlign = TextAlign.End, maxLines = 2)
    }
}

/** Data used per hour at a peak bitrate, as "650 MB/h" or "1.2 GB/h". */
@Composable
private fun perHour(bitrate: Int): String? {
    if (bitrate <= 0) return null
    val mb = bitrate / 8.0 * 3600 / 1_000_000
    return if (mb >= 1000) stringResource(R.string.vd_gb_hour, "%.1f".format(mb / 1000)) else stringResource(R.string.vd_mb_hour, mb.toInt())
}

@Composable
private fun SheetColumn(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth(), content = content)

@Composable
private fun QualitySheet(ui: VideoUi, visible: Boolean) {
    val close = { VideoEngine.sheet.value = null }
    PyusicSheet(visible, close, stringResource(R.string.vd_quality)) {
        SheetColumn {
            ChoiceRow(ui.chosen == 0, stringResource(R.string.vd_auto), { VideoEngine.setQuality(0); close() }, note = stringResource(R.string.vd_auto_note))
            ui.qualities.forEach { q ->
                val tag = when { q.lines >= 1080 -> "FHD"; q.lines >= 720 -> "HD"; else -> null }
                ChoiceRow(ui.chosen == q.lines, "${q.lines}p", { VideoEngine.setQuality(q.lines); close() }, tag, perHour(q.bitrate))
            }
            if (ui.qualities.isNotEmpty()) Text(stringResource(R.string.vd_data_note), style = MaterialTheme.pyusicText.label, color = MaterialTheme.pyusic.dim,
                modifier = Modifier.padding(top = Dimens.Space8))
        }
    }
}

@Composable
private fun SpeedSheet(ui: VideoUi, visible: Boolean) {
    val close = { VideoEngine.sheet.value = null }
    PyusicSheet(visible, close, stringResource(R.string.vd_speed_title)) {
        SheetColumn { SPEEDS.forEach { s -> ChoiceRow(ui.speed == s, speedLabel(s), { VideoEngine.setSpeed(s); close() }) } }
    }
}

/** The bar above the navigation while a video is loaded: tap to reopen, play/pause, stop. */
@Composable
fun VideoMiniPlayer(ui: VideoUi) {
    val item = ui.current ?: return
    val colors = MaterialTheme.pyusic
    val classic = isClassicStyle()
    val shape = pyusicShape(if (classic) 16.dp else 10.dp)
    var lifted by remember { mutableFloatStateOf(0f) }
    Row(
        Modifier.fillMaxWidth()
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { d -> lifted += d },
                onDragStarted = { lifted = 0f },
                onDragStopped = { velocity -> if (lifted < -40f || velocity < -900f) VideoEngine.expanded.value = true },
            )
            .padding(horizontal = if (classic || isSoftStyle()) 8.dp else 0.dp)
            .background(colors.panel, shape).let { if (classic) it else it.border(Dimens.Border, colors.frame, shape) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = 56.dp)
                .clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) { VideoEngine.expanded.value = true }
                .padding(horizontal = Dimens.Space8, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.Space12),
        ) {
            VideoThumbnail(item, Modifier.size(width = 72.dp, height = 41.dp), showDuration = false)
            Column(Modifier.weight(1f)) {
                Text(item.title, style = MaterialTheme.pyusicText.rowTitle, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.channel, style = MaterialTheme.pyusicText.rowSub, color = colors.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        TuiGlyphButton(
            if (ui.playing) Glyphs.PAUSE else Glyphs.PLAY, stringResource(if (ui.playing) R.string.player_pause else R.string.player_play),
            onClick = { VideoEngine.toggle() },
        )
        TuiGlyphButton(Glyphs.CLEAR, stringResource(R.string.vd_stop), onClick = { VideoEngine.stop() })
    }
}
