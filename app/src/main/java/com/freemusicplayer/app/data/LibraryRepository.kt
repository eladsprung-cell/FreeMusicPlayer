package com.freemusicplayer.app.data

import com.freemusicplayer.app.data.local.LibraryDao
import com.freemusicplayer.app.data.local.LikeEntity
import com.freemusicplayer.app.data.local.PlaylistEntity
import com.freemusicplayer.app.data.local.ProgressEntity
import com.freemusicplayer.app.data.local.RecentEntity
import com.freemusicplayer.app.data.local.SubscriptionEntity
import com.freemusicplayer.app.data.local.toEntity
import com.freemusicplayer.app.data.model.Podcast
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.data.model.TrackKind
import com.freemusicplayer.app.sync.AccountManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/** Everything the user owns: likes, playlists, subscriptions, resume points, history. */
class LibraryRepository(private val dao: LibraryDao, private val account: AccountManager) {

    val liked: Flow<List<Track>> = dao.likedTracks().map { l -> l.map { it.toTrack() } }
    val playlists = dao.playlistSummaries()
    val subscriptions = dao.subscriptions()
    val latestEpisodes: Flow<List<Track>> = dao.latestEpisodes().map { l -> l.map { it.toTrack() } }
    val inProgress: Flow<List<Track>> = dao.inProgressEpisodes().map { l -> l.map { it.toTrack() } }
    val recent: Flow<List<Track>> = dao.recent().map { l -> l.map { it.toTrack() } }
    val progressMap: Flow<Map<String, ProgressEntity>> = dao.progressFlow().map { l -> l.associateBy { it.mediaId } }

    val follows = dao.follows()
    val followedReleases: Flow<List<Track>> = dao.followedReleases().map { l -> l.map { it.toTrack() } }
    fun isFollowing(key: String) = dao.isFollowing(key)

    suspend fun follow(a: com.freemusicplayer.app.data.model.Artist, latestReleaseAt: Long) {
        val f = com.freemusicplayer.app.data.local.FollowEntity(a.key, a.name, a.imageUrl, System.currentTimeMillis(), latestReleaseAt)
        dao.upsertFollow(f); account.pushFollow(f)
    }
    suspend fun unfollow(key: String) { dao.unfollow(key); account.removeFollow(key) }

    fun isLiked(id: String) = dao.isLiked(id)
    fun isSubscribed(feed: String) = dao.isSubscribed(feed)
    fun playlistTracks(id: String): Flow<List<Track>> = dao.playlistTracks(id).map { l -> l.map { it.toTrack() } }
    fun playlist(id: String) = dao.playlistFlow(id)

    suspend fun remember(t: Track) = dao.upsertTrack(t.toEntity())
    suspend fun remember(ts: List<Track>) = dao.upsertTracks(ts.map { it.toEntity() })
    suspend fun track(id: String) = dao.track(id)?.toTrack()

    // ---- likes ----
    suspend fun setLiked(t: Track, liked: Boolean) {
        if (liked) {
            val now = System.currentTimeMillis()
            remember(t); dao.like(LikeEntity(t.mediaId, now)); account.pushLike(t, now)
        } else {
            dao.unlike(t.mediaId); account.removeLike(t.mediaId)
        }
    }

    // ---- playlists ----
    suspend fun createPlaylist(name: String, initial: List<Track> = emptyList()): String {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        dao.upsertPlaylist(PlaylistEntity(id, name.ifBlank { "My playlist" }, now, now))
        if (initial.isNotEmpty()) addToPlaylist(id, initial) else syncPlaylist(id)
        return id
    }

    suspend fun renamePlaylist(id: String, name: String) {
        val p = dao.playlist(id) ?: return
        dao.upsertPlaylist(p.copy(name = name, updatedAt = System.currentTimeMillis()))
        syncPlaylist(id)
    }

    suspend fun deletePlaylist(id: String) { dao.deletePlaylist(id); account.removePlaylist(id) }

    suspend fun addToPlaylist(id: String, tracks: List<Track>) {
        remember(tracks)
        setPlaylistItems(id, dao.playlistMediaIds(id) + tracks.map { it.mediaId })
    }

    suspend fun removeFromPlaylist(id: String, index: Int) {
        val ids = dao.playlistMediaIds(id).toMutableList()
        if (index in ids.indices) { ids.removeAt(index); setPlaylistItems(id, ids) }
    }

    suspend fun movePlaylistItem(id: String, from: Int, to: Int) {
        val ids = dao.playlistMediaIds(id).toMutableList()
        if (from !in ids.indices || to !in ids.indices) return
        ids.add(to, ids.removeAt(from)); setPlaylistItems(id, ids)
    }

    suspend fun reorderPlaylist(id: String, mediaIds: List<String>) = setPlaylistItems(id, mediaIds)

    private suspend fun setPlaylistItems(id: String, ids: List<String>) {
        dao.replacePlaylistItems(id, ids)
        dao.playlist(id)?.let { dao.upsertPlaylist(it.copy(updatedAt = System.currentTimeMillis())) }
        syncPlaylist(id)
    }

    private suspend fun syncPlaylist(id: String) {
        val p = dao.playlist(id) ?: return
        val ids = dao.playlistMediaIds(id)
        val map = dao.tracks(ids).associateBy { it.mediaId }
        account.pushPlaylist(p, ids.mapNotNull { map[it]?.toTrack() })
    }

    // ---- podcasts ----
    suspend fun subscribe(p: Podcast, newestEpisodeAt: Long) {
        val s = SubscriptionEntity(p.feedUrl, p.title, p.author, p.artworkUrl, System.currentTimeMillis(), newestEpisodeAt, 0)
        dao.upsertSubscription(s); account.pushSubscription(s)
    }

    suspend fun unsubscribe(feed: String) { dao.unsubscribe(feed); account.removeSubscription(feed) }
    suspend fun clearNew(feed: String) = dao.clearNew(feed)

    // ---- resume / history ----
    private val lastPushed = HashMap<String, Long>()

    suspend fun saveProgress(t: Track, positionMs: Long, durationMs: Long, force: Boolean = false) {
        if (t.isLive || durationMs <= 0) return
        val finished = durationMs > 0 && positionMs >= durationMs - 15_000
        val p = ProgressEntity(t.mediaId, if (finished) 0 else positionMs, durationMs, System.currentTimeMillis(), finished)
        dao.upsertProgress(p)
        // Sync podcast positions to the cloud, at most every 60 s per episode (Firestore free quota friendly).
        if (t.kind == TrackKind.EPISODE) {
            val last = lastPushed[t.mediaId] ?: 0
            if (force || finished || System.currentTimeMillis() - last > 60_000) {
                lastPushed[t.mediaId] = System.currentTimeMillis()
                account.pushProgress(p, t)
            }
        }
    }

    suspend fun progress(id: String) = dao.progress(id)

    suspend fun markPlayed(t: Track) {
        remember(t)
        dao.upsertRecent(RecentEntity(t.mediaId, System.currentTimeMillis()))
        dao.trimRecent()
    }
}
