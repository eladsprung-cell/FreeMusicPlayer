package com.freemusicplayer.app.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.data.model.TrackKind
import com.freemusicplayer.app.data.remote.Http

private const val EXTRA_TRACK = "fmp_track"

fun Track.toMediaItem(): MediaItem {
    val extras = Bundle().apply { putString(EXTRA_TRACK, Http.json.encodeToString(Track.serializer(), this@toMediaItem)) }
    val uri = Uri.parse(streamUrl)
    return MediaItem.Builder()
        .setMediaId(mediaId)
        .setUri(uri)
        // The URI is dropped when items travel from the controller to the session, so we also
        // pass it in request metadata and resolve it in PlaybackService.onAddMediaItems.
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist.ifBlank { source.label })
                .setAlbumTitle(album)
                .setArtworkUri(artworkUrl?.let(Uri::parse))
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setMediaType(when (kind) {
                    TrackKind.EPISODE -> MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE
                    TrackKind.RADIO -> MediaMetadata.MEDIA_TYPE_RADIO_STATION
                    TrackKind.MUSIC -> MediaMetadata.MEDIA_TYPE_MUSIC
                })
                .setExtras(extras)
                .build()
        )
        .build()
}

fun MediaItem.toTrack(): Track? = mediaMetadata.extras?.getString(EXTRA_TRACK)?.let {
    runCatching { Http.json.decodeFromString(Track.serializer(), it) }.getOrNull()
}
