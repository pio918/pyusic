package com.pyusic.app.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pyusic.app.R
import com.pyusic.app.data.SpotifyProgress
import com.pyusic.app.ui.AppViewModel
import com.pyusic.app.ui.tui.TuiButton
import com.pyusic.app.ui.tui.TuiPanel
import com.pyusic.app.ui.tui.TuiProgress
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText

/** Full-screen progress of a Spotify import: 0%..100%, how many songs were found, Cancel while running, a summary at the end. */
@Composable
fun SpotifyImportScreen(app: AppViewModel, vm: LibraryViewModel) {
    val p by vm.importState.collectAsState()
    val s = p ?: return
    val running = s.state == "reading" || s.state == "matching"
    BackHandler(true) { if (running) vm.cancelImport() else vm.closeImport() }
    val colors = MaterialTheme.pyusic
    Box(
        Modifier.fillMaxSize().background(colors.scrim).clickable(indication = null, interactionSource = null, onClick = {}),
        contentAlignment = Alignment.Center,
    ) {
        TuiPanel(Modifier.fillMaxWidth(0.92f).widthIn(max = 360.dp).background(colors.panelDark, com.pyusic.app.ui.theme.pyusicShape(14.dp)), title = stringResource(R.string.sp_title)) {
            Column(Modifier.padding(Dimens.Space8), verticalArrangement = Arrangement.spacedBy(Dimens.Space12)) {
                if (s.name.isNotEmpty()) Text(s.name, style = MaterialTheme.pyusicText.rowTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (s.state != "failed") {
                    Text(
                        "${s.percent}%", style = MaterialTheme.pyusicText.nowTitle, color = colors.accent,
                        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, textAlign = TextAlign.Center,
                    )
                    TuiProgress(s.percent / 100f, stringResource(R.string.sp_progress_cd, s.percent))
                }
                Text(
                    when (s.state) {
                        "reading" -> stringResource(R.string.sp_reading)
                        "matching" -> stringResource(R.string.sp_matching, s.found, s.total)
                        "failed" -> stringResource(R.string.sp_failed)
                        else -> stringResource(R.string.sp_done, s.found, s.total)
                    },
                    style = MaterialTheme.pyusicText.body, color = if (s.state == "failed") colors.error else colors.dim,
                )
                if (s.state == "done" && s.unsure.isNotEmpty()) Text(pluralStringResource(R.plurals.sp_unsure, s.unsure.size, s.unsure.size), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                if (s.state == "done" && s.repeated > 0) Text(pluralStringResource(R.plurals.sp_repeated, s.repeated, s.repeated), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                if (s.state == "done" && s.limited) Text(stringResource(R.string.sp_limit), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                if (s.state == "done" && s.missing.isNotEmpty()) Text(pluralStringResource(R.plurals.sp_missing, s.missing.size, s.missing.size), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.Space12, Alignment.End)) {
                    when {
                        running -> TuiButton(stringResource(R.string.sp_cancel), { vm.cancelImport() })
                        s.state == "done" -> {
                            TuiButton(stringResource(R.string.sp_close), { vm.closeImport() })
                            TuiButton(stringResource(R.string.sp_open), {
                                val name = s.name
                                vm.closeImport()
                                app.detail.value = com.pyusic.app.ui.Detail(name, null, "local", s.index)
                                app.tab.value = com.pyusic.app.ui.Tab.Library
                            }, primary = true)
                        }
                        else -> TuiButton(stringResource(R.string.sp_close), { vm.closeImport() }, primary = true)
                    }
                }
            }
        }
    }
}
