package com.pyusic.app.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pyusic.app.R
import com.pyusic.app.ui.AppViewModel
import com.pyusic.app.ui.components.PyusicSheet
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.TuiButton
import com.pyusic.app.ui.tui.TuiTextField

/**
 * In-window sheets of the Library: Add (menu), New playlist, Add link, Rename. Place it as a late child of the full-screen
 * root `Box` (PyusicRoot does), so the scrim covers the navigation bar too.
 */
@Composable
fun LibrarySheets(app: AppViewModel, vm: LibraryViewModel = viewModel()) {
    val sheet by vm.sheet.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val title = when (sheet) {
        LibrarySheet.None, LibrarySheet.Add -> stringResource(R.string.lib_sheet_add)
        LibrarySheet.NewPlaylist -> stringResource(R.string.lib_sheet_new_title)
        LibrarySheet.AddLink -> stringResource(R.string.lib_sheet_link_title)
        is LibrarySheet.Rename -> stringResource(R.string.lib_sheet_rename_title)
        is LibrarySheet.Cover -> stringResource(R.string.lib_sheet_cover_title, (sheet as LibrarySheet.Cover).name)
    }
    PyusicSheet(visible = sheet != LibrarySheet.None, onDismiss = vm::closeSheet, title = title) {
        when (val s = sheet) {
            LibrarySheet.None -> {}
            LibrarySheet.Add -> Column(verticalArrangement = Arrangement.spacedBy(Dimens.Space12)) {
                TuiButton(stringResource(R.string.lib_new_playlist), { vm.showSheet(LibrarySheet.NewPlaylist) }, Modifier.fillMaxWidth())
                TuiButton(stringResource(R.string.lib_add_link), { vm.showSheet(LibrarySheet.AddLink) }, Modifier.fillMaxWidth())
            }
            LibrarySheet.NewPlaylist -> NameForm("", stringResource(R.string.lib_create), busy) { name, fail ->
                vm.create(name) { i -> if (i == null) fail() else app.notify(str(R.string.lib_playlist_created, name.trim())) }
            }
            is LibrarySheet.Rename -> NameForm(s.name, stringResource(R.string.lib_rename), busy) { name, fail ->
                vm.rename(s.index, name) { ok -> if (ok) app.notify(str(R.string.lib_playlist_renamed)) else fail() }
            }
            is LibrarySheet.Cover -> CoverForm(s, vm, app)
            LibrarySheet.AddLink -> LinkForm(busy) { url, name, setError ->
                vm.add(url, name) { r ->
                    when (r) {
                        is AddResult.Playlist -> app.notify(str(R.string.lib_playlist_added, r.name))
                        is AddResult.Video -> app.play(listOf(r.track), 0)
                        is AddResult.Failed -> setError(r.message)
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverForm(s: LibrarySheet.Cover, vm: LibraryViewModel, app: AppViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var songs by remember { mutableStateOf<List<com.pyusic.app.data.Track>?>(null) }
    val failed = stringResource(R.string.lib_cover_failed)
    val gallery = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val name = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.pyusic.app.data.CoverFiles.import(ctx, uri) }
            if (name == null) app.notify(failed) else vm.setCover(s.index, "file", name)
        }
    }
    val list = songs
    if (list == null) Column(verticalArrangement = Arrangement.spacedBy(Dimens.Space12)) {
        TuiButton(stringResource(R.string.lib_cover_shuffle), { vm.setCover(s.index, "collage") }, Modifier.fillMaxWidth())
        TuiButton(stringResource(R.string.lib_cover_song), { scope.launch { songs = vm.songsOf(s.index, s.url) } }, Modifier.fillMaxWidth())
        TuiButton(stringResource(R.string.lib_cover_gallery), {
            gallery.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
        }, Modifier.fillMaxWidth())
        TuiButton(stringResource(R.string.lib_cover_none), { vm.setCover(s.index, "none") }, Modifier.fillMaxWidth())
    } else Column {
        if (list.isEmpty()) androidx.compose.material3.Text(stringResource(R.string.lib_playlist_empty), style = androidx.compose.material3.MaterialTheme.pyusicText.rowTitle)
        list.take(100).forEach { t ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = Dimens.MinTouch)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button) { vm.setCover(s.index, "track", t.id) }
                    .padding(horizontal = Dimens.Space16, vertical = Dimens.Space4),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                com.pyusic.app.ui.components.CoverImage(t, Dimens.MinTouch)
                Spacer(Modifier.width(Dimens.Space12))
                androidx.compose.material3.Text(t.title, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    style = androidx.compose.material3.MaterialTheme.pyusicText.rowTitle)
            }
        }
    }
}

private fun str(@androidx.annotation.StringRes id: Int, vararg args: Any) = com.pyusic.app.AppGraph.string(id, *args)

@Composable
private fun NameForm(initial: String, action: String, busy: Boolean, onSubmit: (String, fail: () -> Unit) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    var failed by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val error = stringResource(R.string.lib_name_error)
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun submit() { if (name.isNotBlank() && !busy) onSubmit(name) { failed = true } }
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.Space12)) {
        TuiTextField(
            name, { name = it; failed = false }, Modifier.fillMaxWidth(), placeholder = stringResource(R.string.lib_name_placeholder),
            error = if (failed) error else null, imeAction = ImeAction.Done, onImeAction = ::submit, focusRequester = focus,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TuiButton(action, ::submit, primary = true, enabled = name.isNotBlank(), loading = busy)
        }
    }
}

@Composable
private fun LinkForm(busy: Boolean, onSubmit: (url: String, name: String, setError: (String) -> Unit) -> Unit) {
    val clipboard = LocalClipboardManager.current
    var url by remember { mutableStateOf(clipboard.getText()?.text?.trim()?.takeIf { LibraryViewModel.isYouTube(it) || LibraryViewModel.isSpotify(it) } ?: "") }
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val invalid = stringResource(R.string.lib_link_invalid)
    fun submit() {
        if (busy) return
        if (!LibraryViewModel.isYouTube(url) && !LibraryViewModel.isSpotify(url)) error = invalid else onSubmit(url, name) { error = it }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.Space12)) {
        TuiTextField(
            url, { url = LibraryViewModel.lastLink(it.filterNot(Char::isWhitespace)); error = null }, Modifier.fillMaxWidth(),
            placeholder = stringResource(R.string.lib_link_placeholder), error = error, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next,
        )
        TuiTextField(name, { name = it }, Modifier.fillMaxWidth(), placeholder = stringResource(R.string.lib_name_optional), imeAction = ImeAction.Done, onImeAction = ::submit)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.Space12, androidx.compose.ui.Alignment.End)) {
            TuiButton(stringResource(R.string.lib_paste), { clipboard.getText()?.text?.let { url = it.trim(); error = null } }, enabled = !busy)
            TuiButton(stringResource(R.string.lib_add), ::submit, primary = true, loading = busy)
        }
    }
}
