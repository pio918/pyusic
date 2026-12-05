package com.pyusic.app

import android.app.Application
import com.chaquo.python.Python
import kotlinx.coroutines.launch
import com.chaquo.python.android.AndroidPlatform
import com.pyusic.app.data.PythonRepository
import com.pyusic.app.playback.MediaControllerPlayer

class PyusicApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppGraph.appContext = this
        AppLanguage.ensureDefault()
        AppGraph.loadStyle()
        if (!Python.isStarted()) Python.start(AndroidPlatform(this))
        // the core keeps its data in the app's private folders (no storage permission needed)
        Python.getInstance().getModule("pyusic.core.api")
            .callAttr("init", filesDir.resolve("config").path, cacheDir.resolve("pyusic").path)
        AppGraph.repository = PythonRepository()
        AppGraph.player = MediaControllerPlayer(this)
        loadTheme()
        checkYtdlpUpdate()
        syncGenres()
    }

    /** Opt-in genre lookups (setting off by default): only on an unmetered network, in the background. */
    private fun syncGenres() {
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        val unmetered = cm.getNetworkCapabilities(cm.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
        if (!unmetered) return
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            kotlinx.coroutines.delay(15_000)          // let the app start first
            runCatching { com.pyusic.app.data.GenreSyncRunner.run() }
        }
    }

    private fun loadTheme() {
        // a plain read of one setting: fast, and avoids a flash of the default theme
        AppGraph.themeId.value = kotlinx.coroutines.runBlocking { AppGraph.repository.theme() }
    }

    /** At most once a day (the core decides), only on an unmetered network: fetch a newer yt-dlp. Applies at the next start. */
    private fun checkYtdlpUpdate() {
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        val unmetered = cm.getNetworkCapabilities(cm.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
        if (!unmetered) return
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            AppGraph.repository.ytdlpUpdate(false)
                .onSuccess { if (it) android.util.Log.i("PYUSIC", "yt-dlp updated, active at next start") }
                .onFailure { android.util.Log.i("PYUSIC", "yt-dlp update failed: ${it.message}") }
        }
    }
}
