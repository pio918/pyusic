package com.pyusic.app.playback

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.chaquo.python.Python
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors

/** The stream could not be had as HLS (no HLS format): the item must be replayed as a plain file. */
class HlsMissing : IOException("no HLS stream")

/**
 * Background playback. The queue holds placeholder URIs (pyusic://t/<id>); the Python core resolves the real
 * stream only when ExoPlayer opens the item, and the next track is resolved ahead of time.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val api by lazy { Python.getInstance().getModule("pyusic.core.api") }
    private val retried = HashSet<String>()      // items already retried once after an error
    private var errorsInARow = 0
    private var noticeSeq = 0

    private fun resolveJson(id: String, mode: String) = JSONObject(api.callAttr("resolve", id, mode).toString())

    override fun onCreate() {
        super.onCreate()
        val http = DefaultHttpDataSource.Factory().setUserAgent(USER_AGENT).setAllowCrossProtocolRedirects(true)
        val resolving = ResolvingDataSource.Factory(http, ResolvingDataSource.Resolver { spec: DataSpec ->
            if (spec.uri.scheme != SCHEME) return@Resolver spec
            val id = spec.uri.lastPathSegment ?: throw IOException("bad track")
            val r = resolveJson(id, "hls")
            if (!r.optBoolean("ok")) throw IOException(r.optString("error", "unavailable"))
            if (r.optString("kind") != "hls") throw HlsMissing()
            spec.withUri(Uri.parse(r.getString("url")))
        })
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolving))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(listener)
        session = MediaSession.Builder(this, player).setCallback(callback).build()
    }

    override fun onGetSession(info: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        session?.run { player.release(); release() }
        session = null
        worker.shutdown()
        super.onDestroy()
    }

    private val callback = object : MediaSession.Callback {
        // controllers send only an id + metadata: give each item its placeholder URI and the HLS type
        override fun onAddMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(mediaItems.map(::placeholder).toMutableList())
    }

    private fun placeholder(item: MediaItem): MediaItem =
        item.buildUpon().setUri("$SCHEME://t/${item.mediaId}").setMimeType(MimeTypes.APPLICATION_M3U8).build()

    private fun notice(text: String) {
        val extras = Bundle().apply { putString("message", text); putInt("seq", ++noticeSeq) }
        session?.setSessionExtras(extras)
    }

    private fun skip() {
        if (player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.prepare(); player.play() } else player.stop()
    }

    private fun prefetchNext() {
        val i = player.nextMediaItemIndex
        if (i == C.INDEX_UNSET) return
        val id = player.getMediaItemAt(i).mediaId
        worker.execute { runCatching { resolveJson(id, "hls") } }
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(item: MediaItem?, reason: Int) { prefetchNext() }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) return
            errorsInARow = 0
            val id = player.currentMediaItem?.mediaId ?: return
            worker.execute { runCatching { api.callAttr("report_played", id) } }   // a "dead" track that plays is alive
        }

        override fun onPlayerError(e: PlaybackException) {
            val item = player.currentMediaItem ?: return
            val id = item.mediaId
            val chain = generateSequence<Throwable>(e) { it.cause }.toList()
            if (chain.any { it is HlsMissing }) { replayAsFile(item); return }
            val detail = chain.firstOrNull { it is IOException }?.message ?: e.errorCodeName
            if (retried.add(id)) {          // stale URL or a one-off refusal: resolve again and retry once
                worker.execute { runCatching { api.callAttr("forget_stream", id) } }
                main.post { player.prepare() }
                return
            }
            worker.execute {
                val r = JSONObject(api.callAttr("report_error", id, detail).toString())
                val reason = r.optString("reason", detail)
                main.post {
                    errorsInARow++
                    if (!r.optBoolean("dead") && errorsInARow >= 3) {
                        notice("Playback keeps failing ($reason). Stopped.")
                        player.stop()
                    } else {
                        notice("Skipped “${item.mediaMetadata.title}”: $reason")
                        skip()
                    }
                }
            }
        }
    }

    /** No HLS for this video: play its best direct audio file instead. */
    private fun replayAsFile(item: MediaItem) {
        worker.execute {
            val r = resolveJson(item.mediaId, "opus")
            main.post {
                if (!r.optBoolean("ok")) { notice("Skipped “${item.mediaMetadata.title}”"); skip(); return@post }
                val i = player.currentMediaItemIndex
                val file = item.buildUpon().setUri(r.getString("url")).setMimeType(null).build()
                player.replaceMediaItem(i, file)
                player.prepare(); player.play()
            }
        }
    }

    companion object {
        const val SCHEME = "pyusic"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/151.0.0.0 Safari/537.36"
    }
}
