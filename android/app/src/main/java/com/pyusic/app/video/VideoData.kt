package com.pyusic.app.video

import com.chaquo.python.Python
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class VideoItem(
    val id: String, val title: String, val channel: String = "", val durationSec: Int = 0,
    val positionSec: Int = 0, val views: Long = 0, val finished: Boolean = false,
    val channelId: String = "", val published: Long = 0, val live: Boolean = false,
) {
    val thumbnailUrl get() = "https://i.ytimg.com/vi/$id/mqdefault.jpg"
}

data class ChannelItem(val id: String, val name: String, val avatar: String = "", val followers: Long = 0, val favorite: Boolean = false)

data class VideoShelf(
    val recent: List<VideoItem> = emptyList(), val searches: List<String> = emptyList(),
    val channels: List<ChannelItem> = emptyList(), val feed: List<VideoItem> = emptyList(),
    val feedStale: Boolean = false, val pageSize: Int = 20,
)

/** One page of a listing; [next] is the offset to ask for the following one. */
data class VideoPage(
    val videos: List<VideoItem>, val more: Boolean, val next: Int,
    val channels: List<ChannelItem> = emptyList(), val channel: ChannelItem? = null,
)

data class VideoStream(
    val url: String, val userAgent: String, val title: String, val channel: String, val durationSec: Int,
    val channelId: String, val published: Long, val views: Long,
)

data class VideoStart(val positionSec: Int, val audioOnly: Boolean, val quality: Int)

/** The channel page that is open over the video half, if any. */
object VideoNav {
    val channel = MutableStateFlow<ChannelItem?>(null)
    fun open(c: ChannelItem) { channel.value = c }
    fun close() { channel.value = null }
}

/** The video section's calls into the Python core (`video_*` in pyusic/core/api.py). */
object VideoData {
    private val api by lazy { Python.getInstance().getModule("pyusic.core.api") }

    private suspend fun json(fn: String, vararg args: Any?): JSONObject = withContext(Dispatchers.IO) {
        val r = JSONObject(api.callAttr(fn, *args).toString())
        if (!r.optBoolean("ok")) throw Exception(r.optString("error"))
        r
    }

    private fun JSONArray?.videos(): List<VideoItem> = if (this == null) emptyList() else List(length()) { i ->
        getJSONObject(i).let {
            VideoItem(
                it.getString("id"), it.optString("title"), it.optString("channel"), it.optInt("duration"),
                it.optInt("position"), it.optLong("views"), it.optBoolean("finished"),
                it.optString("channel_id"), it.optLong("published"), it.optBoolean("live"),
            )
        }
    }.distinctBy { it.id }

    private fun JSONObject.toChannel(favorite: Boolean = optBoolean("favorite")) =
        ChannelItem(getString("id"), optString("name"), optString("avatar"), optLong("followers"), favorite)

    private fun JSONObject.page() = VideoPage(
        getJSONArray("videos").videos(), optBoolean("more"), optInt("next"),
        optJSONArray("channels")?.let { a -> List(a.length()) { a.getJSONObject(it).toChannel() } }.orEmpty(),
        optJSONObject("channel")?.toChannel(),
    )

    suspend fun shelf(): VideoShelf = json("video_state").let { r ->
        val s = r.getJSONArray("searches")
        val c = r.getJSONArray("channels")
        VideoShelf(
            r.getJSONArray("recent").videos(), List(s.length()) { s.getString(it) },
            List(c.length()) { c.getJSONObject(it).toChannel(favorite = true) },
            r.getJSONArray("feed").videos(), r.optBoolean("feed_stale"), r.optInt("page_size", 20),
        )
    }

    suspend fun search(query: String, offset: Int = 0): VideoPage = json("video_search", query, offset).page()

    suspend fun channel(id: String, offset: Int = 0): VideoPage = json("video_channel", id, offset).page()

    /** Newest videos of the favorite channels; asks YouTube when [refresh] or the cached list is old. */
    suspend fun feed(refresh: Boolean): List<VideoItem> = json("video_feed", refresh).getJSONArray("videos").videos()

    suspend fun resolve(id: String): VideoStream = json("video_resolve", id).let {
        VideoStream(
            it.getString("url"), it.optString("user_agent"), it.optString("title"), it.optString("channel"), it.optInt("duration"),
            it.optString("channel_id"), it.optLong("published"), it.optLong("views"),
        )
    }

    suspend fun start(id: String, channel: String): VideoStart = json("video_start", id, channel).let {
        VideoStart(it.optInt("position"), it.optBoolean("audio_only"), it.optInt("quality"))
    }

    /** Blocking: call from a worker thread. */
    fun progress(v: VideoItem, positionSec: Long) {
        val o = JSONObject().put("id", v.id).put("title", v.title).put("channel", v.channel)
            .put("channel_id", v.channelId).put("duration", v.durationSec)
        api.callAttr("video_progress", o.toString(), positionSec)
    }

    private suspend fun run(fn: String, vararg args: Any?) = withContext(Dispatchers.IO) { api.callAttr(fn, *args); Unit }

    suspend fun setFavorite(c: ChannelItem, on: Boolean) = run(
        "video_set_favorite",
        JSONObject().put("id", c.id).put("name", c.name).put("avatar", c.avatar).put("followers", c.followers).toString(), on,
    )

    suspend fun remove(id: String) = run("video_remove", id)
    suspend fun removeSearch(query: String) = run("video_remove_search", query)
    suspend fun setQuality(quality: Int) = run("video_set_quality", quality)
    suspend fun setPageSize(size: Int) = run("video_set_page_size", size)
    suspend fun setChannelAudioOnly(channel: String, on: Boolean) = run("video_set_audio_only", channel, on)
}
