package com.pyusic.app.video

import com.chaquo.python.Python
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class VideoItem(
    val id: String, val title: String, val channel: String = "", val durationSec: Int = 0,
    val positionSec: Int = 0, val views: Long = 0, val finished: Boolean = false,
) {
    val thumbnailUrl get() = "https://i.ytimg.com/vi/$id/mqdefault.jpg"
}

data class VideoShelf(val recent: List<VideoItem> = emptyList(), val searches: List<String> = emptyList())

data class VideoStream(val url: String, val userAgent: String, val title: String, val channel: String, val durationSec: Int)

data class VideoStart(val positionSec: Int, val audioOnly: Boolean, val quality: Int)

/** The video section's calls into the Python core (`video_*` in pyusic/core/api.py). */
object VideoData {
    private val api by lazy { Python.getInstance().getModule("pyusic.core.api") }

    private suspend fun json(fn: String, vararg args: Any?): JSONObject = withContext(Dispatchers.IO) {
        val r = JSONObject(api.callAttr(fn, *args).toString())
        if (!r.optBoolean("ok")) throw Exception(r.optString("error"))
        r
    }

    private fun JSONArray.videos() = List(length()) { i ->
        getJSONObject(i).let {
            VideoItem(
                it.getString("id"), it.optString("title"), it.optString("channel"), it.optInt("duration"),
                it.optInt("position"), it.optLong("views"), it.optBoolean("finished"),
            )
        }
    }

    suspend fun shelf(): VideoShelf = json("video_state").let { r ->
        val s = r.getJSONArray("searches")
        VideoShelf(r.getJSONArray("recent").videos(), List(s.length()) { s.getString(it) })
    }

    suspend fun search(query: String): List<VideoItem> = json("video_search", query).getJSONArray("videos").videos().distinctBy { it.id }

    suspend fun resolve(id: String): VideoStream = json("video_resolve", id).let {
        VideoStream(it.getString("url"), it.optString("user_agent"), it.optString("title"), it.optString("channel"), it.optInt("duration"))
    }

    suspend fun start(id: String, channel: String): VideoStart = json("video_start", id, channel).let {
        VideoStart(it.optInt("position"), it.optBoolean("audio_only"), it.optInt("quality"))
    }

    /** Blocking: call from a worker thread. */
    fun progress(v: VideoItem, positionSec: Long) {
        val o = JSONObject().put("id", v.id).put("title", v.title).put("channel", v.channel).put("duration", v.durationSec)
        api.callAttr("video_progress", o.toString(), positionSec)
    }

    private suspend fun run(fn: String, vararg args: Any?) = withContext(Dispatchers.IO) { api.callAttr(fn, *args); Unit }

    suspend fun remove(id: String) = run("video_remove", id)
    suspend fun removeSearch(query: String) = run("video_remove_search", query)
    suspend fun setQuality(quality: Int) = run("video_set_quality", quality)
    suspend fun setChannelAudioOnly(channel: String, on: Boolean) = run("video_set_audio_only", channel, on)
}
