package com.pyusic.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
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
    BackHandler(!open && tab == Tab.Search) { app.tab.value = Tab.Library }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0),
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                Column {
                    MiniPlayer(state, player, onOpen = { app.nowPlayingOpen.value = true })
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        NavigationBarItem(tab == Tab.Library, { app.selectTab(Tab.Library) }, { Icon(Icons.Filled.LibraryMusic, null) }, label = { Text(stringResource(R.string.nav_library)) })
                        NavigationBarItem(tab == Tab.Search, { app.selectTab(Tab.Search) }, { Icon(Icons.Filled.Search, null) }, label = { Text(stringResource(R.string.nav_search)) })
                    }
                }
            },
        ) { pad ->
            Box(Modifier.padding(pad).consumeWindowInsets(pad)) {
                when (tab) {
                    Tab.Library -> {
                        val d = detail
                        if (d == null) LibraryScreen(app, onOpen = { app.detail.value = it })
                        else PlaylistScreen(d, app, onBack = { app.detail.value = null })
                    }
                    Tab.Search -> SearchScreen(app)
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
    }
}
