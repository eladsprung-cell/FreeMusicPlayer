package com.freemusicplayer.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.freemusicplayer.app.data.model.Collection
import com.freemusicplayer.app.data.model.Podcast
import com.freemusicplayer.app.data.model.Source
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.ui.Artwork
import com.freemusicplayer.app.ui.EmptyState
import com.freemusicplayer.app.ui.LocalAppUi
import com.freemusicplayer.app.ui.SourceBadge
import com.freemusicplayer.app.ui.TextInputDialog
import com.freemusicplayer.app.ui.TrackRow
import com.freemusicplayer.app.ui.formatTime
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun BackBar(actions: @Composable () -> Unit = {}) {
    val ui = LocalAppUi.current
    Row(Modifier.fillMaxWidth().padding(top = 36.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { ui.nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Spacer(Modifier.weight(1f))
        actions()
    }
}

@Composable
fun DetailHeader(title: String, subtitle: String, art: String?, source: Source?, tracks: List<Track>,
                 extra: @Composable () -> Unit = {}) {
    val ui = LocalAppUi.current
    Column(
        Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
            MaterialTheme.colorScheme.background))).padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(8.dp))
        Artwork(art, size = 200.dp, shape = RoundedCornerShape(12.dp), seed = title)
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            source?.let { SourceBadge(it); Spacer(Modifier.width(6.dp)) }
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { ui.download(tracks) }, enabled = tracks.any { it.downloadable }) { Icon(Icons.Default.Download, "Download all") }
            IconButton(onClick = { ui.addToPlaylist = tracks }, enabled = tracks.isNotEmpty()) { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, "Add all to playlist") }
            IconButton(onClick = { ui.player.addToQueue(tracks); ui.toast("Added ${tracks.size} to queue") }, enabled = tracks.isNotEmpty()) {
                Icon(Icons.AutoMirrored.Filled.QueueMusic, "Add all to queue")
            }
            extra()
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { ui.play(tracks, shuffle = true) }, enabled = tracks.isNotEmpty()) { Icon(Icons.Default.Shuffle, "Shuffle play") }
            FilledIconButton(onClick = { ui.play(tracks) }, enabled = tracks.isNotEmpty(),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
                modifier = Modifier.padding(start = 4.dp)) { Icon(Icons.Default.PlayArrow, "Play") }
        }
    }
}

// ------------------------------ Album / remote playlist / Archive item ------------------------------
@Composable
fun CollectionScreen(c: Collection) {
    val ui = LocalAppUi.current
    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(c.id, attempt) {
        error = null
        try { tracks = ui.container.catalog.collectionTracks(c.id) } catch (e: Exception) { error = e.message ?: "Couldn't load" }
    }
    val list = tracks.orEmpty()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { BackBar() }
        item {
            val total = list.sumOf { it.durationMs }
            DetailHeader(c.title, listOf(c.subtitle, if (list.isNotEmpty()) "${list.size} tracks" else "",
                if (total > 0) formatTime(total) else "").filter { it.isNotBlank() }.joinToString(" · "), c.artworkUrl, c.source, list)
        }
        when {
            error != null -> item {
                EmptyState(Icons.Default.ErrorOutline, "Couldn't load this", "${c.source.label}: $error") {
                    Button(onClick = { attempt++ }) { Text("Retry") }
                }
            }
            tracks == null -> item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            list.isEmpty() -> item { EmptyState(Icons.Default.ErrorOutline, "No playable tracks", "This item has no audio files that can be streamed.") }
            else -> items(list.size, key = { list[it].mediaId }) { i -> TrackRow(list[i], onClick = { ui.play(list, i) }) }
        }
    }
}

// ------------------------------ The user's own playlist ------------------------------
@Composable
fun PlaylistScreen(id: String) {
    val ui = LocalAppUi.current
    val playlist by ui.library.playlist(id).collectAsState(null)
    val tracks by ui.library.playlistTracks(id).collectAsState(emptyList())
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }

    // Local copy for smooth drag-to-reorder; committed on drop.
    var order by remember(tracks) { mutableStateOf(tracks.mapIndexed { i, t -> "$i|${t.mediaId}" to t }) }
    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val f = order.indexOfFirst { it.first == from.key }; val t = order.indexOfFirst { it.first == to.key }
        if (f >= 0 && t >= 0) order = order.toMutableList().apply { add(t, removeAt(f)) }
    }

    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            BackBar {
                if (editing) TextButton(onClick = { editing = false }) { Icon(Icons.Default.Check, null); Text("Done") }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Playlist options") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Rename") }, { menu = false; renaming = true }, leadingIcon = { Icon(Icons.Default.Edit, null) })
                        DropdownMenuItem({ Text("Edit / reorder") }, { menu = false; editing = true }, leadingIcon = { Icon(Icons.Default.DragHandle, null) })
                        DropdownMenuItem({ Text("Add songs") }, { menu = false; ui.nav.navigate("search") }, leadingIcon = { Icon(Icons.Default.Add, null) })
                        DropdownMenuItem({ Text("Delete playlist") }, { menu = false; deleting = true }, leadingIcon = { Icon(Icons.Default.Delete, null) })
                    }
                }
            }
        }
        item {
            DetailHeader(playlist?.name ?: "Playlist", "${tracks.size} items · " + formatTime(tracks.sumOf { it.durationMs }),
                tracks.firstOrNull { it.artworkUrl != null }?.artworkUrl, null, tracks)
        }
        if (tracks.isEmpty()) item {
            EmptyState(Icons.AutoMirrored.Filled.PlaylistAdd, "This playlist is empty",
                "Use “Add to playlist” on any song, album, episode or local file.") {
                OutlinedButton(onClick = { ui.nav.navigate("search") }) { Text("Find something") }
            }
        }
        if (editing) {
            items(order.size, key = { order[it].first }) { i ->
                val (k, t) = order[i]
                ReorderableItem(reorder, key = k) { _ ->
                    TrackRow(t, onClick = {}, trailing = {
                        Row {
                            IconButton(onClick = { ui.scope.launch { ui.library.removeFromPlaylist(id, i) } }) { Icon(Icons.Default.Remove, "Remove") }
                            IconButton(onClick = {}, modifier = Modifier.draggableHandle(onDragStopped = {
                                val newIds = order.map { it.second.mediaId }
                                if (newIds != tracks.map { it.mediaId }) ui.scope.launch { ui.library.reorderPlaylist(id, newIds) }
                            })) { Icon(Icons.Default.DragHandle, "Drag to reorder") }
                        }
                    })
                }
            }
        } else {
            items(tracks.size, key = { "$it|${tracks[it].mediaId}" }) { i -> TrackRow(tracks[i], onClick = { ui.play(tracks, i) }) }
        }
    }

    if (renaming) TextInputDialog("Rename playlist", "Name", initial = playlist?.name.orEmpty(), confirm = "Save",
        onDismiss = { renaming = false }) { n -> ui.scope.launch { ui.library.renamePlaylist(id, n) }; renaming = false }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Delete \"${playlist?.name}\"?") },
        text = { Text("This removes the playlist (not the songs or your downloads).") },
        confirmButton = { TextButton(onClick = {
            deleting = false
            ui.scope.launch { ui.library.deletePlaylist(id) }
            ui.nav.popBackStack()
        }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
    )
}

// ------------------------------ Podcast ------------------------------
@Composable
fun PodcastScreen(initial: Podcast) {
    val ui = LocalAppUi.current
    var podcast by remember { mutableStateOf(initial) }
    var episodes by remember { mutableStateOf<List<Track>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var sortNewest by remember { mutableStateOf(true) }
    val subscribed by ui.library.isSubscribed(initial.feedUrl).collectAsState(false)
    val progress by ui.library.progressMap.collectAsState(emptyMap())

    LaunchedEffect(initial.feedUrl, attempt) {
        error = null
        try {
            val f = ui.container.catalog.feed(initial.feedUrl)
            podcast = f.podcast.copy(title = f.podcast.title.ifBlank { initial.title }, artworkUrl = f.podcast.artworkUrl ?: initial.artworkUrl)
            episodes = f.episodes
            ui.library.clearNew(initial.feedUrl)
        } catch (e: Exception) { error = e.message ?: "Couldn't load feed" }
    }
    val list = episodes.orEmpty().let { if (sortNewest) it.sortedByDescending { e -> e.publishedAt } else it.sortedBy { e -> e.publishedAt } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { BackBar() }
        item {
            DetailHeader(podcast.title.ifBlank { "Podcast" }, podcast.author.ifBlank { podcast.feedUrl }, podcast.artworkUrl, Source.PODCAST, list) {
                if (subscribed) OutlinedButton(onClick = { ui.scope.launch { ui.library.unsubscribe(podcast.feedUrl) } }) { Text("Following") }
                else FilledTonalButton(onClick = {
                    ui.scope.launch { ui.library.subscribe(podcast, list.maxOfOrNull { it.publishedAt } ?: 0); ui.toast("Following ${podcast.title}") }
                }, enabled = episodes != null) { Text("Follow") }
            }
        }
        if (podcast.description.isNotBlank()) item {
            var expanded by remember { mutableStateOf(false) }
            Text(podcast.description, maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).clickableNoRipple { expanded = !expanded })
        }
        when {
            error != null -> item {
                EmptyState(Icons.Default.ErrorOutline, "Couldn't load this podcast", "$error\n${initial.feedUrl}") {
                    Button(onClick = { attempt++ }) { Text("Retry") }
                }
            }
            episodes == null -> item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            else -> {
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${list.size} episodes", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { sortNewest = !sortNewest }) { Text(if (sortNewest) "Newest first" else "Oldest first") }
                    }
                }
                items(list.size, key = { list[it].mediaId }) { i ->
                    val e = list[i]
                    val p = progress[e.mediaId]
                    Column {
                        TrackRow(e, onClick = { ui.play(list, i) }, showArt = false,
                            subtitle = listOf(episodeDate(e.publishedAt),
                                when {
                                    p?.finished == true -> "Played"
                                    p != null && p.positionMs > 0 && p.durationMs > 0 -> "${formatTime(p.durationMs - p.positionMs)} left"
                                    e.durationMs > 0 -> formatTime(e.durationMs)
                                    else -> ""
                                }).filter { it.isNotBlank() }.joinToString(" · "))
                        if (p != null && !p.finished && p.durationMs > 0 && p.positionMs > 0)
                            LinearProgressIndicator(progress = { (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.then(Modifier.clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = onClick))
