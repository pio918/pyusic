package com.pyusic.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pyusic.app.data.Track
import com.pyusic.app.ui.TrackActions
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText

/** Three bars; animated only while [animate] (and animations are allowed), static otherwise. */
@Composable
fun Equalizer(animate: Boolean, color: Color, modifier: Modifier = Modifier) {
    val reduce = rememberReduceMotion()
    val heights = if (animate && !reduce) {
        val t = rememberInfiniteTransition(label = "eq")
        List(3) { i ->
            t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(450 + i * 130, easing = LinearEasing), RepeatMode.Reverse), label = "bar$i").value
        }
    } else listOf(0.5f, 0.9f, 0.65f)
    Box(modifier.size(24.dp).drawBehind {
        val w = size.width / 5
        heights.forEachIndexed { i, h ->
            val bh = size.height * 0.8f * h
            drawRoundRect(color, Offset(w * (1 + i * 1.5f) - w / 2, size.height * 0.9f - bh), Size(w, bh), CornerRadius(w / 2))
        }
    })
}

/** Items of the track ⋮ menu. Dead tracks only offer removing from favorites. */
@Composable
fun TrackMenu(track: Track, isFav: Boolean, expanded: Boolean, onDismiss: () -> Unit, actions: TrackActions, onPlay: () -> Unit) {
    DropdownMenu(expanded, onDismiss) {
        @Composable fun item(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, run: () -> Unit) =
            DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, null) }, onClick = { onDismiss(); run() })
        if (!track.dead) {
            item("Riproduci", Icons.Filled.PlayArrow, onPlay)
            item("Riproduci dopo", Icons.Filled.SkipNext) { actions.playNext(track) }
            item("Aggiungi alla coda", Icons.Filled.QueueMusic) { actions.enqueue(track) }
        }
        if (!track.dead || isFav) item(
            if (isFav) "Rimuovi dai preferiti" else "Aggiungi ai preferiti",
            if (isFav) Icons.Filled.Star else Icons.Outlined.StarBorder,
        ) { actions.toggleFav(track) }
        if (!track.dead) item("Avvia radio", Icons.Filled.Radio) { actions.radio(track) }
    }
}

/**
 * One track row (min 72dp). [rank] is shown for search results; [showStar] adds the favorite star (playlists).
 * Swipe right = play next, swipe left = favorite (shortcuts: the same actions are in the ⋮ menu and TalkBack actions).
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TrackRow(
    track: Track,
    isFav: Boolean,
    isCurrent: Boolean,
    isPlaying: Boolean,
    actions: TrackActions,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rank: Int? = null,
    showStar: Boolean = false,
) {
    var menu by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val playingColor = MaterialTheme.pyusic.playing
    val dead = track.dead
    val titleColor = when { dead -> MaterialTheme.pyusic.dead; isCurrent -> playingColor; else -> MaterialTheme.colorScheme.onSurface }
    val subColor = if (dead) MaterialTheme.pyusic.dead else MaterialTheme.colorScheme.onSurfaceVariant
    val hasMenu = !dead || isFav

    val swipe = rememberSwipeToDismissBoxState()
    LaunchedEffect(swipe.currentValue) {   // shortcuts only: run the action and snap back
        when (swipe.currentValue) {
            SwipeToDismissBoxValue.StartToEnd -> if (!dead) actions.playNext(track)
            SwipeToDismissBoxValue.EndToStart -> if (!dead || isFav) actions.toggleFav(track)
            else -> {}
        }
        if (swipe.currentValue != SwipeToDismissBoxValue.Settled) swipe.snapTo(SwipeToDismissBoxValue.Settled)
    }

    SwipeToDismissBox(
        state = swipe,
        modifier = modifier,
        enableDismissFromStartToEnd = !dead,
        enableDismissFromEndToStart = hasMenu,
        backgroundContent = {
            val toNext = swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            Row(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = Dimens.Space24),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (toNext) Arrangement.Start else Arrangement.End,
            ) {
                Icon(if (toNext) Icons.Filled.SkipNext else Icons.Filled.Star, null, tint = if (toNext) MaterialTheme.colorScheme.primary else MaterialTheme.pyusic.favorite)
            }
        },
    ) {
        val rowBg = if (isCurrent) MaterialTheme.pyusic.playingContainer else MaterialTheme.colorScheme.background
        Row(
            Modifier.fillMaxWidth().heightIn(min = Dimens.TrackRowHeight)
                .background(rowBg)
                .drawBehind { if (isCurrent) drawRect(playingColor, size = Size(3.dp.toPx(), size.height)) }
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { if (hasMenu) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); menu = true } },
                )
                .semantics(mergeDescendants = true) {
                    stateDescription = when { dead -> "non disponibile"; isCurrent && isPlaying -> "in riproduzione"; isCurrent -> "brano corrente"; else -> "" }
                    val acts = mutableListOf<CustomAccessibilityAction>()
                    if (!dead) {
                        acts += CustomAccessibilityAction("Riproduci dopo") { actions.playNext(track); true }
                        acts += CustomAccessibilityAction("Aggiungi alla coda") { actions.enqueue(track); true }
                        acts += CustomAccessibilityAction("Avvia radio") { actions.radio(track); true }
                    }
                    if (!dead || isFav) acts += CustomAccessibilityAction(if (isFav) "Rimuovi dai preferiti" else "Aggiungi ai preferiti") { actions.toggleFav(track); true }
                    customActions = acts
                }
                .padding(start = Dimens.ScreenMargin),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (rank != null) {
                Text(
                    rank.toString(), style = MaterialTheme.pyusicText.caption, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(24.dp),
                )
            }
            CoverImage(track, Dimens.TrackCover, MaterialTheme.shapes.extraSmall, dimmed = dead)
            Spacer(Modifier.width(Dimens.Space12))
            Column(Modifier.weight(1f).padding(vertical = Dimens.Space8)) {
                Text(track.title, style = MaterialTheme.pyusicText.trackTitle, color = titleColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val sub = track.subtitle()
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.pyusicText.trackSubtitle, color = subColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            when {
                dead -> Icon(Icons.Filled.Cancel, "Non disponibile", Modifier.padding(horizontal = Dimens.Space4).size(24.dp), tint = MaterialTheme.pyusic.dead)
                isCurrent -> Box(Modifier.padding(horizontal = Dimens.Space4)) { Equalizer(isPlaying, playingColor) }
            }
            if (showStar && !dead) {
                IconButton(onClick = { actions.toggleFav(track) }, Modifier.size(Dimens.MinTouch)) {
                    Icon(
                        if (isFav) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        if (isFav) "Rimuovi dai preferiti" else "Aggiungi ai preferiti",
                        tint = if (isFav) MaterialTheme.pyusic.favorite else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (hasMenu) {
                Box {
                    IconButton(onClick = { menu = true }, Modifier.size(Dimens.MinTouch)) {
                        Icon(Icons.Filled.MoreVert, "Altre azioni", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TrackMenu(track, isFav, menu, { menu = false }, actions, onClick)
                }
            } else Spacer(Modifier.width(Dimens.Space12))
        }
    }
}
