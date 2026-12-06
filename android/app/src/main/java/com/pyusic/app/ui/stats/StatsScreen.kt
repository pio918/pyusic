package com.pyusic.app.ui.stats

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pyusic.app.R
import com.pyusic.app.ui.AppViewModel
import com.pyusic.app.ui.components.CoverImage
import com.pyusic.app.ui.components.PyusicSheet
import com.pyusic.app.ui.components.StatusKind
import com.pyusic.app.ui.components.StatusView
import com.pyusic.app.ui.components.TuiDialog
import com.pyusic.app.ui.library.ScreenHeader
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiButton
import com.pyusic.app.ui.tui.TuiGlyphButton
import com.pyusic.app.ui.tui.TuiPanel
import com.pyusic.app.ui.tui.TuiTextField
import com.pyusic.app.ui.tui.rememberTuiIndication

private const val BLOCKS = "▁▂▃▄▅▆▇█"

/** A thin horizontal bar, [fraction] of the full width (at least a sliver), drawn the same in every style: square in Pure, rounded otherwise. */
@Composable
private fun StatBar(fraction: Float, color: androidx.compose.ui.graphics.Color) {
    val shape = com.pyusic.app.ui.theme.pyusicShape(3.dp)
    androidx.compose.foundation.layout.Box(
        Modifier.padding(top = Dimens.Space4, end = Dimens.Space8).fillMaxWidth().height(6.dp)
            .background(MaterialTheme.pyusic.frame.copy(alpha = 0.35f), shape).clearAndSetSemantics { },
    ) {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth(fraction.coerceIn(0.03f, 1f)).fillMaxHeight().background(color, shape))
    }
}

@Composable
private fun duration(ms: Long): String {
    val min = (ms / 60_000).toInt()
    return if (min >= 60) stringResource(R.string.stats_hm, min / 60, min % 60) else stringResource(R.string.stats_m, min)
}

private fun periodLabel(p: String) = when (p) {
    "today" -> R.string.stats_p_today
    "week" -> R.string.stats_p_week
    "month" -> R.string.stats_p_month
    "year" -> R.string.stats_p_year
    else -> R.string.stats_p_all
}

/** Statistics page (opened from Library): totals, last 14 days, top artists and tracks. Genres are not available (see core/stats.py). */
@Composable
fun StatsScreen(app: AppViewModel, onBack: () -> Unit, modifier: Modifier = Modifier, vm: StatsViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val colors = MaterialTheme.pyusic
    val ctx = LocalContext.current
    var confirmClear by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Pair<String, Pair<String, String>>?>(null) }     // kind -> (key, shown name)
    var editGenre by remember { mutableStateOf<com.pyusic.app.data.StatArtist?>(null) }
    BackHandler(true) { onBack() }
    LaunchedEffect(Unit) { vm.load() }

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Dimens.Space16)) {
            ScreenHeader(stringResource(R.string.stats_title)) {
                TuiGlyphButton(Glyphs.BACK, stringResource(R.string.cd_back), onClick = onBack)
            }
            Column(Modifier.padding(horizontal = Dimens.ScreenMargin), verticalArrangement = Arrangement.spacedBy(Dimens.PanelGap)) {
                // period selector: five text chips, the active one in accent
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    STAT_PERIODS.forEach { p ->
                        val on = p == ui.period
                        val label = stringResource(periodLabel(p))
                        Text(
                            if (on) "[$label]" else label,
                            style = MaterialTheme.pyusicText.body.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Normal),
                            color = if (on) colors.accent else colors.dim,
                            maxLines = 1,
                            modifier = Modifier.heightIn(min = Dimens.MinTouch).clickable(role = Role.Tab, indication = rememberTuiIndication(), interactionSource = null) { vm.load(p) }
                                .padding(horizontal = Dimens.Space4).wrapContentHeight(Alignment.CenterVertically),
                        )
                    }
                }
                val s = ui.summary
                when {
                    ui.failed && s == null -> StatusView(StatusKind.Error, stringResource(R.string.stats_error), actionLabel = stringResource(R.string.lib_retry), onAction = { vm.load() })
                    s == null -> Text(Glyphs.LOADING_BLOCKS, style = MaterialTheme.pyusicText.body, color = colors.dim)
                    s.totalPlays == 0 && s.totalMs == 0L -> TuiPanel(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.stats_empty), style = MaterialTheme.pyusicText.body, color = colors.dim, modifier = Modifier.padding(Dimens.Space8))
                    }
                    else -> {
                        TuiPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.stats_panel_overview)) {
                            Column(verticalArrangement = Arrangement.spacedBy(Dimens.Space4), modifier = Modifier.padding(horizontal = Dimens.Space8)) {
                                Text(duration(s.ms), style = MaterialTheme.pyusicText.screenTitle, color = colors.accent)
                                Text(
                                    stringResource(R.string.stats_overview_line, s.plays, s.daysActive),
                                    style = MaterialTheme.pyusicText.rowSub, color = colors.dim,
                                )
                                Spacer(Modifier.height(Dimens.Space4))
                                Text(
                                    stringResource(R.string.stats_total_line, duration(s.totalMs), s.totalPlays,
                                        DateUtils.formatDateTime(ctx, (s.firstTs * 1000).toLong(), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)),
                                    style = MaterialTheme.pyusicText.rowSub, color = colors.dim,
                                )
                                if (s.streak > 1) Text(stringResource(R.string.stats_streak, s.streak), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                                s.artistMonth?.let { Text(stringResource(R.string.stats_artist_month, it.name, duration(it.ms)), style = MaterialTheme.pyusicText.rowSub, color = colors.dim) }
                                s.bestHour?.let { Text(stringResource(R.string.stats_best_hour, it), style = MaterialTheme.pyusicText.rowSub, color = colors.dim) }
                            }
                        }
                        TuiPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.stats_panel_days)) {
                            val max = (s.series.maxOrNull() ?: 0L).coerceAtLeast(1L)
                            val bars = s.series.joinToString(" ") { v -> if (v <= 0) "·" else BLOCKS[((v * (BLOCKS.length - 1)) / max).toInt().coerceIn(0, BLOCKS.length - 1)].toString() }
                            Text(
                                bars, style = MaterialTheme.pyusicText.screenTitle, color = colors.accent, maxLines = 1, softWrap = false,
                                modifier = Modifier.padding(Dimens.Space8).semantics { contentDescription = ctx.getString(R.string.stats_days_cd, s.series.count { it > 0 }) },
                            )
                        }
                        TuiPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.stats_panel_artists)) {
                            if (s.topArtists.isEmpty()) Text(stringResource(R.string.stats_none), style = MaterialTheme.pyusicText.rowSub, color = colors.dim, modifier = Modifier.padding(Dimens.Space8))
                            else Column {
                                val top = s.topArtists.first().ms.coerceAtLeast(1L)
                                s.topArtists.forEachIndexed { i, a ->
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = Dimens.MinTouch)
                                            .then(if (s.genresOnline) Modifier.clickable(role = Role.Button) { editGenre = a } else Modifier)
                                            .padding(horizontal = Dimens.Space8),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("${i + 1}", style = MaterialTheme.pyusicText.rowSub, color = colors.dim, modifier = Modifier.width(28.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(a.name, style = MaterialTheme.pyusicText.rowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            StatBar(a.ms.toFloat() / top, colors.accent)
                                        }
                                        Text(duration(a.ms), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                                        TuiGlyphButton(Glyphs.MENU, stringResource(R.string.stats_remove_cd, a.name), onClick = { removing = "artist" to (a.name to a.name) })
                                    }
                                }
                            }
                        }
                        TuiPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.stats_panel_tracks)) {
                            if (s.topTracks.isEmpty()) Text(stringResource(R.string.stats_none), style = MaterialTheme.pyusicText.rowSub, color = colors.dim, modifier = Modifier.padding(Dimens.Space8))
                            else Column {
                                val list = s.topTracks.map { it.track }
                                s.topTracks.forEachIndexed { i, t ->
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = Dimens.TrackRowHeight)
                                            .clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) { app.play(list, i) }
                                            .padding(horizontal = Dimens.Space8),
                                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.Space8),
                                    ) {
                                        Text("${i + 1}", style = MaterialTheme.pyusicText.rowSub, color = colors.dim, modifier = Modifier.width(20.dp))
                                        CoverImage(t.track, Dimens.TrackCover)
                                        Column(Modifier.weight(1f)) {
                                            Text(t.track.title.ifBlank { t.track.id }, style = MaterialTheme.pyusicText.rowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(t.track.channel, style = MaterialTheme.pyusicText.rowSub, color = colors.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Text(stringResource(R.string.stats_plays, t.plays), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                                        TuiGlyphButton(Glyphs.MENU, stringResource(R.string.stats_remove_cd, t.track.title), onClick = { removing = "track" to (t.track.id to t.track.title.ifBlank { t.track.id }) })
                                    }
                                }
                            }
                        }
                        TuiPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.stats_panel_genres)) {
                            val g = s.genres
                            when {
                                g == null -> Text(stringResource(R.string.stats_genres_off), style = MaterialTheme.pyusicText.rowSub, color = colors.dim, modifier = Modifier.padding(Dimens.Space8))
                                g.isEmpty() -> Text(stringResource(R.string.stats_none), style = MaterialTheme.pyusicText.rowSub, color = colors.dim, modifier = Modifier.padding(Dimens.Space8))
                                else -> Column {
                                    val top = g.first().ms.coerceAtLeast(1L)
                                    g.forEach { row ->
                                        Row(Modifier.fillMaxWidth().heightIn(min = Dimens.MinTouch).padding(horizontal = Dimens.Space8), verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text(row.name ?: stringResource(R.string.stats_genre_unknown), style = MaterialTheme.pyusicText.rowTitle, color = if (row.name == null) colors.dim else MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                StatBar(row.ms.toFloat() / top, if (row.name == null) colors.frame else colors.accent)
                                            }
                                            Text(duration(row.ms), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                                        }
                                    }
                                }
                            }
                        }
                        TuiButton(stringResource(R.string.stats_clear), { confirmClear = true }, Modifier.fillMaxWidth())
                    }
                }
            }
        }
        PyusicSheet(visible = editGenre != null, onDismiss = { editGenre = null }, title = stringResource(R.string.stats_genre_edit, editGenre?.name.orEmpty())) {
            editGenre?.let { artist ->
                var text by remember(artist.name) { mutableStateOf(artist.genre.orEmpty()) }
                val failed = stringResource(R.string.stats_genre_failed)
                fun save() { vm.setGenre(artist.name, text) { ok -> if (ok) editGenre = null else app.notify(failed) } }
                Column(Modifier.padding(Dimens.Space16), verticalArrangement = Arrangement.spacedBy(Dimens.Space12)) {
                    Text(stringResource(R.string.stats_genre_hint), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                    TuiTextField(text, { text = it.take(40) }, Modifier.fillMaxWidth(), placeholder = stringResource(R.string.stats_genre_placeholder), onImeAction = ::save)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TuiButton(stringResource(R.string.stats_genre_save), ::save, primary = true)
                    }
                }
            }
        }
        TuiDialog(
            visible = removing != null,
            title = stringResource(if (removing?.first == "artist") R.string.stats_remove_artist_title else R.string.stats_remove_title),
            message = stringResource(
                if (removing?.first == "artist") R.string.stats_remove_artist_message else R.string.stats_remove_message,
                removing?.second?.second.orEmpty(),
            ),
            confirmLabel = stringResource(R.string.stats_remove_confirm),
            cancelLabel = stringResource(R.string.set_cancel),
            onConfirm = {
                val r = removing
                removing = null
                if (r != null) vm.remove(r.first, r.second.first) { n -> app.notify(ctx.resources.getQuantityString(R.plurals.stats_removed_plurals, n, n)) }
            },
            onDismiss = { removing = null },
        )
        TuiDialog(
            visible = confirmClear,
            title = stringResource(R.string.stats_clear_title),
            message = stringResource(R.string.stats_clear_message),
            confirmLabel = stringResource(R.string.stats_clear_confirm),
            cancelLabel = stringResource(R.string.set_cancel),
            onConfirm = { confirmClear = false; vm.clear { app.notify(ctx.getString(R.string.stats_cleared)) } },
            onDismiss = { confirmClear = false },
        )
    }
}
