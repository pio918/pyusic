package com.pyusic.app.data

import android.content.Context
import java.io.File

/** Copies the downloaded songs to Download/Pyusic/ (the ones already there are skipped). */
object DownloadExport {
    /** Returns how many files were copied now. */
    suspend fun run(ctx: Context, repo: PyusicRepository): Int {
        if (!PublicFiles.available) return 0
        var n = 0
        for (t in repo.downloadsList()) {
            val (path, title) = repo.downloadFile(t.track.id) ?: continue
            if (PublicFiles.exportFile(ctx, File(path), title)) n++
        }
        return n
    }
}
