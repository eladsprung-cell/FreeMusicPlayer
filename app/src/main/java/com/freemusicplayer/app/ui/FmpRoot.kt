package com.freemusicplayer.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.freemusicplayer.app.AppContainer
import com.freemusicplayer.app.MainActivity
import com.freemusicplayer.app.data.AppSettings
import com.freemusicplayer.app.data.model.Collection
import com.freemusicplayer.app.data.model.Podcast
import com.freemusicplayer.app.data.remote.Http
import com.freemusicplayer.app.ui.screens.AccountScreen
import com.freemusicplayer.app.ui.screens.CollectionScreen
import com.freemusicplayer.app.ui.screens.HomeScreen
import com.freemusicplayer.app.ui.screens.LibraryScreen
import com.freemusicplayer.app.ui.screens.MiniPlayer
import com.freemusicplayer.app.ui.screens.NowPlayingScreen
import com.freemusicplayer.app.ui.screens.PlaylistScreen
import com.freemusicplayer.app.ui.screens.PodcastScreen
import com.freemusicplayer.app.ui.screens.QueueScreen
import com.freemusicplayer.app.ui.screens.SearchScreen
import com.freemusicplayer.app.ui.screens.SettingsScreen
import com.freemusicplayer.app.ui.theme.FmpTheme
import kotlinx.coroutines.launch

@Composable
fun FmpRoot(activity: MainActivity, container: AppContainer) {
    val settings by container.settings.flow.collectAsState(AppSettings())
    FmpTheme(settings.theme) {
        val nav = rememberNavController()
        val snackbar = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        val ui = remember { AppUi(container, nav, snackbar, scope) }
        val update = remember { UpdateState(scope) }
        val playerState by container.player.state.collectAsState()
        val downloaded by container.downloads.doneIds.collectAsState(emptyList())
        val downloadedSet = remember(downloaded) { downloaded.toSet() }
        val backStack by nav.currentBackStackEntryAsState()
        val route = backStack?.destination?.route.orEmpty()

        // Player errors → snackbar
        LaunchedEffect(Unit) { container.player.errors.collect { ui.toast(it) } }

        // Android 13+: ask for notification permission once.
        val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
        LaunchedEffect(Unit) {
            if (Build.VERSION.SDK_INT >= 33 && !com.freemusicplayer.app.notify.Notifications.canPost(activity))
                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        // Automatic update check on launch.
        LaunchedEffect(Unit) { if (container.settings.current().autoCheckUpdates) update.check(manual = false) }

        // Deep links from notifications.
        val open by activity.pendingOpen.collectAsState()
        LaunchedEffect(open) {
            when (open) {
                "update" -> update.check(manual = true) { ui.toast(it) }
                "downloads" -> nav.navigate("library?tab=downloads")
                "podcasts" -> nav.navigate("library?tab=podcasts")
                "home" -> nav.navigate("home") { launchSingleTop = true }
                "now_playing" -> if (playerState.current != null) nav.navigate("now_playing")
            }
            activity.pendingOpen.value = null
        }

        CompositionLocalProvider(
            LocalAppUi provides ui,
            LocalDownloaded provides downloadedSet,
            LocalNowPlayingId provides playerState.current?.mediaId,
        ) {
            val fullScreen = route.startsWith("now_playing") || route.startsWith("queue")
            Scaffold(
                snackbarHost = { SnackbarHost(snackbar) },
                bottomBar = {
                    if (!fullScreen) Column {
                        AnimatedVisibility(playerState.current != null, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                            MiniPlayer(playerState) { nav.navigate("now_playing") }
                        }
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                            listOf(Triple("home", "Home", Icons.Default.Home), Triple("search", "Search", Icons.Default.Search),
                                Triple("library", "Library", Icons.Default.LibraryMusic)).forEach { (r, label, icon) ->
                                NavigationBarItem(
                                    selected = route.substringBefore("?") == r,
                                    onClick = {
                                        nav.navigate(r) {
                                            popUpTo("home") { saveState = true }
                                            launchSingleTop = true; restoreState = true
                                        }
                                    },
                                    icon = { Icon(icon, label) }, label = { Text(label) },
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                NavHost(nav, startDestination = "home", modifier = Modifier.padding(padding)) {
                    composable("home") { HomeScreen() }
                    composable("search") { SearchScreen() }
                    composable("library?tab={tab}", arguments = listOf(navArgument("tab") { nullable = true; defaultValue = null })) {
                        LibraryScreen(initialTab = it.arguments?.getString("tab"))
                    }
                    composable("settings") { SettingsScreen(update) }
                    composable("account") { AccountScreen(activity) }
                    composable("now_playing") { NowPlayingScreen() }
                    composable("queue") { QueueScreen() }
                    composable("artist/{key}") { com.freemusicplayer.app.ui.screens.ArtistScreen(it.arguments!!.getString("key")!!) }
                    composable("equalizer") { com.freemusicplayer.app.ui.screens.EqualizerScreen() }
                    composable("ai") { com.freemusicplayer.app.ui.screens.AiPlaylistScreen() }
                    composable("chat") { com.freemusicplayer.app.ui.screens.ChatScreen() }
                    composable("import") { com.freemusicplayer.app.ui.screens.ImportScreen() }
                    composable("playlist/{id}") { PlaylistScreen(it.arguments!!.getString("id")!!) }
                    composable("collection/{json}", arguments = listOf(navArgument("json") { type = NavType.StringType })) {
                        val c = Http.json.decodeFromString(Collection.serializer(), it.arguments!!.getString("json")!!)
                        CollectionScreen(c)
                    }
                    composable("podcast/{json}", arguments = listOf(navArgument("json") { type = NavType.StringType })) {
                        val p = Http.json.decodeFromString(Podcast.serializer(), it.arguments!!.getString("json")!!)
                        PodcastScreen(p)
                    }
                }
            }

            TrackActionsSheet()
            AddToPlaylistDialog()
            UpdateDialog(update)
            SharedLinkDialog(activity, ui)
        }
    }
}

/** Something was shared into the app: offer "download audio" or "add podcast feed". */
@Composable
private fun SharedLinkDialog(activity: MainActivity, ui: AppUi) {
    val text by activity.sharedText.collectAsState()
    val url = text?.let { Regex("https?://\\S+").find(it)?.value } ?: return
    val close = { activity.sharedText.value = null }
    if (com.freemusicplayer.app.data.SpotifyLink.isSpotifyLink(url)) {
        // Shared from the Spotify app: go straight to Import with the link filled in.
        LaunchedEffect(url) { ui.pendingImport = url; close(); ui.nav.navigate("import") }
        return
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Add this link?") },
        text = { Text(url) },
        confirmButton = {
            TextButton(onClick = {
                ui.scope.launch {
                    ui.container.downloads.downloadFromLink(url, null)
                        .onSuccess { ui.toast("Downloading…") }.onFailure { ui.toast(it.message ?: "Can't download") }
                }; close()
            }) { Text("Download audio file") }
        },
        dismissButton = {
            TextButton(onClick = { ui.openPodcastFeed(url); close() }) { Text("Open as podcast RSS") }
        },
    )
}
