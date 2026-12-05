package com.pyusic.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.util.UUID

/** Playlist cover images picked from the gallery: copied (cropped square, 512 px) into the app's own folder; the core stores only the name. */
object CoverFiles {
    private const val SIZE = 512

    fun file(ctx: Context, name: String): File = File(File(ctx.filesDir, "covers"), name)

    /** Saves the picked image and returns its file name, or null if it could not be read. */
    fun import(ctx: Context, uri: Uri): String? = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (opts.outWidth / (sample * 2) >= SIZE && opts.outHeight / (sample * 2) >= SIZE) sample *= 2
        val bmp = ctx.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val side = minOf(bmp.width, bmp.height)
        val square = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
        val out = Bitmap.createScaledBitmap(square, minOf(side, SIZE), minOf(side, SIZE), true)
        val name = UUID.randomUUID().toString() + ".jpg"
        val f = file(ctx, name).also { it.parentFile?.mkdirs() }
        f.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        name
    }.getOrNull()

    /** Deletes cover files nothing refers to any more. */
    fun prune(ctx: Context, keep: Set<String>) {
        File(ctx.filesDir, "covers").listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
    }
}
