package com.pyusic.app.ui.downloads

import android.os.StatFs
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pyusic.app.AppGraph
import com.pyusic.app.data.DownloadedTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DownloadsUi(
    val tracks: List<DownloadedTrack> = emptyList(),
    val bytes: Long = 0,
    val freeBytes: Long = 0,
    val wifiOnly: Boolean = true,
    val loading: Boolean = true,
    val failed: Boolean = false,
)

class DownloadsViewModel : ViewModel() {
    private val repo = AppGraph.repository
    private val _ui = MutableStateFlow(DownloadsUi())
    val ui: StateFlow<DownloadsUi> = _ui.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            val list = runCatching { repo.downloadsList() }
            val wifi = runCatching { repo.downloadsWifiOnly() }.getOrDefault(true)
            val free = runCatching { StatFs(AppGraph.appContext.filesDir.path).availableBytes }.getOrDefault(0L)
            _ui.value = _ui.value.copy(
                tracks = list.getOrDefault(_ui.value.tracks), bytes = list.getOrDefault(emptyList()).sumOf { it.bytes },
                freeBytes = free, wifiOnly = wifi, loading = false, failed = list.isFailure,
            )
        }
    }

    fun setWifiOnly(on: Boolean) {
        _ui.value = _ui.value.copy(wifiOnly = on)
        viewModelScope.launch { repo.setDownloadsWifiOnly(on) }
    }
}
