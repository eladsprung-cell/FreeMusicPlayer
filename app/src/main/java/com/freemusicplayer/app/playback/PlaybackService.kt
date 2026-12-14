package com.freemusicplayer.app.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.freemusicplayer.app.FmpApp
import com.freemusicplayer.app.MainActivity
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.data.remote.Http
import com.freemusicplayer.app.widget.NowPlayingWidget
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Background playback: Media3 ExoPlayer inside a MediaLibraryService. Media3 provides the media
 * notification, lock-screen controls and Bluetooth / headset buttons; the library side lets
 * Android Auto (and other media browsers) browse Liked songs, playlists, downloads and podcasts.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var progressJob: Job? = null
    private val app get() = application as FmpApp
    private val container get() = app.container
    /** Last list shown to a browser, so tapping one song in Android Auto plays the whole list from it. */
    private val lastLists = HashMap<String, List<Track>>()
    private val searchResults = HashMap<String, List<Track>>()

    override fun onCreate() {
        super.onCreate()
        val httpFactory = OkHttpDataSource.Factory(Http.client).setUserAgent(Http.userAgent)
        // Stream + cache: finite files (songs, episodes) are cached on disk; live radio is not.
        val cached = CacheDataSource.Factory()
            .setCache(cache(this))
            .setUpstreamDataSourceFactory(httpFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val noLiveCaching = ResolvingDataSource.Factory(cached) { spec: DataSpec ->
            spec.buildUpon().setFlags(spec.flags or DataSpec.FLAG_DONT_CACHE_IF_LENGTH_UNKNOWN).build()
        }
        val dataSourceFactory = DefaultDataSource.Factory(this, noLiveCaching)

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)     // pause when headphones are unplugged
            .setWakeMode(C.WAKE_MODE_NETWORK)      // keep streaming with the screen off
            .setSeekBackIncrementMs(15_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
        player.addListener(PlayerEvents(player))

        // Equalizer on our own audio session, kept in step with the settings.
        scope.launch {
            AudioFx.attach(player.audioSessionId, container.settings.current())
            container.settings.flow.map { Triple(it.eqEnabled, it.eqPreset, it.eqLevels) }.distinctUntilChanged()
                .collect { AudioFx.apply(container.settings.current()) }
        }
        // Sleep timer.
        scope.launch {
            SleepTimer.state.collect { st ->
                player.pauseAtEndOfMediaItems = st is SleepTimer.State.EndOfTrack
                if (st is SleepTimer.State.At) {
                    while (isActive && SleepTimer.state.value == st) {
                        val left = st.endAtMillis - System.currentTimeMillis()
                        if (left <= 0) { fadeOutAndPause(player); SleepTimer.cancel(); break }
                        delay(minOf(left, 1_000))
                    }
                }
            }
        }

        val openApp = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).putExtra("open", "now_playing"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        session = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setSessionActivity(openApp)
            .build()
    }

    private suspend fun fadeOutAndPause(p: Player) {
        val start = p.volume
        for (i in 10 downTo 1) { p.volume = start * i / 10f; delay(300) }
        p.pause(); p.volume = start
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run {
            saveProgress(player, force = true)
            saveQueue(player)
            player.release(); release()
        }
        AudioFx.release()
        session = null
        scope.cancel()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- browse tree (Android Auto)

    private fun folder(id: String, title: String, playable: Boolean = false, artwork: String? = null) = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setIsBrowsable(true).setIsPlayable(playable)
            .setArtworkUri(artwork?.let(Uri::parse))
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build())
        .build()

    private suspend fun children(parentId: String): List<MediaItem> {
        val dao = container.db.dao()
        fun tracks(list: List<Track>): List<MediaItem> { lastLists[parentId] = list; return list.map { it.toMediaItem() } }
        return when {
            parentId == ROOT -> listOf(
                folder(RECENT, "Recently played"), folder(LIKED, "Liked songs"), folder(PLAYLISTS, "Your playlists"),
                folder(FOR_YOU, "Made for you"), folder(DOWNLOADS, "Downloads"), folder(PODCASTS, "Podcasts"),
            )
            parentId == RECENT -> tracks(dao.recentList(50).map { it.toTrack() })
            parentId == LIKED -> tracks(dao.likedList(500).map { it.toTrack() })
            parentId == DOWNLOADS -> tracks(dao.downloadedList().map { it.toTrack() })
            parentId == PLAYLISTS -> dao.playlistSummaries().first().map { folder("$PLAYLIST_PREFIX${it.id}", it.name, artwork = it.artworkUrl) }
            parentId.startsWith(PLAYLIST_PREFIX) -> tracks(dao.playlistList(parentId.removePrefix(PLAYLIST_PREFIX)).map { it.toTrack() })
            parentId == PODCASTS -> dao.allSubscriptions().sortedBy { it.title.lowercase() }
                .map { folder("$FEED_PREFIX${it.feedUrl}", it.title, artwork = it.artworkUrl) }
            parentId.startsWith(FEED_PREFIX) -> {
                val feed = parentId.removePrefix(FEED_PREFIX)
                var eps = dao.episodesForFeed(feed, 100).map { it.toTrack() }
                if (eps.isEmpty()) eps = runCatching { container.catalog.feed(feed).episodes.take(100) }.getOrDefault(emptyList())
                    .also { container.library.remember(it) }
                tracks(eps)
            }
            parentId == FOR_YOU -> runCatching { container.catalog.madeForYou() }.getOrDefault(emptyList())
                .map { folder("$COLLECTION_PREFIX${it.id}", it.title, artwork = it.artworkUrl) }
            parentId.startsWith(COLLECTION_PREFIX) -> {
                val list = runCatching { container.catalog.collectionTracks(parentId.removePrefix(COLLECTION_PREFIX)) }.getOrDefault(emptyList())
                container.library.remember(list)
                tracks(list)
            }
            else -> emptyList()
        }
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            LibraryResult.ofItem(folder(ROOT, "FreeMusicPlayer"), params)
        }

        override fun onGetChildren(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String,
            page: Int, pageSize: Int, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future(Dispatchers.IO) {
            val all = children(parentId)
            val from = (page * pageSize).coerceAtMost(all.size)
            LibraryResult.ofItemList(all.subList(from, (from + pageSize).coerceAtMost(all.size)), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future(Dispatchers.IO) {
            val t = container.library.track(mediaId)
            if (t != null) LibraryResult.ofItem(t.toMediaItem(), null) else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
        }

        override fun onSearch(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = scope.future {
            val found = runCatching { container.catalog.search(query) }.getOrNull()
            val list = found?.let { it.tracks + it.radio }.orEmpty().take(50)
            container.library.remember(list)
            searchResults[query] = list
            session.notifySearchResultChanged(browser, query, list.size, params)
            LibraryResult.ofVoid()
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String,
            page: Int, pageSize: Int, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val all = searchResults[query].orEmpty()
            lastLists["search:$query"] = all
            val from = (page * pageSize).coerceAtMost(all.size)
            LibraryResult.ofItemList(all.subList(from, (from + pageSize).coerceAtMost(all.size)).map { it.toMediaItem() }, params)
        }

        /** Resolves each item's real URI: a finished download (offline) wins over the stream URL. */
        override fun onAddMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = scope.future(Dispatchers.IO) { resolve(mediaItems).toMutableList() }

        /** A single song tapped in Android Auto plays the list it was in, starting from that song. */
        override fun onSetMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
            startIndex: Int, startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future(Dispatchers.IO) {
            val single = mediaItems.singleOrNull()
            val context = if (single != null && single.mediaMetadata.extras == null)
                lastLists.values.firstOrNull { l -> l.any { it.mediaId == single.mediaId } } else null
            if (context != null) {
                val idx = context.indexOfFirst { it.mediaId == single!!.mediaId }
                MediaSession.MediaItemsWithStartPosition(resolve(context.map { it.toMediaItem() }), idx, startPositionMs)
            } else MediaSession.MediaItemsWithStartPosition(resolve(mediaItems), startIndex, startPositionMs)
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = resumption()

        @Deprecated("Kept for older Media3 callers")
        override fun onPlaybackResumption(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = resumption()
    }

    private suspend fun resolve(items: List<MediaItem>): List<MediaItem> = items.mapNotNull { raw ->
        // Items from Android Auto / resumption carry only an id: rebuild them from the database.
        val item = if (raw.mediaMetadata.extras == null && raw.requestMetadata.mediaUri == null && raw.localConfiguration == null)
            container.library.track(raw.mediaId)?.toMediaItem() ?: return@mapNotNull null
        else raw
        item.toTrack()?.let { container.library.remember(it) }
        val local = container.downloads.localFile(item.mediaId)
        val uri: Uri? = when {
            local != null -> Uri.fromFile(local)
            item.requestMetadata.mediaUri != null -> item.requestMetadata.mediaUri
            item.localConfiguration != null -> item.localConfiguration!!.uri
            else -> container.library.track(item.mediaId)?.streamUrl?.let(Uri::parse)
        }
        item.buildUpon().setUri(uri).build()
    }

    /** "Resume" after a restart (Bluetooth play button, Android Auto, the media controls). */
    private fun resumption(): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future(Dispatchers.IO) {
        val prefs = getSharedPreferences(QUEUE_PREFS, Context.MODE_PRIVATE)
        val ids = prefs.getString("ids", null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
        var tracks = if (ids.isNotEmpty()) {
            val byId = container.db.dao().tracks(ids).associateBy { it.mediaId }
            ids.mapNotNull { byId[it]?.toTrack() }
        } else emptyList()
        var index = prefs.getInt("index", 0)
        var pos = prefs.getLong("pos", 0)
        if (tracks.isEmpty()) {
            val last = container.db.dao().lastPlayedMusic()?.toTrack()
            tracks = listOfNotNull(last); index = 0
            pos = last?.let { container.library.progress(it.mediaId)?.positionMs } ?: 0
        }
        val currentId = ids.getOrNull(index)
        index = tracks.indexOfFirst { it.mediaId == currentId }.takeIf { it >= 0 } ?: 0
        MediaSession.MediaItemsWithStartPosition(resolve(tracks.map { it.toMediaItem() }), index, pos)
    }

    private fun saveQueue(p: Player) {
        if (p.mediaItemCount == 0) return
        val ids = (0 until minOf(p.mediaItemCount, 300)).map { p.getMediaItemAt(it).mediaId }
        getSharedPreferences(QUEUE_PREFS, Context.MODE_PRIVATE).edit()
            .putString("ids", ids.joinToString("\n"))
            .putInt("index", p.currentMediaItemIndex)
            .putLong("pos", p.currentPosition)
            .apply()
    }

    private fun currentTrack(p: Player): Track? = p.currentMediaItem?.toTrack()

    private fun saveProgress(p: Player, force: Boolean = false) {
        val t = currentTrack(p) ?: return
        val pos = p.currentPosition
        val dur = p.duration.takeIf { it != C.TIME_UNSET } ?: t.durationMs
        scope.launch(Dispatchers.IO) { container.library.saveProgress(t, pos, dur, force) }
    }

    private fun updateWidget(p: Player) {
        val t = currentTrack(p)
        val playing = p.isPlaying || (p.playWhenReady && p.playbackState == Player.STATE_BUFFERING)
        scope.launch { NowPlayingWidget.update(applicationContext, t, playing) }
    }

    private inner class PlayerEvents(private val player: Player) : Player.Listener {
        private var errorsInARow = 0

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            updateWidget(player)
            val t = mediaItem?.toTrack() ?: return
            errorsInARow = 0
            saveQueue(player)
            scope.launch {
                container.library.markPlayed(t)
                // Resume podcasts (and long tracks) where you stopped.
                if (t.isPodcast || t.durationMs > 20 * 60_000) {
                    val p = container.library.progress(t.mediaId)
                    if (p != null && !p.finished && p.positionMs > 5_000 && player.currentMediaItem?.mediaId == t.mediaId &&
                        player.currentPosition < 3_000) player.seekTo(p.positionMs)
                }
            }
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) saveQueue(player)
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            scope.launch { AudioFx.attach(audioSessionId, container.settings.current()) }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // "End of this song" sleep timer: Media3 paused at the end of the item.
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                SleepTimer.state.value is SleepTimer.State.EndOfTrack) SleepTimer.cancel()
            updateWidget(player)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updateWidget(player)
            progressJob?.cancel()
            if (isPlaying) {
                progressJob = scope.launch {
                    while (isActive) { delay(10_000); saveProgress(player); saveQueue(player) }
                }
            } else { saveProgress(player, force = true); saveQueue(player) }
        }

        override fun onPlayerError(error: PlaybackException) {
            // A broken stream shouldn't stop the whole queue: skip to the next item (a few times at most).
            errorsInARow++
            if (errorsInARow <= 3 && player.hasNextMediaItem()) {
                player.seekToNextMediaItem(); player.prepare(); player.play()
            }
        }
    }

    companion object {
        private const val ROOT = "root"
        private const val RECENT = "recent"
        private const val LIKED = "liked"
        private const val PLAYLISTS = "playlists"
        private const val DOWNLOADS = "downloads"
        private const val PODCASTS = "podcasts"
        private const val FOR_YOU = "foryou"
        private const val PLAYLIST_PREFIX = "pl:"
        private const val FEED_PREFIX = "feed:"
        private const val COLLECTION_PREFIX = "col:"
        private const val QUEUE_PREFS = "last_queue"

        @Volatile private var simpleCache: SimpleCache? = null

        @Synchronized
        fun cache(service: Context): SimpleCache = simpleCache ?: SimpleCache(
            File(service.cacheDir, "media"),
            LeastRecentlyUsedCacheEvictor(512L * 1024 * 1024),
            StandaloneDatabaseProvider(service),
        ).also { simpleCache = it }
    }
}
