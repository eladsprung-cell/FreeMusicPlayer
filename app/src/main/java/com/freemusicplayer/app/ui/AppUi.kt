package com.freemusicplayer.app.ui

import android.net.Uri
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation.NavHostController
import com.freemusicplayer.app.AppContainer
import com.freemusicplayer.app.data.model.Collection
import com.freemusicplayer.app.data.model.Podcast
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.data.remote.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** App-wide UI actions available to every screen through [LocalAppUi]. */
class AppUi(
    val container: AppContainer,
    val nav: NavHostController,
    val snackbar: SnackbarHostState,
    val scope: CoroutineScope,
) {
    val player get() = container.player
    val library get() = container.library

    /** Track whose action sheet (play next, add to playlist, …) is open. */
    var menuTrack by mutableStateOf<Track?>(null)
    /** Tracks waiting for "Add to playlist" choice. */
    var addToPlaylist by mutableStateOf<List<Track>?>(null)
    /** Text (e.g. a Spotify link shared into the app) to prefill the Import screen with. */
    var pendingImport by mutableStateOf<String?>(null)
    /** Question to send when the music chat opens. */
    var pendingChat by mutableStateOf<String?>(null)

    fun askAbout(t: Track) {
        pendingChat = "Tell me about the song \"${t.title}\"" + (if (t.artist.isNotBlank()) " by ${t.artist}" else "") +
            ": who made it, when it was released and anything interesting about it."
        nav.navigate("chat")
    }

    fun toast(msg: String) { scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg) } }

    fun play(tracks: List<Track>, index: Int = 0, shuffle: Boolean = false) {
        scope.launch { library.remember(tracks.take(500)) }
        player.play(tracks, index, shuffle)
    }

    fun download(tracks: List<Track>) = scope.launch {
        val n = container.downloads.download(tracks)
        toast(when {
            n == 0 -> "This source doesn't allow downloading these items"
            n < tracks.size -> "Downloading $n of ${tracks.size} (the rest aren't downloadable)"
            n == 1 -> "Downloading…"
            else -> "Downloading $n items…"
        })
    }

    fun openCollection(c: Collection) = nav.navigate("collection/" + Uri.encode(Http.json.encodeToString(Collection.serializer(), c)))
    fun openPodcast(p: Podcast) = nav.navigate("podcast/" + Uri.encode(Http.json.encodeToString(Podcast.serializer(), p)))
    fun openPodcastFeed(feedUrl: String, title: String = "", art: String? = null) =
        openPodcast(Podcast(feedUrl, title, artworkUrl = art))
    fun openPlaylist(id: String) = nav.navigate("playlist/$id")
    fun openArtist(key: String) = nav.navigate("artist/" + Uri.encode(key))
    fun openArtistOf(t: Track) { t.artistId?.let { openArtist(it) } }

    /** "Radio" from a song: similar songs, same artist and genre. */
    fun startRadio(t: Track) = scope.launch {
        library.remember(t)
        openCollection(Collection("mix:radio:${t.mediaId}", t.source, "${t.title} Radio", "Songs like ${t.title}", t.artworkUrl))
    }
    fun openAlbumOf(t: Track) {
        val id = t.albumId ?: return
        if (t.isPodcast && t.feedUrl != null) openPodcastFeed(t.feedUrl, t.album, t.artworkUrl)
        else openCollection(Collection(id, t.source, t.album.ifBlank { "Album" }, t.artist, t.artworkUrl))
    }
}

val LocalAppUi = compositionLocalOf<AppUi> { error("AppUi not provided") }

fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val s = ms / 1000
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
