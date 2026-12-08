package com.pyusic.app.videoproto

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.ui.PlayerView
import com.chaquo.python.Python
import com.pyusic.app.R
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * Step 1 of the video section: does the core's HLS master play on the phone, how long does it take, and does
 * "audio only" really stop downloading the picture? Not part of the app: built only by the `videoproto` type.
 * adb: am start -n com.pyusic.app.videoproto/com.pyusic.app.videoproto.VideoProtoActivity --es video <id> [--ez audioOnly true] [--ei quality 1080] (0 = auto)
 */
class VideoProtoActivity : Activity() {
    private var player: ExoPlayer? = null
    private lateinit var view: PlayerView
    private lateinit var input: EditText
    private lateinit var audioOnly: CheckBox
    private lateinit var quality: Button
    private lateinit var status: TextView
    private var chosen = 0            // fixed quality in lines, 0 = auto (adapts to the network)
    private var title = ""
    private var resolveSeconds = 0f
    private var startedAt = 0L
    private var readySeconds = 0f
    private var playingHeight = 0
    private val bytes = HashMap<String, Long>()      // "video" / "audio" -> downloaded
    private var request = 0

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true }
        input = EditText(this).apply { setHint(R.string.vp_hint); isSingleLine = true }
        view = PlayerView(this)
        audioOnly = CheckBox(this).apply { setText(R.string.vp_audio_only); setOnCheckedChangeListener { _, _ -> applyTracks() } }
        quality = Button(this).apply { setOnClickListener { askQuality() } }
        val play = Button(this).apply { setText(R.string.vp_play); setOnClickListener { load(input.text.toString()) } }
        status = TextView(this).apply { setPadding(24, 12, 24, 12) }
        val controls = LinearLayout(this).apply { addView(play); addView(audioOnly); addView(quality) }
        root.addView(input, MATCH_PARENT, WRAP_CONTENT)
        root.addView(view, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        root.addView(controls, MATCH_PARENT, WRAP_CONTENT)
        root.addView(status, MATCH_PARENT, WRAP_CONTENT)
        setContentView(root)
        applyTracks()
        fromIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        fromIntent(intent)
    }

    private fun fromIntent(i: Intent) {
        chosen = i.getIntExtra("quality", chosen)
        if (i.hasExtra("audioOnly")) audioOnly.isChecked = i.getBooleanExtra("audioOnly", false)
        applyTracks()
        i.getStringExtra("video")?.let { input.setText(it); load(it) }
    }

    private fun load(text: String) {
        val id = Regex("(?:v=|youtu\\.be/|shorts/|live/)([\\w-]{11})").find(text)?.groupValues?.get(1) ?: text.trim()
        if (id.isEmpty()) return
        val mine = ++request
        player?.release(); player = null
        status.setText(R.string.vp_resolving)
        val asked = SystemClock.elapsedRealtime()
        thread {
            val r = runCatching {
                JSONObject(Python.getInstance().getModule("pyusic.core.api").callAttr("video_resolve", id).toString())
            }.getOrElse { JSONObject().put("ok", false).put("error", it.message) }
            runOnUiThread {
                if (mine != request || isDestroyed) return@runOnUiThread
                if (!r.optBoolean("ok")) { fail(r.optString("error")); return@runOnUiThread }
                resolveSeconds = (SystemClock.elapsedRealtime() - asked) / 1000f
                title = r.getString("title")
                Log.i(TAG, "resolved $id in ${resolveSeconds}s heights=${r.getJSONArray("heights")}")
                start(r.getString("url"), r.getString("user_agent"))
            }
        }
    }

    private fun start(url: String, userAgent: String) {
        bytes.clear(); readySeconds = 0f; playingHeight = 0
        startedAt = SystemClock.elapsedRealtime()
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        if (userAgent.isNotEmpty()) http.setUserAgent(userAgent)
        val p = ExoPlayer.Builder(this).build()
        player = p
        // takes the audio focus, so music playing elsewhere pauses
        p.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && readySeconds == 0f) {
                    readySeconds = (SystemClock.elapsedRealtime() - startedAt) / 1000f
                    Log.i(TAG, "ready in ${readySeconds}s")
                    show()
                }
            }
            override fun onTracksChanged(tracks: Tracks) {
                preferBestAudio(p, tracks)
                applyQuality(p, tracks)
            }
            override fun onPlayerError(error: PlaybackException) = fail("${error.errorCodeName} ${error.cause?.message ?: ""}")
        })
        p.addAnalyticsListener(object : AnalyticsListener {
            override fun onLoadCompleted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) =
                count(loadEventInfo)
            override fun onLoadCanceled(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) =
                count(loadEventInfo)
            override fun onVideoSizeChanged(eventTime: AnalyticsListener.EventTime, videoSize: androidx.media3.common.VideoSize) {
                playingHeight = videoSize.height
                if (videoSize.height > 0) Log.i(TAG, "video ${videoSize.width}x${videoSize.height}")
                show()
            }
        })
        view.player = p
        applyTracks()
        val item = MediaItem.Builder().setUri(url).setMimeType(MimeTypes.APPLICATION_M3U8).build()
        p.setMediaSource(HlsMediaSource.Factory(http).createMediaSource(item))
        p.prepare()
        p.play()
    }

    /**
     * YouTube's master has a low (HE-AAC) and a normal (AAC-LC) audio rendition under the same name, and ExoPlayer
     * settles on the low one: pick AAC-LC, in the language it had chosen.
     */
    private fun preferBestAudio(p: Player, tracks: Tracks) {
        val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
            .flatMap { g -> (0 until g.length).map { g to it } }
        audio.forEach { (g, i) ->
            val f = g.getTrackFormat(i)
            Log.i(TAG, "audio track id=${f.id} codecs=${f.codecs} bitrate=${f.bitrate} lang=${f.language} selected=${g.isTrackSelected(i)}")
        }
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

    /** Bytes per kind, told apart by the itag in YouTube's segment URLs (233/234 are the audio renditions). */
    private fun count(load: LoadEventInfo) {
        val itag = Regex("/itag/(\\d+)/").find(load.uri.toString())?.groupValues?.get(1) ?: return
        if (!load.uri.toString().contains("seg.ts")) return
        val kind = if (itag == "233" || itag == "234") "audio" else "video"
        bytes[kind] = (bytes[kind] ?: 0L) + load.bytesLoaded
        Log.i(TAG, "segment $kind itag=$itag bytes=${load.bytesLoaded} total video=${bytes["video"] ?: 0} audio=${bytes["audio"] ?: 0}")
        show()
    }

    private fun applyTracks() {
        quality.text = if (chosen == 0) getString(R.string.vp_quality_auto) else getString(R.string.vp_quality, chosen)
        val p = player ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnly.isChecked)
            .build()
        applyQuality(p, p.currentTracks)
        Log.i(TAG, "tracks audioOnly=${audioOnly.isChecked} quality=$chosen")
        show()
    }

    /** The video variants as (group, index, quality): quality is the short side, so vertical videos count right. */
    private fun variants(tracks: Tracks) = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { g ->
        (0 until g.length).filter { g.isTrackSupported(it) }.map { i ->
            val f = g.getTrackFormat(i)
            Triple(g, i, minOf(f.width, f.height))
        }
    }.filter { it.third in 1..MAX_QUALITY }

    private fun askQuality() {
        val offered = player?.let { p -> variants(p.currentTracks).map { it.third }.distinct().sortedDescending() }.orEmpty()
        val values = listOf(0) + offered
        val labels = values.map { if (it == 0) getString(R.string.vp_auto) else getString(R.string.vp_lines, it) }.toTypedArray()
        AlertDialog.Builder(this).setSingleChoiceItems(labels, values.indexOf(chosen)) { dialog, which ->
            chosen = values[which]
            applyTracks()
            dialog.dismiss()
        }.show()
    }

    /**
     * A fixed quality is an override of one variant: the highest not above the choice, and among those of that height
     * the lightest (YouTube also offers a high-bitrate 1080p, about twice the data). Auto leaves ExoPlayer adapting.
     */
    private fun applyQuality(p: Player, tracks: Tracks) {
        val all = variants(tracks)
        if (all.isEmpty()) return
        val params = p.trackSelectionParameters
        val builder = params.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).setMaxVideoSize(MAX_QUALITY * 16 / 9, MAX_QUALITY * 16 / 9)
        if (chosen > 0) {
            val height = all.filter { it.third <= chosen }.maxOfOrNull { it.third } ?: all.minOf { it.third }
            val (group, index, _) = all.filter { it.third == height }.minBy { it.first.getTrackFormat(it.second).bitrate }
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
            Log.i(TAG, "fixed ${height}p bitrate=${group.getTrackFormat(index).bitrate}")
        }
        val next = builder.build()
        if (next != params) p.trackSelectionParameters = next
    }

    private fun show() {
        if (player == null) return
        status.text = getString(
            R.string.vp_status, title, resolveSeconds, readySeconds,
            if (audioOnly.isChecked || playingHeight == 0) "-" else "${playingHeight}p",
            (bytes["video"] ?: 0L) / 1e6f, (bytes["audio"] ?: 0L) / 1e6f,
        )
    }

    private fun fail(message: String) {
        Log.w(TAG, "error: $message")
        status.text = getString(R.string.vp_error, message)
    }

    override fun onStop() {
        super.onStop()
        player?.pause()        // background playback belongs to the real implementation (the media service)
    }

    override fun onDestroy() {
        player?.release(); player = null
        super.onDestroy()
    }

    private companion object {
        const val TAG = "PYUSICVIDEO"
        const val MAX_QUALITY = 1080      // the phone screen is 1080 wide: more would only cost data
    }
}
