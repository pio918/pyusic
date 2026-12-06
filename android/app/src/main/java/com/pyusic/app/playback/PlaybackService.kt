package com.pyusic.app.playback

import android.app.PendingIntent
import android.content.Intent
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
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.chaquo.python.Python
import com.pyusic.app.MainActivity
import com.pyusic.app.R
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors

/** The resolved stream is not of the kind the item was declared with (HLS vs plain file): replay it as [kind]. */
class WrongKind(val kind: String) : IOException("stream is $kind")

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
        setMediaNotificationProvider(PyusicNotificationProvider(this))   // `>_` small icon and Pyusic glyphs on the buttons
        val http = DefaultHttpDataSource.Factory().setUserAgent(USER_AGENT).setAllowCrossProtocolRedirects(true)
        val resolving = ResolvingDataSource.Factory(DefaultDataSource.Factory(this, http), ResolvingDataSource.Resolver { spec: DataSpec ->
            if (spec.uri.scheme != SCHEME) return@Resolver spec
            val id = spec.uri.lastPathSegment ?: throw IOException("bad track")
            val want = spec.uri.getQueryParameter("m") ?: "hls"
            val r = resolveJson(id, want)
            if (!r.optBoolean("ok")) throw IOException(r.optString("error", "unavailable"))
            val kind = r.getString("kind")
            if (kind == "file") android.util.Log.i("PYUSIC", "offline: playing the downloaded copy of $id")
            // "file" = downloaded copy: an item typed as HLS must be replaced by a plain one, or ExoPlayer would parse the m4a as a playlist
            if (kind == "file") { if (want == "hls") throw WrongKind(kind) }
            else if ((kind == "hls") != (want == "hls")) throw WrongKind(kind)
            spec.withUri(Uri.parse(r.getString("url")))
        })
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolving))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(listener)
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player).setCallback(callback).setSessionActivity(open).build()
    }

    override fun onGetSession(info: MediaSession.ControllerInfo): MediaSession? = session

    /**
     * Swiping the app away from the recents list ends playback (like Spotify): remember the spot, pause, drop the
     * notification and end the process. A plain stopSelf() is not enough: the UI's MediaController keeps the service
     * bound (same process), so the paused session and its notification would stay around.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        statFlush(sync = true)
        saveResume(sync = true)
        player.pause()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    override fun onDestroy() {
        statFlush(sync = true)
        saveResume()
        main.removeCallbacks(sleepTick)
        session?.run { player.release(); release() }
        session = null
        worker.shutdown()
        super.onDestroy()
    }

    private val callback = object : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            // Only this app and the system's trusted controllers (notification, Bluetooth, Assistant, car) may drive playback:
            // any other app that binds to this exported service is turned away.
            if (controller.packageName != packageName && !controller.isTrusted) return MediaSession.ConnectionResult.reject()
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand(CMD_SLEEP, Bundle.EMPTY)).build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(commands).build()
        }

        override fun onCustomCommand(
            session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == CMD_SLEEP) setSleep(args.getInt("minutes"))
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        // controllers send only an id + metadata: give each item its placeholder URI and the HLS type
        override fun onAddMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(streamMode().let { m -> mediaItems.map { placeholder(it, m) }.toMutableList() })
    }

    private fun streamMode(): String =
        runCatching { JSONArray("[" + api.callAttr("setting", "stream", "auto").toString() + "]").getString(0) }.getOrDefault("auto")

    // "opus" asks for the direct file (progressive); anything else plays HLS
    private fun placeholder(item: MediaItem, mode: String): MediaItem {
        val opus = mode == "opus"
        return item.buildUpon()
            .setUri("$SCHEME://t/${item.mediaId}?m=${if (opus) "opus" else "hls"}")
            .setMimeType(if (opus) null else MimeTypes.APPLICATION_M3U8).build()
    }

    private var message: String? = null
    private var sleepLeft = 0

    private fun publish() {
        session?.setSessionExtras(Bundle().apply {
            putString("message", message); putInt("seq", noticeSeq); putInt("sleep", sleepLeft)
        })
    }

    private fun notice(text: String) { message = text; noticeSeq++; publish() }

    // ---- sleep timer: pause after N minutes, fading the volume over the last 10 s ----
    private var sleepEnd = 0L
    private val sleepTick = object : Runnable {
        override fun run() {
            val left = sleepEnd - System.currentTimeMillis()
            if (left <= 0) { player.volume = 1f; player.pause(); sleepLeft = 0; publish(); return }
            player.volume = if (left < 10_000) left / 10_000f else 1f
            val mins = ((left + 59_999) / 60_000).toInt()
            if (mins != sleepLeft) { sleepLeft = mins; publish() }
            main.postDelayed(this, if (left < 10_000) 250 else 1_000)
        }
    }

    private fun setSleep(minutes: Int) {
        main.removeCallbacks(sleepTick)
        player.volume = 1f
        if (minutes <= 0) { sleepLeft = 0; publish(); return }
        sleepEnd = System.currentTimeMillis() + minutes * 60_000L
        sleepLeft = minutes; publish()
        main.post(sleepTick)
    }

    // ---- resume: remember the queue and position so the app comes back where it was ----
    private fun saveResume(sync: Boolean = false) {
        val n = player.mediaItemCount
        if (n == 0) return
        val tracks = JSONArray()
        for (i in 0 until n) {
            val m = player.getMediaItemAt(i); val x = m.mediaMetadata.extras
            tracks.put(JSONObject().put("id", m.mediaId).put("title", m.mediaMetadata.title?.toString().orEmpty())
                .put("channel", x?.getString("channel").orEmpty()).put("duration", x?.getInt("duration") ?: 0)
                .put("topic", x?.getBoolean("topic") ?: false))
        }
        val json = JSONObject().put("tracks", tracks).put("index", player.currentMediaItemIndex)
            .put("pos", player.currentPosition).toString()
        if (sync) runCatching { api.callAttr("set_setting", "resume", json) }   // the process is about to end
        else worker.execute { runCatching { api.callAttr("set_setting", "resume", json) } }
    }

    // ---- listening statistics: slices of real listening time, sent to the core (stats_record) ----
    private var statItem: MediaItem? = null
    private var statPlayId = ""
    private var statSince = 0L                       // elapsedRealtime when the current slice started, 0 = not listening
    private val statTick = object : Runnable {
        override fun run() { statFlush(restart = true); main.postDelayed(this, 60_000) }
    }

    /** Sends the listening time since the slice started. [restart] keeps counting (periodic tick); [sync] for the last call before the process ends. */
    private fun statFlush(restart: Boolean = false, sync: Boolean = false) {
        val item = statItem
        val since = statSince
        statSince = if (restart && since != 0L) android.os.SystemClock.elapsedRealtime() else 0L
        if (item == null || since == 0L) return
        val ms = android.os.SystemClock.elapsedRealtime() - since
        if (ms < 500) return
        val x = item.mediaMetadata.extras
        val json = JSONObject().put("id", item.mediaId).put("title", item.mediaMetadata.title?.toString().orEmpty())
            .put("channel", x?.getString("channel").orEmpty()).put("duration", x?.getInt("duration") ?: 0)
            .put("topic", x?.getBoolean("topic") ?: false).toString()
        val pid = statPlayId
        val job = { runCatching { api.callAttr("stats_record", json, ms.toInt(), pid); if (!restart) api.callAttr("stats_flush") } }
        if (sync) job() else worker.execute { job() }
    }

    private fun statStart() {
        statItem = player.currentMediaItem
        if (statPlayId.isEmpty()) statPlayId = java.util.UUID.randomUUID().toString()
        statSince = android.os.SystemClock.elapsedRealtime()
        main.removeCallbacks(statTick)
        main.postDelayed(statTick, 60_000)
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
        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            val wasListening = statSince != 0L
            statFlush()                                         // closes the slice of the track that just ended
            statItem = item
            statPlayId = java.util.UUID.randomUUID().toString()
            if (wasListening && player.isPlaying) statStart()
            prefetchNext(); saveResume()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) { main.removeCallbacks(statTick); statFlush(); saveResume(); return }
            statStart()
            errorsInARow = 0
            val id = player.currentMediaItem?.mediaId ?: return
            retried.remove(id)               // it plays: a later failure (expired URL...) deserves its own retry
            val m = player.currentMediaItem
            worker.execute {
                runCatching { api.callAttr("report_played", id) }   // a "dead" track that plays is alive
                if (m != null) runCatching {                         // feeds Discover's seeds
                    val x = m.mediaMetadata.extras
                    api.callAttr("record_played", JSONObject().put("id", id).put("title", m.mediaMetadata.title?.toString().orEmpty())
                        .put("channel", x?.getString("channel").orEmpty()).put("duration", x?.getInt("duration") ?: 0)
                        .put("topic", x?.getBoolean("topic") ?: false).toString())
                }
            }
        }

        override fun onPlayerError(e: PlaybackException) {
            val item = player.currentMediaItem ?: return
            val id = item.mediaId
            val chain = generateSequence<Throwable>(e) { it.cause }.toList()
            chain.firstOrNull { it is WrongKind }?.let { replayAs(item, (it as WrongKind).kind); return }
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
                        notice(getString(R.string.player_notice_failing, reason))
                        player.stop()
                    } else {
                        notice(getString(R.string.player_notice_skipped_reason, item.mediaMetadata.title?.toString().orEmpty(), reason))
                        skip()
                    }
                }
            }
        }
    }

    /** The video has no stream of the requested kind: play the other one (declared with the right type). */
    private fun replayAs(item: MediaItem, kind: String) {
        worker.execute {
            val r = resolveJson(item.mediaId, kind)
            main.post {
                if (!r.optBoolean("ok")) { notice(getString(R.string.player_notice_skipped, item.mediaMetadata.title?.toString().orEmpty())); skip(); return@post }
                val i = player.currentMediaItemIndex
                val file = item.buildUpon().setUri(r.getString("url"))
                    .setMimeType(if (kind == "hls") MimeTypes.APPLICATION_M3U8 else null).build()
                player.replaceMediaItem(i, file)
                player.prepare(); player.play()
            }
        }
    }

    companion object {
        const val SCHEME = "pyusic"
        const val CMD_SLEEP = "pyusic.sleep"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/151.0.0.0 Safari/537.36"
    }
}
