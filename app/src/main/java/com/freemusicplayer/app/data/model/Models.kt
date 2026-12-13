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
