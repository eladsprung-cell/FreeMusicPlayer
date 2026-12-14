package com.freemusicplayer.app

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.freemusicplayer.app.data.CatalogRepository
import com.freemusicplayer.app.data.LibraryRepository
import com.freemusicplayer.app.data.SettingsStore
import com.freemusicplayer.app.data.local.AppDatabase
import com.freemusicplayer.app.data.remote.Http
import com.freemusicplayer.app.download.DownloadRepository
import com.freemusicplayer.app.notify.Notifications
import com.freemusicplayer.app.notify.PeriodicCheckWorker
import com.freemusicplayer.app.playback.PlayerConnection
import com.freemusicplayer.app.sync.AccountManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Simple manual dependency container (no DI framework needed for an app this size). */
class AppContainer(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = AppDatabase.create(app)
    val settings = SettingsStore(app)
    val account = AccountManager(app, db.dao(), scope)
    val catalog = CatalogRepository(db.dao(), settings)
    val library = LibraryRepository(db.dao(), account)
    val downloads = DownloadRepository(app, db.dao(), settings)
    val player = PlayerConnection(app)
    val ai = com.freemusicplayer.app.data.AiPlaylistMaker(settings, catalog)
    val chat = com.freemusicplayer.app.data.MusicChat(settings, ai)
}

class FmpApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Http.init(this)
        container = AppContainer(this)
        Notifications.createChannels(this)
        PeriodicCheckWorker.schedule(this)
        // Keep the FCM "announcements" topic subscription in step with the setting.
        container.scope.launch {
            container.settings.flow.map { it.notifyAnnouncements }.distinctUntilChanged()
                .collect { container.account.setAnnouncementsEnabled(it) }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { Http.client })) }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("images")).maxSizeBytes(100L * 1024 * 1024).build() }
            .crossfade(true)
            .build()
}
