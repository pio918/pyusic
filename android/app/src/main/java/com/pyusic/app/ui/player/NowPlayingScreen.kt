package com.pyusic.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.LocalDensity
import com.pyusic.app.playback.PlayerController
import com.pyusic.app.playback.PlayerState
import com.pyusic.app.playback.RepeatMode
import com.pyusic.app.ui.TrackActions
import com.pyusic.app.ui.components.CoverImage
import com.pyusic.app.ui.components.formatTime
import com.pyusic.app.ui.isFav
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import kotlin.math.roundToInt

/** Full-screen player. Swipe down or ⌄ collapses it. */
@OptIn(ExperimentalMaterial3Api::class)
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
    val favs by actions.favOverrides.collectAsState()
    var showQueue by remember { mutableStateOf(false) }
    var showTimer by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val closeAt = with(LocalDensity.current) { 120.dp.toPx() }
    if (track == null) { LaunchedEffect(Unit) { onCollapse() }; return }
    val isFav = track.isFav(favs)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        modifier = Modifier.offset { IntOffset(0, dragY.roundToInt().coerceAtLeast(0)) },
    ) { pad ->
      Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.padding(pad).fillMaxSize().padding(horizontal = Dimens.Space24).draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { dragY += it },
                onDragStopped = { if (dragY > closeAt || it > 1800f) onCollapse(); dragY = 0f },
            ),
        ) {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCollapse, Modifier.size(Dimens.MinTouch)) { Icon(Icons.Filled.KeyboardArrowDown, "Comprimi il player") }
                Spacer(Modifier.weight(1f))
                if (state.sleepLeftMin > 0) AssistChip(onClick = { showTimer = true }, label = { Text("${state.sleepLeftMin} min") }, leadingIcon = { Icon(Icons.Filled.Bedtime, null, Modifier.size(18.dp)) })
                IconButton(onClick = { showSettings = true }, Modifier.size(Dimens.MinTouch)) { Icon(Icons.Filled.MoreVert, "Impostazioni di riproduzione") }
            }
            // cover takes the flexible space: square, up to 360dp, never below 200dp
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val side = minOf(maxWidth, maxHeight, Dimens.NowPlayingMaxCover).coerceAtLeast(minOf(200.dp, maxWidth))
                CoverImage(track, side, MaterialTheme.shapes.medium)
            }
            Spacer(Modifier.height(Dimens.Space16))
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.pyusicText.nowPlayingTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(track.channel, style = MaterialTheme.pyusicText.nowPlayingArtist, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(
                    onClick = { actions.toggleFav(track) }, Modifier.size(Dimens.MinTouch).semantics { stateDescription = if (isFav) "nei preferiti" else "non nei preferiti" },
                ) {
                    Icon(
                        if (isFav) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        if (isFav) "Rimuovi dai preferiti" else "Aggiungi ai preferiti",
                        tint = if (isFav) MaterialTheme.pyusic.favorite else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            SeekBar(state.positionMs, state.durationMs.takeIf { it > 0 } ?: (track.durationSec * 1000L), player::seekTo)
            Controls(state, player)
            Row(Modifier.fillMaxWidth().padding(bottom = Dimens.Space8), horizontalArrangement = Arrangement.SpaceEvenly) {
                ActionButton(Icons.Filled.Radio, "Radio") { actions.radio(track) }
                ActionButton(Icons.Filled.Bedtime, if (state.sleepLeftMin > 0) "Timer ${state.sleepLeftMin} min" else "Timer") { showTimer = true }
                ActionButton(Icons.Filled.QueueMusic, "Coda") { showQueue = true }
            }
        }
        QueuePanel(showQueue, state, player, actions, onDismiss = { showQueue = false })
      }
    }
    if (showTimer) SleepTimerSheet(state.sleepLeftMin, player::setSleepTimer) { showTimer = false }
    if (showSettings) PlaybackSettingsSheet(streamMode, onStreamMode, state.sleepLeftMin, { showSettings = false; showTimer = true }) { showSettings = false }
}

@Composable
private fun ActionButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, Modifier.heightIn(min = Dimens.MinTouch)) {
        Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(Dimens.Space8)); Text(label)
    }
}

@Composable
private fun SeekBar(positionMs: Long, durationMs: Long, onSeek: (Long) -> Unit) {
    val known = durationMs > 0
    var drag by remember { mutableStateOf<Float?>(null) }
    val shown = drag ?: if (known) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val curMs = if (known) (shown * durationMs).toLong() else positionMs
    val desc = if (known) "${formatTime(curMs / 1000)} di ${formatTime(durationMs / 1000)}" else "durata sconosciuta"
    Column {
        Slider(
            value = shown, onValueChange = { drag = it },
            onValueChangeFinished = { drag?.let { onSeek((it * durationMs).toLong()) }; drag = null },
            enabled = known,
            modifier = Modifier.fillMaxWidth().heightIn(min = Dimens.SeekTouchHeight).semantics { contentDescription = "Posizione"; stateDescription = desc },
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.Space4)) {
            Text(formatTime(curMs / 1000), style = MaterialTheme.pyusicText.time, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(if (known) "-" + formatTime((durationMs - curMs) / 1000) else "--:--", style = MaterialTheme.pyusicText.time, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Controls(state: PlayerState, player: PlayerController) {
    Row(Modifier.fillMaxWidth().padding(vertical = Dimens.Space8), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        ToggleIcon(state.shuffle, Icons.Filled.Shuffle, "Casuale", if (state.shuffle) "attivo" else "spento", player::toggleShuffle)
        IconButton(onClick = player::previous, Modifier.size(Dimens.MinTouch)) { Icon(Icons.Filled.SkipPrevious, "Brano precedente", Modifier.size(32.dp)) }
        FilledIconButton(
            onClick = player::toggle, Modifier.size(Dimens.PlayButton), shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer),
        ) {
            if (state.loading) CircularProgressIndicator(Modifier.size(24.dp).semantics { contentDescription = "Caricamento" }, strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimaryContainer)
            else Icon(if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (state.isPlaying) "Pausa" else "Riproduci", Modifier.size(40.dp))
        }
        IconButton(onClick = player::next, Modifier.size(Dimens.MinTouch)) { Icon(Icons.Filled.SkipNext, "Brano successivo", Modifier.size(32.dp)) }
        ToggleIcon(
            state.repeat != RepeatMode.OFF, if (state.repeat == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat, "Ripeti",
            when (state.repeat) { RepeatMode.OFF -> "spento"; RepeatMode.ALL -> "tutti i brani"; RepeatMode.ONE -> "un brano" }, player::cycleRepeat,
        )
    }
}

/** Shuffle/repeat: on = primary colour + tonal background (never colour alone). */
@Composable
private fun ToggleIcon(on: Boolean, icon: ImageVector, label: String, stateText: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(Dimens.MinTouch).semantics { stateDescription = stateText },
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
            contentColor = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    ) { Icon(icon, label) }
}
