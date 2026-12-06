package com.pyusic.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.pyusic.app.ui.downloads.DownloadsScreen
import com.pyusic.app.ui.library.LibrarySheets
import com.pyusic.app.ui.settings.SettingsDialogs
import com.pyusic.app.ui.settings.SettingsScreen
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.rememberTuiIndication
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pyusic.app.AppGraph
import com.pyusic.app.R
import com.pyusic.app.ui.library.LibraryScreen
import com.pyusic.app.ui.components.rememberReduceMotion
import com.pyusic.app.ui.player.MiniPlayer
import com.pyusic.app.ui.player.NowPlayingScreen
import com.pyusic.app.ui.playlist.PlaylistScreen
import com.pyusic.app.ui.search.SearchScreen
import com.pyusic.app.ui.theme.pyusic

/** App shell: tabs, persistent mini player, expandable Now Playing, snackbars. */
@Composable
fun PyusicRoot(app: AppViewModel = viewModel()) {
    val player = AppGraph.player
    val state by player.state.collectAsStateWithLifecycle()
    val tab by app.tab.collectAsStateWithLifecycle()
    val detail by app.detail.collectAsStateWithLifecycle()
    val open by app.nowPlayingOpen.collectAsStateWithLifecycle()
    val streamMode by app.streamMode.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val reduce = rememberReduceMotion()
    val dls by app.downloadStates.collectAsStateWithLifecycle()
    val running = dls.count { it.value == "queued" || it.value == "downloading" }

    var seenOpenRequest by rememberSaveable { mutableIntStateOf(0) }   // survives rotation: no spurious re-open
    LaunchedEffect(Unit) {
        AppGraph.openPlayerRequests.collect { n ->
            if (n != seenOpenRequest) { seenOpenRequest = n; app.nowPlayingOpen.value = true }
        }
    }

    LaunchedEffect(Unit) {
        app.messages.collect { m ->
            val r = snackbar.showSnackbar(m.text, m.actionLabel, duration = if (m.actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) m.onAction?.invoke()
        }
    }

    BackHandler(open) { app.nowPlayingOpen.value = false }
    BackHandler(!open && tab == Tab.Library && detail != null) { app.detail.value = null }
    BackHandler(!open && tab != Tab.Home && !(tab == Tab.Library && detail != null)) { app.tab.value = Tab.Home }

    val win = com.pyusic.app.ui.adaptive.LocalWindowInfo.current
    Box(Modifier.fillMaxSize()) {
      Row(Modifier.fillMaxSize()) {
        if (win.useRail) PyusicNavRail(tab, running, app::selectTab)      // wide or short windows: navigation on the side
        Scaffold(
            modifier = Modifier.weight(1f),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0),
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                Column {
                    MiniPlayer(state, player, onOpen = { app.nowPlayingOpen.value = true })
                    if (!win.useRail) PyusicNavBar(tab, running, app::selectTab)
                }
            },
        ) { pad ->
          Box(Modifier.padding(pad).consumeWindowInsets(pad).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = com.pyusic.app.ui.adaptive.ContentMaxWidth).fillMaxSize()) {   // readable column on wide screens
                when (tab) {
                    Tab.Home -> com.pyusic.app.ui.home.HomeScreen(app, onOpen = { app.detail.value = it; app.tab.value = Tab.Library })
                    Tab.Library -> {
                        val d = detail
                        if (d == null) LibraryScreen(app, onOpen = { app.detail.value = it })
                        else if (d.kind == "stats") com.pyusic.app.ui.stats.StatsScreen(app, onBack = { app.detail.value = null })
                        else PlaylistScreen(d, app, onBack = { app.detail.value = null }, localIndex = d.index.takeIf { d.kind == "local" })
                    }
                    Tab.Search -> SearchScreen(app, onOpenPlaylist = { name, url -> app.detail.value = Detail(name, url) })
                    Tab.Downloads -> DownloadsScreen(app)
                    Tab.Settings -> SettingsScreen(app)
                }
            }
          }
        }
      }
        AnimatedVisibility(
            visible = open && state.current != null,
            enter = if (reduce) fadeIn(tween(200)) else slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it },
            exit = if (reduce) fadeOut(tween(200)) else slideOutVertically(tween(300, easing = FastOutSlowInEasing)) { it },
        ) {
            NowPlayingScreen(state, player, app, streamMode, app::setStreamMode, snackbar) { app.nowPlayingOpen.value = false }
        }
        com.pyusic.app.ui.components.SheetHost(app)   // in-window sheets driven by AppViewModel state (Add to playlist)
        LibrarySheets(app)                            // Library: add menu, new playlist, add link, rename
        SettingsDialogs(app)                          // Settings: confirmation of "Remove all downloads"
    }
}

private fun navLabelRes(t: Tab) = when (t) {
    Tab.Home -> R.string.nav_home
    Tab.Library -> R.string.nav_library
    Tab.Search -> R.string.nav_search
    Tab.Downloads -> R.string.nav_downloads
    Tab.Settings -> R.string.nav_settings
}

/**
 * Bottom navigation (design 7.0): five text entries, at least 56 dp tall (taller with a big text size), 1 dp top line. The active
 * one is `[Library]` in accent Bold (a pill in the soft style), the others dim. Downloads shows `Downloads·2` while something is
 * queued or downloading. No icons.
 */
@Composable
private fun PyusicNavBar(current: Tab, running: Int, onSelect: (Tab) -> Unit) {
    val colors = MaterialTheme.pyusic
    val soft = com.pyusic.app.ui.theme.isSoftStyle()
    Row(
        Modifier.fillMaxWidth().background(colors.panelDark).navigationBarsPadding()
            .drawBehind { if (!soft) drawRect(colors.frame, Offset.Zero, Size(size.width, Dimens.Border.toPx())) },
    ) {
        Tab.entries.forEach { t -> NavItem(t, t == current, running, soft, Modifier.weight(1f), onSelect) }
    }
}

/** Side navigation for wide or short windows (tablets, landscape phones): the same entries in a column. */
@Composable
private fun PyusicNavRail(current: Tab, running: Int, onSelect: (Tab) -> Unit) {
    val colors = MaterialTheme.pyusic
    val soft = com.pyusic.app.ui.theme.isSoftStyle()
    androidx.compose.foundation.layout.Column(
        Modifier.fillMaxHeight().width(132.dp).background(colors.panelDark).statusBarsPadding().navigationBarsPadding()
            .drawBehind { if (!soft) drawRect(colors.frame, Offset(size.width - Dimens.Border.toPx(), 0f), Size(Dimens.Border.toPx(), size.height)) }
            .verticalScroll(rememberScrollState()),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        Tab.entries.forEach { t -> NavItem(t, t == current, running, soft, Modifier.fillMaxWidth(), onSelect) }
    }
}

@Composable
private fun NavItem(t: Tab, active: Boolean, running: Int, soft: Boolean, modifier: Modifier, onSelect: (Tab) -> Unit) {
    val colors = MaterialTheme.pyusic
    val label = stringResource(navLabelRes(t))
    val badge = t == Tab.Downloads && running > 0
    val spoken = if (badge) stringResource(R.string.nav_downloads_badge, running) else label
    Box(
        modifier.heightIn(min = Dimens.NavBarHeight)
            .selectable(active, role = Role.Tab, indication = rememberTuiIndication(), interactionSource = null) { onSelect(t) }
            .semantics { contentDescription = spoken },
        contentAlignment = Alignment.Center,
    ) {
        // soft style: the active tab is a rounded pill instead of [brackets]
        if (soft && active) Box(
            Modifier.matchParentSize().padding(horizontal = 4.dp, vertical = 8.dp)
                .background(colors.accent.copy(alpha = 0.30f), androidx.compose.foundation.shape.RoundedCornerShape(14.dp)),
        )
        Text(
            buildAnnotatedString {
                append(if (active && !soft) "[" else "")
                append(label)
                if (badge) withStyle(SpanStyle(color = colors.downloading)) { append(Glyphs.SEPARATOR + running) }
                append(if (active && !soft) "]" else "")
            },
            style = MaterialTheme.pyusicText.label,
            color = if (active) colors.accent else colors.dim,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1, softWrap = false, textAlign = TextAlign.Center,
            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = MaterialTheme.pyusicText.label.fontSize),
            modifier = Modifier.padding(horizontal = 2.dp).clearAndSetSemantics { },
        )
    }
}
