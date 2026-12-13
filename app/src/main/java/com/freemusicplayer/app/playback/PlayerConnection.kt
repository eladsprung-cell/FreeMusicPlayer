package com.freemusicplayer.app.playback

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.freemusicplayer.app.data.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

/** [key] is unique within the queue (mediaId + occurrence), stable across reorders. */
data class QueueEntry(val key: String, val track: Track)

data class PlayerUiState(
    val current: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,
    val bufferedMs: Long = 0,
    val durationMs: Long = 0,
    val queue: List<QueueEntry> = emptyList(),
    val currentIndex: Int = -1,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val speed: Float = 1f,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
)

/**
 * The UI's handle on the playback service (a Media3 MediaController). Exposes state as flows and
 * every queue operation: play now, play next, add to queue, reorder, remove, clear, shuffle, repeat.
 */
class PlayerConnection(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private val pending = mutableListOf<(MediaController) -> Unit>()

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state

    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val errors: SharedFlow<String> = _errors

    fun connect() {
        if (controller != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        scope.launch {
            try {
                val c = MediaController.Builder(context, token).buildAsync().await()
                controller = c
                c.addListener(listener)
                refresh(full = true)
                pending.forEach { it(c) }; pending.clear()
                tickPosition()
            } catch (e: Exception) {
                _errors.tryEmit("Couldn't start the player: ${e.message}")
            }
        }
    }

    private fun withController(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null) block(c) else { pending += block; connect() }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            refresh(full = events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION))
        }
        override fun onPlayerError(error: PlaybackException) {
            val cause = error.cause?.message?.let { " ($it)" }.orEmpty()
            _errors.tryEmit("Can't play this item: ${error.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')}$cause")
        }
    }

    private suspend fun tickPosition() {
        while (true) {
            delay(500)
            val c = controller ?: continue
            if (c.isPlaying || c.playbackState == Player.STATE_BUFFERING)
                _state.value = _state.value.copy(positionMs = c.currentPosition.coerceAtLeast(0),
                    bufferedMs = c.bufferedPosition, durationMs = duration(c))
        }
    }

    private fun duration(c: Player): Long =
        c.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: (_state.value.current?.durationMs ?: 0)

    private fun refresh(full: Boolean) {
        val c = controller ?: return
        val queue = if (full || _state.value.queue.size != c.mediaItemCount) {
            val seen = HashMap<String, Int>()
            (0 until c.mediaItemCount).mapNotNull { i ->
                val t = c.getMediaItemAt(i).toTrack() ?: return@mapNotNull null
                val n = (seen[t.mediaId] ?: 0) + 1
                seen[t.mediaId] = n
                QueueEntry("${t.mediaId}#$n", t)
            }
        } else _state.value.queue
        _state.value = PlayerUiState(
            current = c.currentMediaItem?.toTrack(),
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            positionMs = c.currentPosition.coerceAtLeast(0),
            bufferedMs = c.bufferedPosition,
            durationMs = duration(c),
            queue = queue,
            currentIndex = c.currentMediaItemIndex,
            shuffle = c.shuffleModeEnabled,
            repeatMode = c.repeatMode,
            speed = c.playbackParameters.speed,
            hasNext = c.hasNextMediaItem(),
            hasPrevious = c.hasPreviousMediaItem() || c.currentPosition > 3000,
        )
    }

    // ------------------------------ Commands ------------------------------
    /** Replace the queue with [tracks] and start playing [startIndex] immediately. */
    fun play(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean = false) = withController { c ->
        if (tracks.isEmpty()) return@withController
        c.shuffleModeEnabled = shuffle
        val start = if (shuffle && startIndex == 0) tracks.indices.random() else startIndex.coerceIn(tracks.indices)
        c.setMediaItems(tracks.map { it.toMediaItem() }, start, 0)
        c.prepare(); c.play()
    }

    fun playNext(tracks: List<Track>) = withController { c ->
        if (c.mediaItemCount == 0) { play(tracks); return@withController }
        c.addMediaItems(c.currentMediaItemIndex + 1, tracks.map { it.toMediaItem() })
    }

    fun addToQueue(tracks: List<Track>) = withController { c ->
        if (c.mediaItemCount == 0) { play(tracks); return@withController }
        c.addMediaItems(tracks.map { it.toMediaItem() })
    }

    fun skipTo(index: Int) = withController { c ->
        if (index in 0 until c.mediaItemCount) { c.seekTo(index, 0); c.prepare(); c.play() }
    }

    fun move(from: Int, to: Int) = withController { c -> if (from != to) c.moveMediaItem(from, to) }
    fun remove(index: Int) = withController { c -> if (index in 0 until c.mediaItemCount) c.removeMediaItem(index) }

    /** Clears everything except the item that's playing. */
    fun clearUpcoming() = withController { c ->
        val cur = c.currentMediaItemIndex
        if (cur < 0) return@withController
        if (cur + 1 < c.mediaItemCount) c.removeMediaItems(cur + 1, c.mediaItemCount)
        if (cur > 0) c.removeMediaItems(0, cur)
    }

    fun stopAndClear() = withController { c -> c.stop(); c.clearMediaItems() }

    fun togglePlay() = withController { c ->
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekTo(c.currentMediaItemIndex, 0)
            c.play()
        }
    }

    fun next() = withController { it.seekToNext() }
    fun previous() = withController { it.seekToPrevious() }
    fun seekTo(ms: Long) = withController { it.seekTo(ms); refresh(false) }
    fun seekBy(deltaMs: Long) = withController { c ->
        val target = (c.currentPosition + deltaMs).coerceAtLeast(0)
        val d = c.duration
        c.seekTo(if (d != C.TIME_UNSET) target.coerceAtMost(d) else target); refresh(false)
    }
    fun setSpeed(speed: Float) = withController { it.playbackParameters = PlaybackParameters(speed.coerceIn(0.5f, 3f)) }
    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    fun cycleRepeat() = withController { c ->
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }
}
