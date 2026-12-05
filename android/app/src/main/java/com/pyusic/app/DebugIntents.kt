package com.pyusic.app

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
        intent.getStringExtra("style")?.let { AppGraph.setSoftStyle(it == "soft") }
        intent.getStringExtra("theme")?.let { Log.i("PYUSIC", "theme -> $it"); AppGraph.setTheme(it) }
        intent.getStringExtra("dl")?.let { ids ->     // --es dl id1,id2 : download for offline
            com.pyusic.app.playback.DownloadService.start(app, ids.split(",").map { com.pyusic.app.data.Track(id = it, title = it) })
        }
        if (intent.getBooleanExtra("ytdlp", false)) CoroutineScope(Dispatchers.Main).launch {
            Log.i("PYUSIC", "ytdlp status: " + AppGraph.repository.ytdlpStatus())
            Log.i("PYUSIC", "ytdlp update(force): " + AppGraph.repository.ytdlpUpdate(true))
            Log.i("PYUSIC", "ytdlp status: " + AppGraph.repository.ytdlpStatus())
        }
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
