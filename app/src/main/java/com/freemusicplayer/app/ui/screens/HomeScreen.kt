package com.freemusicplayer.app.ui.screens

import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.freemusicplayer.app.AppContainer
import com.freemusicplayer.app.data.model.Collection
import com.freemusicplayer.app.data.model.Podcast
import com.freemusicplayer.app.data.model.SourceResult
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.ui.CardItem
import com.freemusicplayer.app.ui.CollectionCarousel
import com.freemusicplayer.app.ui.LocalAppUi
import com.freemusicplayer.app.ui.NoticeCard
import com.freemusicplayer.app.ui.PodcastCarousel
import com.freemusicplayer.app.ui.SectionHeader
import com.freemusicplayer.app.ui.TrackCarousel
import com.freemusicplayer.app.ui.theme.BrandGradient
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.PaddingValues

class HomeViewModel(private val c: AppContainer) : ViewModel() {
    var trending by mutableStateOf<SourceResult<Track>?>(null); private set
    var jamendo by mutableStateOf<SourceResult<Track>?>(null); private set
    var jamendoAlbums by mutableStateOf<SourceResult<Collection>?>(null); private set
    var audiusPlaylists by mutableStateOf<SourceResult<Collection>?>(null); private set
    var concerts by mutableStateOf<SourceResult<Collection>?>(null); private set
    var ccmixter by mutableStateOf<SourceResult<Track>?>(null); private set
    var radio by mutableStateOf<SourceResult<Track>?>(null); private set
    var podcasts by mutableStateOf<SourceResult<Podcast>?>(null); private set
    var newReleases by mutableStateOf<SourceResult<Track>?>(null); private set
    var classical by mutableStateOf<SourceResult<Collection>?>(null); private set
    var forYou by mutableStateOf<List<Collection>>(emptyList()); private set
    var refreshing by mutableStateOf(false); private set

    init { load() }

    fun load() {
        refreshing = true
        viewModelScope.launch {
            val cat = c.catalog
            // Each section loads on its own: if one source is down the rest still show.
            val jobs = listOf(
                async { trending = cat.trendingAudius() },
                async { jamendo = cat.popularJamendo() },
                async { jamendoAlbums = cat.jamendoAlbums() },
                async { audiusPlaylists = cat.audiusPlaylists() },
                async { concerts = cat.liveConcerts() },
                async { ccmixter = cat.ccmixterPicks() },
                async { radio = cat.topRadio() },
                async { podcasts = cat.topPodcasts() },
                async { newReleases = cat.newReleases() },
                async { classical = cat.classical() },
                async { forYou = runCatching { cat.madeForYou() }.getOrDefault(emptyList()) },
            )
            jobs.forEach { it.await() }
            refreshing = false
        }
    }

    val allFailed get() = listOfNotNull(trending, jamendo, concerts, ccmixter, radio, podcasts).let { l ->
        l.size == 6 && l.all { it.items.isEmpty() && it.error != null }
    }
}

@Composable
fun containerVm(): AppContainer = LocalAppUi.current.container

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun HomeContent(vm: HomeViewModel) {
    val ui = LocalAppUi.current
    val recent by ui.library.recent.collectAsState(emptyList())
    val inProgress by ui.library.inProgress.collectAsState(emptyList())
    val newEpisodes by ui.library.latestEpisodes.collectAsState(emptyList())
    val playlists by ui.library.playlists.collectAsState(emptyList())
    val followed by ui.library.followedReleases.collectAsState(emptyList())

    PullToRefreshBox(isRefreshing = vm.refreshing, onRefresh = { vm.load() }, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Box(Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f), MaterialTheme.colorScheme.background)))) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 44.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(BrandGradient))
                        Spacer(Modifier.size(10.dp))
                        Text(greeting(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        IconButton(onClick = { ui.nav.navigate("settings") }) { Icon(Icons.Default.Settings, "Settings") }
                    }
                }
            }
            vm.trending?.items?.takeIf { it.size >= 3 }?.let { hero -> item(key = "hero") { HeroPager(hero.take(6)) } }
            item(key = "shortcuts") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ShortcutCard("AI playlist", "Describe a mood, get a playlist", androidx.compose.material.icons.Icons.Default.AutoAwesome,
                        Modifier.weight(1f)) { ui.nav.navigate("ai") }
                    ShortcutCard("Ask AI", "Song facts, or sing to identify", androidx.compose.material.icons.Icons.AutoMirrored.Filled.Chat,
                        Modifier.weight(1f)) { ui.nav.navigate("chat") }
                    ShortcutCard("Import", "Bring playlists from Spotify", androidx.compose.material.icons.Icons.Default.FileDownload,
                        Modifier.weight(1f)) { ui.nav.navigate("import") }
                }
            }
            if (vm.allFailed) item {
                NoticeCard("You seem to be offline. Your downloads and the music on this phone still work.",
                    icon = Icons.Default.WifiOff, action = "Library") { ui.nav.navigate("library?tab=downloads") }
            }
            if (playlists.isNotEmpty()) item {
                SectionHeader("Your playlists")
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(playlists, key = { it.id }) { p -> CardItem(p.name, "${p.count} items", p.artworkUrl, null, { ui.openPlaylist(p.id) }) }
                }
            }
            if (recent.isNotEmpty()) item { SectionHeader("Recently played"); TrackCarousel(recent.take(20)) }
            if (inProgress.isNotEmpty()) item { SectionHeader("Continue listening"); TrackCarousel(inProgress) }
            if (newEpisodes.isNotEmpty()) item {
                SectionHeader("New from your podcasts", action = "All") { ui.nav.navigate("library?tab=podcasts") }
                TrackCarousel(newEpisodes.take(15))
            }
            if (vm.forYou.isNotEmpty()) item(key = "foryou") { SectionHeader("Made for you"); CollectionCarousel(vm.forYou) }
            if (followed.isNotEmpty()) item(key = "followed") { SectionHeader("New from artists you follow"); TrackCarousel(followed) }
            trackSection("New releases", vm.newReleases)
            trackSection("Trending on Audius", vm.trending)
            trackSection("Popular on Jamendo", vm.jamendo)
            collectionSection("New & popular albums", vm.jamendoAlbums)
            podcastSection("Top podcasts", vm.podcasts) { vm.load() }
            collectionSection("Live concerts from the Internet Archive", vm.concerts)
            collectionSection("Classical (public domain)", vm.classical)
            collectionSection("Trending playlists", vm.audiusPlaylists)
            trackSection("Creative Commons remixes (ccMixter)", vm.ccmixter)
            trackSection("Popular radio stations", vm.radio)
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.trackSection(title: String, r: SourceResult<Track>?) {
    if (r == null) { item { SectionHeader(title); LoadingRow() }; return }
    if (r.items.isNotEmpty()) item(key = title) { SectionHeader(title); TrackCarousel(r.items) }
    else if (r.error != null) item { SectionHeader(title); NoticeCard("${r.source} is unavailable right now (${r.error}). Other sources still work.") }
}

private fun androidx.compose.foundation.lazy.LazyListScope.collectionSection(title: String, r: SourceResult<Collection>?) {
    if (r == null) { item { SectionHeader(title); LoadingRow() }; return }
    if (r.items.isNotEmpty()) item(key = title) { SectionHeader(title); CollectionCarousel(r.items) }
    else if (r.error != null) item { SectionHeader(title); NoticeCard("${r.source} is unavailable right now (${r.error}).") }
}

private fun androidx.compose.foundation.lazy.LazyListScope.podcastSection(title: String, r: SourceResult<Podcast>?, retry: () -> Unit = {}) {
    if (r == null) { item { SectionHeader(title); LoadingRow() }; return }
    if (r.items.isNotEmpty()) item(key = title) { SectionHeader(title); PodcastCarousel(r.items) }
    else if (r.error != null) item { SectionHeader(title); NoticeCard("Couldn't load the podcast charts right now (${r.error}). Search still finds podcasts.",
        action = "Retry", onAction = retry) }
}

@Composable
fun LoadingRow() {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(4) {
            Box(Modifier.size(136.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh))
        }
    }
}

private fun greeting(): String = when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen() {
    val c = containerVm()
    val vm: HomeViewModel = viewModel { HomeViewModel(c) }
    HomeContent(vm)
}

/** Big swipeable banner of trending songs at the top of Home. */
@Composable
private fun HeroPager(tracks: List<Track>) {
    val ui = LocalAppUi.current
    val pager = androidx.compose.foundation.pager.rememberPagerState { tracks.size }
    androidx.compose.runtime.LaunchedEffect(pager) {
        while (true) {
            kotlinx.coroutines.delay(6_000)
            if (!pager.isScrollInProgress) pager.animateScrollToPage((pager.currentPage + 1) % tracks.size)
        }
    }
    androidx.compose.foundation.pager.HorizontalPager(pager, contentPadding = PaddingValues(horizontal = 16.dp), pageSpacing = 12.dp,
        modifier = Modifier.padding(top = 8.dp)) { page ->
        val t = tracks[page]
        val color by com.freemusicplayer.app.ui.rememberArtColor(t.artworkUrl, MaterialTheme.colorScheme.secondaryContainer)
        Box(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(18.dp))
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(color, color.copy(alpha = 0.6f))))
            .clickable { ui.play(tracks, page) }) {
            Row(Modifier.fillMaxSize().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("TRENDING NOW", style = MaterialTheme.typography.labelSmall, color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f))
                    Text(t.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2,
                        color = androidx.compose.ui.graphics.Color.White, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text(t.artist, style = MaterialTheme.typography.bodyMedium, maxLines = 1, color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f))
                    Spacer(Modifier.height(10.dp))
                    androidx.compose.material3.Button(onClick = { ui.play(tracks, page) },
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color.White,
                            contentColor = androidx.compose.ui.graphics.Color.Black)) {
                        Icon(androidx.compose.material.icons.Icons.Default.PlayArrow, null); Spacer(Modifier.size(4.dp)); Text("Play")
                    }
                }
                Spacer(Modifier.size(12.dp))
                com.freemusicplayer.app.ui.Artwork(t.artworkUrl, size = 140.dp, shape = RoundedCornerShape(12.dp), seed = t.title)
            }
        }
    }
}
