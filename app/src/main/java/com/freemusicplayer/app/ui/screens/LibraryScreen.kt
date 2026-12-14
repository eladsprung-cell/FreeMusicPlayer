package com.freemusicplayer.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.freemusicplayer.app.FmpApp
import com.freemusicplayer.app.data.local.DownloadStatus
import com.freemusicplayer.app.data.local.LocalMedia
import com.freemusicplayer.app.data.model.Podcast
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.notify.PeriodicCheckWorker
import com.freemusicplayer.app.ui.Artwork
import com.freemusicplayer.app.ui.EmptyState
import com.freemusicplayer.app.ui.LocalAppUi
import com.freemusicplayer.app.ui.PodcastRow
import com.freemusicplayer.app.ui.SectionHeader
import com.freemusicplayer.app.ui.TextInputDialog
import com.freemusicplayer.app.ui.TrackRow
import kotlinx.coroutines.launch

private val TABS = listOf("playlists" to "Playlists", "liked" to "Liked songs", "downloads" to "Downloads",
    "podcasts" to "Podcasts", "following" to "Artists", "device" to "On this phone", "recent" to "Recently played")

@Composable
fun LibraryScreen(initialTab: String?) {
    val ui = LocalAppUi.current
    var tab by rememberSaveable { mutableIntStateOf(TABS.indexOfFirst { it.first == initialTab }.coerceAtLeast(0)) }
    LaunchedEffect(initialTab) { TABS.indexOfFirst { it.first == initialTab }.takeIf { it >= 0 }?.let { tab = it } }
    var menu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 44.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Your Library", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.Add, "Add") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("New playlist") }, { menu = false; dialog = "playlist" }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null) })
                    DropdownMenuItem({ Text("Add podcast by RSS URL") }, { menu = false; dialog = "rss" }, leadingIcon = { Icon(Icons.Default.RssFeed, null) })
                    DropdownMenuItem({ Text("Download from link") }, { menu = false; dialog = "link" }, leadingIcon = { Icon(Icons.Default.Link, null) })
                    DropdownMenuItem({ Text("Import playlists (Spotify…)") }, { menu = false; ui.nav.navigate("import") },
                        leadingIcon = { Icon(Icons.Default.FileDownload, null) })
                    DropdownMenuItem({ Text("Ask about music (AI)") }, { menu = false; ui.nav.navigate("chat") },
                        leadingIcon = { Icon(Icons.Default.AutoAwesome, null) })
                    DropdownMenuItem({ Text("AI playlist") }, { menu = false; ui.nav.navigate("ai") },
                        leadingIcon = { Icon(Icons.Default.AutoAwesome, null) })
                }
            }
        }
        PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 12.dp, containerColor = MaterialTheme.colorScheme.background) {
            TABS.forEachIndexed { i, (_, label) -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) }) }
        }
        when (TABS[tab].first) {
            "playlists" -> PlaylistsTab { dialog = "playlist" }
            "liked" -> LikedTab()
            "downloads" -> DownloadsTab { dialog = "link" }
            "podcasts" -> PodcastsTab { dialog = "rss" }
            "device" -> DeviceTab()
            "recent" -> RecentTab()
            "following" -> FollowingTab()
        }
    }

    when (dialog) {
        "playlist" -> TextInputDialog("New playlist", "Name", confirm = "Create", onDismiss = { dialog = null }) { name ->
            ui.scope.launch { val id = ui.library.createPlaylist(name); ui.openPlaylist(id) }; dialog = null
        }
        "rss" -> TextInputDialog("Add a podcast", "RSS feed URL", confirm = "Open",
            hint = "Paste the podcast's public RSS feed address (usually ends in /feed, /rss or .xml).",
            onDismiss = { dialog = null }) { url ->
            ui.openPodcastFeed(if (url.startsWith("http")) url else "https://$url"); dialog = null
        }
        "link" -> TextInputDialog("Download from link", "Direct audio file URL", confirm = "Download",
            hint = "Paste a DIRECT link to an audio file you're allowed to download (e.g. https://…/song.mp3). " +
                "Links to streaming sites like YouTube or Spotify are not supported.",
            onDismiss = { dialog = null }) { url ->
            ui.scope.launch {
                ui.container.downloads.downloadFromLink(url, null)
                    .onSuccess { ui.toast("Downloading… you'll find it under Downloads") }
                    .onFailure { ui.toast(it.message ?: "Can't download this link") }
            }
            dialog = null
        }
    }
}

@Composable
private fun PlayAllRow(tracks: List<Track>, extra: @Composable () -> Unit = {}) {
    val ui = LocalAppUi.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = { ui.play(tracks) }, enabled = tracks.isNotEmpty()) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Play") }
        FilledTonalButton(onClick = { ui.play(tracks, shuffle = true) }, enabled = tracks.isNotEmpty()) { Icon(Icons.Default.Shuffle, null); Spacer(Modifier.width(4.dp)); Text("Shuffle") }
        extra()
    }
}

@Composable
private fun PlaylistsTab(onNew: () -> Unit) {
    val ui = LocalAppUi.current
    val playlists by ui.library.playlists.collectAsState(emptyList())
    val liked by ui.library.liked.collectAsState(emptyList())
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            ListItem(
                modifier = Modifier.clickable { ui.nav.navigate("library?tab=liked") },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                leadingContent = { Artwork(null, size = 52.dp, fallback = Icons.Default.Favorite) },
                headlineContent = { Text("Liked songs") }, supportingContent = { Text("${liked.size} items") })
        }
        items(playlists, key = { it.id }) { p ->
            ListItem(
                modifier = Modifier.clickable { ui.openPlaylist(p.id) },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                leadingContent = { Artwork(p.artworkUrl, size = 52.dp, seed = p.name) },
                headlineContent = { Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text("Playlist · ${p.count} items") })
        }
        item {
            ListItem(modifier = Modifier.clickable(onClick = onNew),
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                leadingContent = { Artwork(null, size = 52.dp, fallback = Icons.Default.Add) },
                headlineContent = { Text("Create playlist") })
        }
    }
}

@Composable
private fun LikedTab() {
    val ui = LocalAppUi.current
    val liked by ui.library.liked.collectAsState(emptyList())
    if (liked.isEmpty()) { EmptyState(Icons.Default.Favorite, "No liked songs yet", "Tap ♥ on anything you love and it shows up here."); return }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            PlayAllRow(liked) {
                IconButton(onClick = { ui.download(liked) }) { Icon(Icons.Default.Download, "Download all") }
            }
        }
        items(liked.size, key = { liked[it].mediaId }) { i -> TrackRow(liked[i], onClick = { ui.play(liked, i) }) }
    }
}

@Composable
private fun DownloadsTab(onLink: () -> Unit) {
    val ui = LocalAppUi.current
    val downloads by ui.container.downloads.downloads.collectAsState(emptyList())
    if (downloads.isEmpty()) {
        EmptyState(Icons.Default.Download, "No downloads", "Download songs, albums, playlists and episodes to listen offline.") {
            FilledTonalButton(onClick = onLink) { Text("Download from link") }
        }
        return
    }
    val done = downloads.filter { it.download.status == DownloadStatus.DONE }.mapNotNull { it.track?.toTrack() }
    LazyColumn(Modifier.fillMaxSize()) {
        item { PlayAllRow(done) }
        items(downloads, key = { it.download.mediaId }) { d ->
            val t = d.track?.toTrack() ?: return@items
            val st = d.download
            Column {
                TrackRow(t, onClick = { if (st.status == DownloadStatus.DONE) ui.play(done, done.indexOfFirst { it.mediaId == t.mediaId }.coerceAtLeast(0)) },
                    subtitle = when (st.status) {
                        DownloadStatus.DONE -> "${t.artist.ifBlank { t.album }} · ${"%.1f".format(st.bytes / 1048576.0)} MB"
                        DownloadStatus.RUNNING -> "Downloading ${st.progress}%"
                        DownloadStatus.QUEUED -> st.error ?: "Waiting…"
                        DownloadStatus.FAILED -> "Failed: ${st.error}"
                    },
                    trailing = {
                        Row {
                            if (st.status == DownloadStatus.FAILED) IconButton(onClick = { ui.scope.launch { ui.container.downloads.retry(t.mediaId) } }) {
                                Icon(Icons.Default.Refresh, "Retry")
                            }
                            IconButton(onClick = { ui.scope.launch { ui.container.downloads.delete(t.mediaId); ui.toast("Deleted") } }) {
                                Icon(Icons.Default.Delete, "Delete download")
                            }
                        }
                    })
                if (st.status == DownloadStatus.RUNNING)
                    LinearProgressIndicator(progress = { st.progress / 100f }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            }
        }
    }
}

@Composable
private fun PodcastsTab(onAddRss: () -> Unit) {
    val ui = LocalAppUi.current
    val context = LocalContext.current
    val subs by ui.library.subscriptions.collectAsState(emptyList())
    val episodes by ui.library.latestEpisodes.collectAsState(emptyList())
    val inProgress by ui.library.inProgress.collectAsState(emptyList())
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    if (subs.isEmpty()) {
        EmptyState(Icons.Default.Podcasts, "No podcast subscriptions", "Find podcasts in Search and tap Follow, or add any show by its RSS feed URL.") {
            FilledTonalButton(onClick = onAddRss) { Text("Add by RSS URL") }
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${subs.size} shows", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                if (refreshing) CircularProgressIndicator(Modifier.padding(8.dp).width(20.dp), strokeWidth = 2.dp)
                else IconButton(onClick = {
                    refreshing = true
                    scope.launch {
                        val n = runCatching { PeriodicCheckWorker.checkEpisodes(context.applicationContext as FmpApp, notify = false) }.getOrDefault(0)
                        refreshing = false
                        ui.toast(if (n == 0) "No new episodes" else "$n new episodes")
                    }
                }) { Icon(Icons.Default.Refresh, "Check for new episodes") }
            }
        }
        items(subs, key = { "s" + it.feedUrl }) { s ->
            PodcastRow(Podcast(s.feedUrl, s.title, s.author, s.artworkUrl), {
                ui.scope.launch { ui.library.clearNew(s.feedUrl) }
                ui.openPodcastFeed(s.feedUrl, s.title, s.artworkUrl)
            }, badge = if (s.newCount > 0) "${s.newCount} new" else null)
        }
        if (inProgress.isNotEmpty()) {
            item { SectionHeader("Continue listening") }
            items(inProgress.size, key = { "p" + inProgress[it].mediaId }) { i -> TrackRow(inProgress[i], onClick = { ui.play(inProgress, i) }) }
        }
        if (episodes.isNotEmpty()) {
            item { SectionHeader("Latest episodes") }
            items(episodes.size, key = { "e" + episodes[it].mediaId }) { i ->
                val e = episodes[i]
                TrackRow(e, onClick = { ui.play(listOf(e)) }, subtitle = "${e.album} · ${episodeDate(e.publishedAt)}")
            }
        }
    }
}

fun episodeDate(ms: Long): String = if (ms <= 0) "" else
    java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(ms))

@Composable
private fun DeviceTab() {
    val ui = LocalAppUi.current
    val context = LocalContext.current
    var granted by remember { mutableStateOf(LocalMedia.hasPermission(context)) }
    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(granted) { if (granted) tracks = LocalMedia.scan(context) }

    if (!granted) {
        EmptyState(Icons.Default.PhoneAndroid, "Play music stored on this phone", "Allow access to audio files so FreeMusicPlayer can find them.") {
            Button(onClick = { launcher.launch(LocalMedia.permission) }) { Text("Allow access") }
        }
        return
    }
    val list = tracks
    when {
        list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        list.isEmpty() -> EmptyState(Icons.Default.PhoneAndroid, "No audio files found", "Copy music to your phone and it will show up here.")
        else -> LazyColumn(Modifier.fillMaxSize()) {
            item { PlayAllRow(list) }
            items(list.size, key = { list[it].mediaId }) { i -> TrackRow(list[i], onClick = { ui.play(list, i) }) }
        }
    }
}

@Composable
private fun RecentTab() {
    val ui = LocalAppUi.current
    val recent by ui.library.recent.collectAsState(emptyList())
    if (recent.isEmpty()) { EmptyState(Icons.Default.History, "Nothing played yet", "Your listening history appears here."); return }
    LazyColumn(Modifier.fillMaxSize()) {
        items(recent.size, key = { recent[it].mediaId }) { i -> TrackRow(recent[i], onClick = { ui.play(recent, i) }) }
    }
}


@Composable
private fun FollowingTab() {
    val ui = LocalAppUi.current
    val follows by ui.library.follows.collectAsState(emptyList())
    if (follows.isEmpty()) {
        EmptyState(Icons.Default.Person, "No artists yet", "Open an artist (tap their name on a song) and press Follow to hear about new songs.")
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(follows.size, key = { follows[it].artistKey }) { i ->
            val f = follows[i]
            androidx.compose.material3.ListItem(
                modifier = Modifier.clickable { ui.openArtist(f.artistKey) },
                leadingContent = { com.freemusicplayer.app.ui.Artwork(f.imageUrl, size = 52.dp, shape = androidx.compose.foundation.shape.CircleShape, fallback = Icons.Default.Person, seed = f.name) },
                headlineContent = { Text(f.name) },
                supportingContent = { Text(f.artistKey.substringBefore(":").replaceFirstChar { it.uppercase() }) },
                colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
            )
        }
    }
}
