package com.pyusic.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.pyusic.app.ui.PyusicRoot
import com.pyusic.app.ui.debug.ComponentGalleryRoot
import com.pyusic.app.ui.theme.PyusicTheme
import com.pyusic.app.video.VideoEngine

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        if (savedInstanceState == null) {     // a rotation must not replay what the intent asked for
            handleOpenPlayer(intent)
            DebugIntents.handle(this, intent)
        }
        setContent {
            val gallery by AppGraph.galleryThemes.collectAsState()
            val g = gallery
            if (g != null) ComponentGalleryRoot(g) else PyusicTheme { com.pyusic.app.ui.adaptive.AdaptiveProvider { PyusicRoot() } }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleOpenPlayer(intent)
        DebugIntents.handle(this, intent)
    }

    private fun handleOpenPlayer(intent: android.content.Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_PLAYER, false) == true) AppGraph.openPlayerRequests.value++
        if (intent?.getBooleanExtra(EXTRA_OPEN_VIDEO, false) == true) {
            AppGraph.setVideoMode(true)
            if (VideoEngine.state.value.current != null) VideoEngine.expanded.value = true
        }
    }

    override fun onStart() {
        super.onStart()
        VideoEngine.setForeground(true)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) VideoEngine.setForeground(false)      // rotating is not leaving
    }

    companion object {
        const val EXTRA_OPEN_PLAYER = "com.pyusic.app.OPEN_PLAYER"
        const val EXTRA_OPEN_VIDEO = "com.pyusic.app.OPEN_VIDEO"
    }
}
