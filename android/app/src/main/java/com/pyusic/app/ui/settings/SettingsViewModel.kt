package com.pyusic.app.ui.settings

import android.os.StatFs
import android.text.format.Formatter
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pyusic.app.AppGraph
import android.net.Uri
import com.pyusic.app.R
import com.pyusic.app.data.BackupSummary
import com.pyusic.app.data.AppUpdater
import com.pyusic.app.data.DownloadExport
import com.pyusic.app.data.DownloadsInfo
import com.pyusic.app.data.PublicFiles
import com.pyusic.app.data.UpdateInfo
import com.pyusic.app.data.YtdlpStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface UpdateUi {
    data object Idle : UpdateUi
    data object Checking : UpdateUi
    data object UpToDate : UpdateUi
    data class Updated(val version: String) : UpdateUi
    data object Failed : UpdateUi
}

private const val MAX_BACKUP_BYTES = 50 * 1024 * 1024

/** Everything the Settings screen shows besides what lives in AppViewModel (stream mode) and AppGraph (theme). */
class SettingsViewModel : ViewModel() {
    private val repo = AppGraph.repository

    private val _ytdlp = MutableStateFlow<YtdlpStatus?>(null)
    val ytdlp: StateFlow<YtdlpStatus?> = _ytdlp.asStateFlow()
    private val _update = MutableStateFlow<UpdateUi>(UpdateUi.Idle)
    val update: StateFlow<UpdateUi> = _update.asStateFlow()
    private val _wifiOnly = MutableStateFlow(true)
    val wifiOnly: StateFlow<Boolean> = _wifiOnly.asStateFlow()
    private val _info = MutableStateFlow(DownloadsInfo(0, 0))
    val info: StateFlow<DownloadsInfo> = _info.asStateFlow()
    private val _freeBytes = MutableStateFlow(0L)
    val freeBytes: StateFlow<Long> = _freeBytes.asStateFlow()
    private val _confirmRemoveAll = MutableStateFlow(false)
    /** The "Remove all downloads?" dialog; hosted by [SettingsDialogs] in the root. */
    val confirmRemoveAll: StateFlow<Boolean> = _confirmRemoveAll.asStateFlow()

    // ---- statistics: genres ----
    private val _genres = MutableStateFlow(false)
    val genresOnline: StateFlow<Boolean> = _genres.asStateFlow()
    fun setGenresOnline(on: Boolean) {
        _genres.value = on
        viewModelScope.launch {
            repo.setGenresOnline(on)
            if (on) com.pyusic.app.data.GenreSyncRunner.run()
        }
    }

    // ---- backup ----
    private val _lastBackup = MutableStateFlow(0.0)
    val lastBackup: StateFlow<Double> = _lastBackup.asStateFlow()
    private val _reminder = MutableStateFlow(true)
    val reminder: StateFlow<Boolean> = _reminder.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    private var exportText: String? = null
    private val _exported = MutableStateFlow<Uri?>(null)
    /** Set after a successful export: the "Save it somewhere safe" dialog (with Share) shows while non-null. */
    val exported: StateFlow<Uri?> = _exported.asStateFlow()
    private var importText: String? = null
    private val _pending = MutableStateFlow<BackupSummary?>(null)
    /** The backup file the user picked, waiting for Merge / Replace / Cancel. */
    val pendingImport: StateFlow<BackupSummary?> = _pending.asStateFlow()
    private val _confirmReplace = MutableStateFlow(false)
    val confirmReplace: StateFlow<Boolean> = _confirmReplace.asStateFlow()

    /** Builds the backup text; [onReady] gets the suggested file name for the system "Save as" picker. */
    fun prepareExport(notify: (String) -> Unit, onReady: (String) -> Unit) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            repo.backupExport()
                .onSuccess { exportText = it.text; onReady(it.name) }
                .onFailure { notify(AppGraph.string(R.string.bk_failed)) }
            _busy.value = false
        }
    }

    fun onExportUri(uri: Uri?, notify: (String) -> Unit) {
        val text = exportText ?: return
        exportText = null
        if (uri == null) return
        viewModelScope.launch {
            val ok = runCatching {
                withContext(Dispatchers.IO) { AppGraph.appContext.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) } }
            }.isSuccess
            if (ok) { _lastBackup.value = runCatching { repo.lastBackup() }.getOrDefault(0.0); _exported.value = uri }
            else notify(AppGraph.string(R.string.bk_failed))
        }
    }

    fun dismissExported() { _exported.value = null }

    fun onImportUri(uri: Uri?, notify: (String) -> Unit) {
        if (uri == null) return
        viewModelScope.launch {
            val text = runCatching {
                withContext(Dispatchers.IO) {
                    AppGraph.appContext.contentResolver.openInputStream(uri)!!.use { s ->
                        val b = s.readNBytes(MAX_BACKUP_BYTES + 1)
                        require(b.size <= MAX_BACKUP_BYTES)
                        String(b)
                    }
                }
            }.getOrNull()
            if (text == null) { notify(AppGraph.string(R.string.bk_unreadable)); return@launch }
            repo.backupInspect(text)
                .onSuccess { importText = text; _pending.value = it }
                .onFailure { notify(AppGraph.string(R.string.bk_invalid)) }
        }
    }

    fun cancelImport() { _pending.value = null; _confirmReplace.value = false; importText = null }
    fun askReplace() { _confirmReplace.value = true }
    fun dismissReplace() { _confirmReplace.value = false }

    /** Applies the pending backup. [onDone] runs on success (reload of the app state); [notify] gets the outcome text. */
    fun applyImport(mode: String, notify: (String) -> Unit, onDone: () -> Unit) {
        val text = importText ?: return
        _pending.value = null; _confirmReplace.value = false; importText = null
        viewModelScope.launch {
            repo.backupImport(text, mode)
                .onSuccess {
                    onDone()
                    notify(AppGraph.string(R.string.bk_imported, it.playlistsAdded, it.favoritesAdded, it.statsAdded))
                }
                .onFailure { notify(AppGraph.string(R.string.bk_invalid)) }
        }
    }

    fun setReminder(on: Boolean) {
        _reminder.value = on
        viewModelScope.launch { repo.setBackupReminder(on) }
    }

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            runCatching { repo.ytdlpStatus() }.onSuccess { _ytdlp.value = it }
            _wifiOnly.value = runCatching { repo.downloadsWifiOnly() }.getOrDefault(true)
            _genres.value = runCatching { repo.genresOnline() }.getOrDefault(false)
            _exportDl.value = runCatching { repo.exportDownloads() }.getOrDefault(true)
            _searchOnline.value = runCatching { repo.searchOnline() }.getOrDefault(false)
            _blocked.value = runCatching { repo.blockedChannels() }.getOrDefault(emptyList())
            _lastBackup.value = runCatching { repo.lastBackup() }.getOrDefault(0.0)
            _reminder.value = runCatching { repo.backupReminder() }.getOrDefault(true)
            refreshDownloads()
        }
    }

    suspend fun refreshDownloads() {
        runCatching { repo.downloadsInfo() }.onSuccess { _info.value = it }
        _freeBytes.value = runCatching { StatFs(AppGraph.appContext.filesDir.path).availableBytes }.getOrDefault(0L)
    }

    fun setWifiOnly(on: Boolean) {
        _wifiOnly.value = on
        viewModelScope.launch { repo.setDownloadsWifiOnly(on) }
    }

    // ---- search: smarter ordering (opt-in) and hidden channels ----
    private val _searchOnline = MutableStateFlow(false)
    val searchOnline: StateFlow<Boolean> = _searchOnline.asStateFlow()
    private val _blocked = MutableStateFlow<List<String>>(emptyList())
    val blocked: StateFlow<List<String>> = _blocked.asStateFlow()

    fun setSearchOnline(on: Boolean) {
        _searchOnline.value = on
        viewModelScope.launch { repo.setSearchOnline(on) }
    }

    fun unblock(name: String) {
        _blocked.value = _blocked.value.filterNot { it.equals(name, true) }
        viewModelScope.launch { runCatching { repo.unblockChannel(name) }.onSuccess { _blocked.value = it } }
    }

    // ---- copies in the public Download folder ----
    private val _exportDl = MutableStateFlow(true)
    val exportDl: StateFlow<Boolean> = _exportDl.asStateFlow()

    fun setExportDl(on: Boolean) {
        _exportDl.value = on
        viewModelScope.launch { repo.setExportDownloads(on) }
    }

    fun exportNow(notify: (String) -> Unit) {
        if (!PublicFiles.available) { notify(AppGraph.string(R.string.set_export_old_android)); return }
        viewModelScope.launch {
            val n = runCatching { withContext(Dispatchers.IO) { DownloadExport.run(AppGraph.appContext, repo) } }.getOrNull()
            notify(if (n == null) AppGraph.string(R.string.set_export_failed) else AppGraph.string(R.string.set_export_done, n))
        }
    }

    // ---- update of the app itself (GitHub Releases) ----
    sealed interface AppUpdateUi {
        data object Idle : AppUpdateUi
        data object Checking : AppUpdateUi
        data object UpToDate : AppUpdateUi
        data class Available(val info: UpdateInfo) : AppUpdateUi
        data class Downloading(val info: UpdateInfo, val percent: Int) : AppUpdateUi
        data object Failed : AppUpdateUi
    }
    private val _appUpdate = MutableStateFlow<AppUpdateUi>(AppUpdateUi.Idle)
    val appUpdate: StateFlow<AppUpdateUi> = _appUpdate.asStateFlow()

    fun checkApp() {
        if (_appUpdate.value is AppUpdateUi.Checking || _appUpdate.value is AppUpdateUi.Downloading) return
        _appUpdate.value = AppUpdateUi.Checking
        viewModelScope.launch {
            val ctx = AppGraph.appContext
            val r = runCatching { withContext(Dispatchers.IO) { AppUpdater.latest(ctx.getString(R.string.set_about_repo_url)) } }
            _appUpdate.value = r.fold(
                onSuccess = { i -> if (i != null && AppUpdater.isNewer(i.version, AppUpdater.installedVersion(ctx))) AppUpdateUi.Available(i) else AppUpdateUi.UpToDate },
                onFailure = { AppUpdateUi.Failed },
            )
        }
    }

    /** Backup into Download/Pyusic first (insurance), then download and open the system installer. */
    fun installApp(notify: (String) -> Unit) {
        val info = (_appUpdate.value as? AppUpdateUi.Available)?.info ?: return
        val ctx = AppGraph.appContext
        if (!AppUpdater.canInstall(ctx)) { notify(AppGraph.string(R.string.set_app_allow_install)); AppUpdater.askPermission(ctx); return }
        _appUpdate.value = AppUpdateUi.Downloading(info, 0)
        viewModelScope.launch {
            val ok = runCatching {
                withContext(Dispatchers.IO) {
                    runCatching { repo.backupExport().getOrNull()?.let { PublicFiles.exportText(ctx, "pyusic-before-update-${info.version}.json", it.text) } }
                    val apk = AppUpdater.download(ctx, info) { p -> _appUpdate.value = AppUpdateUi.Downloading(info, p) }
                    AppUpdater.install(ctx, apk)
                }
            }.isSuccess
            _appUpdate.value = if (ok) AppUpdateUi.Available(info) else AppUpdateUi.Failed
        }
    }

    fun setAuto(on: Boolean) {
        _ytdlp.value = _ytdlp.value?.copy(auto = on)
        viewModelScope.launch { repo.setYtdlpAuto(on) }
    }

    fun updateNow() {
        if (_update.value == UpdateUi.Checking) return
        _update.value = UpdateUi.Checking
        viewModelScope.launch {
            val r = repo.ytdlpUpdate(true)
            val status = runCatching { repo.ytdlpStatus() }.getOrNull()
            if (status != null) _ytdlp.value = status
            _update.value = r.fold(
                onSuccess = { updated -> if (updated) UpdateUi.Updated(status?.active.orEmpty()) else UpdateUi.UpToDate },
                onFailure = { UpdateUi.Failed },
            )
        }
    }

    // ---- delete all data: two confirmations (step 1 = "are you sure", step 2 = "really everything?") ----
    private val _wipeStep = MutableStateFlow(0)
    val wipeStep: StateFlow<Int> = _wipeStep.asStateFlow()
    fun askWipe() { _wipeStep.value = 1 }
    fun nextWipe() { _wipeStep.value = 2 }
    fun dismissWipe() { _wipeStep.value = 0 }

    /** Deletes everything; [onDone] gets whether it worked. */
    fun wipe(onDone: (Boolean) -> Unit) {
        _wipeStep.value = 0
        viewModelScope.launch {
            // stop the player first and let the service write its last bits (position, a stats slice): those must not land in the emptied library
            AppGraph.player.stopAndClear()
            kotlinx.coroutines.delay(1_000)
            val ok = runCatching { repo.wipeAll() }.getOrNull()?.isSuccess == true
            if (ok) refresh()
            onDone(ok)
        }
    }

    fun askRemoveAll() { _confirmRemoveAll.value = true }
    fun dismissRemoveAll() { _confirmRemoveAll.value = false }

    /** Deletes every downloaded file; [onDone] runs afterwards (snackbar, refresh of the lists). */
    fun removeAll(onDone: () -> Unit) {
        _confirmRemoveAll.value = false
        viewModelScope.launch {
            runCatching { repo.removeAllDownloads() }
            refreshDownloads()
            onDone()
        }
    }

    fun usedText(): String = Formatter.formatShortFileSize(AppGraph.appContext, _info.value.bytes)
}
