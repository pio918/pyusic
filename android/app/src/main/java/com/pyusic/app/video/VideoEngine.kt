package com.pyusic.app.video

import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.pyusic.app.AppGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/** A quality the current video offers: [lines] is its short side, [bitrate] the peak bits per second. */
data class VideoQuality(val lines: Int, val bitrate: Int)

enum class VideoSheet { Quality, Speed }

data class VideoUi(
    val current: VideoItem? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val ended: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val qualities: List<VideoQuality> = emptyList(),
    val chosen: Int = 0,                 // fixed quality in lines, 0 = auto
    val playingLines: Int = 0,
    val aspect: Float = 16f / 9f,
    val audioOnly: Boolean = false,      // asked by the user; leaving the app drops the picture on its own
    val channelAudioOnly: Boolean = false,
    val speed: Float = 1f,
)

/**
 * The one video player of the app, apart from the music one so the music queue and statistics are never touched.
 * Main thread only. [VideoService] puts its player in a media session, which keeps it alive with the screen off.
 */
object VideoEngine {
    val state = MutableStateFlow(VideoUi())
    val expanded = MutableStateFlow(false)
    val fullscreen = MutableStateFlow(false)
    val sheet = MutableStateFlow<VideoSheet?>(null)
    /** Bumped when the watched list changed. */
    val shelfChanges = MutableStateFlow(0)
    val player = MutableStateFlow<ExoPlayer?>(null)

    private const val TAG = "PYUSICVIDEO"
    private const val MAX_LINES = 1080
    private const val MOBILE_LINES = 720
    private const val SAVE_EVERY_MS = 5_000L

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val writer = Executors.newSingleThreadExecutor()
    private var controller: ListenableFuture<MediaController>? = null
    private var loadJob: Job? = null
    private var loadedId: String? = null      // the item the player really holds: only its position is worth saving
    private var foreground = true
    private var retried = false
    private var lastSave = 0L
    private var musicWasPlaying = false
    private var watchingMusic = false

    // ---- player ----

    fun playerFor(context: Context): ExoPlayer = player.value ?: ExoPlayer.Builder(context.applicationContext)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .build()
        .also { it.addListener(listener); player.value = it }

    /** Called by the service when it goes away. */
    fun release() {
        save(sync = true)
        main.removeCallbacks(tick)
        player.value?.release()
        player.value = null
        loadedId = null
        controller?.let { MediaController.releaseFuture(it) }
        controller = null
        state.value = VideoUi()
        expanded.value = false
        fullscreen.value = false
    }

    /** Binding a controller starts the service, which owns the notification and the foreground state. */
    private fun connect() {
        if (controller != null) return
        val context = AppGraph.appContext
        controller = MediaController.Builder(context, SessionToken(context, ComponentName(context, VideoService::class.java))).buildAsync()
    }

    /** One thing plays at a time: music that starts pauses the video. */
    private fun watchMusic() {
        if (watchingMusic) return
        watchingMusic = true
        musicWasPlaying = AppGraph.player.state.value.isPlaying
        scope.launch {
            AppGraph.player.state.collect {
                if (it.isPlaying && !musicWasPlaying) player.value?.pause()
                musicWasPlaying = it.isPlaying
            }
        }
    }

    // ---- commands ----

    fun play(item: VideoItem, expand: Boolean = true) {
        val context = AppGraph.appContext
        if (expand) expanded.value = true
        if (item.id == state.value.current?.id && loadedId == item.id && state.value.error == null) { resume(); return }
        save()
        watchMusic()
        connect()
        if (AppGraph.player.state.value.isPlaying) AppGraph.player.toggle()
        loadedId = null
        retried = false
        playerFor(context).apply { stop(); clearMediaItems() }
        state.value = VideoUi(current = item, loading = true, durationMs = item.durationSec * 1000L, speed = state.value.speed)
        load(item, null)
    }

    private fun load(item: VideoItem, fromMs: Long?) {
        loadJob?.cancel()
        loadJob = scope.launch {
            val asked = System.currentTimeMillis()
            try {
                val stream = VideoData.resolve(item.id)
                val start = VideoData.start(item.id, stream.channel.ifBlank { item.channel })
                val known = item.copy(
                    title = stream.title.ifBlank { item.title }, channel = stream.channel.ifBlank { item.channel },
                    durationSec = if (stream.durationSec > 0) stream.durationSec else item.durationSec,
                    channelId = stream.channelId.ifBlank { item.channelId },
                    published = if (stream.published > 0) stream.published else item.published,
                    views = if (stream.views > 0) stream.views else item.views,
                )
                val p = playerFor(AppGraph.appContext)
                state.update {
                    it.copy(
                        current = known, loading = false, error = null, chosen = start.quality,
                        audioOnly = if (fromMs != null) it.audioOnly else start.audioOnly, channelAudioOnly = start.audioOnly,
                    )
                }
                val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
                if (stream.userAgent.isNotEmpty()) http.setUserAgent(stream.userAgent)
                val media = MediaItem.Builder().setMediaId(known.id).setUri(stream.url).setMimeType(MimeTypes.APPLICATION_M3U8)
                    .setMediaMetadata(
                        MediaMetadata.Builder().setTitle(known.title).setArtist(known.channel)
                            .setArtworkUri(Uri.parse(known.thumbnailUrl)).build(),
                    ).build()
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverrides().build()
                applyTracks(p)
                p.setMediaSource(HlsMediaSource.Factory(http).createMediaSource(media), fromMs ?: (start.positionSec * 1000L))
                p.setPlaybackSpeed(state.value.speed)
                loadedId = known.id
                p.prepare()
                p.play()
                Log.i(TAG, "resolved ${known.id} in ${System.currentTimeMillis() - asked} ms, from ${fromMs ?: (start.positionSec * 1000L)} ms")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "cannot play ${item.id}: ${e.message}")
                state.update { it.copy(loading = false, error = e.message.orEmpty()) }
            }
        }
    }

    fun retry() {
        val item = state.value.current ?: return
        val from = state.value.positionMs.takeIf { it > 0 }
        retried = false
        state.update { it.copy(loading = true, error = null) }
        load(item, from)
    }

    private fun resume() {
        val p = player.value ?: return
        if (AppGraph.player.state.value.isPlaying) AppGraph.player.toggle()
        if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
        p.play()
    }

    fun toggle() {
        val p = player.value ?: return
        if (p.isPlaying) p.pause() else resume()
    }

    fun seekTo(ms: Long) {
        val p = player.value ?: return
        p.seekTo(ms.coerceIn(0, state.value.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE))
        publish()
    }

    fun seekBy(ms: Long) = seekTo((player.value?.currentPosition ?: 0) + ms)

    fun stop() {
        save()
        loadJob?.cancel()
        loadedId = null
        player.value?.run { stop(); clearMediaItems() }
        expanded.value = false
        fullscreen.value = false
        sheet.value = null
        state.value = VideoUi()
    }

    fun setAudioOnly(on: Boolean) {
        state.update { it.copy(audioOnly = on) }
        player.value?.let { applyTracks(it) }
        if (on) fullscreen.value = false
        // turning it off also forgets the "always for this channel" choice
        if (!on && state.value.channelAudioOnly) setChannelAudioOnly(false)
    }

    fun setChannelAudioOnly(on: Boolean) {
        val channel = state.value.current?.channel ?: return
        state.update { it.copy(channelAudioOnly = on) }
        scope.launch { VideoData.setChannelAudioOnly(channel, on) }
    }

    fun setQuality(lines: Int) {
        state.update { it.copy(chosen = lines) }
        player.value?.let { applyQuality(it, it.currentTracks) }
        scope.launch { VideoData.setQuality(lines) }
    }

    fun setSpeed(speed: Float) {
        state.update { it.copy(speed = speed) }
        player.value?.setPlaybackSpeed(speed)
    }

    /** Out of sight (other app, screen off) only the sound is downloaded. */
    fun setForeground(on: Boolean) {
        if (foreground == on) return
        foreground = on
        player.value?.let { applyTracks(it) }
        if (!on) save()
    }

    // ---- tracks ----

    private fun applyTracks(p: Player) {
        val off = state.value.audioOnly || !foreground
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, off).build()
        applyQuality(p, p.currentTracks)
        Log.i(TAG, "picture ${if (off) "off" else "on"}")
    }

    private data class Variant(val group: Tracks.Group, val index: Int, val lines: Int, val bitrate: Int)

    private fun variants(tracks: Tracks): List<Variant> = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { g ->
        (0 until g.length).filter { g.isTrackSupported(it) }.map { i ->
            val f = g.getTrackFormat(i)
            Variant(g, i, minOf(f.width, f.height), if (f.peakBitrate > 0) f.peakBitrate else f.bitrate)
        }
    }.filter { it.lines in 1..MAX_LINES }

    /** One variant per height, the lightest: YouTube also offers a high-bitrate 1080p that costs about twice the data. */
    private fun lightest(all: List<Variant>) = all.groupBy { it.lines }.map { (_, same) -> same.minBy { it.bitrate } }.sortedByDescending { it.lines }

    private fun metered() = AppGraph.appContext.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    private fun applyQuality(p: Player, tracks: Tracks) {
        val offered = lightest(variants(tracks))
        if (offered.isEmpty()) return
        val chosen = state.value.chosen
        val top = if (chosen > 0) chosen else if (metered()) MOBILE_LINES else MAX_LINES
        val fitting = offered.filter { it.lines <= top }.ifEmpty { listOf(offered.last()) }
        // fixed: that one variant; auto: ExoPlayer adapts among the light ones up to the limit
        val wanted = if (chosen > 0) fitting.take(1) else fitting.filter { it.group == fitting.first().group }
        val override = TrackSelectionOverride(wanted.first().group.mediaTrackGroup, wanted.map { it.index })
        if (p.trackSelectionParameters.overrides[override.mediaTrackGroup] != override) {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setOverrideForType(override).build()
            Log.i(TAG, "quality ${if (chosen > 0) "fixed" else "auto up to"} ${wanted.first().lines}p")
        }
    }

    /**
     * YouTube lists a low (HE-AAC) and a normal (AAC-LC) audio rendition under the same name, and ExoPlayer settles on
     * the low one: pick AAC-LC, in the language it had chosen.
     */
    private fun preferBestAudio(p: Player, tracks: Tracks) {
        val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.flatMap { g -> (0 until g.length).map { g to it } }
        val current = audio.firstOrNull { (g, i) -> g.isTrackSelected(i) } ?: return
        val language = current.first.getTrackFormat(current.second).language
        val (group, index) = audio.filter { (g, i) -> g.isTrackSupported(i) && g.getTrackFormat(i).language == language }
            .maxByOrNull { (g, i) ->
                val f = g.getTrackFormat(i)
                (if (f.codecs?.contains("mp4a.40.2") == true) 1_000_000_000L else 0L) + f.bitrate.coerceAtLeast(0)
            } ?: return
        val wanted = TrackSelectionOverride(group.mediaTrackGroup, index)
        if (p.trackSelectionParameters.overrides[group.mediaTrackGroup] != wanted) {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setOverrideForType(wanted).build()
        }
    }

    // ---- listening to the player ----

    private val listener = object : Player.Listener {
        override fun onTracksChanged(tracks: Tracks) {
            val p = player.value ?: return
            val offered = lightest(variants(tracks)).map { VideoQuality(it.lines, it.bitrate) }
            if (offered.isNotEmpty()) state.update { it.copy(qualities = offered) }
            preferBestAudio(p, tracks)
            applyQuality(p, tracks)
        }

        override fun onVideoSizeChanged(size: VideoSize) {
            if (size.width <= 0 || size.height <= 0) return
            state.update { it.copy(playingLines = minOf(size.width, size.height), aspect = size.width * size.pixelWidthHeightRatio / size.height) }
            Log.i(TAG, "video ${size.width}x${size.height}")
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            publish()
            main.removeCallbacks(tick)
            if (isPlaying) main.post(tick) else save()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            publish()
            if (playbackState == Player.STATE_READY) Log.i(TAG, "ready")
            if (playbackState == Player.STATE_ENDED) save()
        }

        override fun onPlayerError(error: PlaybackException) {
            val item = state.value.current ?: return
            Log.w(TAG, "playback error ${error.errorCodeName}: ${error.cause?.message}")
            val from = player.value?.currentPosition?.takeIf { it > 0 }
            loadedId = null
            if (!retried) {                       // an expired or refused address: ask for a fresh one, once
                retried = true
                state.update { it.copy(loading = true) }
                load(item, from)
            } else state.update { it.copy(loading = false, error = error.errorCodeName) }
        }
    }

    private fun publish() {
        val p = player.value ?: return
        if (loadedId == null) return
        state.update {
            it.copy(
                playing = p.isPlaying,
                buffering = p.playbackState == Player.STATE_BUFFERING,
                ended = p.playbackState == Player.STATE_ENDED,
                positionMs = p.currentPosition.coerceAtLeast(0),
                durationMs = p.duration.takeIf { d -> d != C.TIME_UNSET && d > 0 } ?: it.durationMs,
            )
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            publish()
            if (System.currentTimeMillis() - lastSave >= SAVE_EVERY_MS) save()
            main.postDelayed(this, 500)
        }
    }

    /** Remembers where the current video is. */
    fun save(sync: Boolean = false) {
        val p = player.value ?: return
        val item = state.value.current ?: return
        if (loadedId != item.id || p.playbackState == Player.STATE_IDLE) return
        lastSave = System.currentTimeMillis()
        val position = (if (p.playbackState == Player.STATE_ENDED) p.duration.coerceAtLeast(0) else p.currentPosition) / 1000
        val job = writer.submit { runCatching { VideoData.progress(item, position) } }
        if (sync) runCatching { job.get(1, java.util.concurrent.TimeUnit.SECONDS) }
        else writer.execute { main.post { shelfChanges.value++ } }
    }
}
