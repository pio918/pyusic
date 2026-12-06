package com.pyusic.app.ui

import com.pyusic.app.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pyusic.app.AppGraph
import com.pyusic.app.data.PlaylistRef
import com.pyusic.app.data.Track
import com.pyusic.app.playback.DownloadService
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

enum class Tab { Home, Library, Search, Downloads, Settings }

/**
 * A library detail page. [kind] is "remote" (YouTube playlist, [url] set), "local" (made in the app: open it with
 * `repository.localPlaylist(index)`) or "favorites" ([url] null). [index] is the playlist index in the library (-1 when n/a).
 */
data class Detail(val name: String, val url: String?, val kind: String = "remote", val index: Int = -1)

data class UiMessage(val text: String, val actionLabel: String? = null, val onAction: (() -> Unit)? = null)

/** Activity-wide state: navigation, snackbar messages, favorites and the track actions shared by all screens. */
class AppViewModel : ViewModel(), TrackActions {
    private val repo = AppGraph.repository
    private val player = AppGraph.player

    val tab = MutableStateFlow(Tab.Home)
    val detail = MutableStateFlow<Detail?>(null)

    /** Tab to return to when the detail page was opened from somewhere else (a search result); null = back to the Library list. */
    val detailFrom = MutableStateFlow<Tab?>(null)

    /** Opens a remote playlist or album found in the search: shown on the Library tab, Back returns to the search. */
    fun openFromSearch(name: String, url: String) {
        detail.value = Detail(name, url)
        detailFrom.value = Tab.Search
        tab.value = Tab.Library
    }

    fun closeDetail() {
        detail.value = null
        detailFrom.value?.let { tab.value = it }
        detailFrom.value = null
    }
    val nowPlayingOpen = MutableStateFlow(false)

    private val _messages = Channel<UiMessage>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private val _fav = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    override val favOverrides: StateFlow<Map<String, Boolean>> = _fav.asStateFlow()

    val streamMode = MutableStateFlow("auto")

    // ---- add to playlist (sheet state; the sheet itself is AddToPlaylistSheet / SheetHost) ----
    private val _addTarget = MutableStateFlow<Track?>(null)
    /** The track the "Add to playlist" sheet is open for, or null when closed. */
    val addToPlaylistTarget: StateFlow<Track?> = _addTarget.asStateFlow()
    private val _local = MutableStateFlow<List<PlaylistRef>>(emptyList())
    /** Local playlists (editable), refreshed every time the sheet opens. */
    val localPlaylists: StateFlow<List<PlaylistRef>> = _local.asStateFlow()
    private val _contains = MutableStateFlow<Set<Int>>(emptySet())
    /** Indexes (PlaylistRef.index) of the local playlists that already contain the target track. */
    val addToPlaylistContains: StateFlow<Set<Int>> = _contains.asStateFlow()

    // ---- downloads ----
    private val _dl = MutableStateFlow<Map<String, String>>(emptyMap())
    override val downloadStates: StateFlow<Map<String, String>> = _dl.asStateFlow()
    private val watched = LinkedHashSet<String>()
    private val graceUntil = HashMap<String, Long>()     // just requested: "absent" may still mean "about to start"
    private var dlJob: Job? = null

    fun setStreamMode(mode: String) {
        streamMode.value = mode
        viewModelScope.launch { repo.setStreamMode(mode) }
    }

    init {
        viewModelScope.launch { streamMode.value = runCatching { repo.streamMode() }.getOrDefault("auto") }
        // gentle backup reminder: only when the user has data and the last backup is over 30 days old (or never)
        viewModelScope.launch {
            val overdue = runCatching {
                repo.backupReminder() && repo.playlists().isNotEmpty() &&
                    System.currentTimeMillis() / 1000.0 - repo.lastBackup() > 30 * 86400
            }.getOrDefault(false)
            if (overdue) notify(AppGraph.string(R.string.bk_overdue))
        }
        // the service posts short notices (skipped track...): show them once, then clear
        viewModelScope.launch {
            player.state.map { it.message }.filterNotNull().distinctUntilChanged().collect {
                notify(it); player.clearMessage()
            }
        }
    }

    override fun notify(text: String, actionLabel: String?, onAction: (() -> Unit)?) {
        _messages.trySend(UiMessage(text, actionLabel, onAction))
    }

    override fun play(tracks: List<Track>, index: Int) = player.playQueue(tracks, index)

    override fun playNext(track: Track) { player.enqueue(track, true); notify(AppGraph.string(R.string.app_added_next)) }
    override fun enqueue(track: Track) { player.enqueue(track, false); notify(AppGraph.string(R.string.app_added_queue)) }

    override fun toggleFav(track: Track) {
        val before = track.isFav(_fav.value)
        _fav.update { it + (track.id to !before) }      // optimistic
        viewModelScope.launch {
            val now = runCatching { repo.toggleFavorite(track.copy(fav = before)) }.getOrNull()
            if (now == null) { _fav.update { it + (track.id to before) }; notify(AppGraph.string(R.string.app_favorite_failed)) }
            else _fav.update { it + (track.id to now) }
        }
    }

    override fun radio(track: Track) {
        notify(AppGraph.string(R.string.app_radio_starting))
        viewModelScope.launch {
            repo.radio(track.id)
                .onSuccess { if (it.isEmpty()) notify(AppGraph.string(R.string.app_radio_empty)) else player.playQueue(it, 0) }
                .onFailure { notify(it.message ?: AppGraph.string(R.string.app_radio_unavailable)) }
        }
    }

    override fun blockChannel(track: Track) {
        val name = track.channel.trim()
        if (name.isEmpty()) return
        viewModelScope.launch {
            runCatching { repo.blockChannel(name) }
            notify(AppGraph.string(R.string.channel_hidden, name), AppGraph.string(R.string.common_undo)) {
                viewModelScope.launch { runCatching { repo.unblockChannel(name) } }
            }
        }
    }

    override fun addToPlaylist(track: Track) {
        _addTarget.value = track
        _contains.value = emptySet()
        refreshLocalPlaylists(track)
    }

    fun dismissAddToPlaylist() { _addTarget.value = null }

    private fun refreshLocalPlaylists(track: Track) {
        viewModelScope.launch {
            val locals = runCatching { repo.playlists() }.getOrDefault(emptyList()).filter { it.isLocal }
            _local.value = locals
            _contains.value = locals.filter { p ->
                runCatching { repo.localPlaylist(p.index).getOrNull() }.getOrNull()?.any { it.id == track.id } == true
            }.map { it.index }.toSet()
        }
    }

    /** Adds the target track to local playlist [index]; closes the sheet and says what happened. */
    fun addTrackTo(index: Int, track: Track) {
        val name = _local.value.firstOrNull { it.index == index }?.name.orEmpty()
        _addTarget.value = null
        viewModelScope.launch {
            repo.addToPlaylist(index, listOf(track))
                .onSuccess { new ->
                    notify(AppGraph.string(if (new > 0) R.string.addpl_added else R.string.addpl_already, name))
                }
                .onFailure { notify(it.message ?: AppGraph.string(R.string.addpl_failed)) }
        }
    }

    /** Creates a local playlist called [name] containing the target track. Failure (e.g. duplicate name) is returned, not shown. */
    suspend fun createPlaylistAndAdd(name: String): Result<Int> {
        val track = _addTarget.value ?: return Result.failure(IllegalStateException("no target"))
        val clean = name.trim()
        val index = repo.createPlaylist(clean).getOrElse { return Result.failure(it) }
        val added = repo.addToPlaylist(index, listOf(track))
        if (added.isFailure) return Result.failure(added.exceptionOrNull()!!)
        _addTarget.value = null
        notify(AppGraph.string(R.string.addpl_created, clean))
        return Result.success(index)
    }

    override fun download(track: Track) = downloadPlaylist(listOf(track))

    override fun downloadPlaylist(tracks: List<Track>) {
        val todo = tracks.filter { !it.dead && _dl.value[it.id] !in listOf("done", "queued", "downloading") }
        if (todo.isEmpty()) return
        viewModelScope.launch {
            val wifiOnly = runCatching { repo.downloadsWifiOnly() }.getOrDefault(true)
            if (wifiOnly && !onUnmetered()) { notify(AppGraph.string(R.string.dl_wifi_only_blocked)); return@launch }
            startDownloads(todo)
        }
    }

    private fun onUnmetered(): Boolean {
        val cm = AppGraph.appContext.getSystemService(android.net.ConnectivityManager::class.java)
        return cm.getNetworkCapabilities(cm.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }

    /** Cancels the running downloads (and the waiting ones); the rows update on the next refresh. */
    fun cancelDownloads() {
        DownloadService.cancel(AppGraph.appContext)
        graceUntil.clear()
        notify(AppGraph.string(R.string.dls_cancelled))
        scheduleDownloadRefresh(1_500)
    }

    /** After "Remove all": every row we already watched is no longer downloaded. */
    fun clearDownloadStates() { graceUntil.clear(); _dl.update { m -> m.mapValues { "absent" } } }

    private fun startDownloads(todo: List<Track>) {
        DownloadService.start(AppGraph.appContext, todo)
        val until = System.currentTimeMillis() + 30_000
        todo.forEach { graceUntil[it.id] = until }
        watched.addAll(todo.map { it.id })
        _dl.update { m -> m + todo.associate { it.id to "queued" } }
        notify(AppGraph.appContext.resources.getQuantityString(R.plurals.dl_started, todo.size, todo.size))
        scheduleDownloadRefresh(1_000)
    }

    override fun removeDownload(track: Track) {
        _dl.update { it + (track.id to "absent") }
        graceUntil.remove(track.id)
        viewModelScope.launch {
            runCatching { repo.removeDownload(track.id) }
            notify(AppGraph.string(R.string.dl_removed))
            scheduleDownloadRefresh(0)
        }
    }

    override fun watchDownloads(ids: Collection<String>) {
        if (watched.addAll(ids.filter { it !in _dl.value })) scheduleDownloadRefresh(150)
    }

    /** One refresh now (after [delayMs]), then every 2 s while something is queued/downloading (or just requested). */
    private fun scheduleDownloadRefresh(delayMs: Long) {
        dlJob?.cancel()
        dlJob = viewModelScope.launch {
            delay(delayMs)
            while (true) {
                val m = runCatching { repo.downloadStates(watched.toList()) }.getOrNull() ?: break
                val now = System.currentTimeMillis()
                graceUntil.entries.removeAll { (id, until) -> m[id] in listOf("done", "error") || until < now }
                _dl.update { old -> old + m.filter { (id, st) -> !(st == "absent" && graceUntil.containsKey(id) && old[id] == "queued") } }
                val busy = m.values.any { it == "queued" || it == "downloading" } || graceUntil.isNotEmpty()
                if (!busy) break
                delay(2_000)
            }
        }
    }

    /** After "Delete all data": stop playing, forget the app's own files and preferences, show the empty app on Home. */
    fun afterWipe() {
        player.stopAndClear()
        DownloadService.cancel(AppGraph.appContext)
        java.io.File(AppGraph.appContext.filesDir, "covers").deleteRecursively()
        AppGraph.appContext.getSharedPreferences("ui", 0).edit().clear().apply()
        AppGraph.softStyle.value = false
        AppGraph.classicStyle.value = false
        clearDownloadStates()
        reloadAfterImport()
        tab.value = Tab.Home
    }

    /** After a backup import: forget cached favorites/overrides, apply the restored theme and stream mode, reload the library. */
    fun reloadAfterImport() {
        _fav.value = emptyMap()
        detail.value = null
        viewModelScope.launch {
            runCatching { repo.theme() }.onSuccess { AppGraph.themeId.value = it }
            runCatching { repo.streamMode() }.onSuccess { streamMode.value = it }
            AppGraph.libraryReloads.update { it + 1 }
        }
    }

    fun selectTab(t: Tab) {
        detailFrom.value = null
        if (t == tab.value && t == Tab.Library) detail.value = null
        tab.value = t
    }
}
