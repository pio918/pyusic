package com.pyusic.app.ui.downloads

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pyusic.app.AppGraph
import com.pyusic.app.ui.tui.TuiButton
import com.pyusic.app.R
import com.pyusic.app.ui.AppViewModel
import com.pyusic.app.ui.Tab
import com.pyusic.app.ui.components.SkeletonList
import com.pyusic.app.ui.components.StatusKind
import com.pyusic.app.ui.components.StatusView
import com.pyusic.app.ui.components.TrackMenuContext
import com.pyusic.app.ui.components.TrackRow
import com.pyusic.app.ui.library.ScreenHeader
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiCheckbox
import com.pyusic.app.ui.tui.TuiPanel

/** Downloads tab (design 7.9): storage, running downloads, downloaded tracks. */
@Composable
fun DownloadsScreen(app: AppViewModel, modifier: Modifier = Modifier, vm: DownloadsViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val dls by app.downloadStates.collectAsStateWithLifecycle()
    val player by AppGraph.player.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val colors = MaterialTheme.pyusic

    val doneCount = dls.count { it.value == "done" }
    LaunchedEffect(doneCount) { vm.refresh() }          // on entering the tab and whenever a download finishes
    val running = dls.count { it.value == "queued" || it.value == "downloading" }
    val shown = remember(ui.tracks, dls) { ui.tracks.filter { dls[it.track.id] != "absent" } }
    val tracks = remember(shown) { shown.map { it.track } }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Dimens.Space16)) {
        item(key = "header") { ScreenHeader(stringResource(R.string.dls_title)) }
        item(key = "storage") {
            TuiPanel(Modifier.padding(horizontal = Dimens.ScreenMargin).padding(bottom = Dimens.PanelGap), title = stringResource(R.string.dls_panel_storage)) {
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.Space4)) {
                    Text(
                        stringResource(R.string.dls_storage_value, Formatter.formatShortFileSize(ctx, shown.sumOf { it.bytes }), shown.size, Formatter.formatShortFileSize(ctx, ui.freeBytes)),
                        style = MaterialTheme.pyusicText.rowSub, color = colors.dim, modifier = Modifier.padding(horizontal = Dimens.Space8),
                    )
                    TuiCheckbox(ui.wifiOnly, vm::setWifiOnly, stringResource(R.string.set_wifi_only))
                }
            }
        }
        if (running > 0) item(key = "progress") {
            TuiPanel(Modifier.padding(horizontal = Dimens.ScreenMargin).padding(bottom = Dimens.PanelGap), title = stringResource(R.string.dls_panel_progress), subtitle = "$running") {
                var progress by remember { mutableStateOf<com.pyusic.app.data.DownloadProgress?>(null) }
                LaunchedEffect(Unit) {
                    while (true) { progress = runCatching { AppGraph.repository.downloadProgress() }.getOrNull(); kotlinx.coroutines.delay(1_000) }
                }
                Column(Modifier.padding(horizontal = Dimens.Space8, vertical = Dimens.Space8), verticalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
                    Text(
                        Glyphs.DOWNLOADING + " " + pluralStringResource(R.plurals.dls_progress_count, running, running),
                        style = MaterialTheme.pyusicText.body, color = colors.downloading,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    progress?.takeIf { it.total > 0 }?.let { p ->
                        val cells = 24
                        val filled = ((p.done + p.failed) * cells / p.total).coerceIn(0, cells)
                        Text(
                            Glyphs.BAR_FILL.repeat(filled) + Glyphs.BAR_EMPTY.repeat(cells - filled) + "  " + stringResource(R.string.dls_batch_count, p.done + p.failed, p.total),
                            style = MaterialTheme.pyusicText.rowSub, color = colors.downloading, maxLines = 1,
                        )
                    }
                    TuiButton(stringResource(R.string.dls_cancel), { app.cancelDownloads() })
                }
            }
        }
        when {
            ui.loading -> item(key = "loading") { SkeletonList(3) }
            ui.failed && tracks.isEmpty() -> item(key = "error") {
                StatusView(StatusKind.Error, stringResource(R.string.dls_error), actionLabel = stringResource(R.string.dls_retry), onAction = vm::refresh)
            }
            tracks.isEmpty() -> item(key = "empty") {
                StatusView(StatusKind.Empty, stringResource(R.string.dls_empty), actionLabel = stringResource(R.string.dls_open_library), onAction = { app.selectTab(Tab.Library) })
            }
            else -> item(key = "tracks") {
                TuiPanel(Modifier.padding(horizontal = Dimens.ScreenMargin), title = stringResource(R.string.dls_panel_tracks), subtitle = "${tracks.size}") {
                    Column(Modifier.fillMaxWidth()) {
                        tracks.forEachIndexed { i, t ->
                            key(t.id) {
                                TrackRow(
                                    track = t, actions = app, context = TrackMenuContext.Downloads,
                                    isCurrent = player.current?.id == t.id, isPlaying = player.isPlaying,
                                    onClick = { app.play(tracks, i) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
