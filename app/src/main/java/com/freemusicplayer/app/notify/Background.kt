package com.freemusicplayer.app.notify

import android.content.Context
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.freemusicplayer.app.FmpApp
import com.freemusicplayer.app.data.local.toEntity
import com.freemusicplayer.app.data.remote.RssParser
import com.freemusicplayer.app.update.Updater
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.TimeUnit

/**
 * Periodic job (no server): checks for a new app version and new episodes of subscribed podcasts.
 */
class PeriodicCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as FmpApp
        val s = app.container.settings.current()
        checkEpisodes(app, notify = s.notifyEpisodes, autoDownload = s.autoDownloadEpisodes)
        checkArtists(app, notify = s.notifyReleases)
        checkUpdate(app)
        return Result.success()
    }

    companion object {
        private const val NAME = "periodic-checks"

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<PeriodicCheckWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        /** Refreshes every subscribed feed; returns the number of new episodes found. */
        suspend fun checkEpisodes(app: FmpApp, notify: Boolean, autoDownload: Boolean = false): Int = coroutineScope {
            val dao = app.container.db.dao()
            val limit = Semaphore(4)
            val results = dao.allSubscriptions().map { sub ->
                async {
                    limit.withPermit {
                        try {
                            val feed = RssParser.fetch(sub.feedUrl)
                            dao.upsertTracks(feed.episodes.map { it.toEntity() })
                            val fresh = feed.episodes.filter { it.publishedAt > sub.lastEpisodeAt }
                            val newest = feed.episodes.maxOfOrNull { it.publishedAt } ?: sub.lastEpisodeAt
                            dao.upsertSubscription(sub.copy(
                                lastEpisodeAt = maxOf(newest, sub.lastEpisodeAt),
                                newCount = sub.newCount + fresh.size,
                                artworkUrl = sub.artworkUrl ?: feed.podcast.artworkUrl))
                            sub to fresh
                        } catch (e: Exception) {
                            Log.w("Periodic", "feed ${sub.feedUrl} failed", e); sub to emptyList()
                        }
                    }
                }
            }.awaitAll().filter { it.second.isNotEmpty() }
            if (autoDownload) {
                // Newest 3 per show, so a feed that suddenly lists 200 "new" episodes doesn't fill the phone.
                val eps = results.flatMap { (_, fresh) -> fresh.sortedByDescending { it.publishedAt }.take(3) }
                runCatching { app.container.downloads.download(eps) }
            }
            if (notify && results.isNotEmpty()) {
                val total = results.sumOf { it.second.size }
                val text = results.take(5).joinToString("\n") { (s, eps) -> "${s.title}: ${eps.maxBy { it.publishedAt }.title}" }
                Notifications.post(app, Notifications.CH_EPISODES, 2001,
                    if (total == 1) "New episode" else "$total new episodes", text, "podcasts")
            }
            results.sumOf { it.second.size }
        }

        /** New songs from followed artists: saved for "New from artists you follow" and notified. */
        suspend fun checkArtists(app: FmpApp, notify: Boolean): Int = coroutineScope {
            val dao = app.container.db.dao()
            val limit = Semaphore(3)
            val found = dao.allFollows().map { f ->
                async {
                    limit.withPermit {
                        try {
                            val tracks = app.container.catalog.artistTracks(f.artistKey)
                            dao.upsertTracks(tracks.map { it.toEntity() })
                            val fresh = tracks.filter { it.publishedAt > f.lastReleaseAt }
                            val newest = tracks.maxOfOrNull { it.publishedAt } ?: 0
                            if (newest > f.lastReleaseAt) dao.upsertFollow(f.copy(lastReleaseAt = newest))
                            // A first check after following only sets the baseline.
                            if (f.lastReleaseAt == 0L) f to emptyList() else f to fresh
                        } catch (e: Exception) {
                            Log.w("Periodic", "artist ${f.artistKey} failed", e); f to emptyList()
                        }
                    }
                }
            }.awaitAll().filter { it.second.isNotEmpty() }
            if (notify && found.isNotEmpty()) {
                val total = found.sumOf { it.second.size }
                val text = found.take(5).joinToString("\n") { (f, t) -> "${f.name}: ${t.maxBy { it.publishedAt }.title}" }
                Notifications.post(app, Notifications.CH_RELEASES, 2003,
                    if (total == 1) "New release" else "$total new releases", text, "home")
            }
            found.sumOf { it.second.size }
        }

        suspend fun checkUpdate(app: FmpApp) {
            val s = app.container.settings.current()
            if (!s.notifyUpdates || !Updater.configured) return
            val info = runCatching { Updater.check() }.getOrNull() ?: return
            if (info.versionCode > s.lastNotifiedVersion) {
                app.container.settings.setLastNotifiedVersion(info.versionCode)
                Notifications.post(app, Notifications.CH_UPDATES, 2002,
                    "Update available: ${info.versionName}", "Tap to see what's new and install.", "update")
            }
        }
    }
}

/** Firebase Cloud Messaging: announcements sent from the Firebase Console to topic "announcements". */
class FcmService : FirebaseMessagingService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onMessageReceived(message: RemoteMessage) {
        // When the app is in the background Android shows "notification" messages by itself.
        // In the foreground we post it ourselves (respecting the setting).
        scope.launch {
            val app = applicationContext as FmpApp
            if (!app.container.settings.current().notifyAnnouncements) return@launch
            val foreground = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            val title = message.notification?.title ?: message.data["title"] ?: return@launch
            val body = message.notification?.body ?: message.data["body"].orEmpty()
            if (foreground || message.notification == null)
                Notifications.post(app, Notifications.CH_ANNOUNCEMENTS, message.messageId.hashCode(), title, body)
        }
    }

    override fun onNewToken(token: String) { /* Topic messaging only: nothing to upload. */ }
}
