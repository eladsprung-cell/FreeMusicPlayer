package com.freemusicplayer.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.freemusicplayer.app.data.local.DownloadStatus
import com.freemusicplayer.app.playback.PlayerUiState
import com.freemusicplayer.app.ui.Artwork
import com.freemusicplayer.app.ui.EmptyState
import com.freemusicplayer.app.ui.LocalAppUi
import com.freemusicplayer.app.ui.SourceBadge
import com.freemusicplayer.app.ui.TrackRow
import com.freemusicplayer.app.ui.formatTime
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun MiniPlayer(state: PlayerUiState, onOpen: () -> Unit) {
    val ui = LocalAppUi.current
    val t = state.current ?: return
    val tint by com.freemusicplayer.app.ui.rememberArtColor(t.artworkUrl, MaterialTheme.colorScheme.surfaceContainerHighest)
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))
        .background(Brush.horizontalGradient(listOf(tint, androidx.compose.ui.graphics.lerp(tint, MaterialTheme.colorScheme.surfaceContainerHighest, 0.6f))))
        .clickable(onClick = onOpen)) {
        Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.animation.Crossfade(t.artworkUrl, label = "miniArt") { Artwork(it, size = 44.dp, shape = RoundedCornerShape(6.dp), seed = t.title) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(t.artist.ifBlank { t.source.label }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.isBuffering) CircularProgressIndicator(Modifier.size(22.dp).padding(2.dp), strokeWidth = 2.dp)
            IconButton(onClick = { ui.player.togglePlay() }) {
                Icon(if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, if (state.isPlaying) "Pause" else "Play")
            }
            IconButton(onClick = { ui.player.next() }, enabled = state.hasNext) { Icon(Icons.Default.SkipNext, "Next") }
        }
        if (state.durationMs > 0 && !t.isLive)
            LinearProgressIndicator(progress = { (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(2.dp), drawStopIndicator = {}, gapSize = 0.dp)
    }
}

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

@Composable
fun NowPlayingScreen() {
    val ui = LocalAppUi.current
    val state by ui.player.state.collectAsState()
    val t = state.current
    if (t == null) {
        Column(Modifier.fillMaxSize()) {
            IconButton(onClick = { ui.nav.popBackStack() }, modifier = Modifier.padding(top = 36.dp)) { Icon(Icons.Default.KeyboardArrowDown, "Close") }
            EmptyState(Icons.Default.PlayArrow, "Nothing playing", "Pick a song, album, station or episode to start.")
        }
        return
    }
    val liked by ui.library.isLiked(t.mediaId).collectAsState(false)
    val download by ui.container.downloads.status(t.mediaId).collectAsState(null)
    var seeking by remember { mutableStateOf(false) }
    var seekValue by remember { mutableFloatStateOf(0f) }
    var speedMenu by remember { mutableStateOf(false) }
    val podcastMode = t.isPodcast || t.durationMs > 20 * 60_000
    val artColor by com.freemusicplayer.app.ui.rememberArtColor(t.artworkUrl, MaterialTheme.colorScheme.secondaryContainer)
    val sleep by com.freemusicplayer.app.playback.SleepTimer.state.collectAsState()
    var sleepMenu by remember { mutableStateOf(false) }
    val artScale by androidx.compose.animation.core.animateFloatAsState(
        if (state.isPlaying || state.isBuffering) 1f else 0.88f, androidx.compose.animation.core.spring(dampingRatio = 0.6f), label = "artScale")

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    // Blurred cover behind everything (Android 12+), tinted with the cover's colour.
    if (android.os.Build.VERSION.SDK_INT >= 31 && !t.artworkUrl.isNullOrBlank()) {
        coil3.compose.AsyncImage(model = t.artworkUrl, contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxSize().blur(60.dp).graphicsLayer { alpha = 0.55f })
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(artColor.copy(alpha = 0.85f),
        artColor.copy(alpha = 0.45f), MaterialTheme.colorScheme.background))))
    Column(
        Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 24.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 36.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { ui.nav.popBackStack() }) { Icon(Icons.Default.KeyboardArrowDown, "Close") }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("PLAYING FROM", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(t.album.ifBlank { t.source.label }, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(enabled = t.albumId != null) { ui.openAlbumOf(t) })
            }
            IconButton(onClick = { ui.menuTrack = t }) { Icon(Icons.Default.MoreVert, "More") }
        }
        Spacer(Modifier.weight(0.5f))
        Box(Modifier.fillMaxWidth().aspectRatio(1f).graphicsLayer { scaleX = artScale; scaleY = artScale }, contentAlignment = Alignment.Center) {
            androidx.compose.animation.AnimatedContent(t.artworkUrl to t.mediaId, label = "art",
                transitionSpec = { (androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(initialScale = 0.92f))
                    .togetherWith(androidx.compose.animation.fadeOut()) }) { (url, _) ->
                Artwork(url, modifier = Modifier.fillMaxWidth().shadow(24.dp, RoundedCornerShape(14.dp)), size = 340.dp, shape = RoundedCornerShape(14.dp), seed = t.title)
            }
        }
        Spacer(Modifier.weight(0.5f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SourceBadge(t.source); Spacer(Modifier.width(6.dp))
                    Text(t.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(enabled = t.artistId != null) { ui.openArtistOf(t) })
                }
            }
            if (t.downloadable && t.source.canDownload) {
                val done = download?.status == DownloadStatus.DONE
                IconButton(onClick = { if (!done) ui.download(listOf(t)) else ui.toast("Already downloaded") }) {
                    when (download?.status) {
                        DownloadStatus.RUNNING, DownloadStatus.QUEUED -> CircularProgressIndicator(
                            progress = { (download?.progress ?: 0) / 100f }, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        else -> Icon(if (done) Icons.Default.DownloadDone else Icons.Default.Download, "Download",
                            tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            IconButton(onClick = { ui.scope.launch { ui.library.setLiked(t, !liked) } }) {
                Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Like",
                    tint = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
        }
        Spacer(Modifier.height(8.dp))

        // Seek bar: jump to any minute/second.
        if (t.isLive) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 14.dp)) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error))
                Spacer(Modifier.width(6.dp)); Text("LIVE", style = MaterialTheme.typography.labelLarge)
            }
        } else {
            val dur = state.durationMs.coerceAtLeast(1)
            Slider(
                value = if (seeking) seekValue else (state.positionMs.toFloat() / dur).coerceIn(0f, 1f),
                onValueChange = { seeking = true; seekValue = it },
                onValueChangeFinished = { ui.player.seekTo((seekValue * dur).toLong()); seeking = false },
                enabled = state.durationMs > 0,
                colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.onSurface, activeTrackColor = MaterialTheme.colorScheme.primary),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatTime(if (seeking) (seekValue * dur).toLong() else state.positionMs), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                Text(if (state.durationMs > 0) formatTime(state.durationMs) else "--:--", style = MaterialTheme.typography.labelMedium)
            }
        }

        // Transport controls
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { ui.player.toggleShuffle() }) {
                Icon(Icons.Default.Shuffle, "Shuffle", tint = if (state.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
            if (podcastMode) IconButton(onClick = { ui.player.seekBy(-15_000) }) { Icon(Icons.Default.Replay, "Back 15 seconds") }
            IconButton(onClick = { ui.player.previous() }, modifier = Modifier.size(52.dp)) { Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size(36.dp)) }
            FilledIconButton(onClick = { ui.player.togglePlay() }, modifier = Modifier.size(68.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.onSurface,
                    contentColor = MaterialTheme.colorScheme.surface)) {
                if (state.isBuffering && !state.isPlaying) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp, color = MaterialTheme.colorScheme.surface)
                else Icon(if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, if (state.isPlaying) "Pause" else "Play", Modifier.size(38.dp))
            }
            IconButton(onClick = { ui.player.next() }, enabled = state.hasNext || state.repeatMode != Player.REPEAT_MODE_OFF,
                modifier = Modifier.size(52.dp)) { Icon(Icons.Default.SkipNext, "Next", Modifier.size(36.dp)) }
            if (podcastMode) IconButton(onClick = { ui.player.seekBy(30_000) }) { Icon(Icons.Default.Forward30, "Forward 30 seconds") }
            IconButton(onClick = { ui.player.cycleRepeat() }) {
                Icon(if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, "Repeat",
                    tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
        }

        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                AssistChip(onClick = { speedMenu = true }, label = { Text("${trimSpeed(state.speed)}×") }, enabled = !t.isLive)
                DropdownMenu(speedMenu, { speedMenu = false }) {
                    SPEEDS.forEach { s ->
                        DropdownMenuItem({ Text("${trimSpeed(s)}×", fontWeight = if (s == state.speed) FontWeight.Bold else null) },
                            { ui.player.setSpeed(s); speedMenu = false })
                    }
                }
            }
            Spacer(Modifier.width(4.dp))
            Box {
                IconButton(onClick = { sleepMenu = true }) {
                    Icon(Icons.Default.Bedtime, "Sleep timer", tint = if (sleep != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                }
                DropdownMenu(sleepMenu, { sleepMenu = false }) {
                    val st = sleep
                    if (st is com.freemusicplayer.app.playback.SleepTimer.State.At) {
                        val left = ((st.endAtMillis - System.currentTimeMillis()) / 60_000).coerceAtLeast(0) + 1
                        DropdownMenuItem({ Text("Stops in about $left min", fontWeight = FontWeight.Bold) }, {}, enabled = false)
                    }
                    if (st is com.freemusicplayer.app.playback.SleepTimer.State.EndOfTrack)
                        DropdownMenuItem({ Text("Stops at the end of this song", fontWeight = FontWeight.Bold) }, {}, enabled = false)
                    listOf(5, 15, 30, 45, 60, 90).forEach { m ->
                        DropdownMenuItem({ Text("$m minutes") }, {
                            com.freemusicplayer.app.playback.SleepTimer.start(m); sleepMenu = false; ui.toast("Sleep timer: $m minutes")
                        })
                    }
                    DropdownMenuItem({ Text("End of this song") }, {
                        com.freemusicplayer.app.playback.SleepTimer.endOfTrack(); sleepMenu = false; ui.toast("Will stop after this song")
                    })
                    if (st != null) DropdownMenuItem({ Text("Turn off timer") }, {
                        com.freemusicplayer.app.playback.SleepTimer.cancel(); sleepMenu = false; ui.toast("Sleep timer off")
                    })
                }
            }
            IconButton(onClick = { ui.nav.navigate("equalizer") }) { Icon(Icons.Default.GraphicEq, "Equalizer") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { ui.nav.navigate("queue") }) {
                Icon(Icons.AutoMirrored.Filled.QueueMusic, null); Spacer(Modifier.width(6.dp)); Text("Queue (${state.queue.size})")
            }
        }
    }
    }
}

private fun trimSpeed(s: Float) = if (s % 1f == 0f) s.toInt().toString() else s.toString().trimEnd('0')

@Composable
fun QueueScreen() {
    val ui = LocalAppUi.current
    val state by ui.player.state.collectAsState()
    var local by remember(state.queue) { mutableStateOf(state.queue) }
    var dragFrom by remember { mutableStateOf<Int?>(null) }
    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val f = local.indexOfFirst { it.key == from.key }; val tIdx = local.indexOfFirst { it.key == to.key }
        if (f >= 0 && tIdx >= 0) local = local.toMutableList().apply { add(tIdx, removeAt(f)) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(top = 36.dp, start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { ui.nav.popBackStack() }) { Icon(Icons.Default.KeyboardArrowDown, "Close") }
            Text("Queue", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = { ui.player.toggleShuffle() }) {
                Icon(Icons.Default.Shuffle, "Shuffle", tint = if (state.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
            IconButton(onClick = { ui.player.cycleRepeat() }) {
                Icon(if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, "Repeat",
                    tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
            TextButton(onClick = { ui.player.clearUpcoming(); ui.toast("Queue cleared") }, enabled = local.size > 1) { Text("Clear") }
        }
        if (state.shuffle) Text("Shuffle is on: the list shows the original order; playback order is shuffled.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
        if (local.isEmpty()) { EmptyState(Icons.AutoMirrored.Filled.QueueMusic, "Queue is empty", "Add songs with “Add to queue” or “Play next”."); return@Column }
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            items(local.size, key = { local[it].key }) { i ->
                val entry = local[i]
                ReorderableItem(reorder, key = entry.key) { dragging ->
                    val isCurrent = i == state.currentIndex && dragFrom == null
                    Box(Modifier.background(if (dragging) MaterialTheme.colorScheme.surfaceContainerHighest
                        else if (isCurrent) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.background)) {
                        TrackRow(entry.track, onClick = { ui.player.skipTo(i) }, trailing = {
                            Row {
                                IconButton(onClick = { ui.player.remove(i) }, enabled = !isCurrent) { Icon(Icons.Default.Close, "Remove from queue") }
                                IconButton(onClick = {}, modifier = Modifier.draggableHandle(
                                    onDragStarted = { dragFrom = state.queue.indexOfFirst { it.key == entry.key } },
                                    onDragStopped = {
                                        val from = dragFrom
                                        val to = local.indexOfFirst { it.key == entry.key }
                                        dragFrom = null
                                        if (from != null && to >= 0 && from != to) ui.player.move(from, to)
                                    })) { Icon(Icons.Default.DragHandle, "Drag to reorder") }
                            }
                        })
                    }
                }
            }
        }
    }
}
