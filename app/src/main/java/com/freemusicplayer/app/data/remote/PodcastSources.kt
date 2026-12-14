package com.freemusicplayer.app.data.remote

import android.net.Uri
import com.freemusicplayer.app.BuildConfig
import com.freemusicplayer.app.data.model.Podcast
import com.freemusicplayer.app.data.model.Source
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.data.model.TrackKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.IOException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale

fun sha1(s: String): String =
    MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

interface PodcastDirectory {
    val name: String
    val configured: Boolean get() = true
    suspend fun search(query: String, limit: Int = 25): List<Podcast>
    suspend fun top(limit: Int = 25): List<Podcast>
}

// ------------------------------------------------------------------------------------------
// Podcast Index — 4M+ podcasts. https://podcastindex-org.github.io/docs-api/
// Auth: X-Auth-Key, X-Auth-Date (unix secs) and Authorization = sha1(key + secret + date).
// ------------------------------------------------------------------------------------------
class PodcastIndexDirectory : PodcastDirectory {
    override val name = "Podcast Index"
    private val key = BuildConfig.PODCASTINDEX_KEY
    private val secret = BuildConfig.PODCASTINDEX_SECRET
    override val configured get() = key.isNotBlank() && secret.isNotBlank()

    private suspend fun call(path: String): kotlinx.serialization.json.JsonElement {
        if (!configured) throw IOException("Podcast Index key missing")
        val date = (System.currentTimeMillis() / 1000).toString()
        return Http.getJson(
            "https://api.podcastindex.org/api/1.0/$path",
            mapOf("X-Auth-Key" to key, "X-Auth-Date" to date, "Authorization" to sha1(key + secret + date))
        )
    }

    private fun parse(f: kotlinx.serialization.json.JsonElement): Podcast? {
        val url = f["url"].str() ?: return null
        return Podcast(url, f["title"].str() ?: "Podcast", f["author"].str().orEmpty(),
            f["artwork"].str() ?: f["image"].str(), f["description"].str().orEmpty(), name)
    }

    override suspend fun search(query: String, limit: Int) =
        call("search/byterm?q=${Uri.encode(query)}&max=$limit")["feeds"].list().mapNotNull(::parse)

    override suspend fun top(limit: Int) =
        call("podcasts/trending?max=$limit")["feeds"].list().mapNotNull(::parse)
}

// ------------------------------------------------------------------------------------------
// Apple iTunes Search API — no key. Used only to find public RSS feed URLs.
// ------------------------------------------------------------------------------------------
class ItunesDirectory(private val country: suspend () -> String) : PodcastDirectory {
    override val name = "Apple Podcasts"

    private fun parse(r: kotlinx.serialization.json.JsonElement): Podcast? {
        val feed = r["feedUrl"].str() ?: return null
        return Podcast(feed, r["collectionName"].str() ?: "Podcast", r["artistName"].str().orEmpty(),
            r["artworkUrl600"].str() ?: r["artworkUrl100"].str(), "", name)
    }

    override suspend fun search(query: String, limit: Int) =
        Http.getJson(searchUrl(query, limit), APPLE)["results"]
            .list().mapNotNull(::parse)

    /**
     * Apple's top-podcast chart. Apple sometimes refuses (HTTP 403 when busy, or no chart for a
     * country), so this falls back to the US chart and then to popular-topic searches.
     */
    override suspend fun top(limit: Int): List<Podcast> {
        var last: Exception? = null
        for (cc in listOf(country(), "us").distinct()) {
            try {
                val ids = Http.getJson("https://rss.marketingtools.apple.com/api/v2/$cc/podcasts/top/$limit/podcasts.json", APPLE)["feed"]["results"]
                    .list().mapNotNull { it["id"].str() }
                if (ids.isEmpty()) continue
                val found = Http.getJson("https://itunes.apple.com/lookup?id=${ids.joinToString(",")}&entity=podcast", APPLE)["results"]
                    .list().mapNotNull(::parse)
                if (found.isNotEmpty()) return found
            } catch (e: Exception) { last = e }
        }
        throw last ?: java.io.IOException("No chart available")
    }

    private fun searchUrl(q: String, limit: Int) = "https://itunes.apple.com/search?media=podcast&entity=podcast&limit=$limit&term=${Uri.encode(q)}"

    companion object {
        /** Apple's servers sometimes reject unknown app user agents. */
        private val APPLE = mapOf("User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36",
            "Accept" to "application/json")
    }
}

// ------------------------------------------------------------------------------------------
// fyyd.de — free open podcast directory, no key. Used when Apple is slow or unreachable.
// ------------------------------------------------------------------------------------------
class FyydDirectory : PodcastDirectory {
    override val name = "fyyd"

    private fun parse(r: kotlinx.serialization.json.JsonElement): Podcast? {
        val feed = (r["xmlURL"] ?: r["xmlurl"]).str()?.takeIf { it.startsWith("http") } ?: return null
        return Podcast(feed, r["title"].str() ?: "Podcast", r["author"].str().orEmpty(),
            (r["imgURL"] ?: r["layoutImageURL"] ?: r["thumbImageURL"]).str(), r["description"].str().orEmpty(), name)
    }

    override suspend fun search(query: String, limit: Int) =
        Http.getJson("https://api.fyyd.de/0.2/search/podcast?title=${Uri.encode(query)}&count=$limit")["data"].list().mapNotNull(::parse)

    override suspend fun top(limit: Int) =
        Http.getJson("https://api.fyyd.de/0.2/feature/podcast/hot?count=$limit")["data"].list().mapNotNull(::parse)
}

// ------------------------------------------------------------------------------------------
// gpodder.net — free open podcast directory, no key.
// ------------------------------------------------------------------------------------------
class GpodderDirectory : PodcastDirectory {
    override val name = "gpodder.net"

    private fun parse(r: kotlinx.serialization.json.JsonElement): Podcast? {
        val feed = r["url"].str()?.takeIf { it.startsWith("http") } ?: return null
        return Podcast(feed, r["title"].str() ?: "Podcast", r["author"].str().orEmpty(),
            (r["scaled_logo_url"] ?: r["logo_url"]).str(), r["description"].str().orEmpty(), name)
    }

    override suspend fun search(query: String, limit: Int) =
        Http.getJson("https://gpodder.net/search.json?q=${Uri.encode(query)}").list().mapNotNull(::parse).take(limit)

    override suspend fun top(limit: Int) =
        Http.getJson("https://gpodder.net/toplist/$limit.json").list().mapNotNull(::parse)
}

// ------------------------------------------------------------------------------------------
// RSS — the podcasts' own public feeds. Episodes are played/downloaded from the enclosure URL.
// ------------------------------------------------------------------------------------------
data class Feed(val podcast: Podcast, val episodes: List<Track>)

object RssParser {
    private val dateFormats = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm:ss zzz", "EEE, d MMM yyyy HH:mm:ss Z",
        "dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm Z", "yyyy-MM-dd'T'HH:mm:ssXXX",
    )

    private fun parseDate(s: String?): Long {
        if (s.isNullOrBlank()) return 0
        for (f in dateFormats) {
            try { return SimpleDateFormat(f, Locale.US).parse(s.trim())?.time ?: continue } catch (_: Exception) {}
        }
        return 0
    }

    fun episodeId(feedUrl: String, guid: String) = "pod:" + sha1("$feedUrl|$guid").take(24)

    suspend fun fetch(feedUrl: String): Feed = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(feedUrl).build()
        Http.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Feed HTTP ${resp.code}")
            parse(feedUrl, resp.body.byteStream())
        }
    }

    fun parse(feedUrl: String, input: java.io.InputStream): Feed {
        val p = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }.newPullParser()
        p.setInput(input, null)
        var title = ""; var author = ""; var image: String? = null; var desc = ""
        val episodes = mutableListOf<Track>()
        var sawRss = false

        // current item fields
        var inItem = false
        var iTitle = ""; var iGuid = ""; var iUrl: String? = null; var iType = ""; var iDate = ""
        var iDur = ""; var iImage: String? = null; var iDesc = ""; var iLink = ""
        var inImageTag = false

        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val n = p.name
                    if (n == "rss" || n == "channel" || n == "feed") sawRss = true
                    when {
                        n == "item" || n == "entry" -> {
                            inItem = true
                            iTitle = ""; iGuid = ""; iUrl = null; iType = ""; iDate = ""; iDur = ""; iImage = null; iDesc = ""; iLink = ""
                        }
                        n == "image" && !inItem -> inImageTag = true
                        n == "itunes:image" -> {
                            val href = p.getAttributeValue(null, "href")
                            if (inItem) iImage = href ?: iImage else if (href != null) image = href
                        }
                        n == "enclosure" && inItem -> {
                            iUrl = p.getAttributeValue(null, "url"); iType = p.getAttributeValue(null, "type").orEmpty()
                        }
                        n == "link" && inItem && p.getAttributeValue(null, "rel") == "enclosure" -> {
                            iUrl = p.getAttributeValue(null, "href"); iType = p.getAttributeValue(null, "type").orEmpty()
                        }
                        n == "url" && inImageTag && image == null -> image = p.safeText()
                        n == "title" -> if (inItem) iTitle = p.safeText() else if (title.isEmpty() && !inImageTag) title = p.safeText()
                        n == "itunes:author" && !inItem -> author = p.safeText()
                        (n == "description" || n == "itunes:summary") && !inItem && desc.isEmpty() -> desc = p.safeText()
                        (n == "description" || n == "content:encoded" || n == "itunes:summary") && inItem && iDesc.isEmpty() -> iDesc = p.safeText()
                        n == "guid" && inItem -> iGuid = p.safeText()
                        n == "link" && inItem -> iLink = p.safeText()
                        (n == "pubDate" || n == "published") && inItem -> iDate = p.safeText()
                        n == "itunes:duration" && inItem -> iDur = p.safeText()
                    }
                }
                XmlPullParser.END_TAG -> when (p.name) {
                    "image" -> inImageTag = false
                    "item", "entry" -> {
                        inItem = false
                        val url = iUrl
                        if (url != null && (iType.isEmpty() || iType.startsWith("audio") || iType.startsWith("video") ||
                                iType.contains("mpeg") || iType.contains("octet"))) {
                            val guid = iGuid.ifBlank { url }
                            episodes += Track(
                                mediaId = episodeId(feedUrl, guid),
                                source = Source.PODCAST,
                                title = iTitle.ifBlank { "Episode" },
                                artist = author.ifBlank { title },
                                album = title,
                                albumId = feedUrl,
                                artworkUrl = iImage ?: image,
                                streamUrl = url,
                                downloadUrl = url,
                                durationMs = parseDurationMs(iDur),
                                downloadable = true,
                                kind = TrackKind.EPISODE,
                                feedUrl = feedUrl,
                                publishedAt = parseDate(iDate),
                                description = stripHtml(iDesc).take(4000),
                            )
                        }
                    }
                }
            }
            event = p.next()
        }
        if (!sawRss) throw IOException("Not a podcast RSS feed")
        // Fill in channel info for items that appeared before it was known (rare).
        val fixed = episodes.map { if (it.album.isBlank()) it.copy(album = title, artist = author.ifBlank { title }) else it }
        return Feed(Podcast(feedUrl, title.ifBlank { feedUrl }, author, image, stripHtml(desc), "RSS"), fixed)
    }

    private fun XmlPullParser.safeText(): String = try { nextText().trim() } catch (_: Exception) { "" }

    private val entities = mapOf("&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&#39;" to "'",
        "&apos;" to "'", "&nbsp;" to " ", "&#8217;" to "’", "&#8216;" to "‘", "&#8220;" to "“", "&#8221;" to "”", "&amp;" to "&")

    /** Turns episode show-notes HTML into readable plain text. */
    fun stripHtml(s: String): String {
        var t = s.replace(Regex("(?i)<br\\s*/?>|</p>|</li>|</h[1-6]>"), "\n")
            .replace(Regex("<[^>]+>"), "")
        entities.forEach { (k, v) -> t = t.replace(k, v) }
        t = t.replace(Regex("&#(\\d+);")) { m -> m.groupValues[1].toIntOrNull()?.let { runCatching { String(Character.toChars(it)) }.getOrNull() } ?: m.value }
        return t.replace(Regex("[ \\t]+"), " ").replace(Regex("\\n\\s*\\n+"), "\n\n").trim()
    }
}
