package com.freemusicplayer.app.data

import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.data.remote.MusicCatalog
import com.freemusicplayer.app.data.remote.arr
import com.freemusicplayer.app.data.remote.get
import com.freemusicplayer.app.data.remote.list
import com.freemusicplayer.app.data.remote.obj
import com.freemusicplayer.app.data.remote.str
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/** A song name + artist read from the user's own Spotify data (no Spotify API involved). */
data class ImportItem(val title: String, val artist: String)
data class ImportPlaylist(val name: String, val items: List<ImportItem>, val note: String? = null)

/**
 * Reads playlists from:
 *  - Spotify's "Download your data" export (the .zip, or Playlist1.json / YourLibrary.json /
 *    StreamingHistory*.json inside it)
 *  - a CSV with "Track Name" and "Artist Name(s)" columns (e.g. from playlist-export websites)
 *  - plain text, one "Artist - Song" per line
 */
object SpotifyImportParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(bytes: ByteArray, fileName: String = ""): List<ImportPlaylist> {
        if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) return parseZip(bytes)
        val text = bytes.toString(Charsets.UTF_8).removePrefix("﻿")
        val trimmed = text.trimStart()
        return when {
            trimmed.startsWith("{") || trimmed.startsWith("[") -> parseJson(text, fileName)
            fileName.endsWith(".csv", true) || text.lineSequence().firstOrNull()?.contains("Track Name", true) == true -> parseCsv(text, fileName)
            else -> listOfNotNull(parseText(text, fileName.substringBeforeLast(".").ifBlank { "Imported playlist" }))
        }
    }

    private fun parseZip(bytes: ByteArray): List<ImportPlaylist> {
        val out = mutableListOf<ImportPlaylist>()
        val history = mutableListOf<ImportItem>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val name = e.name.substringAfterLast("/")
                if (!e.isDirectory && name.endsWith(".json", true)) {
                    val content = zip.readBytes().toString(Charsets.UTF_8)
                    when {
                        name.contains("StreamingHistory", true) || name.contains("Streaming_History", true) ->
                            history += historyItems(runCatching { json.parseToJsonElement(content) }.getOrNull())
                        name.contains("Playlist", true) || name.contains("YourLibrary", true) ->
                            out += parseJson(content, name)
                    }
                }
            }
        }
        topPlayed(history)?.let { out += it }
        return out
    }

    fun parseJson(text: String, fileName: String = ""): List<ImportPlaylist> {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<ImportPlaylist>()
        // Playlist1.json: {"playlists":[{"name":..,"items":[{"track":{"trackName":..,"artistName":..}}]}]}
        root["playlists"].list().forEach { p ->
            val items = p["items"].list().mapNotNull { it["track"].obj()?.let(::item) ?: item(it) }
            if (items.isNotEmpty()) out += ImportPlaylist(p["name"].str() ?: "Spotify playlist", items)
        }
        // YourLibrary.json: {"tracks":[{"artist":..,"album":..,"track":..}]}
        root["tracks"].list().mapNotNull(::item).takeIf { it.isNotEmpty() }?.let { out += ImportPlaylist("Liked Songs (from Spotify)", it) }
        // Streaming history: [ {...}, {...} ]
        if (root.arr() != null) topPlayed(historyItems(root))?.let { out += it }
        return out
    }

    private fun historyItems(root: JsonElement?): List<ImportItem> = root.list().mapNotNull(::item)

    private fun topPlayed(history: List<ImportItem>): ImportPlaylist? {
        if (history.isEmpty()) return null
        val top = history.groupingBy { it.title.lowercase() to it.artist.lowercase() }.eachCount()
            .entries.sortedByDescending { it.value }.take(100)
            .map { e -> history.first { (it.title.lowercase() to it.artist.lowercase()) == e.key } }
        return ImportPlaylist("Most played on Spotify", top)
    }

    /** Accepts every field naming Spotify has used. */
    private fun item(e: JsonElement): ImportItem? {
        val o = e.obj() ?: return null
        val title = (o["trackName"] ?: o["track"] ?: o["master_metadata_track_name"] ?: o["name"]).str() ?: return null
        val artist = (o["artistName"] ?: o["artist"] ?: o["master_metadata_album_artist_name"]).str().orEmpty()
        return ImportItem(title, artist)
    }

    fun parseCsv(text: String, fileName: String = ""): List<ImportPlaylist> {
        val rows = text.lineSequence().filter { it.isNotBlank() }.map(::csvRow).toList()
        if (rows.size < 2) return emptyList()
        val header = rows[0].map { it.lowercase() }
        val ti = header.indexOfFirst { it == "track name" || it == "title" || it == "name" || it == "song" }
        val ai = header.indexOfFirst { it.startsWith("artist") }
        if (ti < 0) return emptyList()
        val items = rows.drop(1).mapNotNull { r ->
            val t = r.getOrNull(ti)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ImportItem(t, r.getOrNull(ai)?.split(",", ";")?.first()?.trim().orEmpty())
        }
        return listOf(ImportPlaylist(fileName.substringBeforeLast(".").ifBlank { "Imported playlist" }, items))
    }

    private fun csvRow(line: String): List<String> {
        val out = mutableListOf<String>(); val sb = StringBuilder(); var q = false; var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && q && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                c == '"' -> q = !q
                c == ',' && !q -> { out += sb.toString(); sb.clear() }
                else -> sb.append(c)
            }
            i++
        }
        out += sb.toString()
        return out
    }

    /** One song per line: "Artist - Song" (also accepts "Song by Artist" or just "Song"). */
    fun parseText(text: String, name: String): ImportPlaylist? {
        val items = text.lines().map { it.trim().trimStart('-', '•', '*', ' ').replace(Regex("^\\d+[.)]\\s*"), "") }
            .filter { it.isNotBlank() && !it.startsWith("http") }
            .map { line ->
                val dash = Regex("\\s[-–—]\\s").find(line)
                when {
                    dash != null -> ImportItem(line.substring(dash.range.last + 1).trim(), line.substring(0, dash.range.first).trim())
                    " by " in line -> ImportItem(line.substringBeforeLast(" by ").trim(), line.substringAfterLast(" by ").trim())
                    else -> ImportItem(line, "")
                }
            }
        return if (items.isEmpty()) null else ImportPlaylist(name, items)
    }
}

/** Finds the closest free & legal version of each imported song. */
object SongMatcher {
    fun normalize(s: String): String = s.lowercase()
        .replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
        .replace(Regex("\\s[-–]\\s.*(remaster|version|edit|mix|live|mono|stereo).*"), " ")
        .replace(Regex("\\b(feat|ft|featuring)\\.?\\b.*"), " ")
        .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    /** Dice coefficient over word tokens: 1.0 = same words. */
    fun similarity(a: String, b: String): Double {
        val x = normalize(a).split(" ").filter { it.isNotBlank() }.toSet()
        val y = normalize(b).split(" ").filter { it.isNotBlank() }.toSet()
        if (x.isEmpty() || y.isEmpty()) return 0.0
        return 2.0 * x.intersect(y).size / (x.size + y.size)
    }

    fun score(item: ImportItem, t: Track): Double {
        val ts = similarity(item.title, t.title)
        if (ts < 0.8) return 0.0
        if (item.artist.isBlank()) return ts * 0.7
        val asim = similarity(item.artist, t.artist)
        if (asim < 0.5) return 0.0
        return 0.65 * ts + 0.35 * asim
    }

    /** Same song by a different artist (a cover / remix / tribute): the title must match closely. */
    fun versionScore(item: ImportItem, t: Track): Double {
        val ts = similarity(item.title, t.title)
        val contains = normalize(t.title).contains(normalize(item.title)) && normalize(item.title).length >= 4
        return if (ts >= 0.8 || contains) 0.5 * maxOf(ts, 0.8) else 0.0
    }

    data class Match(val track: Track?, val exact: Boolean, val failed: Boolean = false)

    private suspend fun search(c: MusicCatalog, q: String): List<Track>? {
        repeat(3) { attempt ->
            try { return c.searchTracks(q, 10) } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                kotlinx.coroutines.delay(600L * (attempt + 1))   // rate limits: wait and retry
            }
        }
        return null
    }

    suspend fun match(item: ImportItem, catalogs: List<MusicCatalog>): Match = coroutineScope {
        val queries = listOf(listOf(item.artist, item.title).filter { it.isNotBlank() }.joinToString(" "), item.title).distinct()
        val results = catalogs.flatMap { c -> queries.map { q -> async { search(c, q) } } }.awaitAll()
        if (results.all { it == null }) return@coroutineScope Match(null, false, failed = true)
        val all = results.filterNotNull().flatten().distinctBy { it.mediaId }.filter { !it.isLive }
        all.map { it to score(item, it) }.filter { it.second > 0 }.maxByOrNull { it.second }?.let { return@coroutineScope Match(it.first, true) }
        val v = all.map { it to versionScore(item, it) }.filter { it.second > 0 }.maxByOrNull { it.second }
        Match(v?.first, false)
    }

    suspend fun matchAll(items: List<ImportItem>, catalogs: List<MusicCatalog>, onProgress: (Int) -> Unit): List<Pair<ImportItem, Match>> =
        coroutineScope {
            val gate = Semaphore(2)
            var done = 0
            items.map { item ->
                async {
                    val r = gate.withPermit { item to match(item, catalogs) }
                    synchronized(this@SongMatcher) { done++; onProgress(done) }
                    r
                }
            }.awaitAll()
        }
}

/**
 * Reads a Spotify share link (playlist or album) from Spotify's public embed page: only song
 * names and artists, never audio. Note: Spotify's terms don't allow automated reading of their
 * pages; the user chose to enable this anyway. The embed page lists up to about 100 songs.
 */
object SpotifyLink {
    private val idRegex = Regex("""(?:open\.spotify\.com/(?:intl-[a-z]+/)?|spotify:)(playlist|album)[/:]([A-Za-z0-9]{10,40})""")

    fun isSpotifyLink(text: String) = "open.spotify.com" in text || "spotify.link" in text || "spotify:playlist:" in text || "spotify:album:" in text

    /** (type, id) from a link, or null. */
    fun parseId(text: String): Pair<String, String>? = idRegex.find(text)?.let { it.groupValues[1] to it.groupValues[2] }

    suspend fun fetch(text: String): ImportPlaylist {
        var target = parseId(text)
        if (target == null) {
            // Short "spotify.link/…" links redirect to open.spotify.com.
            val short = Regex("""https?://spotify\.link/\S+""").find(text)?.value
                ?: throw java.io.IOException("That doesn't look like a Spotify playlist or album link.")
            val finalUrl = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.freemusicplayer.app.data.remote.Http.client.newCall(okhttp3.Request.Builder().url(short).build()).execute()
                    .use { it.request.url.toString() + " " + it.body.string().take(20_000) }
            }
            target = parseId(finalUrl) ?: throw java.io.IOException("Couldn't open that Spotify link.")
        }
        val (type, id) = target
        lastTarget = target
        val html = com.freemusicplayer.app.data.remote.Http.getText(
            "https://open.spotify.com/embed/$type/$id", mapOf("User-Agent" to BROWSER_UA))
        val first = parseEmbed(html) ?: throw java.io.IOException("Couldn't read the songs from that link. Is the playlist public?")
        if (first.items.size < EMBED_LIMIT) return first
        // The embed page stops at 100 songs: load the rest page by page with the page's own anonymous token.
        val token = embedToken(html)
        val more = mutableListOf<ImportItem>()
        var ok = token != null
        if (token != null) {
            var offset = first.items.size
            while (offset < 10_000) {
                val page = runCatching {
                    com.freemusicplayer.app.data.remote.Http.getJson(
                        if (type == "album") "https://api.spotify.com/v1/albums/$id/tracks?offset=$offset&limit=50"
                        else "https://api.spotify.com/v1/playlists/$id/tracks?offset=$offset&limit=100&fields=items(track(name,artists(name))),next",
                        mapOf("Authorization" to "Bearer $token", "User-Agent" to BROWSER_UA))
                }.getOrElse { ok = false; null } ?: break
                val items = page["items"].list().mapNotNull { e ->
                    val t = e["track"].obj() ?: e.obj()
                    val title = t["name"].str()?.trim().orEmpty()
                    if (title.isBlank()) null else ImportItem(title, t["artists"].list().firstOrNull()["name"].str().orEmpty())
                }
                more += items
                if (items.isEmpty() || page["next"].str() == null) break
                offset += items.size
            }
        }
        val all = (first.items + more)
        val note = if (!ok && more.isEmpty()) "Spotify only shares the first ${first.items.size} songs of a playlist through a link. " +
            "To get every song, import your Spotify data file (option 1)." else null
        return first.copy(items = all, note = note)
    }

    private const val EMBED_LIMIT = 100

    /** (type, id) of the last link read, for the full-playlist web reader. */
    @Volatile var lastTarget: Pair<String, String>? = null
    private const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"

    /** The anonymous token Spotify's embed page uses for itself. */
    fun embedToken(html: String): String? =
        Regex(""""accessToken"\s*:\s*"([^"]{20,})"""").find(html)?.groupValues?.get(1)

    /** Parses the JSON Spotify puts in its embed page (__NEXT_DATA__). */
    fun parseEmbed(html: String): ImportPlaylist? {
        val m = Regex("""<script[^>]*id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(html) ?: return null
        val root = runCatching { Json.parseToJsonElement(m.groupValues[1]) }.getOrNull() ?: return null
        val entity = findEntity(root) ?: return null
        val name = (entity["name"].str() ?: entity["title"].str()).orEmpty().ifBlank { "Spotify playlist" }
        val items = entity["trackList"].list().mapNotNull { t ->
            val title = t["title"].str()?.trim().orEmpty()
            if (title.isBlank()) null else ImportItem(title, t["subtitle"].str().orEmpty().split(",").first().trim())
        }
        return if (items.isEmpty()) null else ImportPlaylist(name, items)
    }

    /** Finds the object that holds "trackList", wherever Spotify moves it. */
    private fun findEntity(e: JsonElement?, depth: Int = 0): JsonElement? {
        if (e == null || depth > 12) return null
        e.obj()?.let { o ->
            if (o["trackList"].arr() != null) return e
            o.values.forEach { v -> findEntity(v, depth + 1)?.let { return it } }
        }
        e.arr()?.forEach { v -> findEntity(v, depth + 1)?.let { return it } }
        return null
    }
}

/** Parses the song lists Spotify's web player downloads (used by the in-app reader). */
object SpotifyWebParser {
    data class Page(val name: String?, val items: List<ImportItem>, val total: Int)

    fun parsePage(json: String): Page {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return Page(null, emptyList(), 0)
        val items = mutableListOf<ImportItem>()
        var name: String? = null
        var total = 0
        fun walk(e: JsonElement?, key: String?, depth: Int) {
            if (e == null || depth > 25) return
            val o = e.obj()
            if (o != null) {
                val type = o["__typename"].str()
                if (type == "Playlist" && name == null) name = o["name"].str()
                if (total == 0 && key == "content") total = o["totalCount"].str()?.toIntOrNull() ?: 0
                if (type == "Track" && key != "albumOfTrack") {
                    val title = o["name"].str()
                    val artist = o["artists"]["items"].list().firstOrNull()["profile"]["name"].str().orEmpty()
                    if (!title.isNullOrBlank()) { items += ImportItem(title, artist); return }
                }
                o.forEach { (k, v) -> if (k != "albumOfTrack") walk(v, k, depth + 1) }
            } else e.arr()?.forEach { walk(it, key, depth + 1) }
        }
        walk(root, null, 0)
        return Page(name, items, total)
    }
}
