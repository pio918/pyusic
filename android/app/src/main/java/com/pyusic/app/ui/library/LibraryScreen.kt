package com.pyusic.app.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pyusic.app.R
import com.pyusic.app.data.PlaylistRef
import com.pyusic.app.ui.AppViewModel
import com.pyusic.app.ui.Detail
import com.pyusic.app.ui.components.StatusKind
import com.pyusic.app.ui.components.StatusView
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.player.PlaybackSettingsSheet
import com.pyusic.app.ui.player.SleepTimerSheet
import com.pyusic.app.AppGraph

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(app: AppViewModel, onOpen: (Detail) -> Unit, modifier: Modifier = Modifier, vm: LibraryViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val adding by vm.adding.collectAsStateWithLifecycle()
    val favs by app.favOverrides.collectAsStateWithLifecycle()
    val streamMode by app.streamMode.collectAsStateWithLifecycle()
    val player by AppGraph.player.state.collectAsStateWithLifecycle()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val favoritesName = stringResource(R.string.library_favorites)
    var showAdd by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showTimer by remember { mutableStateOf(false) }

    LaunchedEffect(favs) { vm.refresh() }   // favorite count follows stars set elsewhere

    Column(modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.library_title), style = MaterialTheme.typography.titleLarge) },
            actions = {
                IconButton(onClick = { showAdd = true }) { Icon(Icons.Filled.Add, stringResource(R.string.library_add_playlist_cd)) }
                IconButton(onClick = { showSettings = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.library_playback_settings_cd)) }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
        if (!ui.loading && ui.playlists.isEmpty()) {
            FavoritesEntry(ui.favoriteCount) { onOpen(Detail(favoritesName, null)) }
            StatusView(StatusKind.Empty, stringResource(R.string.library_empty_hint))
        } else LazyColumn(Modifier.fillMaxSize()) {
            item(key = "fav") { FavoritesEntry(ui.favoriteCount) { onOpen(Detail(favoritesName, null)) } }
            item(key = "hdr") {
                Text(stringResource(R.string.library_playlists_header), style = MaterialTheme.pyusicText.caption, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space8))
            }
            itemsIndexed(ui.playlists, key = { i, p -> "${p.url}#$i" }) { i, p ->
                PlaylistRow(p, onClick = { onOpen(Detail(p.name, p.url)) }, onRemove = {
                    vm.remove(i) { ref ->
                        app.notify(ctx.getString(R.string.library_playlist_removed, ref.name), ctx.getString(R.string.common_undo), { vm.restore(ref) })
                    }
                })
            }
        }
    }

    if (showAdd) AddUrlDialog(adding, onDismiss = { if (!adding) showAdd = false }, onAdd = { url, name, setError ->
        vm.add(url, name) { r ->
            when (r) {
                is AddResult.Playlist -> { showAdd = false; app.notify(ctx.getString(R.string.library_playlist_added, r.name)) }
                is AddResult.Video -> { showAdd = false; app.play(listOf(r.track), 0) }
                is AddResult.Failed -> setError(r.message)
            }
        }
    })
    if (showSettings) PlaybackSettingsSheet(streamMode, app::setStreamMode, player.sleepLeftMin, { showSettings = false; showTimer = true }, { showSettings = false })
    if (showTimer) SleepTimerSheet(player.sleepLeftMin, AppGraph.player::setSleepTimer) { showTimer = false }
}

@Composable
private fun FavoritesEntry(count: Int, onClick: () -> Unit) {
    Row(
        Modifier.padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space8).fillMaxWidth().heightIn(min = Dimens.PlaylistRowHeight)
            .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium)
            .clickable(onClickLabel = stringResource(R.string.library_open_favorites), onClick = onClick).padding(horizontal = Dimens.Space16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Star, null, tint = MaterialTheme.pyusic.favorite)
        Spacer(Modifier.width(Dimens.Space16))
        Text(stringResource(R.string.library_favorites), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Text("$count", style = MaterialTheme.pyusicText.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PlaylistRow(ref: PlaylistRef, onClick: () -> Unit, onRemove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.PlaylistRowHeight).clickable(onClick = onClick).padding(start = Dimens.ScreenMargin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(Dimens.MiniCover).background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.extraSmall), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.QueueMusic, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(Dimens.Space16))
        Column(Modifier.weight(1f).padding(vertical = Dimens.Space8)) {
            Text(ref.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(ref.url.removePrefix("https://").removePrefix("http://").removePrefix("www."), style = MaterialTheme.pyusicText.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconButton(onClick = { menu = true }, Modifier.size(Dimens.MinTouch)) { Icon(Icons.Filled.MoreVert, stringResource(R.string.library_more_actions, ref.name)) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.library_remove)) }, leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) }, onClick = { menu = false; onRemove() })
            }
        }
    }
}

@Composable
private fun AddUrlDialog(submitting: Boolean, onDismiss: () -> Unit, onAdd: (url: String, name: String, setError: (String) -> Unit) -> Unit) {
    val clipboard = LocalClipboardManager.current
    var url by remember { mutableStateOf(clipboard.getText()?.text?.trim()?.takeIf { LibraryViewModel.isYouTube(it) } ?: "") }
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val invalidLink = stringResource(R.string.library_invalid_youtube_link)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.library_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.Space12)) {
                OutlinedTextField(
                    url, { url = it.filterNot(Char::isWhitespace); error = null }, label = { Text(stringResource(R.string.library_youtube_link)) }, singleLine = true, isError = error != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                    supportingText = error?.let { { Text(it) } },
                    trailingIcon = { IconButton(onClick = { clipboard.getText()?.text?.let { url = it.trim(); error = null } }) { Icon(Icons.Filled.ContentPaste, stringResource(R.string.library_paste)) } },
                )
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.library_name_optional)) }, singleLine = true)
                if (submitting) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = !submitting, onClick = {
                if (!LibraryViewModel.isYouTube(url)) error = invalidLink else onAdd(url, name) { error = it }
            }) { Text(stringResource(R.string.library_add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !submitting) { Text(stringResource(R.string.library_cancel)) } },
    )
}
