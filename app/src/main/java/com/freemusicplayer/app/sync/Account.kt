package com.freemusicplayer.app.sync

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.freemusicplayer.app.data.local.LibraryDao
import com.freemusicplayer.app.data.local.LikeEntity
import com.freemusicplayer.app.data.local.PlaylistEntity
import com.freemusicplayer.app.data.local.ProgressEntity
import com.freemusicplayer.app.data.local.SubscriptionEntity
import com.freemusicplayer.app.data.local.toEntity
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.data.remote.Http
import com.freemusicplayer.app.data.remote.sha1
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

data class UserInfo(val uid: String, val email: String?, val name: String?, val photo: String?)

/**
 * Firebase is optional. If app/google-services.json wasn't present at build time, [available] is
 * false and the app runs in local-only mode.
 */
class AccountManager(private val context: Context, private val dao: LibraryDao, private val scope: CoroutineScope) {
    val available: Boolean = runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)
    private val auth: FirebaseAuth? = if (available) FirebaseAuth.getInstance() else null
    private val db: FirebaseFirestore? = if (available) FirebaseFirestore.getInstance() else null

    private val _user = MutableStateFlow(auth?.currentUser?.let { UserInfo(it.uid, it.email, it.displayName, it.photoUrl?.toString()) })
    val user: StateFlow<UserInfo?> = _user

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing

    init {
        auth?.addAuthStateListener { a ->
            val u = a.currentUser
            val before = _user.value?.uid
            _user.value = u?.let { UserInfo(it.uid, it.email, it.displayName, it.photoUrl?.toString()) }
            if (u != null && u.uid != before) scope.launch { fullSync() }
        }
    }

    private fun requireAuth() = auth ?: throw IllegalStateException(
        "Sign-in isn't set up in this build. Add google-services.json (see the guide) and rebuild.")

    suspend fun signIn(email: String, password: String) {
        requireAuth().signInWithEmailAndPassword(email.trim(), password).await()
    }

    suspend fun signUp(email: String, password: String) {
        requireAuth().createUserWithEmailAndPassword(email.trim(), password).await()
    }

    suspend fun resetPassword(email: String) {
        requireAuth().sendPasswordResetEmail(email.trim()).await()
    }

    /** Google sign-in using Credential Manager ("Sign in with Google" bottom sheet). */
    suspend fun signInWithGoogle(activity: Activity) {
        val a = requireAuth()
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        if (resId == 0) throw IllegalStateException("Google sign-in isn't enabled in Firebase yet (no web client ID). See the guide.")
        val option = GetSignInWithGoogleOption.Builder(context.getString(resId)).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val result = CredentialManager.create(activity).getCredential(activity, request)
        val cred = result.credential
        if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            val idToken = GoogleIdTokenCredential.createFrom(cred.data).idToken
            a.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).await()
        } else throw IllegalStateException("Unexpected credential type")
    }

    suspend fun signOut() {
        auth?.signOut()
        runCatching { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) }
    }

    fun setAnnouncementsEnabled(enabled: Boolean) {
        if (!available) return
        val m = FirebaseMessaging.getInstance()
        if (enabled) m.subscribeToTopic(TOPIC_ANNOUNCEMENTS) else m.unsubscribeFromTopic(TOPIC_ANNOUNCEMENTS)
    }

    // ------------------------------ Cloud Firestore sync ------------------------------
    // users/{uid}/likes/{id}, /playlists/{id}, /subscriptions/{id}, /progress/{id}
    private fun col(name: String) = _user.value?.uid?.let { uid -> db?.collection("users")?.document(uid)?.collection(name) }
    private fun key(s: String) = sha1(s).take(32)
    private fun encode(t: Track) = Http.json.encodeToString(Track.serializer(), t)
    private fun decode(s: Any?) = (s as? String)?.let { runCatching { Http.json.decodeFromString(Track.serializer(), it) }.getOrNull() }

    private fun fire(what: String, block: () -> Unit) {
        try { block() } catch (e: Exception) { Log.w("Sync", "$what failed", e) }
    }

    fun pushLike(t: Track, likedAt: Long) = fire("like") {
        col("likes")?.document(key(t.mediaId))?.set(mapOf("track" to encode(t), "likedAt" to likedAt))
    }
    fun removeLike(mediaId: String) = fire("unlike") { col("likes")?.document(key(mediaId))?.delete() }

    fun pushPlaylist(p: PlaylistEntity, tracks: List<Track>) = fire("playlist") {
        col("playlists")?.document(p.id)?.set(mapOf(
            "name" to p.name, "createdAt" to p.createdAt, "updatedAt" to p.updatedAt,
            "tracks" to tracks.map { encode(it) }))
    }
    fun removePlaylist(id: String) = fire("del playlist") { col("playlists")?.document(id)?.delete() }

    fun pushSubscription(s: SubscriptionEntity) = fire("sub") {
        col("subscriptions")?.document(key(s.feedUrl))?.set(mapOf(
            "feedUrl" to s.feedUrl, "title" to s.title, "author" to s.author, "artworkUrl" to s.artworkUrl,
            "subscribedAt" to s.subscribedAt))
    }
    fun removeSubscription(feedUrl: String) = fire("unsub") { col("subscriptions")?.document(key(feedUrl))?.delete() }

    fun pushFollow(f: com.freemusicplayer.app.data.local.FollowEntity) = fire("follow") {
        col("follows")?.document(key(f.artistKey))?.set(mapOf("artistKey" to f.artistKey, "name" to f.name,
            "imageUrl" to f.imageUrl, "followedAt" to f.followedAt))
    }
    fun removeFollow(artistKey: String) = fire("unfollow") { col("follows")?.document(key(artistKey))?.delete() }

    fun pushProgress(p: ProgressEntity, t: Track?) = fire("progress") {
        col("progress")?.document(key(p.mediaId))?.set(mapOf(
            "mediaId" to p.mediaId, "positionMs" to p.positionMs, "durationMs" to p.durationMs,
            "updatedAt" to p.updatedAt, "finished" to p.finished, "track" to t?.let { encode(it) }), SetOptions.merge())
    }

    /** On sign-in: download everything, merge with local data (union), then upload the merged result. */
    suspend fun fullSync() {
        if (_user.value == null || db == null) return
        _syncing.value = true
        try {
            // Likes
            col("likes")?.get()?.await()?.documents?.forEach { d ->
                val t = decode(d.getString("track")) ?: return@forEach
                dao.upsertTrack(t.toEntity())
                dao.like(LikeEntity(t.mediaId, d.getLong("likedAt") ?: System.currentTimeMillis()))
            }
            // Playlists (newer version wins)
            col("playlists")?.get()?.await()?.documents?.forEach { d ->
                val remoteUpdated = d.getLong("updatedAt") ?: 0
                val local = dao.playlist(d.id)
                if (local == null || local.updatedAt < remoteUpdated) {
                    @Suppress("UNCHECKED_CAST")
                    val tracks = (d.get("tracks") as? List<Any?>).orEmpty().mapNotNull { decode(it) }
                    dao.upsertTracks(tracks.map { it.toEntity() })
                    dao.upsertPlaylist(PlaylistEntity(d.id, d.getString("name") ?: "Playlist",
                        d.getLong("createdAt") ?: remoteUpdated, remoteUpdated))
                    dao.replacePlaylistItems(d.id, tracks.map { it.mediaId })
                }
            }
            // Subscriptions
            col("subscriptions")?.get()?.await()?.documents?.forEach { d ->
                val feed = d.getString("feedUrl") ?: return@forEach
                if (dao.subscription(feed) == null) dao.upsertSubscription(SubscriptionEntity(feed,
                    d.getString("title") ?: feed, d.getString("author").orEmpty(), d.getString("artworkUrl"),
                    d.getLong("subscribedAt") ?: System.currentTimeMillis(), 0, 0))
            }
            // Followed artists
            col("follows")?.get()?.await()?.documents?.forEach { d ->
                val k = d.getString("artistKey") ?: return@forEach
                if (dao.allFollows().none { it.artistKey == k }) dao.upsertFollow(com.freemusicplayer.app.data.local.FollowEntity(
                    k, d.getString("name") ?: "Artist", d.getString("imageUrl"), d.getLong("followedAt") ?: System.currentTimeMillis(),
                    System.currentTimeMillis()))
            }
            // Podcast progress (latest update wins)
            col("progress")?.get()?.await()?.documents?.forEach { d ->
                val id = d.getString("mediaId") ?: return@forEach
                val upd = d.getLong("updatedAt") ?: 0
                val local = dao.progress(id)
                if (local == null || local.updatedAt < upd) {
                    decode(d.getString("track"))?.let { dao.upsertTrack(it.toEntity()) }
                    dao.upsertProgress(ProgressEntity(id, d.getLong("positionMs") ?: 0, d.getLong("durationMs") ?: 0,
                        upd, d.getBoolean("finished") ?: false))
                }
            }
            pushAll()
        } catch (e: Exception) {
            Log.w("Sync", "full sync failed", e)
        } finally {
            _syncing.value = false
        }
    }

    private suspend fun pushAll() {
        val likes = dao.allLikes()
        val likedTracks = dao.tracks(likes.map { it.mediaId }).associateBy { it.mediaId }
        likes.forEach { l -> likedTracks[l.mediaId]?.let { pushLike(it.toTrack(), l.likedAt) } }
        dao.allPlaylists().forEach { p ->
            val ids = dao.playlistMediaIds(p.id)
            val map = dao.tracks(ids).associateBy { it.mediaId }
            pushPlaylist(p, ids.mapNotNull { map[it]?.toTrack() })
        }
        dao.allSubscriptions().forEach { pushSubscription(it) }
        dao.allFollows().forEach { pushFollow(it) }
        val progress = dao.allProgress()
        val pt = dao.tracks(progress.map { it.mediaId }).associateBy { it.mediaId }
        progress.filter { pt[it.mediaId]?.kind == com.freemusicplayer.app.data.model.TrackKind.EPISODE }
            .forEach { pushProgress(it, pt[it.mediaId]?.toTrack()) }
    }

    companion object { const val TOPIC_ANNOUNCEMENTS = "announcements" }
}
