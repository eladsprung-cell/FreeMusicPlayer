package com.freemusicplayer.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.freemusicplayer.app.AppContainer
import com.freemusicplayer.app.data.model.SearchResults
import com.freemusicplayer.app.ui.CollectionRow
import com.freemusicplayer.app.ui.EmptyState
import com.freemusicplayer.app.ui.LocalAppUi
import com.freemusicplayer.app.ui.NoticeCard
import com.freemusicplayer.app.ui.PodcastRow
import com.freemusicplayer.app.ui.SectionHeader
import com.freemusicplayer.app.ui.TrackRow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SearchViewModel(private val c: AppContainer) : ViewModel() {
    var query by mutableStateOf("")
    var results by mutableStateOf(SearchResults()); private set
    var loading by mutableStateOf(false); private set
    var searched by mutableStateOf(false); private set
    var filter by mutableStateOf("All")
    private var job: Job? = null

    fun onQuery(q: String) {
        query = q
        job?.cancel()
        if (q.isBlank()) { results = SearchResults(); searched = false; loading = false; return }
        job = viewModelScope.launch { delay(450); run(q) }
    }

    fun submit() { job?.cancel(); job = viewModelScope.launch { run(query) } }

    private suspend fun run(q: String) {
        if (q.isBlank()) return
        loading = true
        results = c.catalog.search(q)
        searched = true
        loading = false
    }
}

@Composable
fun SearchScreen() {
    val c = containerVm()
    val vm: SearchViewModel = viewModel { SearchViewModel(c) }
    val ui = LocalAppUi.current
    val focus = LocalFocusManager.current
    val r = vm.results

    Column(Modifier.fillMaxSize()) {
        Text("Search", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 16.dp, top = 44.dp, bottom = 8.dp))
        OutlinedTextField(
            value = vm.query, onValueChange = vm::onQuery,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            placeholder = { Text("Songs, artists, albums, podcasts, radio") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (vm.query.isNotEmpty()) IconButton(onClick = { vm.onQuery("") }) { Icon(Icons.Default.Clear, "Clear") } },
            singleLine = true, shape = RoundedCornerShape(28.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.submit(); focus.clearFocus() }),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("All", "Songs", "Albums & playlists", "Podcasts", "Radio")) { f ->
                FilterChip(selected = vm.filter == f, onClick = { vm.filter = f }, label = { Text(f) })
            }
        }
        if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth())

        when {
            !vm.searched && !vm.loading -> GenreGrid()
            vm.searched && r.isEmpty && !vm.loading -> {
                if (r.failedSources.isNotEmpty()) NoticeCard("Couldn't reach: ${r.failedSources.joinToString()}")
                EmptyState(Icons.Default.Search, "No results", "Try a different spelling or fewer words.")
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                if (r.failedSources.isNotEmpty()) item { NoticeCard("Some sources didn't answer: ${r.failedSources.joinToString()}. Showing the rest.") }
                val all = vm.filter == "All"
                if ((all || vm.filter == "Songs") && r.tracks.isNotEmpty()) {
                    item { SectionHeader("Songs") }
                    val shown = if (all) r.tracks.take(12) else r.tracks
                    items(shown.size, key = { "t" + shown[it].mediaId }) { i -> TrackRow(shown[i], onClick = { ui.play(shown, i) }) }
                    if (all && r.tracks.size > 12) item { androidx.compose.material3.TextButton(onClick = { vm.filter = "Songs" }, modifier = Modifier.padding(start = 8.dp)) { Text("See all ${r.tracks.size} songs") } }
                }
                if ((all || vm.filter == "Albums & playlists") && r.collections.isNotEmpty()) {
                    item { SectionHeader("Albums & playlists") }
                    val shown = if (all) r.collections.take(6) else r.collections
                    items(shown, key = { "c" + it.id }) { col -> CollectionRow(col) { ui.openCollection(col) } }
                }
                if ((all || vm.filter == "Podcasts") && r.podcasts.isNotEmpty()) {
                    item { SectionHeader("Podcasts") }
                    val shown = if (all) r.podcasts.take(6) else r.podcasts
                    items(shown, key = { "p" + it.feedUrl }) { p -> PodcastRow(p, { ui.openPodcast(p) }) }
                }
                if ((all || vm.filter == "Radio") && r.radio.isNotEmpty()) {
                    item { SectionHeader("Radio stations") }
                    val shown = if (all) r.radio.take(5) else r.radio
                    items(shown.size, key = { "r" + shown[it].mediaId }) { i -> TrackRow(shown[i], onClick = { ui.play(shown, i) }) }
                }
            }
        }
    }
}

/** Browse by genre and mood (shown before you type). */
@Composable
private fun GenreGrid() {
    val ui = LocalAppUi.current
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        androidx.compose.foundation.lazy.grid.GridCells.Adaptive(160.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            Text("Browse all", style = MaterialTheme.typography.titleLarge)
        }
        items(com.freemusicplayer.app.data.model.GENRES.size) { i ->
            val g = com.freemusicplayer.app.data.model.GENRES[i]
            val c = androidx.compose.ui.graphics.Color(g.color)
            androidx.compose.foundation.layout.Box(
                Modifier.fillMaxWidth().height(92.dp).clip(RoundedCornerShape(12.dp))
                    .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(c, c.copy(alpha = 0.55f))))
                    .clickable { ui.openCollection(com.freemusicplayer.app.data.model.Collection("genre:$i",
                        com.freemusicplayer.app.data.model.Source.JAMENDO, g.title, "Jamendo + Audius")) }
                    .padding(12.dp),
            ) {
                Text(g.title, style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    color = androidx.compose.ui.graphics.Color.White)
            }
        }
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            Text("Search merges Jamendo, Audius, Internet Archive, ccMixter, radio stations and podcasts, labeled by source.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        }
    }
}
