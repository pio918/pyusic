package com.pyusic.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A newer build published on GitHub Releases. */
data class UpdateInfo(val version: String, val apkUrl: String, val size: Long, val sha256: String?, val notesUrl: String)

/**
 * Self-update from the project's GitHub Releases (https only, github hosts only): finds the newest release that has an APK,
 * downloads it into the app cache, checks size and SHA-256 when GitHub publishes one, and hands it to the system installer.
 * Android itself refuses an APK signed with a different key, and an update keeps all the app's data.
 */
object AppUpdater {
    private val HOSTS = listOf("github.com", "githubusercontent.com")

    fun installedVersion(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty()

    /** "0.10.1" > "0.9": compares the numeric parts; a missing part counts as 0. */
    fun isNewer(candidate: String, installed: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").split('.', '-').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val a = parts(candidate); val b = parts(installed)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun trusted(url: String): Boolean = runCatching {
        val u = URL(url); u.protocol == "https" && HOSTS.any { u.host == it || u.host.endsWith(".$it") }
    }.getOrDefault(false)

    private fun open(url: String): HttpURLConnection {
        require(trusted(url)) { "untrusted address" }
        return (URL(url).openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", "pyusic-app"); setRequestProperty("Accept", "application/vnd.github+json")
            connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = true
        }
    }

    /** The newest published release (pre-releases included) that carries an APK, or null if there is none. */
    fun latest(repoUrl: String): UpdateInfo? {
        val path = URL(repoUrl).path.trim('/')
        val conn = open("https://api.github.com/repos/$path/releases?per_page=10")
        val text = try { conn.inputStream.bufferedReader().use { it.readText() } } finally { conn.disconnect() }
        val all = JSONArray(text)
        return parseReleases(all)
    }

    internal fun parseReleases(all: JSONArray): UpdateInfo? {
        var best: UpdateInfo? = null
        for (i in 0 until all.length()) {
            val r = all.getJSONObject(i)
            if (r.optBoolean("draft")) continue
            val assets = r.optJSONArray("assets") ?: continue
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") && trusted(it.optString("browser_download_url")) } ?: continue
            val v = r.optString("tag_name").removePrefix("v")
            if (best == null || isNewer(v, best.version)) {
                best = UpdateInfo(v, apk.getString("browser_download_url"), apk.optLong("size"),
                    apk.optString("digest").removePrefix("sha256:").takeIf { it.length == 64 }, r.optString("html_url"))
            }
        }
        return best
    }

    /** Downloads the APK to the cache; [progress] gets 0..100. Throws on any mismatch, leaving no file behind. */
    fun download(ctx: Context, info: UpdateInfo, progress: (Int) -> Unit): File {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val out = File(dir, "pyusic-${info.version}.apk")
        val conn = open(info.apkUrl)
        try {
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.size
            val md = MessageDigest.getInstance("SHA-256")
            var done = 0L
            conn.inputStream.use { ins -> out.outputStream().use { os ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = ins.read(buf); if (n < 0) break
                    os.write(buf, 0, n); md.update(buf, 0, n); done += n
                    if (total > 0) progress((done * 100 / total).toInt())
                }
            } }
            if (info.size > 0 && done != info.size) error("incomplete download")
            val sum = md.digest().joinToString("") { "%02x".format(it) }
            if (info.sha256 != null && !sum.equals(info.sha256, ignoreCase = true)) error("checksum mismatch")
            return out
        } catch (e: Exception) {
            out.delete(); throw e
        } finally { conn.disconnect() }
    }

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    /** Opens the system screen where the user allows this app to install packages. */
    fun askPermission(ctx: Context) {
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
