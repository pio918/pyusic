package com.pyusic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pyusic.app.R
import com.pyusic.app.data.Track
import com.pyusic.app.ui.AppViewModel
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiButton
import com.pyusic.app.ui.tui.TuiTextField
import com.pyusic.app.ui.tui.rememberTuiIndication
import kotlinx.coroutines.launch

/**
 * Hook for the root screen: ONE line, as the last child of the full-screen root Box:
 * `SheetHost(app)`. It shows every in-window sheet that is driven by [AppViewModel] state
 * (today only "Add to playlist", opened by `TrackActions.addToPlaylist(track)`).
 */
@Composable
fun SheetHost(app: AppViewModel) {
    AddToPlaylistSheet(app)
}

/**
 * "Add to playlist" sheet (design 7.7): local playlists with track count and `✓` if the track is already in; tap adds and
 * closes (snackbar from the ViewModel); `+ New playlist` switches the sheet to a name field (Create is disabled when empty or
 * when the name already exists; the keyboard Done key creates). Observes `app.addToPlaylistTarget`, `localPlaylists`,
 * `addToPlaylistContains`.
 */
@Composable
fun AddToPlaylistSheet(app: AppViewModel) {
    val target by app.addToPlaylistTarget.collectAsStateWithLifecycle()
    val locals by app.localPlaylists.collectAsStateWithLifecycle()
    val contains by app.addToPlaylistContains.collectAsStateWithLifecycle()
    // keep the last track while the exit animation runs
    var last by remember { mutableStateOf<Track?>(null) }
    if (target != null) last = target
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(target) { if (target == null) { creating = false; name = ""; errorText = null; busy = false } }
    val scope = rememberCoroutineScope()
    val exists = stringResource(R.string.addpl_exists)
    val failed = stringResource(R.string.addpl_failed)
    val focus = remember { FocusRequester() }
    val colors = MaterialTheme.pyusic

    fun create() {
        val clean = name.trim()
        if (clean.isEmpty() || busy) return
        if (locals.any { it.name.equals(clean, ignoreCase = true) }) { errorText = exists; return }
        busy = true
        scope.launch {
            app.createPlaylistAndAdd(clean).onFailure { errorText = it.message?.takeIf { m -> m.isNotBlank() } ?: failed; busy = false }
        }
    }

    PyusicSheet(
        visible = target != null,
        onDismiss = { if (creating) { creating = false; errorText = null } else app.dismissAddToPlaylist() },
        title = stringResource(if (creating) R.string.addpl_new_title else R.string.addpl_title),
        scrollable = creating,
    ) {
        val t = last
        if (creating) {
            LaunchedEffect(Unit) { focus.requestFocus() }
            Text(stringResource(R.string.addpl_name), style = MaterialTheme.pyusicText.label, color = colors.dim)
            TuiTextField(
                name, { name = it; errorText = null }, Modifier.padding(top = Dimens.Space4),
                error = errorText, imeAction = ImeAction.Done, onImeAction = ::create, focusRequester = focus,
            )
            Row(Modifier.fillMaxWidth().padding(top = Dimens.Space12), horizontalArrangement = Arrangement.spacedBy(Dimens.Space12, Alignment.End)) {
                TuiButton(stringResource(R.string.addpl_cancel), onClick = { creating = false; errorText = null })
                TuiButton(stringResource(R.string.addpl_create), onClick = ::create, primary = true, enabled = name.isNotBlank(), loading = busy)
            }
        } else {
            Row(
                Modifier.fillMaxWidth().heightIn(min = Dimens.PlaylistRowHeight)
                    .clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) { creating = true },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimens.Space12),
            ) {
                Text(Glyphs.ADD, style = MaterialTheme.pyusicText.body, color = colors.accent, modifier = Modifier.clearAndSetSemantics { })
                Text(stringResource(R.string.addpl_new), style = MaterialTheme.pyusicText.body, color = colors.accent)
            }
            Box(Modifier.fillMaxWidth().padding(vertical = 0.dp)) { Divider() }
            if (locals.isEmpty()) {
                Text(stringResource(R.string.addpl_empty), style = MaterialTheme.pyusicText.body, color = colors.dim, modifier = Modifier.padding(vertical = Dimens.Space12))
            } else LazyColumn(Modifier.heightIn(max = 360.dp)) {
                itemsIndexed(locals, key = { i, p -> "${p.index}#$i" }) { _, p ->
                    val has = p.index in contains
                    val desc = stringResource(R.string.addpl_row_cd, p.name, p.count ?: 0)
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = Dimens.PlaylistRowHeight)
                            .clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null) { if (t != null) app.addTrackTo(p.index, t) }
                            .semantics(mergeDescendants = true) { contentDescription = desc },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Dimens.Space12),
                    ) {
                        Text(p.name, style = MaterialTheme.pyusicText.body, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text((p.count ?: 0).toString(), style = MaterialTheme.pyusicText.rowSub, color = colors.dim)
                        Text(if (has) Glyphs.CHECK else "", style = MaterialTheme.pyusicText.body, color = colors.success, modifier = Modifier.width(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Divider() {
    Box(Modifier.fillMaxWidth().heightIn(min = 1.dp, max = 1.dp).clearAndSetSemantics { }.background(MaterialTheme.pyusic.frame))
}
