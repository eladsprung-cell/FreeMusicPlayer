package com.freemusicplayer.app.ui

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import com.freemusicplayer.app.data.model.Collection
import com.freemusicplayer.app.data.model.Podcast
import com.freemusicplayer.app.data.model.Source
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.ui.theme.BrandGradient
import kotlinx.coroutines.launch

/** Ids of finished downloads and the playing item, provided at the root. */
val LocalDownloaded = compositionLocalOf<Set<String>> { emptySet() }
val LocalNowPlayingId = compositionLocalOf<String?> { null }

@Composable
fun Artwork(url: String?, modifier: Modifier = Modifier, size: Dp = 52.dp, shape: Shape = RoundedCornerShape(8.dp),
            fallback: ImageVector = Icons.Default.MusicNote, seed: String? = null) {
    val placeholder: @Composable () -> Unit = {
        if (!seed.isNullOrBlank()) GeneratedCover(seed, fallback)
        else Box(Modifier.fillMaxSize().background(BrandGradient), contentAlignment = Alignment.Center) {
            Icon(fallback, null, tint = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f), modifier = Modifier.size(size / 2.2f))
        }
    }
    Box(modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        if (url.isNullOrBlank()) placeholder() else SubcomposeAsyncImage(
            model = url, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(), loading = { placeholder() }, error = { placeholder() })
    }
}

@Composable
fun SourceBadge(source: Source, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(source.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp), maxLines = 1)
    }
}

@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showArt: Boolean = true,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val ui = LocalAppUi.current
    val playing = LocalNowPlayingId.current == track.mediaId
    val downloaded = track.mediaId in LocalDownloaded.current
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showArt) {
            Box {
                Artwork(track.artworkUrl, size = 50.dp, seed = track.title)
                if (playing) Box(Modifier.size(50.dp).clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.GraphicEq, null, tint = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge,
                color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (downloaded) {
                    Icon(Icons.Default.DownloadDone, "Downloaded", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                }
                SourceBadge(track.source)
                Spacer(Modifier.width(6.dp))
                Text(subtitle ?: listOf(track.artist, if (track.durationMs > 0) formatTime(track.durationMs) else "")
                    .filter { it.isNotBlank() }.joinToString(" · "),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (trailing != null) trailing() else IconButton(onClick = { ui.menuTrack = track }) {
            Icon(Icons.Default.MoreVert, "More options")
        }
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
fun CardItem(title: String, subtitle: String, art: String?, source: Source?, onClick: () -> Unit,
             circle: Boolean = false, fallback: ImageVector = Icons.Default.Album) {
    Column(Modifier.width(144.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(4.dp)) {
        Artwork(art, size = 136.dp, shape = if (circle) CircleShape else RoundedCornerShape(10.dp), fallback = fallback, seed = title)
        Spacer(Modifier.height(6.dp))
        Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            source?.let { SourceBadge(it); Spacer(Modifier.width(4.dp)) }
            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun TrackCarousel(tracks: List<Track>) {
    val ui = LocalAppUi.current
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(tracks.size, key = { tracks[it].mediaId }) { i ->
            val t = tracks[i]
            CardItem(t.title, t.artist, t.artworkUrl, t.source, onClick = { ui.play(tracks, i) },
                circle = t.isLive, fallback = Icons.Default.MusicNote)
        }
    }
}

@Composable
fun CollectionCarousel(items: List<Collection>) {
    val ui = LocalAppUi.current
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(items, key = { it.id }) { c -> CardItem(c.title, c.subtitle, c.artworkUrl, c.source, { ui.openCollection(c) }) }
    }
}

@Composable
fun PodcastCarousel(items: List<Podcast>) {
    val ui = LocalAppUi.current
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(items, key = { it.feedUrl }) { p -> CardItem(p.title, p.author, p.artworkUrl, Source.PODCAST, { ui.openPodcast(p) }) }
    }
}

@Composable
fun CollectionRow(c: Collection, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
        leadingContent = { Artwork(c.artworkUrl, size = 50.dp, fallback = Icons.Default.Album, seed = c.title) },
        headlineContent = { Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SourceBadge(c.source); Spacer(Modifier.width(6.dp))
                Text(c.subtitle.ifBlank { "Album" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
    )
}

@Composable
fun PodcastRow(p: Podcast, onClick: () -> Unit, badge: String? = null) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
        leadingContent = { Artwork(p.artworkUrl, size = 50.dp, seed = p.title) },
        headlineContent = { Text(p.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SourceBadge(Source.PODCAST); Spacer(Modifier.width(6.dp))
                Text(listOf(p.author, p.via).filter { it.isNotBlank() }.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        trailingContent = badge?.let { { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge) } },
    )
}

@Composable
fun NoticeCard(text: String, modifier: Modifier = Modifier, icon: ImageVector = Icons.Default.CloudOff, action: String? = null, onAction: (() -> Unit)? = null) {
    Surface(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, content: @Composable () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
fun TextInputDialog(title: String, label: String, initial: String = "", confirm: String = "OK", hint: String? = null,
                    onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.height(8.dp)) }
                OutlinedTextField(text, { text = it }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(text.trim()) }, enabled = text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Bottom sheet with every action for one track. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackActionsSheet() {
    val ui = LocalAppUi.current
    val track = ui.menuTrack ?: return
    val liked by ui.library.isLiked(track.mediaId).collectAsState(false)
    val download by ui.container.downloads.status(track.mediaId).collectAsState(null)
    val close = { ui.menuTrack = null }
    ModalBottomSheet(onDismissRequest = close) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(track.artworkUrl, size = 56.dp, seed = track.title)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                track.license?.let { Text("License: $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        LazyColumn {
            item { SheetAction(Icons.Default.PlayArrow, "Play now") { ui.play(listOf(track)); close() } }
            item { SheetAction(Icons.Default.SkipNext, "Play next") { ui.player.playNext(listOf(track)); ui.toast("Will play next"); close() } }
            item { SheetAction(Icons.AutoMirrored.Filled.QueueMusic, "Add to queue") { ui.player.addToQueue(listOf(track)); ui.toast("Added to queue"); close() } }
            item { SheetAction(Icons.AutoMirrored.Filled.PlaylistAdd, "Add to playlist") { ui.addToPlaylist = listOf(track); close() } }
            item {
                SheetAction(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, if (liked) "Remove from Liked songs" else "Like") {
                    ui.scope.launch { ui.library.setLiked(track, !liked) }; close()
                }
            }
            if (track.downloadable && track.source.canDownload) item {
                val done = download?.status == com.freemusicplayer.app.data.local.DownloadStatus.DONE
                SheetAction(if (done) Icons.Default.DownloadDone else Icons.Default.Download, if (done) "Remove download" else "Download") {
                    if (done) ui.scope.launch { ui.container.downloads.delete(track.mediaId); ui.toast("Download removed") }
                    else ui.download(listOf(track))
                    close()
                }
            }
            if (!track.isLive) item {
                SheetAction(Icons.Default.AutoAwesome, "Ask AI about this") { close(); ui.askAbout(track) }
            }
            if (!track.isPodcast && !track.isLive) item {
                SheetAction(Icons.Default.Radio, "Start radio") { close(); ui.startRadio(track) }
            }
            if (track.artistId != null) item {
                SheetAction(Icons.Default.Person, "Go to artist") { close(); ui.openArtistOf(track) }
            }
            if (track.albumId != null) item {
                SheetAction(Icons.Default.Album, if (track.isPodcast) "Go to podcast" else "Go to album") { close(); ui.openAlbumOf(track) }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SheetAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(label) },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
    )
}

/** Choose (or create) a playlist for [AppUi.addToPlaylist]. */
@Composable
fun AddToPlaylistDialog() {
    val ui = LocalAppUi.current
    val tracks = ui.addToPlaylist ?: return
    val playlists by ui.library.playlists.collectAsState(emptyList())
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        TextInputDialog("New playlist", "Name", confirm = "Create", onDismiss = { creating = false }) { name ->
            ui.scope.launch { ui.library.createPlaylist(name, tracks); ui.toast("Added to \"$name\"") }
            creating = false; ui.addToPlaylist = null
        }
        return
    }
    AlertDialog(
        onDismissRequest = { ui.addToPlaylist = null },
        title = { Text("Add to playlist") },
        text = {
            LazyColumn {
                item { SheetAction(Icons.AutoMirrored.Filled.PlaylistAdd, "New playlist…") { creating = true } }
                items(playlists, key = { it.id }) { p ->
                    ListItem(
                        modifier = Modifier.clickable {
                            ui.scope.launch { ui.library.addToPlaylist(p.id, tracks); ui.toast("Added to \"${p.name}\"") }
                            ui.addToPlaylist = null
                        },
                        leadingContent = { Artwork(p.artworkUrl, size = 40.dp, seed = p.name) },
                        headlineContent = { Text(p.name) },
                        supportingContent = { Text("${p.count} items") },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { ui.addToPlaylist = null }) { Text("Cancel") } },
    )
}
