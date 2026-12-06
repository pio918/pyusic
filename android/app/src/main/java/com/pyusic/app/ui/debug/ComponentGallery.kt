package com.pyusic.app.ui.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.pyusic.app.R
import com.pyusic.app.data.Track
import com.pyusic.app.ui.components.Banner
import com.pyusic.app.ui.components.BannerKind
import com.pyusic.app.ui.components.DownloadState
import com.pyusic.app.ui.components.MenuItem
import com.pyusic.app.ui.components.PyusicMenu
import com.pyusic.app.ui.components.PyusicSheet
import com.pyusic.app.ui.components.RowState
import com.pyusic.app.ui.components.SkeletonRow
import com.pyusic.app.ui.components.StatusKind
import com.pyusic.app.ui.components.StatusView
import com.pyusic.app.ui.components.TrackRowContent
import com.pyusic.app.ui.components.TuiDialog
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.Palettes
import com.pyusic.app.ui.theme.PyusicPalette
import com.pyusic.app.ui.theme.PyusicTheme
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiButton
import com.pyusic.app.ui.tui.TuiCheckbox
import com.pyusic.app.ui.tui.TuiPanel
import com.pyusic.app.ui.tui.TuiRadioRow
import com.pyusic.app.ui.tui.TuiTextField

/**
 * Debug-only gallery of the shared primitives and of every track-row state, in the given themes one under the other.
 * Open it with `adb shell am start -n com.pyusic.app/.MainActivity --ez gallery true [--es gtheme latte]`.
 */
@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    TuiPanel(Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenMargin, vertical = Dimens.Space8), title = title) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.Space8)) { content() }
    }
}

@Composable
private fun GalleryTheme(palette: PyusicPalette, openSheet: () -> Unit, openDialog: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding().padding(bottom = Dimens.Space24)) {
        Text(
            "┌ ${stringResource(R.string.gallery_title)} · ${palette.id} ┐",
            style = MaterialTheme.pyusicText.screenTitle, color = MaterialTheme.pyusic.accent,
            modifier = Modifier.padding(Dimens.ScreenMargin),
        )
        Section(stringResource(R.string.gallery_sec_buttons)) { Buttons() }
        Section(stringResource(R.string.gallery_sec_fields)) { Fields() }
        Section(stringResource(R.string.gallery_sec_status)) { Status() }
        Section(stringResource(R.string.gallery_sec_rows)) { Rows() }
        Section(stringResource(R.string.gallery_sec_overlays)) { Overlays(openSheet, openDialog) }
    }
}

@Composable
private fun Buttons() {
    var a by remember { mutableStateOf(true) }
    var b by remember { mutableStateOf(false) }
    var r by remember { mutableStateOf(0) }
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
        TuiButton(stringResource(R.string.gallery_primary), {}, glyph = Glyphs.PLAY, primary = true)
        TuiButton(stringResource(R.string.gallery_secondary), {})
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
        TuiButton(stringResource(R.string.gallery_disabled), {}, enabled = false)
        TuiButton(stringResource(R.string.gallery_loading), {}, loading = true, primary = true)
    }
    TuiCheckbox(a, { a = it }, stringResource(R.string.gallery_checked))
    TuiCheckbox(b, { b = it }, stringResource(R.string.gallery_unchecked), description = stringResource(R.string.gallery_desc))
    TuiRadioRow(r == 0, { r = 0 }, stringResource(R.string.gallery_radio_on))
    TuiRadioRow(r == 1, { r = 1 }, stringResource(R.string.gallery_radio_off))
}

@Composable
private fun Fields() {
    var empty by remember { mutableStateOf("") }
    var filled by remember { mutableStateOf("") }
    val sample = stringResource(R.string.gallery_field_filled)
    TuiTextField(empty, { empty = it }, prefix = Glyphs.SEARCH, placeholder = stringResource(R.string.gallery_field_empty))
    TuiTextField(filled.ifEmpty { sample }, { filled = it }, prefix = Glyphs.SEARCH, onClear = { filled = "" })
    TuiTextField(sample, {}, error = stringResource(R.string.gallery_error_text), placeholder = stringResource(R.string.gallery_field_error))
}

@Composable
private fun Status() {
    StatusView(StatusKind.Empty, stringResource(R.string.gallery_status_empty), actionLabel = stringResource(R.string.gallery_retry), onAction = {})
    StatusView(StatusKind.Error, stringResource(R.string.gallery_status_error), actionLabel = stringResource(R.string.gallery_retry), onAction = {})
    StatusView(StatusKind.Offline, stringResource(R.string.gallery_status_offline))
    StatusView(StatusKind.Loading, stringResource(R.string.gallery_status_loading))
    SkeletonRow()
    Banner(stringResource(R.string.gallery_banner), kind = BannerKind.Warning)
    Banner(stringResource(R.string.gallery_banner), kind = BannerKind.Info)
}

@Composable
private fun Rows() {
    @Composable fun t(id: String, title: Int, ch: Int = R.string.gallery_ch_a, dur: Int = 245, dead: Boolean = false) =
        Track(id = id, title = stringResource(title), channel = stringResource(ch), durationSec = dur, dead = dead)
    val none = RowState()
    Column {
        TrackRowContent(t("dQw4w9WgXcQ", R.string.gallery_t_normal), none, {}, rank = 1)
        TrackRowContent(t("9bZkp7q19f0", R.string.gallery_t_fav), none.copy(isFavorite = true), {}, rank = 2)
        TrackRowContent(t("kJQP7kiw5Fk", R.string.gallery_t_current), none.copy(isCurrent = true, isPlaying = true), {}, rank = 3)
        TrackRowContent(t("JGwWNGJdvx8", R.string.gallery_t_paused), none.copy(isCurrent = true, isFavorite = true), {}, rank = 4)
        TrackRowContent(t("60ItHLz5WEA", R.string.gallery_t_downloaded), none.copy(download = DownloadState.Done), {})
        TrackRowContent(t("fJ9rUzIMcZQ", R.string.gallery_t_downloading), none.copy(download = DownloadState.Downloading), {})
        TrackRowContent(t("RgKAFK5djSk", R.string.gallery_t_queued), none.copy(download = DownloadState.Queued), {})
        TrackRowContent(t("OPf0YbXqDm0", R.string.gallery_t_error), none.copy(download = DownloadState.Error), {})
        TrackRowContent(t("dead", R.string.gallery_t_dead, dead = true), none.copy(isDead = true), {})
        TrackRowContent(t("dQw4w9WgXcQ", R.string.gallery_t_selected), none, {}, selected = true)
        TrackRowContent(t("9bZkp7q19f0", R.string.gallery_t_unselected), none, {}, selected = false)
        TrackRowContent(t("kJQP7kiw5Fk", R.string.gallery_t_long, R.string.gallery_ch_b, 3725), none.copy(isFavorite = true, download = DownloadState.Done), {}, rank = 100)
        TrackRowContent(t("JGwWNGJdvx8", R.string.gallery_t_cjk), none, {})
        SkeletonRow()
    }
}

@Composable
private fun Overlays(openSheet: () -> Unit, openDialog: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
        TuiButton(stringResource(R.string.gallery_open_sheet), openSheet)
        TuiButton(stringResource(R.string.gallery_open_dialog), openDialog)
    }
    Box {
        TuiButton(stringResource(R.string.gallery_open_menu), { menu = true })
        PyusicMenu(
            menu, { menu = false },
            listOf(
                MenuItem(stringResource(R.string.gallery_menu_item), {}, glyph = Glyphs.PLAY),
                MenuItem(stringResource(R.string.gallery_menu_item_off), {}, enabled = false, glyph = Glyphs.ADD),
            ),
        )
    }
}

/** Full-screen root of the gallery: the scrolling content plus the overlays (sheet and dialog) drawn over everything. */
@Composable
fun ComponentGalleryRoot(themeIds: List<String>) {
    val palette = Palettes.byId(themeIds.first())
    var sheet by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(palette.background)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            themeIds.forEach { id -> PyusicTheme(Palettes.byId(id)) { GalleryTheme(Palettes.byId(id), { sheet = true }, { dialog = true }) } }
        }
        PyusicTheme(palette) {
            PyusicSheet(sheet, { sheet = false }, stringResource(R.string.gallery_open_sheet)) {
                Text(stringResource(R.string.gallery_sheet_body), style = MaterialTheme.pyusicText.body, color = MaterialTheme.colorScheme.onBackground)
            }
            TuiDialog(
                dialog, stringResource(R.string.gallery_dialog_title), stringResource(R.string.gallery_dialog_message),
                stringResource(R.string.gallery_confirm), stringResource(R.string.gallery_secondary),
                onConfirm = { dialog = false }, onDismiss = { dialog = false },
            )
        }
    }
}
