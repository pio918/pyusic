package com.pyusic.app.ui.settings

import android.os.StatFs
import android.text.format.Formatter
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pyusic.app.AppGraph
import com.pyusic.app.data.DownloadsInfo
import com.pyusic.app.data.YtdlpStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface UpdateUi {
    data object Idle : UpdateUi
    data object Checking : UpdateUi
    data object UpToDate : UpdateUi
    data class Updated(val version: String) : UpdateUi
    data object Failed : UpdateUi
}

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

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            runCatching { repo.ytdlpStatus() }.onSuccess { _ytdlp.value = it }
            _wifiOnly.value = runCatching { repo.downloadsWifiOnly() }.getOrDefault(true)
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
