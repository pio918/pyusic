package com.pyusic.app.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import java.io.File

/**
 * Copies files into the public Download folder (Download/Pyusic/) through MediaStore: no storage permission needed
 * on Android 10+, and the files show up in the Files app. Below Android 10 this is unavailable ([available]).
 */
object PublicFiles {
    const val FOLDER = "Pyusic"
    val available: Boolean get() = Build.VERSION.SDK_INT >= 29

    private fun clean(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(120).ifEmpty { "track" }

    private fun mime(ext: String) = when (ext.lowercase()) {
        "m4a", "mp4", "aac" -> "audio/mp4"
        "opus", "ogg" -> "audio/ogg"
        "webm" -> "audio/webm"
        "mp3" -> "audio/mpeg"
        "json" -> "application/json"
        else -> "application/octet-stream"
    }

    private fun exists(ctx: Context, name: String): Boolean {
        val uri = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        ctx.contentResolver.query(
            uri, arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
            arrayOf(name, "Download/$FOLDER/%"), null,
        )?.use { return it.moveToFirst() }
        return false
    }

    /** Copies [src] to Download/Pyusic/<title>.<ext>. Returns false if it was already there (or export is unavailable). */
    fun exportFile(ctx: Context, src: File, title: String): Boolean {
        if (!available) return false
        val name = clean(title) + "." + src.extension
        if (exists(ctx, name)) return false
        return write(ctx, name, mime(src.extension)) { out -> src.inputStream().use { it.copyTo(out) } }
    }

    /** Writes [text] to Download/Pyusic/<name> (a backup before an update). Replaces nothing: an existing name gets a numeric suffix. */
    fun exportText(ctx: Context, name: String, text: String): Boolean {
        if (!available) return false
        var n = clean(name.substringBeforeLast('.'))
        val ext = name.substringAfterLast('.', "json")
        var i = 1
        while (exists(ctx, "$n.$ext")) { n = clean(name.substringBeforeLast('.')) + "-" + (++i) }
        return write(ctx, "$n.$ext", mime(ext)) { it.write(text.toByteArray()) }
    }

    private fun write(ctx: Context, name: String, mime: String, body: (java.io.OutputStream) -> Unit): Boolean {
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/$FOLDER")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val res = ctx.contentResolver
        val uri = res.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return false
        return try {
            res.openOutputStream(uri)?.use(body) ?: error("no stream")
            res.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            true
        } catch (e: Exception) {
            res.delete(uri, null, null)
            false
        }
    }
}
