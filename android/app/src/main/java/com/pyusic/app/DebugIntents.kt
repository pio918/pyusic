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
