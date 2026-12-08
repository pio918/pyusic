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

    override suspend fun searchMore(query: String, asked: Int): Result<Pair<List<Track>, Int>> = call("search_more", query, asked).let {
        if (it.optBoolean("ok")) Result.success(it.getJSONArray("tracks").tracks() to it.optInt("asked")) else it.failure()
    }
    override suspend fun radio(trackId: String) = tracksOf("radio", trackId)

    override suspend fun searchPlaylists(query: String): List<PlaylistHit> = runCatching {
        val a = call("search_playlists", query).getJSONArray("playlists")
        List(a.length()) { a.getJSONObject(it).let { o -> PlaylistHit(o.optString("title"), o.optString("channel"), o.getString("url"), o.optBoolean("official")) } }
    }.getOrDefault(emptyList())

    override suspend fun searchOnline(): Boolean = withContext(io) {
        JSONArray("[" + api.callAttr("setting", "search_online", "false").toString() + "]").getBoolean(0)
    }

    override suspend fun setSearchOnline(enabled: Boolean) {
        withContext(io) { api.callAttr("set_setting", "search_online", enabled.toString()) }
    }

    private fun JSONObject.channels(): List<String> = optJSONArray("channels")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
    override suspend fun blockedChannels(): List<String> = call("channels_blocked").channels()
    override suspend fun blockChannel(name: String): List<String> = call("channel_block", name).channels()
    override suspend fun unblockChannel(name: String): List<String> = call("channel_unblock", name).channels()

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
        return List(a.length()) {
            val p = a.getJSONObject(it)
            PlaylistRef(p.getString("name"), p.optString("url"), p.optString("kind", "remote"), p.optInt("index", it),
                if (p.isNull("count")) null else p.optInt("count"),
                if (p.isNull("cover")) null else p.getJSONObject("cover").let { c ->
                    PlaylistCover(c.optString("kind", "none"), c.optString("file"), c.getJSONArray("tracks").let { ts ->
                        List(ts.length()) { k -> ts.getJSONObject(k).let { t -> Track(id = t.getString("id"), title = "", topic = t.optBoolean("topic")) } } })
                })
        }
    }

    override suspend fun addPlaylist(name: String, url: String) { call("add_playlist", name, url) }
    private fun JSONObject.spotify(): SpotifyProgress = SpotifyProgress(
        optString("state", "done"), optInt("done"), optInt("total"), optInt("found"), optString("name"), optInt("index", -1),
        optJSONArray("missing")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
        optJSONArray("unsure")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
        optString("error"), optBoolean("limited"), optInt("repeated"),
    )

    override suspend fun spotifyImport(link: String, name: String): Result<SpotifyProgress> =
        call("spotify_import", link, name).let { if (it.optBoolean("ok")) Result.success(it.spotify()) else it.failure() }
    override suspend fun spotifyProgress(): SpotifyProgress = call("spotify_progress").spotify()
    override suspend fun spotifyCancel() { call("spotify_cancel") }
    override suspend fun playlistReview(index: Int): List<ReviewItem> {
        val a = call("playlist_review", index).optJSONArray("review") ?: return emptyList()
        return List(a.length()) { i ->
            a.getJSONObject(i).let { r ->
                ReviewItem(r.optString("state"), r.optString("title"), r.optString("artists"), r.optString("query"),
                    r.optJSONObject("video")?.optString("title").orEmpty())
            }
        }
    }
    override suspend fun playlistReviewDone(index: Int, query: String) { call("playlist_review_done", index, query) }
    override suspend fun removePlaylist(index: Int) { call("remove_playlist", index) }

    private fun tracksJson(tracks: List<Track>) = JSONArray().also { a ->
        tracks.forEach { a.put(JSONObject().put("id", it.id).put("title", it.title).put("channel", it.channel)
            .put("duration", it.durationSec).put("topic", it.topic)) }
    }.toString()

    /** JSON null (or missing) -> Kotlin null; org.json would otherwise return the text "null". */
    private fun JSONObject.nullable(key: String): String? = if (isNull(key)) null else optString(key).ifEmpty { null }

    private fun <T> JSONObject.toResult(read: JSONObject.() -> T): Result<T> = if (optBoolean("ok")) Result.success(read()) else failure()

    override suspend fun createPlaylist(name: String) = call("create_playlist", name).toResult { getInt("result") }
    override suspend fun setPlaylistCover(index: Int, kind: String, ref: String) = call("playlist_cover_set", index, kind, ref).toResult { }
    override suspend fun renamePlaylist(index: Int, name: String) = call("rename_playlist", index, name).toResult { }
    override suspend fun addToPlaylist(index: Int, tracks: List<Track>) =
        call("add_to_playlist", index, tracksJson(tracks)).toResult { getInt("result") }
    override suspend fun removeFromPlaylist(index: Int, position: Int) = call("remove_from_playlist", index, position).toResult { }
    override suspend fun moveInPlaylist(index: Int, from: Int, to: Int) = call("move_in_playlist", index, from, to).toResult { }
    override suspend fun localPlaylist(index: Int) = call("local_playlist", index).toResult { getJSONArray("tracks").tracks() }

    override suspend fun discover(refresh: Boolean, nowPlayingId: String?) =
        call("discover", refresh, nowPlayingId.orEmpty()).toResult {
            DiscoverResult(getJSONArray("tracks").tracks(), nullable("reason"), optBoolean("from_cache"))
        }

    override suspend fun ytdlpStatus(): YtdlpStatus = call("ytdlp_status").let {
        YtdlpStatus(
            bundled = it.optString("bundled"), active = it.nullable("active"),
            inUse = it.nullable("in_use"), auto = it.optBoolean("auto", true),
            restartNeeded = it.optBoolean("restart_needed"),
            checkedAt = if (it.isNull("checked_at")) null else it.optDouble("checked_at"),
            lastError = it.nullable("last_error"),
        )
    }

    override suspend fun ytdlpUpdate(force: Boolean): Result<Boolean> = call("ytdlp_update_now", force).let {
        if (it.optBoolean("skipped")) Result.success(false)
        else if (it.optBoolean("ok")) Result.success(it.optBoolean("updated"))
        else Result.failure(Exception(it.optString("error")))
    }

    override suspend fun setYtdlpAuto(enabled: Boolean) { withContext(io) { api.callAttr("set_setting", "ytdlp_auto", enabled.toString()) } }

    override suspend fun downloadStates(ids: List<String>): Map<String, String> {
        val s = call("download_states", JSONArray(ids).toString()).getJSONObject("states")
        return ids.associateWith { s.optString(it, "absent") }
    }

    override suspend fun downloadProgress() = call("download_progress").let { DownloadProgress(it.optInt("done"), it.optInt("failed"), it.optInt("total"), it.optBoolean("running")) }
    override suspend fun downloadsInfo() = call("downloads_info").let { DownloadsInfo(it.optLong("bytes"), it.optInt("count")) }
    override suspend fun downloadsList(): List<DownloadedTrack> {
        val a = call("downloads_list").getJSONArray("tracks")
        val tracks = a.tracks()
        return List(tracks.size) { DownloadedTrack(tracks[it], a.getJSONObject(it).optLong("size")) }
    }

    override suspend fun downloadsWifiOnly(): Boolean = withContext(io) {
        JSONArray("[" + api.callAttr("setting", "downloads_wifi_only", "true").toString() + "]").getBoolean(0)
    }

    override suspend fun exportDownloads(): Boolean = withContext(io) {
        JSONArray("[" + api.callAttr("setting", "export_downloads", "true").toString() + "]").getBoolean(0)
    }

    override suspend fun setExportDownloads(enabled: Boolean) {
        withContext(io) { api.callAttr("set_setting", "export_downloads", enabled.toString()) }
    }

    override suspend fun downloadFile(id: String): Pair<String, String>? = call("download_file", id).let {
        if (it.optBoolean("ok")) it.getString("path") to it.optString("title", id) else null
    }

    override suspend fun setDownloadsWifiOnly(enabled: Boolean) {
        withContext(io) { api.callAttr("set_setting", "downloads_wifi_only", enabled.toString()) }
    }

    override suspend fun statsSummary(period: String): Result<StatsSummary> = call("stats_summary", period, 10).let { j ->
        if (!j.optBoolean("ok")) return@let j.failure()
        val arts = j.getJSONArray("top_artists").let { a -> List(a.length()) { a.getJSONObject(it).let { o -> StatArtist(o.getString("name"), o.optLong("ms"), o.optInt("plays"), if (o.isNull("genre")) null else o.getString("genre")) } } }
        val trs = j.getJSONArray("top_tracks").let { a -> List(a.length()) { a.getJSONObject(it).let { o ->
            StatTrack(Track(id = o.getString("id"), title = o.optString("title"), channel = o.optString("artist")), o.optLong("ms"), o.optInt("plays")) } } }
        val ser = j.getJSONArray("series").let { a -> List(a.length()) { a.getJSONObject(it).optLong("ms") } }
        Result.success(StatsSummary(period, j.optLong("ms"), j.optInt("plays"), j.optInt("days_active"), arts, trs, ser,
            j.optLong("total_ms"), j.optInt("total_plays"), j.optDouble("first_ts", 0.0), j.optInt("streak"),
            if (j.isNull("best_hour")) null else j.optInt("best_hour"),
            if (j.isNull("genres")) null else j.getJSONArray("genres").let { a -> List(a.length()) { a.getJSONObject(it).let { o ->
                StatGenre(if (o.isNull("name")) null else o.getString("name"), o.optLong("ms"), o.optInt("plays")) } } },
            j.optBoolean("genres_online"),
            if (j.isNull("artist_month")) null else j.getJSONObject("artist_month").let { StatArtist(it.getString("name"), it.optLong("ms"), 0) }))
    }

    override suspend fun genreSet(artist: String, genre: String): Result<Unit> = call("genres_set", artist, genre).let {
        if (it.optBoolean("ok")) Result.success(Unit) else it.failure()
    }
    override suspend fun wipeAll(): Result<Unit> = call("wipe_all").let { if (it.optBoolean("ok")) Result.success(Unit) else it.failure() }
    override suspend fun statsClear() { call("stats_clear") }
    override suspend fun statsRemove(kind: String, key: String): Int = call("stats_remove", kind, key).optInt("removed")

    override suspend fun genresOnline(): Boolean = withContext(io) {
        JSONArray("[" + api.callAttr("setting", "genres_online", "false").toString() + "]").getBoolean(0)
    }
    override suspend fun setGenresOnline(enabled: Boolean) { withContext(io) { api.callAttr("set_setting", "genres_online", enabled.toString()) } }
    override suspend fun genresResolve(limit: Int): Result<GenreSync> = call("genres_resolve", limit).let {
        if (it.optBoolean("ok")) Result.success(GenreSync(it.optInt("resolved"), it.optInt("not_found"), it.optInt("pending"), it.optBoolean("stopped"))) else it.failure()
    }

    private fun JSONObject.summary() = getJSONObject("summary").let {
        BackupSummary(it.optInt("playlists"), it.optInt("local_playlists"), it.optInt("tracks"), it.optInt("favorites"), it.optDouble("exported_at", 0.0), it.optInt("stats_plays"))
    }

    override suspend fun backupExport(): Result<BackupFile> = call("backup_export").let {
        if (it.optBoolean("ok")) Result.success(BackupFile(it.getString("name"), it.getString("text"), it.summary())) else it.failure()
    }

    override suspend fun backupInspect(text: String): Result<BackupSummary> = call("backup_inspect", text).let {
        if (it.optBoolean("ok")) Result.success(it.summary()) else it.failure()
    }

    override suspend fun backupImport(text: String, mode: String): Result<BackupResult> = call("backup_import", text, mode).let {
        if (it.optBoolean("ok")) Result.success(BackupResult(it.optInt("playlists_added"), it.optInt("favorites_added"), it.optString("safety_copy"), it.optInt("stats_added"))) else it.failure()
    }

    override suspend fun lastBackup(): Double = withContext(io) { api.callAttr("setting", "last_backup", "0").toString().toDoubleOrNull() ?: 0.0 }
    override suspend fun backupReminder(): Boolean = withContext(io) {
        JSONArray("[" + api.callAttr("setting", "backup_reminder", "true").toString() + "]").getBoolean(0)
    }
    override suspend fun setBackupReminder(enabled: Boolean) { withContext(io) { api.callAttr("set_setting", "backup_reminder", enabled.toString()) } }

    override suspend fun removeDownload(id: String) { withContext(io) { api.callAttr("download_remove", id) } }
    override suspend fun removeAllDownloads() { withContext(io) { api.callAttr("download_remove_all") } }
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

    override suspend fun theme(): String = withContext(io) {
        JSONArray("[" + api.callAttr("setting", "theme", "mocha").toString() + "]").getString(0)
    }

    override suspend fun setTheme(id: String) {
        withContext(io) { api.callAttr("set_setting", "theme", JSONObject.quote(id)) }
    }

    override suspend fun searchHistory(): List<String> = withContext(io) {
        val a = JSONArray("[" + api.callAttr("setting", "search_history", "[]").toString() + "]").optJSONArray(0)
        if (a == null) emptyList() else List(a.length()) { a.optString(it) }.filter { it.isNotBlank() }
    }

    override suspend fun setSearchHistory(items: List<String>) {
        withContext(io) { api.callAttr("set_setting", "search_history", JSONArray(items).toString()) }
    }
}
