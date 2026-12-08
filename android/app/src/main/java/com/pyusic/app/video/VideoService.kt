package com.pyusic.app.video

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.pyusic.app.MainActivity
import com.pyusic.app.playback.PyusicNotificationProvider

/** Keeps the video's sound going outside the app, with its own notification next to the music one. */
class VideoService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(PyusicNotificationProvider(this, NOTIFICATION_ID))
        val open = PendingIntent.getActivity(
            this, 1,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_VIDEO, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, VideoEngine.playerFor(this)).setId("video").setCallback(object : MediaSession.Callback {
            override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
                if (controller.packageName != packageName && !controller.isTrusted) MediaSession.ConnectionResult.reject()
                else super.onConnect(session, controller)
        }).setSessionActivity(open).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Swiping the app away ends the video too. The music service decides about the process: do not kill it here. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        VideoEngine.save(sync = true)
        VideoEngine.player.value?.pause()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        session?.release()
        session = null
        VideoEngine.release()
        super.onDestroy()
    }

    private companion object { const val NOTIFICATION_ID = 1002 }
}
