package com.freemusicplayer.app.download

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.freemusicplayer.app.FmpApp
import com.freemusicplayer.app.R
import com.freemusicplayer.app.data.SettingsStore
import com.freemusicplayer.app.data.local.DownloadEntity
import com.freemusicplayer.app.data.local.DownloadStatus
import com.freemusicplayer.app.data.local.LibraryDao
import com.freemusicplayer.app.data.local.toEntity
import com.freemusicplayer.app.data.model.Source
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.data.remote.Http
import com.freemusicplayer.app.data.remote.sha1
import com.freemusicplayer.app.notify.Notifications
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException

class DownloadRepository(private val context: Context, private val dao: LibraryDao, private val settings: SettingsStore) {
    val downloads = dao.downloads()
    val doneIds = dao.doneDownloadIds()
    fun status(id: String) = dao.downloadFlow(id)

    /** Queue downloads for every track the source allows to be downloaded. Returns how many were queued. */
    suspend fun download(tracks: List<Track>): Int {
        val ok = tracks.filter { it.downloadable && it.source.canDownload && (it.downloadUrl ?: it.streamUrl).isNotBlank() }
        ok.forEach { enqueue(it) }
        return ok.size
    }

    private suspend fun enqueue(t: Track) {
        val existing = dao.download(t.mediaId)
        if (existing?.status == DownloadStatus.DONE && existing.filePath?.let { File(it).exists() } == true) return
        dao.upsertTrack(t.toEntity())
        dao.upsertDownload(DownloadEntity(t.mediaId, DownloadStatus.QUEUED, 0, null, 0, null, System.currentTimeMillis()))
        val wifi = settings.current().wifiOnlyDownloads
        val req = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_ID to t.mediaId))
            .setConstraints(Constraints.Builder()
                .setRequiredNetworkType(if (wifi) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(t.mediaId), ExistingWorkPolicy.REPLACE, req)
    }

    suspend fun delete(mediaId: String) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(mediaId))
        dao.download(mediaId)?.filePath?.let { File(it).delete() }
        dao.deleteDownload(mediaId)
    }

    suspend fun retry(mediaId: String) { dao.track(mediaId)?.toTrack()?.let { enqueue(it) } }

    /** Local file for a finished download, or null. Used by the player to play offline. */
    suspend fun localFile(mediaId: String): File? =
        dao.download(mediaId)?.takeIf { it.status == DownloadStatus.DONE }?.filePath?.let(::File)?.takeIf { it.exists() }

    /**
     * "Download from link": only DIRECT audio file URLs (served as audio/STAR) are accepted.
     * Streaming sites and converters are refused on purpose.
     */
    suspend fun downloadFromLink(rawUrl: String, title: String?): Result<Unit> = withContext(Dispatchers.IO) {
        val url = rawUrl.trim()
        val uri = Uri.parse(url)
        if (uri.scheme !in setOf("http", "https") || uri.host.isNullOrBlank())
            return@withContext Result.failure(IOException("Please paste a full http(s) link to an audio file."))
        val host = uri.host!!.lowercase()
        if (BLOCKED_HOSTS.any { host == it || host.endsWith(".$it") })
            return@withContext Result.failure(IOException("Links to streaming sites aren't supported. Only direct audio files (like …/song.mp3) can be downloaded."))
        // Pre-check the content type so the user gets immediate feedback.
        try {
            Http.client.newCall(Request.Builder().url(url).head().build()).execute().use { r ->
                val type = r.header("Content-Type").orEmpty().lowercase()
                if (r.isSuccessful && type.isNotEmpty() && !isAudio(type))
                    return@withContext Result.failure(IOException("That link isn't an audio file (it's \"$type\")."))
            }
        } catch (_: Exception) { /* HEAD not supported – the download worker checks again */ }

        val name = title?.takeIf { it.isNotBlank() }
            ?: Uri.decode(uri.lastPathSegment ?: "Audio").substringBeforeLast(".").ifBlank { "Audio" }
        val t = Track(
            mediaId = "link:" + sha1(url).take(24), source = Source.LINK, title = name, artist = host,
            album = "Downloaded from link", streamUrl = url, downloadUrl = url, downloadable = true,
        )
        enqueue(t)
        Result.success(Unit)
    }

    companion object {
        const val TAG = "downloads"
        fun workName(id: String) = "dl:$id"
        fun isAudio(type: String) = type.startsWith("audio/")
        val BLOCKED_HOSTS = listOf(
            "youtube.com", "youtu.be", "youtube-nocookie.com", "spotify.com", "soundcloud.com", "music.apple.com",
            "deezer.com", "tidal.com", "music.amazon.com", "bandcamp.com", "vimeo.com", "tiktok.com",
            "facebook.com", "instagram.com", "twitter.com", "x.com",
        )
    }
}

class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val app get() = applicationContext as FmpApp
    private val dao: LibraryDao get() = app.container.db.dao()

    override suspend fun getForegroundInfo(): ForegroundInfo = foreground("Downloading…", 0)

    private fun foreground(title: String, progress: Int): ForegroundInfo {
        val n = NotificationCompat.Builder(applicationContext, Notifications.CH_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setProgress(100, progress, progress == 0)
            .setOngoing(true)
            .setSilent(true)
            .build()
        val nid = (inputData.getString(KEY_ID) ?: "").hashCode()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(nid, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(nid, n)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getString(KEY_ID) ?: return@withContext Result.failure()
        val track = dao.track(id)?.toTrack() ?: return@withContext Result.failure()
        val url = track.downloadUrl ?: track.streamUrl
        runCatching { setForeground(foreground(track.title, 0)) }

        val dir = File(applicationContext.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: applicationContext.filesDir, "downloads")
            .apply { mkdirs() }
        try {
            dao.setProgress(id, 0)
            Http.client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Server returned HTTP ${resp.code}")
                val type = resp.header("Content-Type").orEmpty().lowercase()
                if (track.source == Source.LINK && !DownloadRepository.isAudio(type))
                    throw NotAudio("Not a direct audio file (content type: ${type.ifBlank { "unknown" }})")
                val ext = extensionFor(type, url)
                val safe = (track.artist.takeIf { it.isNotBlank() }?.let { "$it - " }.orEmpty() + track.title)
                    .replace(Regex("[^\\p{L}\\p{N} ._()-]"), "_").take(80)
                val file = File(dir, "${safe}_${id.hashCode().toUInt()}.$ext")
                val tmp = File(file.path + ".part")
                val body = resp.body
                val total = body.contentLength()
                var done = 0L
                var lastPct = -1
                body.byteStream().use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            if (isStopped) throw IOException("cancelled")
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0) {
                                val pct = (done * 100 / total).toInt()
                                if (pct != lastPct) {
                                    lastPct = pct
                                    dao.setProgress(id, pct)
                                    if (pct % 5 == 0) runCatching { setForeground(foreground(track.title, pct)) }
                                }
                            }
                        }
                    }
                }
                if (!tmp.renameTo(file)) throw IOException("Couldn't save file")
                dao.upsertDownload(DownloadEntity(id, DownloadStatus.DONE, 100, file.absolutePath, done, null,
                    dao.download(id)?.createdAt ?: System.currentTimeMillis()))
            }
            if (app.container.settings.current().notifyDownloads)
                Notifications.post(applicationContext, Notifications.CH_DOWNLOADS, id.hashCode() + 1,
                    "Download finished", "${track.title} is ready to play offline.", "downloads")
            Result.success()
        } catch (e: Exception) {
            if (isStopped) return@withContext Result.failure()
            val retryable = e is IOException && e !is NotAudio && runAttemptCount < 2
            if (retryable) {
                dao.upsertDownload(DownloadEntity(id, DownloadStatus.QUEUED, 0, null, 0, "Retrying: ${e.message}", System.currentTimeMillis()))
                Result.retry()
            } else {
                dao.upsertDownload(DownloadEntity(id, DownloadStatus.FAILED, 0, null, 0, e.message ?: "Download failed", System.currentTimeMillis()))
                if (app.container.settings.current().notifyDownloads)
                    Notifications.post(applicationContext, Notifications.CH_DOWNLOADS, id.hashCode() + 1,
                        "Download failed", "${track.title}: ${e.message}", "downloads")
                Result.failure()
            }
        }
    }

    private class NotAudio(msg: String) : IOException(msg)

    private fun extensionFor(type: String, url: String): String = when {
        "mpeg" in type || "mp3" in type -> "mp3"
        "ogg" in type || "vorbis" in type -> "ogg"
        "opus" in type -> "opus"
        "flac" in type -> "flac"
        "wav" in type -> "wav"
        "mp4" in type || "aac" in type || "m4a" in type -> "m4a"
        else -> url.substringBefore("?").substringAfterLast(".", "mp3").lowercase().takeIf { it.length in 2..4 } ?: "mp3"
    }

    companion object { const val KEY_ID = "mediaId" }
}
