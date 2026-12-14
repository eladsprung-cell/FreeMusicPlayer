package com.freemusicplayer.app.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import com.freemusicplayer.app.data.model.Source
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.data.model.TrackKind
import kotlinx.coroutines.flow.Flow

/** Snapshot of a track's metadata, saved whenever it's liked, playlisted, downloaded or played. */
@Entity(tableName = "tracks", indices = [Index("feedUrl")])
data class TrackEntity(
    @PrimaryKey val mediaId: String,
    val source: Source,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String?,
    val artworkUrl: String?,
    val streamUrl: String,
    val downloadUrl: String?,
    val durationMs: Long,
    val downloadable: Boolean,
    val kind: TrackKind,
    val feedUrl: String?,
    val publishedAt: Long,
    val description: String,
    val license: String?,
    @androidx.room.ColumnInfo(defaultValue = "NULL") val artistId: String? = null,
    @androidx.room.ColumnInfo(defaultValue = "''") val genre: String = "",
) {
    fun toTrack() = Track(mediaId, source, title, artist, album, albumId, artworkUrl, streamUrl, downloadUrl,
        durationMs, downloadable, kind, feedUrl, publishedAt, description, license, artistId, genre)
}

fun Track.toEntity() = TrackEntity(mediaId, source, title, artist, album, albumId, artworkUrl, streamUrl, downloadUrl,
    durationMs, downloadable, kind, feedUrl, publishedAt, description, license, artistId, genre)

/** An artist the user follows; [lastReleaseAt] detects new releases. */
@Entity(tableName = "follows")
data class FollowEntity(
    @PrimaryKey val artistKey: String,
    val name: String,
    val imageUrl: String?,
    val followedAt: Long,
    val lastReleaseAt: Long,
)

data class NameCount(val name: String, val count: Int)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "playlist_items", primaryKeys = ["playlistId", "position"], indices = [Index("mediaId")])
data class PlaylistItemEntity(val playlistId: String, val position: Int, val mediaId: String)

@Entity(tableName = "likes")
data class LikeEntity(@PrimaryKey val mediaId: String, val likedAt: Long)

enum class DownloadStatus { QUEUED, RUNNING, DONE, FAILED }

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val mediaId: String,
    val status: DownloadStatus,
    val progress: Int,          // 0..100
    val filePath: String?,
    val bytes: Long,
    val error: String?,
    val createdAt: Long,
)

@Entity(tableName = "subscriptions")
data class SubscriptionEntity(
    @PrimaryKey val feedUrl: String,
    val title: String,
    val author: String,
    val artworkUrl: String?,
    val subscribedAt: Long,
    val lastEpisodeAt: Long,     // newest episode we've seen (to detect new ones)
    val newCount: Int,
)

@Entity(tableName = "progress")
data class ProgressEntity(
    @PrimaryKey val mediaId: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val finished: Boolean,
)

@Entity(tableName = "recent")
data class RecentEntity(@PrimaryKey val mediaId: String, val playedAt: Long)

class Converters {
    @TypeConverter fun fromSource(s: Source) = s.name
    @TypeConverter fun toSource(s: String) = runCatching { Source.valueOf(s) }.getOrDefault(Source.LINK)
    @TypeConverter fun fromKind(k: TrackKind) = k.name
    @TypeConverter fun toKind(s: String) = runCatching { TrackKind.valueOf(s) }.getOrDefault(TrackKind.MUSIC)
    @TypeConverter fun fromStatus(s: DownloadStatus) = s.name
    @TypeConverter fun toStatus(s: String) = runCatching { DownloadStatus.valueOf(s) }.getOrDefault(DownloadStatus.FAILED)
}

data class PlaylistSummary(val id: String, val name: String, val count: Int, val artworkUrl: String?, val updatedAt: Long)
data class DownloadWithTrack(
    @androidx.room.Embedded val download: DownloadEntity,
    @androidx.room.Relation(parentColumn = "mediaId", entityColumn = "mediaId") val track: TrackEntity?,
)

@Dao
interface LibraryDao {
    // ---- tracks ----
    @Upsert suspend fun upsertTrack(t: TrackEntity)
    @Upsert suspend fun upsertTracks(t: List<TrackEntity>)
    @Query("SELECT * FROM tracks WHERE mediaId = :id") suspend fun track(id: String): TrackEntity?
    @Query("SELECT * FROM tracks WHERE mediaId IN (:ids)") suspend fun tracks(ids: List<String>): List<TrackEntity>

    // ---- likes ----
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun like(l: LikeEntity)
    @Query("DELETE FROM likes WHERE mediaId = :id") suspend fun unlike(id: String)
    @Query("SELECT EXISTS(SELECT 1 FROM likes WHERE mediaId = :id)") fun isLiked(id: String): Flow<Boolean>
    @Query("SELECT t.* FROM likes l JOIN tracks t ON t.mediaId = l.mediaId ORDER BY l.likedAt DESC")
    fun likedTracks(): Flow<List<TrackEntity>>
    @Query("SELECT * FROM likes") suspend fun allLikes(): List<LikeEntity>

    // ---- playlists ----
    @Upsert suspend fun upsertPlaylist(p: PlaylistEntity)
    @Query("SELECT * FROM playlists WHERE id = :id") suspend fun playlist(id: String): PlaylistEntity?
    @Query("SELECT * FROM playlists WHERE id = :id") fun playlistFlow(id: String): Flow<PlaylistEntity?>
    @Query("SELECT * FROM playlists") suspend fun allPlaylists(): List<PlaylistEntity>
    @Query("DELETE FROM playlists WHERE id = :id") suspend fun deletePlaylistRow(id: String)
    @Query("DELETE FROM playlist_items WHERE playlistId = :id") suspend fun clearPlaylistItems(id: String)
    @Insert suspend fun insertItems(items: List<PlaylistItemEntity>)
    @Query("SELECT mediaId FROM playlist_items WHERE playlistId = :id ORDER BY position")
    suspend fun playlistMediaIds(id: String): List<String>
    @Query("SELECT t.* FROM playlist_items i JOIN tracks t ON t.mediaId = i.mediaId WHERE i.playlistId = :id ORDER BY i.position")
    fun playlistTracks(id: String): Flow<List<TrackEntity>>
    @Query("""SELECT p.id, p.name, p.updatedAt, (SELECT COUNT(*) FROM playlist_items i WHERE i.playlistId = p.id) AS count,
              (SELECT t.artworkUrl FROM playlist_items i JOIN tracks t ON t.mediaId = i.mediaId
               WHERE i.playlistId = p.id AND t.artworkUrl IS NOT NULL ORDER BY i.position LIMIT 1) AS artworkUrl
              FROM playlists p ORDER BY p.updatedAt DESC""")
    fun playlistSummaries(): Flow<List<PlaylistSummary>>

    @Transaction
    suspend fun replacePlaylistItems(id: String, mediaIds: List<String>) {
        clearPlaylistItems(id)
        insertItems(mediaIds.mapIndexed { i, m -> PlaylistItemEntity(id, i, m) })
    }

    @Transaction
    suspend fun deletePlaylist(id: String) { clearPlaylistItems(id); deletePlaylistRow(id) }

    // ---- downloads ----
    @Upsert suspend fun upsertDownload(d: DownloadEntity)
    @Query("SELECT * FROM downloads WHERE mediaId = :id") suspend fun download(id: String): DownloadEntity?
    @Query("SELECT * FROM downloads WHERE mediaId = :id") fun downloadFlow(id: String): Flow<DownloadEntity?>
    @Query("UPDATE downloads SET progress = :p, status = 'RUNNING' WHERE mediaId = :id") suspend fun setProgress(id: String, p: Int)
    @Query("DELETE FROM downloads WHERE mediaId = :id") suspend fun deleteDownload(id: String)
    @Transaction @Query("SELECT * FROM downloads ORDER BY createdAt DESC") fun downloads(): Flow<List<DownloadWithTrack>>
    @Query("SELECT mediaId FROM downloads WHERE status = 'DONE'") fun doneDownloadIds(): Flow<List<String>>

    // ---- podcasts ----
    @Upsert suspend fun upsertSubscription(s: SubscriptionEntity)
    @Query("DELETE FROM subscriptions WHERE feedUrl = :feed") suspend fun unsubscribe(feed: String)
    @Query("SELECT * FROM subscriptions ORDER BY title COLLATE NOCASE") fun subscriptions(): Flow<List<SubscriptionEntity>>
    @Query("SELECT * FROM subscriptions") suspend fun allSubscriptions(): List<SubscriptionEntity>
    @Query("SELECT * FROM subscriptions WHERE feedUrl = :feed") suspend fun subscription(feed: String): SubscriptionEntity?
    @Query("SELECT EXISTS(SELECT 1 FROM subscriptions WHERE feedUrl = :feed)") fun isSubscribed(feed: String): Flow<Boolean>
    @Query("UPDATE subscriptions SET newCount = 0 WHERE feedUrl = :feed") suspend fun clearNew(feed: String)
    @Query("""SELECT t.* FROM tracks t JOIN subscriptions s ON s.feedUrl = t.feedUrl
              WHERE t.kind = 'EPISODE' ORDER BY t.publishedAt DESC LIMIT :limit""")
    fun latestEpisodes(limit: Int = 100): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE feedUrl = :feed AND kind = 'EPISODE' ORDER BY publishedAt DESC LIMIT :limit")
    suspend fun episodesForFeed(feed: String, limit: Int = 100): List<TrackEntity>
    @Query("SELECT t.* FROM likes l JOIN tracks t ON t.mediaId = l.mediaId ORDER BY l.likedAt DESC LIMIT :limit")
    suspend fun likedList(limit: Int = 500): List<TrackEntity>
    @Query("SELECT t.* FROM recent r JOIN tracks t ON t.mediaId = r.mediaId ORDER BY r.playedAt DESC LIMIT :limit")
    suspend fun recentList(limit: Int = 50): List<TrackEntity>
    @Query("SELECT t.* FROM downloads d JOIN tracks t ON t.mediaId = d.mediaId WHERE d.status = 'DONE' ORDER BY d.createdAt DESC")
    suspend fun downloadedList(): List<TrackEntity>
    @Query("SELECT t.* FROM playlist_items i JOIN tracks t ON t.mediaId = i.mediaId WHERE i.playlistId = :id ORDER BY i.position")
    suspend fun playlistList(id: String): List<TrackEntity>

    // ---- progress / resume ----
    @Upsert suspend fun upsertProgress(p: ProgressEntity)
    @Query("SELECT * FROM progress WHERE mediaId = :id") suspend fun progress(id: String): ProgressEntity?
    @Query("SELECT * FROM progress") suspend fun allProgress(): List<ProgressEntity>
    @Query("SELECT * FROM progress") fun progressFlow(): Flow<List<ProgressEntity>>
    @Query("""SELECT t.* FROM progress p JOIN tracks t ON t.mediaId = p.mediaId
              WHERE p.finished = 0 AND t.kind = 'EPISODE' AND p.positionMs > 30000 ORDER BY p.updatedAt DESC LIMIT 20""")
    fun inProgressEpisodes(): Flow<List<TrackEntity>>

    // ---- recently played ----
    @Upsert suspend fun upsertRecent(r: RecentEntity)
    @Query("SELECT t.* FROM recent r JOIN tracks t ON t.mediaId = r.mediaId ORDER BY r.playedAt DESC LIMIT :limit")
    fun recent(limit: Int = 50): Flow<List<TrackEntity>>
    @Query("DELETE FROM recent WHERE mediaId NOT IN (SELECT mediaId FROM recent ORDER BY playedAt DESC LIMIT 200)")
    suspend fun trimRecent()
    @Query("SELECT t.* FROM recent r JOIN tracks t ON t.mediaId = r.mediaId WHERE t.kind = 'MUSIC' ORDER BY r.playedAt DESC LIMIT 1")
    suspend fun lastPlayedMusic(): TrackEntity?

    // ---- taste profile for "Made for you" mixes (likes count double) ----
    @Query("""SELECT genre AS name, SUM(w) AS count FROM (
                SELECT t.genre, 2 AS w FROM likes l JOIN tracks t ON t.mediaId = l.mediaId
                UNION ALL SELECT t.genre, 1 AS w FROM recent r JOIN tracks t ON t.mediaId = r.mediaId)
              WHERE genre != '' GROUP BY lower(genre) ORDER BY count DESC LIMIT :limit""")
    suspend fun topGenres(limit: Int = 4): List<NameCount>
    @Query("""SELECT artistId AS name, SUM(w) AS count FROM (
                SELECT t.artistId, 2 AS w FROM likes l JOIN tracks t ON t.mediaId = l.mediaId
                UNION ALL SELECT t.artistId, 1 AS w FROM recent r JOIN tracks t ON t.mediaId = r.mediaId)
              WHERE artistId IS NOT NULL GROUP BY artistId ORDER BY count DESC LIMIT :limit""")
    suspend fun topArtists(limit: Int = 4): List<NameCount>

    @Query("SELECT * FROM tracks WHERE artistId = :key AND artworkUrl IS NOT NULL LIMIT 1") suspend fun anyTrackByArtist(key: String): TrackEntity?
    @Query("SELECT * FROM tracks WHERE lower(genre) = lower(:g) AND artworkUrl IS NOT NULL ORDER BY RANDOM() LIMIT 1") suspend fun anyTrackByGenre(g: String): TrackEntity?

    // ---- followed artists ----
    @Upsert suspend fun upsertFollow(f: FollowEntity)
    @Query("DELETE FROM follows WHERE artistKey = :key") suspend fun unfollow(key: String)
    @Query("SELECT * FROM follows ORDER BY name COLLATE NOCASE") fun follows(): Flow<List<FollowEntity>>
    @Query("SELECT * FROM follows") suspend fun allFollows(): List<FollowEntity>
    @Query("SELECT EXISTS(SELECT 1 FROM follows WHERE artistKey = :key)") fun isFollowing(key: String): Flow<Boolean>
    @Query("""SELECT t.* FROM tracks t JOIN follows f ON f.artistKey = t.artistId
              WHERE t.publishedAt > 0 ORDER BY t.publishedAt DESC LIMIT :limit""")
    fun followedReleases(limit: Int = 40): Flow<List<TrackEntity>>
}

@Database(
    entities = [TrackEntity::class, PlaylistEntity::class, PlaylistItemEntity::class, LikeEntity::class,
        DownloadEntity::class, SubscriptionEntity::class, ProgressEntity::class, RecentEntity::class, FollowEntity::class],
    version = 2,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao

    companion object {
        fun create(context: Context) =
            Room.databaseBuilder(context, AppDatabase::class.java, "fmp.db").addMigrations(MIGRATION_1_2).build()

        /** v1 -> v2: artist ids + genres on tracks, followed artists. Keeps all existing data. */
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN artistId TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE tracks ADD COLUMN genre TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE TABLE IF NOT EXISTS `follows` (`artistKey` TEXT NOT NULL, `name` TEXT NOT NULL, `imageUrl` TEXT, `followedAt` INTEGER NOT NULL, `lastReleaseAt` INTEGER NOT NULL, PRIMARY KEY(`artistKey`))")
            }
        }
    }
}
