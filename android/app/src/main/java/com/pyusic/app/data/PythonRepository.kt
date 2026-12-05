package com.pyusic.app.data

import com.pyusic.app.AppGraph
import com.pyusic.app.R
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** [PyusicRepository] backed by the shared Python core (pyusic.core.api) through Chaquopy. */
class PythonRepository(private val io: CoroutineDispatcher = Dispatchers.IO) : PyusicRepository {
    private val api: PyObject by lazy { Python.getInstance().getModule("pyusic.core.api") }

    private suspend fun call(fn: String, vararg args: Any?): JSONObject = withContext(io) {
        JSONObject(api.callAttr(fn, *args).toString())
    }

    private fun JSONObject.failure(): Result<Nothing> =
        Result.failure(Exception(optString("error", AppGraph.string(R.string.common_generic_error))))

    private fun JSONArray.tracks(): List<Track> = List(length()) { i ->
        getJSONObject(i).let {
            Track(
                id = it.getString("id"), title = it.optString("title"), channel = it.optString("channel"),
                durationSec = it.optInt("duration"), topic = it.optBoolean("topic"),
                fav = it.optBoolean("fav"), dead = it.optBoolean("dead"),
            )
        }
    }

    private suspend fun tracksOf(fn: String, vararg args: Any?): Result<List<Track>> {
        val r = call(fn, *args)
        return if (r.optBoolean("ok")) Result.success(r.getJSONArray("tracks").tracks()) else r.failure()
    }

    override suspend fun resume(): ResumeData? = withContext(io) {
        val raw = JSONArray("[" + api.callAttr("setting", "resume", "null").toString() + "]").opt(0)
        val j = raw as? JSONObject ?: return@withContext null
        val tracks = j.optJSONArray("tracks")?.tracks().orEmpty()
        if (tracks.isEmpty()) null else ResumeData(tracks, j.optInt("index"), j.optLong("pos"))
    }

    override suspend fun search(query: String) = tracksOf("search", query)
    override suspend fun radio(trackId: String) = tracksOf("radio", trackId)

    override suspend fun playlist(url: String): Result<PlaylistContent> {
        val r = call("playlist", url)
        return if (r.optBoolean("ok"))
            Result.success(PlaylistContent(r.optString("title"), r.getJSONArray("tracks").tracks(), r.optBoolean("stale")))
        else r.failure()
    }

    override suspend fun cachedPlaylist(url: String): List<Track> =
        call("cached_playlist", url).getJSONArray("tracks").tracks()

    override suspend fun playlists(): List<PlaylistRef> {
        val a = call("playlists").getJSONArray("playlists")
        return List(a.length()) { PlaylistRef(a.getJSONObject(it).getString("name"), a.getJSONObject(it).getString("url")) }
    }

    override suspend fun addPlaylist(name: String, url: String) { call("add_playlist", name, url) }
    override suspend fun removePlaylist(index: Int) { call("remove_playlist", index) }
    override suspend fun favorites(): List<Track> = call("favorites").getJSONArray("tracks").tracks()

    override suspend fun toggleFavorite(track: Track): Boolean {
        val j = JSONObject().put("id", track.id).put("title", track.title).put("channel", track.channel)
            .put("duration", track.durationSec).put("topic", track.topic)
        return call("toggle_favorite", j.toString()).optBoolean("fav")
    }

    override suspend fun streamMode(): String = withContext(io) {
        JSONArray("[" + api.callAttr("setting", "stream", "auto").toString() + "]").getString(0)
    }

    override suspend fun setStreamMode(mode: String) {
        withContext(io) { api.callAttr("set_setting", "stream", JSONObject.quote(mode)) }
    }
}
