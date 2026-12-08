package com.pyusic.app.ui.settings

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pyusic.app.AppGraph
import com.pyusic.app.AppLanguage
import com.pyusic.app.R
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import com.pyusic.app.video.VideoData
import com.pyusic.app.ui.AppViewModel
import com.pyusic.app.ui.components.TuiDialog
import com.pyusic.app.ui.library.ScreenHeader
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.PyusicPalette
import com.pyusic.app.ui.theme.Palettes
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiButton
import com.pyusic.app.ui.tui.TuiCheckbox
import com.pyusic.app.ui.components.PyusicSheet
import com.pyusic.app.ui.tui.TuiPanel
import com.pyusic.app.ui.tui.TuiRadioRow
import com.pyusic.app.ui.tui.rememberTuiIndication

private fun themeNameRes(id: String) = when (id) {
    "tokyo-night" -> R.string.set_theme_tokyo_night
    "gruvbox" -> R.string.set_theme_gruvbox
    "nord" -> R.string.set_theme_nord
    "rose-pine" -> R.string.set_theme_rose_pine
    "latte" -> R.string.set_theme_latte
    else -> R.string.set_theme_mocha
}

/** Settings tab (design 7.10): Language, Theme, Playback, yt-dlp, Downloads, About. */
@Composable
fun SettingsScreen(app: AppViewModel, modifier: Modifier = Modifier, vm: SettingsViewModel = viewModel()) {
    val streamMode by app.streamMode.collectAsStateWithLifecycle()
    val themeId by AppGraph.themeId.collectAsStateWithLifecycle()
    val ytdlp by vm.ytdlp.collectAsStateWithLifecycle()
    val update by vm.update.collectAsStateWithLifecycle()
    val wifiOnly by vm.wifiOnly.collectAsStateWithLifecycle()
    val info by vm.info.collectAsStateWithLifecycle()
    val free by vm.freeBytes.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val colors = MaterialTheme.pyusic
    val language = remember { AppLanguage.current() }
    val lastBackup by vm.lastBackup.collectAsStateWithLifecycle()
    val reminder by vm.reminder.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val genresOnline by vm.genresOnline.collectAsStateWithLifecycle()
    val exportDl by vm.exportDl.collectAsStateWithLifecycle()
    val searchOnline by vm.searchOnline.collectAsStateWithLifecycle()
    val blocked by vm.blocked.collectAsStateWithLifecycle()
    val appUpdate by vm.appUpdate.collectAsStateWithLifecycle()
    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> vm.onExportUri(uri, app::notify) }
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> vm.onImportUri(uri, app::notify) }

    LaunchedEffect(Unit) { vm.refresh() }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Dimens.Space16)) {
        ScreenHeader(stringResource(R.string.set_title))
        Column(Modifier.padding(horizontal = Dimens.ScreenMargin), verticalArrangement = Arrangement.spacedBy(Dimens.PanelGap)) {
            TuiPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.set_panel_language)) {
                Column {
                    TuiRadioRow(language == "en", { AppLanguage.set("en") }, stringResource(R.string.set_lang_en))
                    TuiRadioRow(language == "it", { AppLanguage.set("it") }, stringResource(R.string.set_lang_it))
                }
            }
            val soft by AppGraph.softStyle.collectAsState()
            val classic by AppGraph.classicStyle.collectAsState()
            TuiPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.set_panel_style)) {
                Column {
                    TuiRadioRow(!soft, { AppGraph.setStyle("pure") }, stringResource(R.string.set_style_pure))
                    TuiRadioRow(soft && !classic, { AppGraph.setStyle("soft") }, stringResource(R.string.set_style_soft))
                    TuiRadioRow(classic, { AppGraph.setStyle("classic") }, stringResource(R.string.set_style_classic))
                }
            }
            TuiPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.set_panel_theme)) {
                Column {
                    Palettes.all.forEach { p -> ThemeRow(p, p.id == themeId) { AppGraph.setTheme(p.id) } }
                }
            }
            TuiPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.set_panel_playback)) {
                Column {
                    Text(stringResource(R.string.set_stream_mode), style = MaterialTheme.pyusicText.rowSub, color = colors.dim, modifier = Modifier.padding(horizontal = Dimens.Space8, vertical = Dimens.Space4))
                    TuiRadioRow(streamMode == "auto", { app.setStreamMode("auto") }, stringResource(R.string.set_stream_auto), description = stringResource(R.string.set_stream_auto_desc))
                    TuiRadioRow(streamMode == "opus", { app.setStreamMode("opus") }, stringResource(R.string.set_stream_opus), description = stringResource(R.string.set_stream_opus_desc))
                    TuiRadioRow(streamMode == "hls", { app.setStreamMode("hls") }, stringResource(R.string.set_stream_hls), description = stringResource(R.string.set_stream_hls_desc))
                }
            }
            TuiPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.set_panel_results)) {
                var size by remember { mutableStateOf(0) }
                val scope = rememberCoroutineScope()
                LaunchedEffect(Unit) { size = runCatching { VideoData.shelf().pageSize }.getOrDefault(20) }
                Column {
                    Text(stringResource(R.string.set_results_desc), style = MaterialTheme.pyusicText.rowSub, color = colors.dim, modifier = Modifier.padding(horizontal = Dimens.Space8, vertical = Dimens.Space4))
                    listOf(10, 20, 30, 50).forEach { n ->
                        TuiRadioRow(size == n, { size = n; scope.launch { VideoData.setPageSize(n) } }, stringResource(R.string.set_results_count, n))
                    }
                }
            }
            TuiPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.set_panel_ytdlp)) {
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.Space4)) {
                    val st = ytdlp
                    if (st != null) {
                        val inUse = st.inUse ?: st.bundled
                        KeyValue(stringResource(R.string.set_ytdlp_version), inUse)
                        if (st.active != null) KeyValue(stringResource(R.string.set_ytdlp_installed), st.active)
                        KeyValue(
                            stringResource(R.string.set_ytdlp_checked),
                            st.checkedAt?.let { DateUtils.formatDateTime(ctx, (it * 1000).toLong(), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL) }
                                ?: stringResource(R.string.set_ytdlp_never),
                        )
                        if (st.restartNeeded && update !is UpdateUi.Updated) Notice(stringResource(R.string.set_ytdlp_restart, st.active.orEmpty()), colors.warning)
                        if (st.lastError != null && update == UpdateUi.Idle) Notice(stringResource(R.string.set_ytdlp_last_failed), colors.warning)
                    }
                    when (val u = update) {
                        UpdateUi.UpToDate -> Notice(stringResource(R.string.set_ytdlp_up_to_date), colors.success, bang = false)
                        is UpdateUi.Updated -> Notice(stringResource(R.string.set_ytdlp_updated, u.version), colors.success, bang = false)
                        UpdateUi.Failed -> Notice(stringResource(R.string.set_ytdlp_failed), colors.error)
                        else -> {}
                    }
                    Spacer(Modifier.height(Dimens.Space4))
                    TuiButton(stringResource(R.string.set_ytdlp_update_now), vm::updateNow, loading = update == UpdateUi.Checking)
                    TuiCheckbox(ytdlp?.auto ?: true, vm::setAuto, stringResource(R.string.set_ytdlp_auto))
                }
            }
            TuiPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.set_panel_downloads)) {
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.Space4)) {
                    TuiCheckbox(wifiOnly, vm::setWifiOnly, stringResource(R.string.set_wifi_only))
                    Text(
                        stringResource(R.string.set_used) + "  " + stringResource(R.string.set_used_value, Formatter.formatShortFileSize(ctx, info.bytes), info.count, Formatter.formatShortFileSize(ctx, free)),
                        style = MaterialTheme.pyusicText.rowSub, color = colors.dim, modifier = Modifier.padding(horizontal = Dimens.Space8),
                    )
                    TuiCheckbox(exportDl, vm::setExportDl, stringResource(R.string.set_export_auto))
                    Text(stringResource(R.string.set_export_note), style = MaterialTheme.pyusicText.rowSub, color = colors.dim, modifier = Modifier.padding(horizontal = Dimens.Space8))
                    TuiButton(stringResource(R.string.set_export_now), { vm.exportNow(app::notify) }, enabled = info.count > 0)
                    TuiButton(stringResource(R.string.set_remove_all), vm::askRemoveAll, enabled = info.count > 0)
                }
            }
            TuiPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.set_panel_search)) {
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
                    TuiCheckbox(searchOnline, vm::setSearchOnline, stringResource(R.string.set_search_online))
                    Text(stringResource(R.string.set_search_online_note), style = MaterialTheme.pyusicText.rowSub, color = colors.dim, modifier = Modifier.padding(horizontal = Dimens.Space8))
                    if (blocked.isNotEmpty()) {
                        Text(stringResource(R.string.set_hidden_channels), style = MaterialTheme.pyusicText.rowSub, color = colors.dim, modifier = Modifier.padding(horizontal = Dimens.Space8))
                        blocked.forEach { name ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.Space8), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
                                Text(name, style = MaterialTheme.pyusicText.body, modifier = Modifier.weight(1f), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                TuiButton(stringResource(R.string.set_hidden_show), { vm.unblock(name) })
                            }
                        }
                    }
                }
            }
            TuiPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.set_panel_stats)) {
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
                    TuiCheckbox(genresOnline, vm::setGenresOnline, stringResource(R.string.set_genres_online))
                    Text(stringResource(R.string.set_genres_note), style = MaterialTheme.pyusicText.rowSub, color = colors.dim, modifier = Modifier.padding(horizontal = Dimens.Space8))
                }
            }
            TuiPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.set_panel_backup)) {
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
                    Text(stringResource(R.string.bk_explain), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                    val overdue = reminder && (lastBackup == 0.0 || System.currentTimeMillis() / 1000.0 - lastBackup > 30 * 86400)
                    KeyValue(
                        stringResource(R.string.bk_last),
                        if (lastBackup > 0) DateUtils.formatDateTime(ctx, (lastBackup * 1000).toLong(), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)
                        else stringResource(R.string.bk_never),
                    )
                    if (overdue) Notice(stringResource(R.string.bk_overdue), colors.warning)
                    TuiButton(stringResource(R.string.bk_export), { vm.prepareExport(app::notify) { name -> exportLauncher.launch(name) } }, Modifier.fillMaxWidth(), loading = busy)
                    TuiButton(stringResource(R.string.bk_import), { importLauncher.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }, Modifier.fillMaxWidth())
                    TuiCheckbox(reminder, vm::setReminder, stringResource(R.string.bk_reminder))
                }
            }
            TuiPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.set_panel_data)) {
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.Space8), modifier = Modifier.padding(horizontal = Dimens.Space8)) {
                    Text(stringResource(R.string.set_wipe_note), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                    TuiButton(stringResource(R.string.set_wipe), vm::askWipe, Modifier.fillMaxWidth())
                }
            }
            TuiPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.set_panel_about)) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty() }
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
                    Text(stringResource(R.string.set_about_version, version), style = MaterialTheme.pyusicText.rowTitle)
                    val upText = when (val u = appUpdate) {
                        is SettingsViewModel.AppUpdateUi.Available -> stringResource(R.string.set_app_available, u.info.version)
                        is SettingsViewModel.AppUpdateUi.Downloading -> stringResource(R.string.set_app_downloading, u.percent)
                        SettingsViewModel.AppUpdateUi.UpToDate -> stringResource(R.string.set_app_uptodate)
                        SettingsViewModel.AppUpdateUi.Failed -> stringResource(R.string.set_app_failed)
                        SettingsViewModel.AppUpdateUi.Checking -> stringResource(R.string.set_app_checking)
                        SettingsViewModel.AppUpdateUi.Idle -> null
                    }
                    if (upText != null) Text(upText, style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                    if (appUpdate is SettingsViewModel.AppUpdateUi.Available) {
                        TuiButton(stringResource(R.string.set_app_install), { vm.installApp(app::notify) }, Modifier.fillMaxWidth(), primary = true)
                        Text(stringResource(R.string.set_app_note), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                    } else {
                        TuiButton(stringResource(R.string.set_app_check), vm::checkApp, Modifier.fillMaxWidth(),
                            loading = appUpdate is SettingsViewModel.AppUpdateUi.Checking || appUpdate is SettingsViewModel.AppUpdateUi.Downloading)
                    }
                    Text(stringResource(R.string.set_about_purpose), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                    Text(stringResource(R.string.set_about_disclaimer), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                    Text(stringResource(R.string.set_about_credits), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                    TuiButton(stringResource(R.string.set_about_repo), onClick = {
                        ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(ctx.getString(R.string.set_about_repo_url))))
                    })
                }
            }
        }
    }
}

@Composable
private fun KeyValue(key: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.Space8), horizontalArrangement = Arrangement.spacedBy(Dimens.Space12)) {
        Text(key, style = MaterialTheme.pyusicText.rowSub, color = MaterialTheme.pyusic.dim, modifier = Modifier.weight(0.4f))
        Text(value, style = MaterialTheme.pyusicText.body, modifier = Modifier.weight(0.6f))
    }
}

@Composable
private fun Notice(text: String, color: androidx.compose.ui.graphics.Color, bang: Boolean = true) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.Space8).semantics { liveRegion = LiveRegionMode.Polite }, horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
        Text(if (bang) Glyphs.ERROR else Glyphs.CHECK, style = MaterialTheme.pyusicText.rowSub, color = color, modifier = Modifier.clearAndSetSemantics { })
        Text(text, style = MaterialTheme.pyusicText.rowSub, color = color)
    }
}

/** `(•) Name  ██████` with the theme's own colours as preview (decorative for TalkBack). */
@Composable
private fun ThemeRow(p: PyusicPalette, selected: Boolean, onSelect: () -> Unit) {
    val colors = MaterialTheme.pyusic
    val name = stringResource(themeNameRes(p.id))
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.MinTouch)
            .selectable(selected, role = Role.RadioButton, indication = rememberTuiIndication(), interactionSource = null, onClick = onSelect)
            .padding(horizontal = Dimens.Space8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Space12),
    ) {
        Box(Modifier.width(32.dp)) { com.pyusic.app.ui.classic.GlyphText(if (selected) Glyphs.RADIO_ON else Glyphs.RADIO_OFF, MaterialTheme.pyusicText.body, if (selected) colors.accent else colors.dim) }
        Text(name, style = MaterialTheme.pyusicText.body.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal), maxLines = 1, modifier = Modifier.weight(1f))
        // Mini preview of the theme: its own background, text colour, selection bar and the accent colours as small squares
        Row(
            Modifier.background(p.background, androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                .border(1.dp, p.muted, androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                .padding(horizontal = 6.dp, vertical = 6.dp).clearAndSetSemantics { },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Box(Modifier.size(width = 10.dp, height = 14.dp).background(p.foreground))
            Box(Modifier.size(width = 6.dp, height = 14.dp).background(p.selection))
            listOf(p.accent, p.red, p.yellow, p.green, p.magenta).forEach { c -> Box(Modifier.size(12.dp).background(c)) }
        }
    }
}

/** Confirmation dialog of Settings; place it late in the root `Box`. */
@Composable
fun SettingsDialogs(app: AppViewModel, vm: SettingsViewModel = viewModel()) {
    val ask by vm.confirmRemoveAll.collectAsStateWithLifecycle()
    val info by vm.info.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val exported by vm.exported.collectAsStateWithLifecycle()
    val pending by vm.pendingImport.collectAsStateWithLifecycle()
    val askReplace by vm.confirmReplace.collectAsStateWithLifecycle()
    TuiDialog(
        visible = exported != null,
        title = stringResource(R.string.bk_saved_title),
        message = stringResource(R.string.bk_saved_message),
        confirmLabel = stringResource(R.string.bk_share),
        cancelLabel = stringResource(R.string.bk_done),
        onConfirm = {
            exported?.let { uri ->
                ctx.startActivity(android.content.Intent.createChooser(
                    android.content.Intent(android.content.Intent.ACTION_SEND).setType("application/json")
                        .putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION),
                    ctx.getString(R.string.bk_share),
                ))
            }
            vm.dismissExported()
        },
        onDismiss = vm::dismissExported,
    )
    PyusicSheet(visible = pending != null && !askReplace, onDismiss = vm::cancelImport, title = stringResource(R.string.bk_import_title)) {
        pending?.let { sm ->
            Column(Modifier.padding(Dimens.Space16), verticalArrangement = Arrangement.spacedBy(Dimens.Space12)) {
                Text(
                    stringResource(R.string.bk_import_summary, sm.playlists, sm.tracks, sm.favorites,
                        DateUtils.formatDateTime(ctx, (sm.exportedAt * 1000).toLong(), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL), sm.statsPlays),
                    style = MaterialTheme.pyusicText.body,
                )
                Text(stringResource(R.string.bk_merge_hint), style = MaterialTheme.pyusicText.rowSub, color = MaterialTheme.pyusic.dim)
                TuiButton(stringResource(R.string.bk_merge), { vm.applyImport("merge", app::notify, app::reloadAfterImport) }, Modifier.fillMaxWidth(), primary = true)
                TuiButton(stringResource(R.string.bk_replace), vm::askReplace, Modifier.fillMaxWidth())
                TuiButton(stringResource(R.string.set_cancel), vm::cancelImport, Modifier.fillMaxWidth())
            }
        }
    }
    val wipeStep by vm.wipeStep.collectAsStateWithLifecycle()
    TuiDialog(
        visible = wipeStep == 1,
        title = stringResource(R.string.set_wipe_title),
        message = stringResource(R.string.set_wipe_message),
        confirmLabel = stringResource(R.string.set_wipe_continue),
        cancelLabel = stringResource(R.string.set_cancel),
        onConfirm = vm::nextWipe,
        onDismiss = vm::dismissWipe,
    )
    TuiDialog(
        visible = wipeStep == 2,
        title = stringResource(R.string.set_wipe_final_title),
        message = stringResource(R.string.set_wipe_final_message),
        confirmLabel = stringResource(R.string.set_wipe_confirm),
        cancelLabel = stringResource(R.string.set_cancel),
        onConfirm = { vm.wipe { ok -> if (ok) { app.afterWipe(); app.notify(ctx.getString(R.string.set_wipe_done)) } else app.notify(ctx.getString(R.string.set_wipe_failed)) } },
        onDismiss = vm::dismissWipe,
    )
    TuiDialog(
        visible = askReplace,
        title = stringResource(R.string.bk_replace_title),
        message = stringResource(R.string.bk_replace_message),
        confirmLabel = stringResource(R.string.bk_replace),
        cancelLabel = stringResource(R.string.set_cancel),
        onConfirm = { vm.applyImport("replace", app::notify, app::reloadAfterImport) },
        onDismiss = vm::cancelImport,
    )
    TuiDialog(
        visible = ask,
        title = stringResource(R.string.set_remove_all_title),
        message = stringResource(R.string.set_remove_all_message, Formatter.formatShortFileSize(ctx, info.bytes)),
        confirmLabel = stringResource(R.string.set_remove_all_confirm),
        cancelLabel = stringResource(R.string.set_cancel),
        onConfirm = {
            vm.removeAll {
                app.clearDownloadStates()
                app.notify(ctx.getString(R.string.set_removed_all))
            }
        },
        onDismiss = vm::dismissRemoveAll,
    )
}
