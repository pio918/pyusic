package com.pyusic.app

import android.app.Application
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.pyusic.app.data.PythonRepository
import com.pyusic.app.playback.MediaControllerPlayer

class PyusicApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppGraph.appContext = this
        AppLanguage.ensureDefault()
        if (!Python.isStarted()) Python.start(AndroidPlatform(this))
        // the core keeps its data in the app's private folders (no storage permission needed)
        Python.getInstance().getModule("pyusic.core.api")
            .callAttr("init", filesDir.resolve("config").path, cacheDir.resolve("pyusic").path)
        AppGraph.repository = PythonRepository()
        AppGraph.player = MediaControllerPlayer(this)
    }
}
