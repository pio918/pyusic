package com.pyusic.app.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.chaquo.python.Python
import com.pyusic.app.AppGraph
import com.pyusic.app.MainActivity
import com.pyusic.app.R
import com.pyusic.app.data.DownloadExport
import com.pyusic.app.data.Track
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * Downloads tracks for offline playback in the foreground (a notification with progress and a Cancel action).
 * The Python core does the work (pyusic.core.api.download, blocking); this service only polls its progress.
 * Start it with [start]; one batch at a time, later batches wait for the current one.
 */
class DownloadService : Service() {
    private val api by lazy { Python.getInstance().getModule("pyusic.core.api") }
    private val main = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<String>()      // JSON arrays of tracks
    private var running = false
    private var total = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            queue.clear()
            thread { runCatching { api.callAttr("download_cancel") } }
            return START_NOT_STICKY
        }
        val tracks = intent?.getStringExtra(EXTRA_TRACKS) ?: return START_NOT_STICKY.also { if (!running) stopSelf() }
        startForeground()
        queue.add(tracks)
        if (!running) runNext()
        return START_NOT_STICKY
    }

    private fun startForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.downloads_channel), NotificationManager.IMPORTANCE_LOW))
        val n = notification(0, 0)
        if (android.os.Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(NOTIF_ID, n)
    }

    private fun notification(done: Int, count: Int): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val cancel = PendingIntent.getService(
            this, 1, Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.downloads_title))
            .setContentText(if (count > 0) getString(R.string.downloads_progress, done, count) else getString(R.string.downloads_starting))
            .setProgress(count, done, count == 0)
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
            .addAction(0, getString(R.string.downloads_cancel), cancel)
            .build()
    }

    private fun runNext() {
        val json = queue.removeFirstOrNull() ?: run { running = false; stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return }
        running = true
        total = JSONArray(json).length()
        val poll = object : Runnable {
            override fun run() {
                if (!running) return
                thread {
                    val p = runCatching { JSONObject(api.callAttr("download_progress").toString()) }.getOrNull() ?: return@thread
                    val done = p.optInt("done") + p.optInt("failed")
                    getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification(done, p.optInt("total", total)))
                }
                main.postDelayed(this, 1_000)
            }
        }
        main.post(poll)
        thread {
            runCatching { api.callAttr("download", json, 3) }
            runCatching {                                   // also keep a copy in Download/Pyusic when the user wants it
                kotlinx.coroutines.runBlocking {
                    if (AppGraph.repository.exportDownloads()) DownloadExport.run(applicationContext, AppGraph.repository)
                }
            }
            main.post { running = false; main.removeCallbacks(poll); runNext() }
        }
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTIF_ID = 2001
        private const val EXTRA_TRACKS = "tracks"
        private const val ACTION_CANCEL = "com.pyusic.app.DOWNLOAD_CANCEL"

        /** Stops the batch being downloaded and forgets the ones waiting (what the notification's Cancel does). */
        fun cancel(context: Context) {
            context.startService(Intent(context, DownloadService::class.java).setAction(ACTION_CANCEL))
        }

        /** Queue [tracks] for download. Call while the app is visible (foreground services may not start from the background). */
        fun start(context: Context, tracks: List<Track>) {
            if (tracks.isEmpty()) return
            val a = JSONArray()
            tracks.forEach { a.put(JSONObject().put("id", it.id).put("title", it.title).put("channel", it.channel)
                .put("duration", it.durationSec).put("topic", it.topic)) }
            context.startForegroundService(Intent(context, DownloadService::class.java).putExtra(EXTRA_TRACKS, a.toString()))
        }
    }
}
