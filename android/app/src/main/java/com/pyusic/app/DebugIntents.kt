package com.pyusic.app

import com.pyusic.app.video.ChannelItem
import com.pyusic.app.video.VideoData
import com.pyusic.app.video.VideoEngine
import com.pyusic.app.video.VideoNav
import com.pyusic.app.video.VideoItem
import com.pyusic.app.video.VideoSheet
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Debug builds only: drive the app from adb without touching the screen, e.g.
 *   adb shell am start -n com.pyusic.app/.MainActivity --es search "daft punk" --ei play 0
 * Results go to logcat under the tag PYUSIC.
 */
object DebugIntents {
    fun handle(app: android.app.Activity, intent: Intent) {
        if (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        intent.getStringExtra("lang")?.let { Log.i("PYUSIC", "lang -> $it (was ${AppLanguage.current()})"); AppLanguage.set(it); Log.i("PYUSIC", "lang now ${AppLanguage.current()}") }
        if (intent.getBooleanExtra("gallery", false)) AppGraph.galleryThemes.value = (intent.getStringExtra("gtheme")?.split(",") ?: listOf("mocha", "latte"))
        intent.getStringExtra("style")?.let { AppGraph.setStyle(it) }
        intent.getStringExtra("theme")?.let { Log.i("PYUSIC", "theme -> $it"); AppGraph.setTheme(it) }
        intent.getStringExtra("dl")?.let { ids ->     // --es dl id1,id2 : download for offline
            // debug only: look the titles up (a search for an id finds that video) so the list shows names, not ids
            CoroutineScope(Dispatchers.Main).launch {
                val tracks = ids.split(",").map { id ->
                    AppGraph.repository.search(id).getOrNull()?.firstOrNull { it.id == id } ?: com.pyusic.app.data.Track(id = id, title = id)
                }
                com.pyusic.app.playback.DownloadService.start(app, tracks)
            }
        }
        if (intent.getBooleanExtra("ytdlp", false)) CoroutineScope(Dispatchers.Main).launch {
            Log.i("PYUSIC", "ytdlp status: " + AppGraph.repository.ytdlpStatus())
            Log.i("PYUSIC", "ytdlp update(force): " + AppGraph.repository.ytdlpUpdate(true))
            Log.i("PYUSIC", "ytdlp status: " + AppGraph.repository.ytdlpStatus())
        }
        // video section: --es mode video|music, --es vsearch "text", --es video <id>, --ei vquality 720 (0 = auto),
        // --ez vaudio true, --ez vfull true, --es vsheet quality|speed|none, --ez vexpand false,
        // --es channel <UC id> (with --ez vfav true|false to mark it), --es channel none, --es tab home|search|settings
        intent.getStringExtra("mode")?.let { AppGraph.setVideoMode(it == "video") }
        intent.getStringExtra("vsearch")?.let { AppGraph.setVideoMode(true); AppGraph.videoSearchRequest.value = it }
        intent.getStringExtra("tab")?.let { AppGraph.tabRequest.value = it }
        intent.getStringExtra("channel")?.let { id ->
            if (id == "none") VideoNav.close()
            else if (!intent.hasExtra("vfav")) { AppGraph.setVideoMode(true); VideoNav.open(ChannelItem(id, "")) }
            else CoroutineScope(Dispatchers.Main).launch {
                runCatching { VideoData.channel(id).channel!!.also { VideoData.setFavorite(it, intent.getBooleanExtra("vfav", true)) } }
                    .onSuccess { Log.i("PYUSIC", "favorite ${it.name} -> ${intent.getBooleanExtra("vfav", true)}"); VideoEngine.shelfChanges.value++ }
                    .onFailure { Log.i("PYUSIC", "favorite failed: ${it.message}") }
            }
        }
        intent.getStringExtra("video")?.let { AppGraph.setVideoMode(true); VideoEngine.play(VideoItem(it, it)) }
        if (intent.hasExtra("vquality")) VideoEngine.setQuality(intent.getIntExtra("vquality", 0))
        if (intent.hasExtra("vaudio")) VideoEngine.setAudioOnly(intent.getBooleanExtra("vaudio", false))
        if (intent.hasExtra("vfull")) VideoEngine.fullscreen.value = intent.getBooleanExtra("vfull", false)
        if (intent.hasExtra("vexpand")) VideoEngine.expanded.value = intent.getBooleanExtra("vexpand", true)
        intent.getStringExtra("vsheet")?.let { s -> VideoEngine.sheet.value = VideoSheet.entries.firstOrNull { it.name.equals(s, true) } }

        val q = intent.getStringExtra("search") ?: return
        CoroutineScope(Dispatchers.Main).launch {
            val r = AppGraph.repository.search(q)
            r.onFailure { Log.i("PYUSIC", "search failed: ${it.message}") }
            val tracks = r.getOrNull() ?: return@launch
            Log.i("PYUSIC", "search '$q' -> ${tracks.size} tracks, first: ${tracks.firstOrNull()?.title}")
            if (intent.hasExtra("play")) AppGraph.player.playQueue(tracks, intent.getIntExtra("play", 0))
        }
    }
}
