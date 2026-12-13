package com.freemusicplayer.app.playback

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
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
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.freemusicplayer.app.FmpApp
import com.freemusicplayer.app.MainActivity
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.data.remote.Http
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Background playback: Media3 ExoPlayer inside a MediaSessionService. Media3 provides the media
 * notification, lock-screen controls and Bluetooth / headset button handling.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var progressJob: Job? = null
    private val app get() = application as FmpApp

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

        val openApp = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).putExtra("open", "now_playing"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(SessionCallback())
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run {
            saveProgress(player, force = true)
            player.release(); release()
        }
        session = null
        scope.cancel()
        super.onDestroy()
    }

    /** Resolves each item's real URI: a finished download (offline) wins over the stream URL. */
    private inner class SessionCallback : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = scope.future(Dispatchers.IO) {
            mediaItems.map { item ->
                val local = app.container.downloads.localFile(item.mediaId)
                val uri: Uri? = when {
                    local != null -> Uri.fromFile(local)
                    item.requestMetadata.mediaUri != null -> item.requestMetadata.mediaUri
                    item.localConfiguration != null -> item.localConfiguration!!.uri
                    else -> app.container.library.track(item.mediaId)?.streamUrl?.let(Uri::parse)
                }
                item.buildUpon().setUri(uri).build()
            }.toMutableList()
        }
    }

    private fun currentTrack(p: Player): Track? = p.currentMediaItem?.toTrack()

    private fun saveProgress(p: Player, force: Boolean = false) {
        val t = currentTrack(p) ?: return
        val pos = p.currentPosition
        val dur = p.duration.takeIf { it != C.TIME_UNSET } ?: t.durationMs
        scope.launch(Dispatchers.IO) { app.container.library.saveProgress(t, pos, dur, force) }
    }

    private inner class PlayerEvents(private val player: Player) : Player.Listener {
        private var errorsInARow = 0

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val t = mediaItem?.toTrack() ?: return
            errorsInARow = 0
            scope.launch {
                app.container.library.markPlayed(t)
                // Resume podcasts (and long tracks) where you stopped.
                if (t.isPodcast || t.durationMs > 20 * 60_000) {
                    val p = app.container.library.progress(t.mediaId)
                    if (p != null && !p.finished && p.positionMs > 5_000 && player.currentMediaItem?.mediaId == t.mediaId &&
                        player.currentPosition < 3_000) player.seekTo(p.positionMs)
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            progressJob?.cancel()
            if (isPlaying) {
                progressJob = scope.launch {
                    while (isActive) { delay(10_000); saveProgress(player) }
                }
            } else saveProgress(player, force = true)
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
        @Volatile private var simpleCache: SimpleCache? = null

        @Synchronized
        fun cache(service: android.content.Context): SimpleCache = simpleCache ?: SimpleCache(
            File(service.cacheDir, "media"),
            LeastRecentlyUsedCacheEvictor(512L * 1024 * 1024),
            StandaloneDatabaseProvider(service),
        ).also { simpleCache = it }
    }
}
