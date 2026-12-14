package com.freemusicplayer.app.data.remote

import android.net.Uri
import com.freemusicplayer.app.BuildConfig
import com.freemusicplayer.app.data.model.Collection
import com.freemusicplayer.app.data.model.Source
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.data.model.TrackKind
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.io.IOException

private fun enc(s: String) = Uri.encode(s)

/** Parses "3:45", "1:02:03" or "225.4" (seconds) into milliseconds. */
fun parseDurationMs(raw: String?): Long {
    if (raw.isNullOrBlank()) return 0
    val parts = raw.trim().split(":")
    return try {
        if (parts.size == 1) (parts[0].toDouble() * 1000).toLong()
        else parts.fold(0.0) { acc, p -> acc * 60 + p.toDouble() }.times(1000).toLong()
    } catch (_: NumberFormatException) { 0 }
}

/** Parses "2024-05-01" or an ISO timestamp's date part into epoch millis (0 if unknown). */
fun parseDay(raw: String?): Long {
    val d = raw?.take(10) ?: return 0
    return try { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(d)?.time ?: 0 } catch (_: Exception) { 0 }
}

/** A music catalog. Every method may throw; the repository isolates failures per source. */
interface MusicCatalog {
    val name: String
    val configured: Boolean get() = true
    suspend fun searchTracks(query: String, limit: Int = 25): List<Track>
    suspend fun searchCollections(query: String, limit: Int = 12): List<Collection> = emptyList()
    suspend fun featured(limit: Int = 20): List<Track> = emptyList()
    suspend fun featuredCollections(limit: Int = 12): List<Collection> = emptyList()
    suspend fun collectionTracks(collectionId: String): List<Track> = emptyList()
}

// ------------------------------------------------------------------------------------------
// Jamendo — ~600k Creative-Commons tracks. https://developer.jamendo.com/v3.0
// ------------------------------------------------------------------------------------------
class JamendoCatalog : MusicCatalog {
    override val name = "Jamendo"
    private val clientId = BuildConfig.JAMENDO_CLIENT_ID
    override val configured get() = clientId.isNotBlank()
    private val base = "https://api.jamendo.com/v3.0"

    private suspend fun call(path: String, params: String): List<kotlinx.serialization.json.JsonElement> {
        if (!configured) throw IOException("Jamendo client_id missing")
        val root = Http.getJson("$base/$path/?client_id=$clientId&format=json&$params")
        val status = root["headers"]["status"].str()
        if (status == "failed") throw IOException(root["headers"]["error_message"].str() ?: "Jamendo error")
        return root["results"].list()
    }

    private fun parseTrack(t: kotlinx.serialization.json.JsonElement, albumName: String? = null,
                           albumArt: String? = null, artist: String? = null, albumId: String? = null): Track? {
        val id = t["id"].str() ?: return null
        val audio = t["audio"].str() ?: return null
        val allowed = t["audiodownload_allowed"].let { if (it == null) true else it.bool() }
        return Track(
            mediaId = "jamendo:$id",
            source = Source.JAMENDO,
            title = t["name"].str() ?: "Untitled",
            artist = t["artist_name"].str() ?: artist.orEmpty(),
            album = t["album_name"].str() ?: albumName.orEmpty(),
            albumId = (t["album_id"].str() ?: albumId)?.let { "jamendo:album:$it" },
            artworkUrl = t["album_image"].str() ?: t["image"].str() ?: albumArt,
            streamUrl = audio,
            downloadUrl = t["audiodownload"].str()?.takeIf { allowed },
            durationMs = (t["duration"].long() ?: 0) * 1000,
            downloadable = allowed && t["audiodownload"].str() != null,
            license = t["license_ccurl"].str(),
            artistId = t["artist_id"].str()?.let { "jamendo:$it" },
            genre = t["musicinfo"]["tags"]["genres"].list().firstOrNull().str().orEmpty(),
            publishedAt = parseDay(t["releasedate"].str()),
        )
    }

    private val trackParams = "audioformat=mp32&imagesize=300&include=musicinfo"

    /** Tracks with a genre / mood tag (e.g. "rock", "chillout"). */
    suspend fun byTag(tag: String, limit: Int = 30, order: String = "popularity_month") =
        call("tracks", "limit=$limit&tags=${enc(tag)}&order=$order&$trackParams").mapNotNull { parseTrack(it) }

    suspend fun newReleases(limit: Int = 20) =
        call("tracks", "limit=$limit&order=releasedate_desc&$trackParams").mapNotNull { parseTrack(it) }

    /** Jamendo's own "similar tracks" (used for song radio). */
    suspend fun similar(trackId: String, limit: Int = 25) =
        call("tracks/similar", "id=$trackId&limit=$limit&$trackParams").mapNotNull { parseTrack(it) }

    suspend fun artistTracks(artistId: String, limit: Int = 50) =
        call("tracks", "artist_id=$artistId&limit=$limit&order=releasedate_desc&$trackParams").mapNotNull { parseTrack(it) }

    suspend fun artist(artistId: String): com.freemusicplayer.app.data.model.Artist? =
        call("artists", "id=$artistId&imagesize=300").firstOrNull()?.let {
            com.freemusicplayer.app.data.model.Artist("jamendo:$artistId", Source.JAMENDO, it["name"].str() ?: "Artist", it["image"].str())
        }

    /** Find tracks by artist name (used for mixes of artists from other sources). */
    suspend fun byArtistName(name: String, limit: Int = 20) =
        call("tracks", "artist_name=${enc(name)}&limit=$limit&order=popularity_total&$trackParams").mapNotNull { parseTrack(it) }

    override suspend fun searchTracks(query: String, limit: Int) =
        call("tracks", "limit=$limit&search=${enc(query)}&order=relevance&$trackParams")
            .mapNotNull { parseTrack(it) }

    override suspend fun featured(limit: Int) =
        call("tracks", "limit=$limit&order=popularity_week&$trackParams")
            .mapNotNull { parseTrack(it) }

    private fun parseAlbum(a: kotlinx.serialization.json.JsonElement) = a["id"].str()?.let { id ->
        Collection("jamendo:album:$id", Source.JAMENDO, a["name"].str() ?: "Album",
            a["artist_name"].str().orEmpty(), a["image"].str())
    }

    private fun parsePlaylist(p: kotlinx.serialization.json.JsonElement) = p["id"].str()?.let { id ->
        Collection("jamendo:playlist:$id", Source.JAMENDO, p["name"].str() ?: "Playlist",
            "Playlist · ${p["user_name"].str().orEmpty()}", null)
    }

    override suspend fun searchCollections(query: String, limit: Int): List<Collection> = coroutineScope {
        val albums = async { call("albums", "limit=$limit&namesearch=${enc(query)}&imagesize=300").mapNotNull(::parseAlbum) }
        val playlists = async {
            runCatching { call("playlists", "limit=${limit / 2}&namesearch=${enc(query)}").mapNotNull(::parsePlaylist) }
                .getOrDefault(emptyList())
        }
        albums.await() + playlists.await()
    }

    override suspend fun featuredCollections(limit: Int) =
        call("albums", "limit=$limit&order=popularity_week&imagesize=300").mapNotNull(::parseAlbum)

    override suspend fun collectionTracks(collectionId: String): List<Track> {
        val (_, type, id) = collectionId.split(":", limit = 3)
        return if (type == "album") {
            val album = call("albums/tracks", "id=$id&audioformat=mp32&imagesize=300").firstOrNull() ?: return emptyList()
            album["tracks"].list().mapNotNull {
                parseTrack(it, album["name"].str(), album["image"].str(), album["artist_name"].str(), id)
            }
        } else {
            val pl = call("playlists/tracks", "id=$id&audioformat=mp32&imagesize=300").firstOrNull() ?: return emptyList()
            pl["tracks"].list().mapNotNull { parseTrack(it) }
        }
    }
}

// ------------------------------------------------------------------------------------------
// Audius — millions of tracks uploaded by artists. https://api.audius.co (free plan:
// 10 req/s, 500k req/month). API key is optional but recommended.
// ------------------------------------------------------------------------------------------
class AudiusCatalog : MusicCatalog {
    override val name = "Audius"
    private val base = "https://api.audius.co/v1"
    private val auth = buildString {
        append("app_name=FreeMusicPlayer")
        if (BuildConfig.AUDIUS_API_KEY.isNotBlank()) append("&api_key=${BuildConfig.AUDIUS_API_KEY}")
    }

    private suspend fun data(path: String, params: String = "") =
        Http.getJson("$base/$path?$auth${if (params.isNotEmpty()) "&$params" else ""}")["data"]

    private fun art(a: kotlinx.serialization.json.JsonElement?) =
        a["480x480"].str() ?: a["1000x1000"].str() ?: a["150x150"].str()

    private fun parseTrack(t: kotlinx.serialization.json.JsonElement): Track? {
        val id = t["id"].str() ?: return null
        // Skip gated / premium tracks and anything the artist disabled for streaming.
        if (t["is_streamable"] != null && !t["is_streamable"].bool()) return null
        if (t["is_stream_gated"].bool() || t["stream_conditions"].obj() != null) return null
        if (t["access"]["stream"] != null && !t["access"]["stream"].bool()) return null
        val downloadAccess = t["access"]["download"].let { it == null || it.bool() }
        val downloadable = t["is_downloadable"].bool() && downloadAccess && t["download_conditions"].obj() == null
        return Track(
            mediaId = "audius:$id",
            source = Source.AUDIUS,
            title = t["title"].str() ?: "Untitled",
            artist = t["user"]["name"].str().orEmpty(),
            album = "Audius",
            artworkUrl = art(t["artwork"]),
            streamUrl = "$base/tracks/$id/stream?$auth",
            downloadUrl = if (downloadable) "$base/tracks/$id/download?$auth" else null,
            durationMs = (t["duration"].long() ?: 0) * 1000,
            downloadable = downloadable,
            artistId = t["user"]["id"].str()?.let { "audius:$it" },
            genre = t["genre"].str().orEmpty(),
            publishedAt = parseDay(t["release_date"].str() ?: t["created_at"].str()),
        )
    }

    suspend fun byGenre(genre: String, limit: Int = 30) =
        data("tracks/trending", "genre=${enc(genre)}&time=month&limit=$limit").list().mapNotNull(::parseTrack).take(limit)

    suspend fun artistTracks(userId: String, limit: Int = 50) =
        data("users/$userId/tracks", "sort=date&limit=$limit").list().mapNotNull(::parseTrack)

    suspend fun artist(userId: String): com.freemusicplayer.app.data.model.Artist? =
        data("users/$userId").obj()?.let {
            com.freemusicplayer.app.data.model.Artist("audius:$userId", Source.AUDIUS, it["name"].str() ?: it["handle"].str() ?: "Artist",
                art(it["profile_picture"]), it["bio"].str().orEmpty())
        }

    override suspend fun searchTracks(query: String, limit: Int) =
        data("tracks/search", "query=${enc(query)}&limit=$limit").list().mapNotNull(::parseTrack).take(limit)

    override suspend fun featured(limit: Int) =
        data("tracks/trending", "time=week&limit=$limit").list().mapNotNull(::parseTrack).take(limit)

    private fun parsePlaylist(p: kotlinx.serialization.json.JsonElement) = p["id"].str()?.let { id ->
        Collection("audius:playlist:$id", Source.AUDIUS, p["playlist_name"].str() ?: "Playlist",
            p["user"]["name"].str().orEmpty(), art(p["artwork"]), p["track_count"].long()?.toInt() ?: 0)
    }

    override suspend fun searchCollections(query: String, limit: Int) =
        data("playlists/search", "query=${enc(query)}&limit=$limit").list().mapNotNull(::parsePlaylist).take(limit)

    override suspend fun featuredCollections(limit: Int) =
        data("playlists/trending", "time=week&limit=$limit").list().mapNotNull(::parsePlaylist).take(limit)

    override suspend fun collectionTracks(collectionId: String): List<Track> {
        val id = collectionId.substringAfterLast(":")
        return data("playlists/$id/tracks").list().mapNotNull(::parseTrack)
    }
}

// ------------------------------------------------------------------------------------------
// Internet Archive — public-domain / Creative-Commons audio, netlabels and the Live Music
// Archive (etree: concerts by bands that allow taping & sharing). Results are "items"
// (albums/concerts); their files are the tracks.
// ------------------------------------------------------------------------------------------
class ArchiveCatalog : MusicCatalog {
    override val name = "Archive.org"

    /** Only collections / licences that clearly allow free distribution. */
    private val legalFilter =
        "mediatype:(audio) AND (collection:(etree) OR collection:(netlabels) OR " +
            "licenseurl:*creativecommons.org* OR licenseurl:*publicdomain*)"

    private suspend fun advancedSearch(q: String, rows: Int, sort: String = "downloads desc"): List<Collection> {
        val url = "https://archive.org/advancedsearch.php?q=${enc(q)}" +
            "&fl[]=identifier&fl[]=title&fl[]=creator&fl[]=date&rows=$rows&page=1&output=json&sort[]=${enc(sort)}"
        return Http.getJson(url)["response"]["docs"].list().mapNotNull { d ->
            val id = d["identifier"].str() ?: return@mapNotNull null
            val creator = d["creator"].let { it.str() ?: it.list().firstOrNull().str() }.orEmpty()
            Collection("archive:item:$id", Source.ARCHIVE, d["title"].str() ?: id,
                listOfNotNull(creator.ifBlank { null }, d["date"].str()?.take(4)).joinToString(" · "),
                "https://archive.org/services/img/$id")
        }
    }

    override suspend fun searchCollections(query: String, limit: Int): List<Collection> {
        // Strip Lucene syntax characters so user input can't break the query.
        val clean = query.replace(Regex("[:\"()\\[\\]{}^~*?\\\\/!+-]"), " ").trim()
        if (clean.isBlank()) return emptyList()
        return advancedSearch("($clean) AND $legalFilter", limit)
    }

    override suspend fun featuredCollections(limit: Int) =
        advancedSearch("collection:(etree) AND mediatype:(audio)", limit, "week desc")

    /** Public-domain / Creative-Commons classical recordings (incl. Musopen). */
    suspend fun classical(limit: Int = 12) = advancedSearch(
        "mediatype:(audio) AND (collection:(musopen) OR (subject:(classical) AND " +
            "(licenseurl:*publicdomain* OR licenseurl:*creativecommons.org*)))", limit)

    /** Search returns items, so as "tracks" we expand the top few items. */
    override suspend fun searchTracks(query: String, limit: Int): List<Track> = coroutineScope {
        searchCollections(query, 3).map { c -> async { runCatching { collectionTracks(c.id).take(6) }.getOrDefault(emptyList()) } }
            .awaitAll().flatten().take(limit)
    }

    override suspend fun collectionTracks(collectionId: String): List<Track> {
        val id = collectionId.substringAfterLast(":")
        val root = Http.getJson("https://archive.org/metadata/${enc(id)}")
        val meta = root["metadata"]
        val itemTitle = meta["title"].let { it.str() ?: it.list().firstOrNull().str() } ?: id
        val itemCreator = meta["creator"].let { it.str() ?: it.list().firstOrNull().str() }.orEmpty()
        val license = meta["licenseurl"].str()
        val files = root["files"].list()
        // Prefer a single playable rendition per track.
        val preference = listOf("VBR MP3", "128Kbps MP3", "64Kbps MP3", "MP3", "Ogg Vorbis", "Flac")
        val format = preference.firstOrNull { f -> files.any { it["format"].str() == f } } ?: return emptyList()
        return files.filter { it["format"].str() == format }
            .sortedWith(compareBy({ it["track"].str()?.substringBefore("/")?.toIntOrNull() ?: Int.MAX_VALUE }, { it["name"].str() }))
            .mapNotNull { f ->
                val name = f["name"].str() ?: return@mapNotNull null
                val url = "https://archive.org/download/${enc(id)}/${name.split("/").joinToString("/") { enc(it) }}"
                Track(
                    mediaId = "archive:$id/$name",
                    source = Source.ARCHIVE,
                    title = f["title"].str() ?: name.substringAfterLast("/").substringBeforeLast("."),
                    artist = f["creator"].str() ?: f["artist"].str() ?: itemCreator,
                    album = itemTitle,
                    albumId = "archive:item:$id",
                    artworkUrl = "https://archive.org/services/img/$id",
                    streamUrl = url,
                    downloadUrl = url,
                    durationMs = parseDurationMs(f["length"].str()),
                    downloadable = true,
                    license = license,
                )
            }
    }
}

// ------------------------------------------------------------------------------------------
// ccMixter — Creative-Commons remixes, a cappellas and instrumentals. No key.
// ------------------------------------------------------------------------------------------
class CcMixterCatalog : MusicCatalog {
    override val name = "ccMixter"

    private suspend fun query(params: String): List<Track> =
        Http.getJson("https://ccmixter.org/api/query?f=json&$params").list().mapNotNull { u ->
            val id = u["upload_id"].str() ?: return@mapNotNull null
            val file = u["files"].list().firstOrNull {
                (it["file_format_info"]["mime_type"].str() ?: "").startsWith("audio/") ||
                    (it["file_name"].str() ?: "").endsWith(".mp3", true)
            } ?: return@mapNotNull null
            val url = file["download_url"].str()?.replace("http://", "https://") ?: return@mapNotNull null
            Track(
                mediaId = "ccmixter:$id",
                source = Source.CCMIXTER,
                title = u["upload_name"].str() ?: "Untitled",
                artist = u["user_real_name"].str() ?: u["user_name"].str().orEmpty(),
                album = "ccMixter",
                artworkUrl = u["user_avatar_url"].str()?.takeIf { "default" !in it }?.replace("http://", "https://"),
                streamUrl = url,
                downloadUrl = url,
                durationMs = parseDurationMs(file["file_format_info"]["ps"].str()),
                downloadable = true,
                license = u["license_url"].str(),
            )
        }

    override suspend fun searchTracks(query: String, limit: Int) =
        query("search=${enc(query)}&search_type=all&limit=$limit&sort=rank")

    override suspend fun featured(limit: Int) = query("sort=rank&limit=$limit&sinced=60+days+ago")

    suspend fun newest(limit: Int) = query("sort=date&limit=$limit")
}

// ------------------------------------------------------------------------------------------
// Radio Browser — ~50k public internet radio stations (live streams, play only).
// ------------------------------------------------------------------------------------------
class RadioCatalog : MusicCatalog {
    override val name = "Radio Browser"
    private val servers = listOf(
        "https://de1.api.radio-browser.info", "https://nl1.api.radio-browser.info",
        "https://at1.api.radio-browser.info", "https://de2.api.radio-browser.info",
    )

    private suspend fun stations(path: String): List<Track> {
        var last: Exception? = null
        for (s in servers.shuffled()) {
            try {
                return Http.getJson("$s/json/$path").list().mapNotNull { st ->
                    val id = st["stationuuid"].str() ?: return@mapNotNull null
                    val url = st["url_resolved"].str() ?: st["url"].str() ?: return@mapNotNull null
                    Track(
                        mediaId = "radio:$id",
                        source = Source.RADIO,
                        title = st["name"].str()?.trim() ?: "Radio",
                        artist = listOfNotNull(st["country"].str(), st["tags"].str()?.split(",")?.take(2)?.joinToString(", "))
                            .joinToString(" · "),
                        album = "Live radio",
                        artworkUrl = st["favicon"].str(),
                        streamUrl = url,
                        kind = TrackKind.RADIO,
                    )
                }
            } catch (e: Exception) { last = e }
        }
        throw last ?: IOException("Radio Browser unavailable")
    }

    override suspend fun searchTracks(query: String, limit: Int) =
        stations("stations/search?name=${enc(query)}&limit=$limit&hidebroken=true&order=clickcount&reverse=true")

    override suspend fun featured(limit: Int) = stations("stations/topclick/$limit?hidebroken=true")
}
