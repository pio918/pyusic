package com.pyusic.app.ui.components

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.pyusic.app.data.Track

fun formatTime(totalSec: Long): String {
    val s = totalSec.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** "Channel · 3:45" (parts omitted when unknown). */
fun Track.subtitle(): String =
    listOfNotNull(channel.takeIf { it.isNotBlank() }, durationSec.takeIf { it > 0 }?.let { formatTime(it.toLong()) })
        .joinToString(" · ")

/** True when the user turned system animations off ("Rimuovi animazioni"). */
@Composable
fun rememberReduceMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}
