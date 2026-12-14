package com.freemusicplayer.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.freemusicplayer.app.AppContainer
import com.freemusicplayer.app.data.ChatMessage
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.ui.LocalAppUi
import com.freemusicplayer.app.ui.NoticeCard
import com.freemusicplayer.app.ui.TrackRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private const val MAX_RECORD_SECONDS = 20

/** Keeps the conversation while you move around the app. */
class ChatViewModel(val c: AppContainer) : ViewModel() {
    val messages = mutableStateListOf<ChatMessage>()
    val songResults = mutableStateMapOf<Int, List<Track>>()   // message index -> matches in free sources
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen() {
    val ui = LocalAppUi.current
    val context = LocalContext.current
    val c = containerVm()
    val vm: ChatViewModel = viewModel { ChatViewModel(c) }
    var input by remember { mutableStateOf("") }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var seconds by remember { mutableIntStateOf(0) }
    val audioFile = remember { File(context.cacheDir, "sing.aac") }
    val list = rememberLazyListState()

    fun send(text: String, audio: ByteArray? = null) {
        if (vm.busy || (text.isBlank() && audio == null)) return
        val history = vm.messages.toList()
        val shown = if (audio != null) "🎤 Sung / hummed recording" else text
        vm.messages += ChatMessage(true, shown, audio = audio != null)
        vm.busy = true; vm.error = null
        ui.scope.launch {
            try {
                val prompt = if (audio != null) "Which song is being sung or hummed in this recording?" else text
                vm.messages += c.chat.ask(history, prompt, audio)
            } catch (e: Exception) { vm.error = e.message ?: "Something went wrong" }
            vm.busy = false
        }
    }

    // Opened from "Ask AI about this song".
    LaunchedEffect(Unit) { ui.pendingChat?.let { ui.pendingChat = null; send(it) } }
    LaunchedEffect(vm.messages.size, vm.busy) { if (vm.messages.isNotEmpty()) list.animateScrollToItem(vm.messages.size + 1) }

    fun stopRecording(sendIt: Boolean) {
        val r = recorder ?: return
        recorder = null
        val ok = runCatching { r.stop() }.isSuccess
        r.release()
        if (sendIt && ok && audioFile.length() > 0) send("", audioFile.readBytes())
        else if (sendIt) vm.error = "The recording was too short. Hold the phone close and sing for a few seconds."
    }

    fun startRecording() {
        ui.player.state.value.let { if (it.isPlaying) ui.player.togglePlay() }   // our own music would drown you out
        audioFile.delete()
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(22050)
            r.setAudioChannels(1)
            r.setAudioEncodingBitRate(48_000)
            r.setOutputFile(audioFile.path)
            r.prepare(); r.start()
            recorder = r; seconds = 0
        } catch (e: Exception) {
            r.release(); vm.error = "Couldn't use the microphone: ${e.message}"
        }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else vm.error = "Microphone permission is needed to recognise singing."
    }

    LaunchedEffect(recorder) {
        while (recorder != null) {
            delay(1000); seconds++
            if (seconds >= MAX_RECORD_SECONDS) stopRecording(sendIt = true)
        }
    }
    DisposableEffect(Unit) { onDispose { recorder?.let { runCatching { it.stop() }; it.release() }; recorder = null } }

    Column(Modifier.fillMaxSize().imePadding()) {
        BackBar()
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Filled.Chat, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("Ask about music", style = MaterialTheme.typography.headlineMedium)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                if (vm.messages.isEmpty()) Column(Modifier.padding(4.dp)) {
                    Text("Ask anything about songs, artists, bands, writers and release dates, or tap the microphone and " +
                        "sing or hum a few seconds of a song to find out what it is.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.size(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Who wrote \"Hallelujah\"?", "When did Queen release \"Bohemian Rhapsody\"?",
                            "Who sings \"Rolling in the Deep\"?", "Which bands sound like Radiohead?", "What is lo-fi music?")
                            .forEach { q -> AssistChip(onClick = { send(q) }, label = { Text(q) }) }
                    }
                    Spacer(Modifier.size(10.dp))
                    Text("Answers come from Google's Gemini AI and can be wrong; checking with a quick web search is wise.",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(vm.messages.size) { i ->
                val m = vm.messages[i]
                Bubble(m)
                if (!m.fromUser && m.song != null) SongFinder(vm, i, m.song)
            }
            if (vm.busy) item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp)); Text("Thinking…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            vm.error?.let { e -> item { NoticeCard(e, action = if ("Settings" in e) "Settings" else null) { ui.nav.navigate("settings") } } }
        }

        if (recorder != null) {
            Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.error))
                    Spacer(Modifier.width(8.dp))
                    Text("Listening… sing or hum (${MAX_RECORD_SECONDS - seconds}s left)", Modifier.weight(1f))
                    androidx.compose.material3.TextButton(onClick = { stopRecording(sendIt = false) }) { Text("Cancel") }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text("Ask about a song or artist") },
                maxLines = 4, shape = RoundedCornerShape(24.dp))
            Spacer(Modifier.width(6.dp))
            if (input.isBlank()) FilledIconButton(
                onClick = {
                    when {
                        recorder != null -> stopRecording(sendIt = true)
                        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> startRecording()
                        else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                enabled = !vm.busy,
                colors = if (recorder != null) IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error) else IconButtonDefaults.filledIconButtonColors(),
            ) { Icon(if (recorder != null) Icons.Default.Stop else Icons.Default.Mic, if (recorder != null) "Stop and identify" else "Sing or hum") }
            else FilledIconButton(onClick = { send(input.trim()); input = "" }, enabled = !vm.busy) {
                Icon(Icons.AutoMirrored.Filled.Send, "Send")
            }
        }
    }
}

@Composable
private fun Bubble(m: ChatMessage) {
    Box(Modifier.fillMaxWidth(), contentAlignment = if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = if (m.fromUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            SelectionContainer { Text(m.text.replace("**", ""), Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) }
        }
    }
}

/** "Find it" under an answer about a specific song: searches the free sources for it. */
@Composable
private fun SongFinder(vm: ChatViewModel, index: Int, song: String) {
    val ui = LocalAppUi.current
    var loading by remember { mutableStateOf(false) }
    val results = vm.songResults[index]
    Column {
        AssistChip(onClick = {
            if (loading) return@AssistChip
            loading = true
            ui.scope.launch {
                vm.songResults[index] = runCatching { vm.c.catalog.search(song).tracks.take(5) }.getOrDefault(emptyList())
                loading = false
            }
        }, label = { Text(if (loading) "Searching…" else "Find \"$song\" in free sources") },
            leadingIcon = { Icon(Icons.Default.Search, null) })
        if (results != null) {
            if (results.isEmpty()) Text("Not available on the free sources (most major-label songs aren't).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(4.dp))
            else results.forEachIndexed { i, t -> TrackRow(t, onClick = { ui.play(results, i) }) }
        }
    }
}
