package com.pyusic.app.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.pyusic.app.AppGraph
import com.pyusic.app.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [PlayerController] over a MediaController connected to [PlaybackService]. Everything runs on the main thread. */
class MediaControllerPlayer(context: Context) : PlayerController {
    private val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var controller: MediaController? = null
    private val waiting = ArrayDeque<(MediaController) -> Unit>()
    private var lastNotice = 0

    init {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future: ListenableFuture<MediaController> = MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onExtrasChanged(c: MediaController, extras: Bundle) {
                    val seq = extras.getInt("seq")
                    val msg = if (seq != lastNotice) { lastNotice = seq; extras.getString("message") } else _state.value.message
                    _state.update { it.copy(message = msg, sleepLeftMin = extras.getInt("sleep")) }
                }
            }).buildAsync()
        future.addListener({
            val c = future.get()
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = refresh()
            })
            while (waiting.isNotEmpty()) waiting.removeFirst()(c)
            refresh()
            restoreLast(c)
        }, ContextCompat.getMainExecutor(context))
        scope.launch {                       // position ticker: only while something plays
            while (true) {
                delay(500)
                val c = controller ?: continue
                if (c.isPlaying) _state.update { it.copy(positionMs = c.currentPosition, durationMs = c.duration.coerceAtLeast(0)) }
            }
        }
    }

    private fun withController(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null) block(c) else waiting.addLast(block)
    }

    private fun refresh() {
        val c = controller ?: return
        val queue = List(c.mediaItemCount) { c.getMediaItemAt(it).toTrack() }
        val idx = c.currentMediaItemIndex.takeIf { queue.isNotEmpty() && it in queue.indices } ?: -1
        _state.update {
            it.copy(
                current = queue.getOrNull(idx), queue = queue, index = idx,
                isPlaying = c.isPlaying,
                loading = c.playbackState == Player.STATE_BUFFERING || (c.playWhenReady && c.playbackState == Player.STATE_IDLE),
                positionMs = c.currentPosition, durationMs = c.duration.coerceAtLeast(0),
                shuffle = c.shuffleModeEnabled,
                repeat = when (c.repeatMode) { Player.REPEAT_MODE_ALL -> RepeatMode.ALL; Player.REPEAT_MODE_ONE -> RepeatMode.ONE; else -> RepeatMode.OFF },
            )
        }
    }

    override fun playQueue(tracks: List<Track>, startIndex: Int) = withController { c ->
        c.setMediaItems(tracks.map { it.toMediaItem() }, startIndex.coerceIn(0, (tracks.size - 1).coerceAtLeast(0)), 0)
        c.prepare(); c.play()
    }

    override fun toggle() = withController {
        if (it.isPlaying) it.pause() else {
            if (it.playbackState == Player.STATE_IDLE) it.prepare()   // restored queue is not prepared until needed
            it.play()
        }
    }
    override fun next() = withController { it.seekToNextMediaItem() }
    override fun previous() = withController { it.seekToPreviousMediaItem() }
    override fun seekTo(positionMs: Long) = withController { it.seekTo(positionMs) }
    override fun skipTo(queueIndex: Int) = withController { it.seekTo(queueIndex, 0); it.play() }

    override fun enqueue(track: Track, playNext: Boolean) = withController { c ->
        if (c.mediaItemCount == 0) { c.setMediaItem(track.toMediaItem()); c.prepare(); c.play(); return@withController }
        val at = if (playNext) c.currentMediaItemIndex + 1 else c.mediaItemCount
        c.addMediaItem(at, track.toMediaItem())
    }

    override fun stopAndClear() = withController { it.stop(); it.clearMediaItems() }
    override fun clearUpcoming() = withController { c ->
        val cur = c.currentMediaItemIndex
        if (cur < 0) { c.clearMediaItems(); return@withController }
        if (cur + 1 < c.mediaItemCount) c.removeMediaItems(cur + 1, c.mediaItemCount)
        if (cur > 0) c.removeMediaItems(0, cur)
    }
    override fun removeFromQueue(queueIndex: Int) = withController { it.removeMediaItem(queueIndex) }
    override fun moveInQueue(from: Int, to: Int) = withController { it.moveMediaItem(from, to) }
    override fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    override fun cycleRepeat() = withController {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }
    override fun setSleepTimer(minutes: Int) = withController {
        it.sendCustomCommand(SessionCommand(PlaybackService.CMD_SLEEP, Bundle.EMPTY), Bundle().apply { putInt("minutes", minutes) })
        Unit
    }

    /** First connection with an empty queue: bring back the last queue and position, paused and not yet loaded. */
    private fun restoreLast(c: MediaController) {
        if (c.mediaItemCount > 0) return
        scope.launch {
            val r = AppGraph.repository.resume() ?: return@launch
            if (c.mediaItemCount > 0 || r.tracks.isEmpty()) return@launch
            c.setMediaItems(r.tracks.map { it.toMediaItem() }, r.index.coerceIn(0, r.tracks.size - 1), r.positionMs)
            c.pause()
        }
    }

    override fun clearMessage() = _state.update { it.copy(message = null) }.let { }

    private fun Track.toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setArtist(channel).setArtworkUri(Uri.parse(coverFallbackUrl))
                .setExtras(Bundle().apply {
                    putString("channel", channel); putInt("duration", durationSec)
                    putBoolean("topic", topic); putBoolean("fav", fav); putBoolean("dead", dead)
                }).build()
        ).build()

    private fun MediaItem.toTrack(): Track {
        val x = mediaMetadata.extras
        return Track(
            id = mediaId, title = mediaMetadata.title?.toString().orEmpty(), channel = x?.getString("channel").orEmpty(),
            durationSec = x?.getInt("duration") ?: 0, topic = x?.getBoolean("topic") ?: false,
            fav = x?.getBoolean("fav") ?: false, dead = x?.getBoolean("dead") ?: false,
        )
    }
}
