package com.freemusicplayer.app.data

import android.util.Log
import com.freemusicplayer.app.data.local.LibraryDao
import com.freemusicplayer.app.data.local.toEntity
import com.freemusicplayer.app.data.model.Collection
import com.freemusicplayer.app.data.model.GENRES
import com.freemusicplayer.app.data.model.Genre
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
import com.freemusicplayer.app.data.remote.FyydDirectory
import com.freemusicplayer.app.data.remote.GpodderDirectory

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
    val fyyd = FyydDirectory()
    val gpodder = GpodderDirectory()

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
        val podJobs = listOf(podcastIndex, itunes, fyyd).filter { it.configured }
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
    /**
     * Top podcasts: asks every directory at once and shows the best one that answers in time
     * (Podcast Index, then Apple, then fyyd / gpodder.net), so one slow directory can't block it.
     */
    suspend fun topPodcasts(): SourceResult<Podcast> = supervisorScope {
        val dirs = listOf(podcastIndex, itunes, fyyd, gpodder).filter { it.configured }
        val jobs = dirs.map { d -> d to async { try { withTimeout(12_000) { d.top(20) } } catch (e: Exception) {
            if (e is CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            Log.w("Catalog", "${d.name} charts failed", e); emptyList() } } }
        // Wait for the preferred ones briefly; then take whatever answered first.
        for ((d, job) in jobs) {
            val r = if (d === itunes || d === podcastIndex) job.await() else continue
            if (r.isNotEmpty()) { jobs.forEach { it.second.cancel() }; return@supervisorScope SourceResult(d.name, r) }
        }
        for ((d, job) in jobs) {
            val r = job.await()
            if (r.isNotEmpty()) { jobs.forEach { it.second.cancel() }; return@supervisorScope SourceResult(d.name, r) }
        }
        SourceResult("Podcasts", emptyList(), "no podcast directory answered; check your internet or VPN")
    }

    suspend fun collectionTracks(id: String): List<Track> = when {
        id.startsWith("genre:") -> genreTracks(GENRES[id.removePrefix("genre:").toInt()])
        id.startsWith("mix:genre:") -> genreTracks(genreFor(id.removePrefix("mix:genre:")), shuffled = true)
        id.startsWith("mix:artist:") -> artistMix(id.removePrefix("mix:artist:"))
        id.startsWith("mix:radio:") -> dao.track(id.removePrefix("mix:radio:"))?.toTrack()?.let { radio(it) }.orEmpty()
        id == "new:all" -> newReleases().items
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

    // ---------------------------------- Discovery ----------------------------------
    suspend fun newReleases(): SourceResult<Track> = supervisorScope {
        val j = async { safe(jamendo.name) { if (jamendo.configured) jamendo.newReleases(25) else emptyList() } }
        val c = async { safe(ccmixter.name) { ccmixter.newest(15) } }
        val a = j.await(); val b = c.await()
        SourceResult("New releases", interleave(listOf(a.items, b.items)), if (a.items.isEmpty() && b.items.isEmpty()) a.error ?: b.error else null)
    }

    suspend fun classical() = safe(archive.name) { archive.classical(12) }

    fun genreFor(name: String): Genre = GENRES.firstOrNull {
        it.jamendoTag.equals(name, true) || it.audiusGenre.equals(name, true) || it.title.equals(name, true)
    } ?: Genre(name.replaceFirstChar { it.uppercase() }, name.lowercase().replace(" ", ""), name, 0xFF8B3DFF)

    private val genreCovers = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** A real cover picture for a genre tile: a song you played in it, else a popular song in it. */
    suspend fun genreCover(g: Genre): String? {
        genreCovers[g.title]?.let { return it }
        val url = dao.anyTrackByGenre(g.audiusGenre ?: g.title)?.artworkUrl
            ?: dao.anyTrackByGenre(g.jamendoTag)?.artworkUrl
            ?: runCatching { g.audiusGenre?.let { audius.byGenre(it, 10) }?.firstNotNullOfOrNull { it.artworkUrl } }.getOrNull()
            ?: runCatching { if (jamendo.configured) jamendo.byTag(g.jamendoTag, 5).firstNotNullOfOrNull { it.artworkUrl } else null }.getOrNull()
        if (url != null) genreCovers[g.title] = url
        return url
    }

    /** Jamendo tag + Audius genre, merged. */
    suspend fun genreTracks(g: Genre, shuffled: Boolean = false): List<Track> = supervisorScope {
        val j = async { safe(jamendo.name) { if (jamendo.configured) jamendo.byTag(g.jamendoTag, 40) else emptyList() } }
        val a = async { safe(audius.name) { g.audiusGenre?.let { audius.byGenre(it, 40) }.orEmpty() } }
        val l = listOf(j.await().items, a.await().items).map { if (shuffled) it.shuffled() else it }
        val merged = interleave(l).distinctBy { it.mediaId }
        if (merged.isEmpty()) throw java.io.IOException("No tracks found for ${g.title} right now")
        merged
    }

    /** "Radio" from any song: similar tracks, same artist, same genre — no AI service needed. */
    suspend fun radio(seed: Track): List<Track> = supervisorScope {
        val jobs = mutableListOf<kotlinx.coroutines.Deferred<List<Track>>>()
        val id = seed.mediaId.substringAfter(":")
        if (seed.source == com.freemusicplayer.app.data.model.Source.JAMENDO && jamendo.configured)
            jobs += async { safe(jamendo.name) { jamendo.similar(id, 30) }.items }
        seed.artistId?.let { key -> jobs += async { safe("artist") { artistTracks(key) }.items.shuffled().take(10) } }
        if (seed.genre.isNotBlank()) jobs += async { runCatching { genreTracks(genreFor(seed.genre), shuffled = true) }.getOrDefault(emptyList()) }
        if (jobs.isEmpty() || (seed.genre.isBlank() && seed.artist.isNotBlank())) {
            jobs += async { safe(audius.name) { audius.searchTracks(seed.artist.ifBlank { seed.title }, 20) }.items }
            if (jamendo.configured) jobs += async { safe(jamendo.name) { jamendo.searchTracks(seed.artist.ifBlank { seed.title }, 20) }.items }
        }
        interleave(jobs.awaitAll()).distinctBy { it.mediaId }.filter { it.mediaId != seed.mediaId && !it.isLive }.take(60)
    }

    suspend fun artistTracks(key: String): List<Track> {
        val (src, id) = key.split(":", limit = 2)
        return when (src) { "jamendo" -> jamendo.artistTracks(id); "audius" -> audius.artistTracks(id); else -> emptyList() }
    }

    suspend fun artist(key: String): Pair<com.freemusicplayer.app.data.model.Artist?, List<Track>> = supervisorScope {
        val (src, id) = key.split(":", limit = 2)
        val info = async { runCatching { if (src == "jamendo") jamendo.artist(id) else audius.artist(id) }.getOrNull() }
        val tracks = async { artistTracks(key) }
        info.await() to tracks.await()
    }

    /** Daily mix around one artist: their tracks plus songs in the same style. */
    private suspend fun artistMix(key: String): List<Track> {
        val own = artistTracks(key)
        val genre = own.groupingBy { it.genre }.eachCount().filterKeys { it.isNotBlank() }.maxByOrNull { it.value }?.key
        val more = genre?.let { runCatching { genreTracks(genreFor(it), shuffled = true) }.getOrDefault(emptyList()) }.orEmpty()
        return interleave(listOf(own.shuffled().take(15), more.filter { it.artistId != key }.take(30))).distinctBy { it.mediaId }
    }

    /** "Made for you": mixes from what you like and play most. Falls back to popular moods. */
    suspend fun madeForYou(): List<Collection> {
        val out = mutableListOf<Collection>()
        dao.topArtists(3).forEach { a ->
            val t = dao.anyTrackByArtist(a.name) ?: return@forEach
            out += Collection("mix:artist:${a.name}", t.source, "${t.artist} Mix", "${t.artist} and similar artists", t.artworkUrl)
        }
        dao.topGenres(4).forEach { g ->
            val genre = genreFor(g.name)
            val art = dao.anyTrackByGenre(g.name)?.artworkUrl
            out += Collection("mix:genre:${g.name}", com.freemusicplayer.app.data.model.Source.JAMENDO, "Your ${genre.title} Mix", "Based on what you play", art)
        }
        if (out.size < 3) listOf("chillout", "instrumental", "energetic", "pop").forEach { tag ->
            val g = genreFor(tag)
            if (out.none { it.id == "mix:genre:$tag" }) out += Collection("mix:genre:$tag", com.freemusicplayer.app.data.model.Source.JAMENDO, "${g.title} Mix", "A fresh mix every time", null)
        }
        return out.take(7)
    }

    /** Which sources are usable right now (shown in Settings → Sources). */
    fun sourceStatus(): List<Pair<String, Boolean>> = listOf(
        "Jamendo" to jamendo.configured, "Audius" to true, "Internet Archive" to true, "ccMixter" to true,
        "Radio Browser" to true, "Podcast Index" to podcastIndex.configured, "Apple Podcasts directory" to true,
    )
}
