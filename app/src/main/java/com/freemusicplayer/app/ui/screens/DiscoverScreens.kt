package com.freemusicplayer.app.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.freemusicplayer.app.data.AiEngine
import com.freemusicplayer.app.data.AiResult
import com.freemusicplayer.app.data.AppSettings
import com.freemusicplayer.app.data.ImportPlaylist
import com.freemusicplayer.app.data.OnDeviceAi
import com.freemusicplayer.app.data.SongMatcher
import com.freemusicplayer.app.data.SpotifyImportParser
import com.freemusicplayer.app.data.SpotifyLink
import com.freemusicplayer.app.data.model.Artist
import com.freemusicplayer.app.data.model.Collection
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.playback.AudioFx
import com.freemusicplayer.app.ui.Artwork
import com.freemusicplayer.app.ui.EmptyState
import com.freemusicplayer.app.ui.LocalAppUi
import com.freemusicplayer.app.ui.NoticeCard
import com.freemusicplayer.app.ui.SectionHeader
import com.freemusicplayer.app.ui.SourceBadge
import com.freemusicplayer.app.ui.TrackRow
import com.freemusicplayer.app.ui.theme.BrandGradient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ------------------------------------------------------------------ Artist page

@Composable
fun ArtistScreen(key: String) {
    val ui = LocalAppUi.current
    var artist by remember { mutableStateOf<Artist?>(null) }
    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    val following by ui.library.isFollowing(key).collectAsState(false)
    LaunchedEffect(key, attempt) {
        error = null
        try {
            val (a, t) = ui.container.catalog.artist(key)
            artist = a; tracks = t
            ui.library.remember(t)
        } catch (e: Exception) { error = e.message ?: "Couldn't load" }
    }
    val list = tracks.orEmpty()
    val name = artist?.name ?: list.firstOrNull()?.artist ?: "Artist"
    val image = artist?.imageUrl ?: list.firstOrNull()?.artworkUrl
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { BackBar() }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Artwork(image, size = 180.dp, shape = CircleShape, fallback = Icons.Default.Person, seed = name)
                Spacer(Modifier.height(12.dp))
                Text(name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                artist?.let { SourceBadge(it.source, Modifier.padding(top = 4.dp)) }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (following) OutlinedButton(onClick = { ui.scope.launch { ui.library.unfollow(key); ui.toast("Unfollowed $name") } }) { Text("Following") }
                    else Button(onClick = {
                        ui.scope.launch {
                            val a = artist ?: Artist(key, list.firstOrNull()?.source ?: com.freemusicplayer.app.data.model.Source.AUDIUS, name, image)
                            ui.library.follow(a, list.maxOfOrNull { it.publishedAt } ?: System.currentTimeMillis())
                            ui.toast("You'll be notified about new songs from $name")
                        }
                    }) { Text("Follow") }
                    OutlinedButton(onClick = {
                        ui.openCollection(Collection("mix:artist:$key", artist?.source ?: com.freemusicplayer.app.data.model.Source.AUDIUS,
                            "$name Radio", "$name and similar music", image))
                    }) { Icon(Icons.Default.Radio, null); Spacer(Modifier.width(6.dp)); Text("Radio") }
                    Button(onClick = { ui.play(list) }, enabled = list.isNotEmpty()) { Icon(Icons.Default.PlayArrow, "Play") }
                }
                artist?.bio?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 4, modifier = Modifier.padding(top = 12.dp))
                }
            }
        }
        item { SectionHeader("Songs") }
        when {
            error != null -> item {
                EmptyState(Icons.Default.ErrorOutline, "Couldn't load this artist", error!!) { Button(onClick = { attempt++ }) { Text("Retry") } }
            }
            tracks == null -> item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            list.isEmpty() -> item { EmptyState(Icons.Default.ErrorOutline, "No songs", "This artist has no playable songs right now.") }
            else -> items(list.size, key = { list[it].mediaId }) { i -> TrackRow(list[i], onClick = { ui.play(list, i) }) }
        }
    }
}

// ------------------------------------------------------------------ Equalizer

@Composable
fun EqualizerScreen() {
    val ui = LocalAppUi.current
    val settings by ui.container.settings.flow.collectAsState(AppSettings())
    val info by AudioFx.info.collectAsState()
    Column(Modifier.fillMaxSize()) {
        BackBar()
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Equalizer", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            Switch(settings.eqEnabled, { v -> ui.scope.launch { ui.container.settings.setEqEnabled(v) } })
        }
        val eq = info
        if (eq == null) {
            EmptyState(Icons.Default.GraphicEq, "Play something first", "The equalizer appears once music has started playing.")
            return@Column
        }
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            item {
                Text("Presets", style = MaterialTheme.typography.titleMedium)
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    FilterChip(settings.eqPreset == -1, { ui.scope.launch { ui.container.settings.setEqPreset(-1, eq.levels) } }, { Text("Custom") })
                    eq.presets.forEachIndexed { i, p ->
                        FilterChip(settings.eqPreset == i, { ui.scope.launch {
                            ui.container.settings.setEqPreset(i, emptyList())
                            if (!settings.eqEnabled) ui.container.settings.setEqEnabled(true)
                        } }, { Text(p) })
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            items(eq.bandCenterHz.size) { band ->
                var level by remember(eq.levels) { mutableStateOf(eq.levels.getOrElse(band) { 0 }.toFloat()) }
                val hz = eq.bandCenterHz[band]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (hz >= 1000) "${hz / 1000} kHz" else "$hz Hz", modifier = Modifier.width(64.dp), style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = level, valueRange = eq.minLevel.toFloat()..eq.maxLevel.toFloat(),
                        onValueChange = { level = it },
                        onValueChangeFinished = {
                            val levels = eq.levels.toMutableList().also { l -> if (band < l.size) l[band] = level.toInt() }
                            ui.scope.launch {
                                ui.container.settings.setEqPreset(-1, levels)
                                if (!settings.eqEnabled) ui.container.settings.setEqEnabled(true)
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    Text("%+.0f dB".format(level / 100f), modifier = Modifier.width(56.dp), style = MaterialTheme.typography.labelMedium)
                }
            }
            item {
                TextButton(onClick = { ui.scope.launch { ui.container.settings.setEqPreset(-1, List(eq.bandCenterHz.size) { 0 }) } }) { Text("Reset to flat") }
            }
        }
    }
}

// ------------------------------------------------------------------ AI playlist

private val AI_EXAMPLES = listOf(
    "Rainy Sunday morning coffee", "Upbeat songs for a run", "Calm piano to study", "Road trip with friends",
    "Dark electronic for coding", "Chill acoustic for a dinner party", "Sad songs to cry to", "Summer beach party",
)

@Composable
fun AiPlaylistScreen() {
    val ui = LocalAppUi.current
    val ai = ui.container.ai
    var prompt by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<AiResult?>(null) }
    var engine by remember { mutableStateOf<AiEngine?>(null) }
    var device by remember { mutableStateOf<OnDeviceAi.Status?>(null) }
    var refresh by remember { mutableStateOf(0) }
    LaunchedEffect(refresh) { device = ai.onDevice.status(); engine = ai.engine() }

    fun go() {
        if (prompt.isBlank() || busy) return
        busy = true; error = null
        ui.scope.launch {
            try { result = ai.make(prompt.trim()); ui.library.remember(result!!.tracks) }
            catch (e: Exception) { error = e.message ?: "Something went wrong" }
            busy = false
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { BackBar() }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("AI playlist", style = MaterialTheme.typography.headlineMedium)
                }
                Text(
                    when (engine) {
                        AiEngine.ON_DEVICE -> "Using your phone's built-in AI (Gemini Nano): free, private, works offline."
                        AiEngine.GEMINI_KEY -> "Using Gemini with your free key."
                        AiEngine.NONE -> "Set up AI first (see below)."
                        null -> "Checking which AI is available…"
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(prompt, { prompt = it }, Modifier.fillMaxWidth(), label = { Text("Describe the playlist you want") },
                    minLines = 2, shape = RoundedCornerShape(16.dp))
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    AI_EXAMPLES.forEach { ex -> AssistChip(onClick = { prompt = ex }, label = { Text(ex) }) }
                }
                Button(onClick = { go() }, enabled = !busy && prompt.isNotBlank() && engine != AiEngine.NONE, modifier = Modifier.fillMaxWidth()) {
                    if (busy) CircularProgressIndicator(Modifier.padding(end = 8.dp).height(18.dp).width(18.dp), strokeWidth = 2.dp)
                    Text(if (busy) "Making your playlist…" else "Make playlist")
                }
            }
        }
        if (engine == AiEngine.NONE || device == OnDeviceAi.Status.DOWNLOADABLE) item {
            AiSetupCard(device) { refresh++ }
        }
        error?.let { item { NoticeCard(it, icon = Icons.Default.ErrorOutline) } }
        result?.let { r ->
            item {
                Column(Modifier.padding(16.dp)) {
                    Text(r.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (r.description.isNotBlank()) Text(r.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${r.tracks.size} songs from free, legal sources", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        Button(onClick = { ui.play(r.tracks) }) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Play") }
                        OutlinedButton(onClick = {
                            ui.scope.launch { val id = ui.library.createPlaylist(r.title, r.tracks); ui.toast("Saved \"${r.title}\""); ui.openPlaylist(id) }
                        }) { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null); Spacer(Modifier.width(4.dp)); Text("Save as playlist") }
                    }
                }
            }
            items(r.tracks.size, key = { r.tracks[it].mediaId }) { i -> TrackRow(r.tracks[i], onClick = { ui.play(r.tracks, i) }) }
        }
    }
}

/** Explains / sets up the two free AI options. Also shown in Settings. */
@Composable
fun AiSetupCard(device: OnDeviceAi.Status?, onChanged: () -> Unit) {
    val ui = LocalAppUi.current
    val settings by ui.container.settings.flow.collectAsState(AppSettings())
    var downloading by remember { mutableStateOf<String?>(null) }
    var key by remember(settings.geminiKey) { mutableStateOf(settings.geminiKey) }
    Surface(Modifier.fillMaxWidth().padding(16.dp), shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(16.dp)) {
            Text("Phone's built-in AI", style = MaterialTheme.typography.titleMedium)
            Text(
                when (device) {
                    OnDeviceAi.Status.READY -> "Ready on this phone."
                    OnDeviceAi.Status.DOWNLOADABLE -> "Supported! Download it once (Google downloads it over Wi-Fi; it can take a while)."
                    OnDeviceAi.Status.DOWNLOADING -> "Downloading in the background…"
                    OnDeviceAi.Status.UNAVAILABLE -> "Not supported on this phone (it needs a recent high-end model with Gemini Nano)."
                    null -> "Checking…"
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (device == OnDeviceAi.Status.DOWNLOADABLE || device == OnDeviceAi.Status.DOWNLOADING) {
                downloading?.let { Text(it, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp)) }
                Button(onClick = {
                    ui.scope.launch {
                        try { ui.container.ai.onDevice.download().collect { downloading = it }; ui.toast("Built-in AI is ready") }
                        catch (e: Exception) { downloading = e.message }
                        onChanged()
                    }
                }, enabled = downloading == null || downloading?.startsWith("Download failed") == true,
                    modifier = Modifier.padding(top = 6.dp)) { Text("Download built-in AI") }
            }
            Spacer(Modifier.height(14.dp))
            Text("Gemini key (free, for any phone)", style = MaterialTheme.typography.titleMedium)
            Text("Get a free key at aistudio.google.com → Get API key (no card). It's stored only on this phone.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth().padding(top = 6.dp), label = { Text("Gemini API key") }, singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                Button(onClick = { ui.scope.launch { ui.container.settings.setGeminiKey(key); ui.toast("Key saved"); onChanged() } },
                    enabled = key.trim() != settings.geminiKey) { Text("Save key") }
                if (settings.geminiKey.isNotBlank()) TextButton(onClick = {
                    ui.scope.launch { ui.container.settings.setGeminiKey(""); key = ""; onChanged() }
                }) { Text("Remove") }
            }
        }
    }
}

// ------------------------------------------------------------------ Import playlists (Spotify export etc.)

private class ImportOutcome(val name: String, val total: Int, val found: Int, val playlistId: String?, val exact: Int = found, val failed: Int = 0,
    val missing: List<com.freemusicplayer.app.data.ImportItem> = emptyList())

@Composable
fun ImportScreen() {
    val ui = LocalAppUi.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf<List<ImportPlaylist>?>(null) }
    val selected = remember { mutableStateListOf<Int>() }
    var pasted by remember { mutableStateOf(ui.pendingImport.orEmpty()) }
    var linkLoading by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { ui.pendingImport = null }
    var error by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<Pair<String, Float>?>(null) }
    val outcomes = remember { mutableStateListOf<ImportOutcome>() }
    var webTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var webCount by remember { mutableStateOf(0 to 0) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            error = null
            try {
                val (bytes, name) = withContext(Dispatchers.IO) {
                    val n = context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                        val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (c.moveToFirst() && i >= 0) c.getString(i) else null
                    }.orEmpty()
                    val b = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                    b to n
                }
                val found = withContext(Dispatchers.Default) { SpotifyImportParser.parse(bytes, name) }
                if (found.isEmpty()) error = "No songs found in that file. Pick the Spotify data ZIP, a Playlist*.json, YourLibrary.json or a CSV."
                playlists = found
                selected.clear(); selected.addAll(found.indices)
            } catch (e: Exception) { error = "Couldn't read that file: ${e.message}" }
        }
    }

    val isShareLink = SpotifyLink.isSpotifyLink(pasted)

    fun runImport() {
        val list = playlists ?: return
        scope.launch {
            outcomes.clear()
            val catalogs = listOf(ui.container.catalog.audius, ui.container.catalog.jamendo, ui.container.catalog.ccmixter).filter { it.configured }
            for (i in selected.sorted()) {
                val pl = list[i]
                val items = pl.items.take(MAX_PER_PLAYLIST)
                progress = pl.name to 0f
                val matched = SongMatcher.matchAll(items, catalogs) { done -> progress = pl.name to done.toFloat() / items.size }
                val tracks = matched.mapNotNull { it.second.track }.distinctBy { it.mediaId }
                val exact = matched.count { it.second.exact }
                val failed = matched.count { it.second.failed }
                val id = if (tracks.isNotEmpty()) ui.library.createPlaylist(pl.name, tracks) else null
                outcomes += ImportOutcome(pl.name, pl.items.size, tracks.size, id, exact, failed,
                    missing = matched.filter { it.second.track == null && !it.second.failed }.map { it.first })
            }
            progress = null
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { BackBar() }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text("Import playlists", style = MaterialTheme.typography.headlineMedium)
                Text("Bring your playlists from Spotify (or anywhere). Each song is looked up in the free sources; songs that only exist " +
                    "on paid services (most major-label hits) won't be found.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Text("Option 1: your Spotify data file", style = MaterialTheme.typography.titleMedium)
                Text("In a browser go to spotify.com → Account → Privacy settings → \"Download your data\" → request \"Account data\". " +
                    "Spotify emails you a ZIP within a few days. Save it to your phone, then:",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.padding(top = 8.dp)) {
                    Icon(Icons.Default.FileOpen, null); Spacer(Modifier.width(6.dp)); Text("Choose the ZIP / JSON / CSV file")
                }
                Spacer(Modifier.height(16.dp))
                Text("Option 2: paste a Spotify link or a list", style = MaterialTheme.typography.titleMedium)
                Text("In Spotify tap Share → Copy link on a public playlist or album and paste it here (reads the whole playlist when Spotify allows it). " +
                    "Or paste one song per line, like \"Artist - Song\".", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(pasted, { pasted = it }, Modifier.fillMaxWidth().padding(top = 6.dp), minLines = 3, maxLines = 8,
                    placeholder = { Text("Kevin MacLeod - Monkeys Spinning Monkeys\nBroke For Free - Night Owl") })
                if (isShareLink) Button(onClick = {
                    scope.launch {
                        error = null; linkLoading = true
                        try {
                            val p = SpotifyLink.fetch(pasted); playlists = listOf(p); selected.clear(); selected.add(0)
                            // Spotify's link page stops at 100 songs: read the full list from the web page.
                            if (p.note != null) { webCount = p.items.size to 0; webTarget = SpotifyLink.lastTarget }
                        }
                        catch (e: Exception) { error = e.message ?: "Couldn't read that link" }
                        linkLoading = false
                    }
                }, enabled = !linkLoading, modifier = Modifier.padding(top = 6.dp)) {
                    if (linkLoading) CircularProgressIndicator(Modifier.padding(end = 8.dp).height(18.dp).width(18.dp), strokeWidth = 2.dp)
                    Text("Read songs from this Spotify link")
                }
                else TextButton(onClick = {
                    val p = SpotifyImportParser.parseText(pasted, "Imported playlist")
                    if (p == null) error = "No songs found in the text." else { playlists = listOf(p); selected.clear(); selected.add(0); error = null }
                }, enabled = pasted.isNotBlank()) { Text("Use this list") }
            }
        }
        error?.let { item { NoticeCard(it, icon = Icons.Default.ErrorOutline) } }
        playlists?.takeIf { it.isNotEmpty() }?.let { list ->
            item { SectionHeader("Found ${list.size} playlist${if (list.size == 1) "" else "s"}") }
            items(list.size) { i ->
                val pl = list[i]
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(i in selected, { c -> if (c) selected.add(i) else selected.remove(i) })
                    Column(Modifier.weight(1f)) {
                        Text(pl.name, style = MaterialTheme.typography.bodyLarge)
                        Text("${pl.items.size} songs" + if (pl.items.size > MAX_PER_PLAYLIST) " (first $MAX_PER_PLAYLIST will be imported)" else "",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        pl.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
            item {
                Button(onClick = { runImport() }, enabled = progress == null && webTarget == null && selected.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().padding(16.dp)) { Text("Import ${selected.size} playlist${if (selected.size == 1) "" else "s"}") }
            }
        }
        webTarget?.let { (type, id) ->
            item(key = "webreader") {
                Column(Modifier.padding(16.dp)) {
                    val (got, total) = webCount
                    Text(if (total > 0) "Reading the full playlist from Spotify… $got of $total songs" else "Reading the full playlist from Spotify… $got songs")
                    if (total > 0) LinearProgressIndicator(progress = { (got.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                    else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                    TextButton(onClick = { webTarget = null }) { Text("Stop and use what was read") }
                    // The invisible browser (takes no space on screen).
                    Box(Modifier.fillMaxWidth().height(1.dp).clipToBounds()) {
                        SpotifyWebReader(type, id,
                            onProgress = { n, t -> webCount = maxOf(n, webCount.first) to (if (t > 0) t else webCount.second) },
                            onDone = { name, items ->
                                val current = playlists?.firstOrNull()
                                if (current != null && items.size > current.items.size) {
                                    playlists = listOf(ImportPlaylist(name?.takeIf { it.isNotBlank() } ?: current.name, items))
                                } else if (current != null) {
                                    playlists = listOf(current.copy(note = "Spotify didn't let the app read more than ${current.items.size} songs from this link. " +
                                        "For the full playlist use your Spotify data file (option 1)."))
                                }
                                webTarget = null
                            })
                    }
                }
            }
        }
        progress?.let { (name, f) ->
            item {
                Column(Modifier.padding(16.dp)) {
                    Text("Matching \"$name\"… ${(f * 100).toInt()}%")
                    LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                }
            }
        }
        if (outcomes.isNotEmpty()) item { SectionHeader("Done") }
        items(outcomes.size) { i ->
            val o = outcomes[i]
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (o.found > 0) Icons.Default.CheckCircle else Icons.Default.ErrorOutline, null,
                    tint = if (o.found > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(o.name)
                    Text(
                        when {
                            o.failed == o.total -> "Couldn't reach the music sources. Check your internet (or VPN) and try again."
                            else -> "Found ${o.found} of ${o.total}: ${o.exact} same recording, ${o.found - o.exact} other versions (covers / remixes)" +
                                (if (o.failed > 0) ". ${o.failed} couldn't be checked (connection problem)" else "") +
                                ". The rest aren't on free sources."
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                o.playlistId?.let { id -> TextButton(onClick = { ui.openPlaylist(id) }) { Text("Open") } }
            }
            if (o.missing.isNotEmpty()) {
                var open by remember { mutableStateOf(false) }
                TextButton(onClick = { open = !open }, modifier = Modifier.padding(start = 40.dp)) {
                    Text(if (open) "Hide songs not found" else "Show ${o.missing.size} songs not found")
                }
                if (open) Column(Modifier.padding(start = 56.dp, end = 16.dp, bottom = 8.dp)) {
                    o.missing.forEach { m ->
                        Text(listOf(m.artist, m.title).filter { it.isNotBlank() }.joinToString(" – "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private const val MAX_PER_PLAYLIST = 2000

/** Big gradient card used on Home for AI / Import shortcuts. */
@Composable
fun ShortcutCard(title: String, text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Box(Modifier.fillMaxWidth()) {
            Box(Modifier.matchParentSize().background(BrandGradient, alpha = 0.25f))
            Column(Modifier.padding(14.dp)) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(6.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
    }
}
