package com.freemusicplayer.app.data.model

import kotlinx.serialization.Serializable

/** Every place content can come from. [label] is the small badge shown on each item. */
enum class Source(val label: String, val canDownload: Boolean) {
    JAMENDO("Jamendo", true),
    AUDIUS("Audius", true),          // per-track: only when the artist marked it downloadable
    ARCHIVE("Archive.org", true),
    CCMIXTER("ccMixter", true),
    RADIO("Radio", false),           // live streams can't be downloaded
    PODCAST("Podcast", true),        // episodes from public RSS enclosures
    LOCAL("On device", false),       // already on the phone
    LINK("My downloads", false);     // downloaded via "Download from link"
}

enum class TrackKind { MUSIC, EPISODE, RADIO }

/**
 * One playable item from any source. [mediaId] is globally unique: "<source>:<id>".
 */
@Serializable
data class Track(
    val mediaId: String,
    val source: Source,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val albumId: String? = null,
    val artworkUrl: String? = null,
    val streamUrl: String,
    val downloadUrl: String? = null,
    val durationMs: Long = 0,
    val downloadable: Boolean = false,
    val kind: TrackKind = TrackKind.MUSIC,
    val feedUrl: String? = null,
    val publishedAt: Long = 0,
    val description: String = "",
    val license: String? = null,
    /** "<source>:<artist id>" when the source has artist pages (Jamendo, Audius). */
    val artistId: String? = null,
    val genre: String = "",
) {
    val isPodcast get() = kind == TrackKind.EPISODE
    val isLive get() = kind == TrackKind.RADIO
}

/** An album / remote playlist / Archive.org item: a list of tracks that's loaded on demand. */
@Serializable
data class Collection(
    val id: String,              // "<source>:<type>:<id>"
    val source: Source,
    val title: String,
    val subtitle: String = "",
    val artworkUrl: String? = null,
    val trackCount: Int = 0,
)

@Serializable
data class Podcast(
    val feedUrl: String,
    val title: String,
    val author: String = "",
    val artworkUrl: String? = null,
    val description: String = "",
    val via: String = "",        // "Podcast Index" / "Apple Podcasts" / "RSS"
)

/** Result of asking one source for something. Failure of one source never hides the others. */
data class SourceResult<T>(val source: String, val items: List<T>, val error: String? = null)

data class SearchResults(
    val tracks: List<Track> = emptyList(),
    val collections: List<Collection> = emptyList(),
    val podcasts: List<Podcast> = emptyList(),
    val radio: List<Track> = emptyList(),
    val failedSources: List<String> = emptyList(),
) {
    val isEmpty get() = tracks.isEmpty() && collections.isEmpty() && podcasts.isEmpty() && radio.isEmpty()
}

/** An artist page (Jamendo / Audius): followable, with their tracks newest first. */
@Serializable
data class Artist(
    val key: String,             // "jamendo:123" or "audius:abc"
    val source: Source,
    val name: String,
    val imageUrl: String? = null,
    val bio: String = "",
)

/** Genre / mood tiles: one Jamendo tag + one Audius genre per tile. */
data class Genre(val title: String, val jamendoTag: String, val audiusGenre: String?, val color: Long)

val GENRES = listOf(
    Genre("Pop", "pop", "Pop", 0xFFE8467C), Genre("Rock", "rock", "Rock", 0xFFC0392B),
    Genre("Hip-Hop", "hiphop", "Hip-Hop/Rap", 0xFF8E44AD), Genre("Electronic", "electronic", "Electronic", 0xFF2E86DE),
    Genre("Chill", "chillout", "Lo-Fi", 0xFF16A085), Genre("Lo-fi", "lofi", "Lo-Fi", 0xFF6C5CE7),
    Genre("Ambient", "ambient", "Ambient", 0xFF0984E3), Genre("Jazz", "jazz", "Jazz", 0xFFD35400),
    Genre("Classical", "classical", "Classical", 0xFF7F8C8D), Genre("Piano", "piano", null, 0xFF34495E),
    Genre("Acoustic", "acoustic", "Acoustic", 0xFFB7950B), Genre("Folk", "folk", "Folk", 0xFF27AE60),
    Genre("Metal", "metal", "Metal", 0xFF2D3436), Genre("Reggae", "reggae", "Reggae", 0xFF00A86B),
    Genre("World", "world", "World", 0xFFE17055), Genre("Soundtrack", "soundtrack", "Soundtrack", 0xFF5F27CD),
    Genre("House", "house", "House", 0xFFFF6B4A), Genre("Techno", "techno", "Techno", 0xFF341F97),
    Genre("Funk & Soul", "funk", "Funk", 0xFFE67E22), Genre("Blues", "blues", "Blues", 0xFF1E3799),
    Genre("Latin", "latin", "Latin", 0xFFFF9F43), Genre("Focus", "instrumental", "Instrumental", 0xFF10AC84),
    Genre("Workout", "energetic", "Dubstep", 0xFFEE5253), Genre("Relax", "relaxing", "Ambient", 0xFF48DBFB),
)
