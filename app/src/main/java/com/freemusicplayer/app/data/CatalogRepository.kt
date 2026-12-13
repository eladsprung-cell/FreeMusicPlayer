package com.freemusicplayer.app.data

import android.util.Log
import com.freemusicplayer.app.data.local.LibraryDao
import com.freemusicplayer.app.data.local.toEntity
import com.freemusicplayer.app.data.model.Collection
import com.freemusicplayer.app.data.model.Podcast
import com.freemusicplayer.app.data.model.SearchResults
import com.freemusicplayer.app.data.model.SourceResult
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.data.remote.ArchiveCatalog
import com.freemusicplayer.app.data.remote.AudiusCatalog
import com.freemusicplayer.app.data.remote.CcMixterCatalog
import com.freemusicplayer.app.data.remote.Feed
import com.freemusicplayer.app.data.remote.ItunesDirectory
import com.freemusicplayer.app.data.remote.JamendoCatalog
import com.freemusicplayer.app.data.remote.MusicCatalog
import com.freemusicplayer.app.data.remote.PodcastIndexDirectory
import com.freemusicplayer.app.data.remote.RadioCatalog
import com.freemusicplayer.app.data.remote.RssParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeout
import java.net.UnknownHostException

/** Combines every free & legal source into one search / browse experience. */
class CatalogRepository(private val dao: LibraryDao, private val settings: SettingsStore) {
    val jamendo = JamendoCatalog()
    val audius = AudiusCatalog()
    val archive = ArchiveCatalog()
    val ccmixter = CcMixterCatalog()
    val radio = RadioCatalog()
    private val musicCatalogs: List<MusicCatalog> = listOf(jamendo, audius, archive, ccmixter)

    val podcastIndex = PodcastIndexDirectory()
    val itunes = ItunesDirectory { settings.current().podcastCountry.ifBlank { "us" } }

    /** Runs [block] with a timeout; a failure becomes an error entry instead of an exception. */
    private suspend fun <T> safe(source: String, block: suspend () -> List<T>): SourceResult<T> = try {
        SourceResult(source, withTimeout(20_000) { block() })
    } catch (e: CancellationException) {
        if (e is kotlinx.coroutines.TimeoutCancellationException) SourceResult(source, emptyList(), "timed out") else throw e
    } catch (e: Exception) {
        Log.w("Catalog", "$source failed", e)
        SourceResult(source, emptyList(), friendly(e))
    }

    private fun friendly(e: Exception) = when (e) {
        is UnknownHostException -> "no internet"
        else -> e.message ?: e.javaClass.simpleName
    }

    /** Round-robin merge so every source gets visible slots at the top. */
    private fun <T> interleave(lists: List<List<T>>): List<T> {
        val out = ArrayList<T>()
        val max = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until max) for (l in lists) if (i < l.size) out += l[i]
        return out
    }

    suspend fun search(query: String): SearchResults = supervisorScope {
        val q = query.trim()
        if (q.isEmpty()) return@supervisorScope SearchResults()
        val active = musicCatalogs.filter { it.configured }
        val trackJobs = active.map { c -> async { safe(c.name) { c.searchTracks(q) } } }
        val collJobs = active.map { c -> async { safe(c.name) { c.searchCollections(q) } } }
        val radioJob = async { safe(radio.name) { radio.searchTracks(q, 15) } }
        val podJobs = listOf(podcastIndex, itunes).filter { it.configured }
            .map { d -> async { safe(d.name) { d.search(q) } } }

        val tracks = trackJobs.awaitAll()
        val colls = collJobs.awaitAll()
        val radioRes = radioJob.await()
        val pods = podJobs.awaitAll()
        val failed = (tracks + colls + listOf(radioRes) + pods)
            .filter { it.error != null }.map { "${it.source} (${it.error})" }.distinct()

        SearchResults(
            tracks = interleave(tracks.map { it.items }),
            collections = interleave(colls.map { it.items }),
            podcasts = interleave(pods.map { it.items }).distinctBy { it.feedUrl.trimEnd('/').lowercase() },
            radio = radioRes.items,
            failedSources = failed,
        )
    }

    // ---------- Home / browse sections (each loaded independently) ----------
    suspend fun trendingAudius() = safe(audius.name) { audius.featured(20) }
    suspend fun popularJamendo() = safe(jamendo.name) { if (jamendo.configured) jamendo.featured(20) else emptyList() }
    suspend fun jamendoAlbums() = safe(jamendo.name) { if (jamendo.configured) jamendo.featuredCollections(12) else emptyList() }
    suspend fun audiusPlaylists() = safe(audius.name) { audius.featuredCollections(12) }
    suspend fun liveConcerts() = safe(archive.name) { archive.featuredCollections(12) }
    suspend fun ccmixterPicks() = safe(ccmixter.name) { ccmixter.featured(20) }
    suspend fun topRadio() = safe(radio.name) { radio.featured(20) }
    suspend fun topPodcasts(): SourceResult<Podcast> =
        if (podcastIndex.configured) safe(podcastIndex.name) { podcastIndex.top(20) }.let {
            if (it.items.isEmpty()) safe(itunes.name) { itunes.top(20) } else it
        } else safe(itunes.name) { itunes.top(20) }

    suspend fun collectionTracks(id: String): List<Track> = when {
        id.startsWith("jamendo:") -> jamendo.collectionTracks(id)
        id.startsWith("audius:") -> audius.collectionTracks(id)
        id.startsWith("archive:") -> archive.collectionTracks(id)
        else -> emptyList()
    }

    /** Loads a podcast feed and caches its episodes so they can be queued, liked, resumed. */
    suspend fun feed(feedUrl: String): Feed {
        val f = RssParser.fetch(feedUrl)
        dao.upsertTracks(f.episodes.map { it.toEntity() })
        return f
    }

    /** Which sources are usable right now (shown in Settings → Sources). */
    fun sourceStatus(): List<Pair<String, Boolean>> = listOf(
        "Jamendo" to jamendo.configured, "Audius" to true, "Internet Archive" to true, "ccMixter" to true,
        "Radio Browser" to true, "Podcast Index" to podcastIndex.configured, "Apple Podcasts directory" to true,
    )
}
