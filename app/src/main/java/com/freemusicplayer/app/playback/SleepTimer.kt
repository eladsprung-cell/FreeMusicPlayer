package com.freemusicplayer.app.playback

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Sleep timer shared by the UI and PlaybackService (same process). */
object SleepTimer {
    sealed interface State {
        data class At(val endAtMillis: Long) : State
        data object EndOfTrack : State
    }

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state

    fun start(minutes: Int) { _state.value = State.At(System.currentTimeMillis() + minutes * 60_000L) }
    fun endOfTrack() { _state.value = State.EndOfTrack }
    fun cancel() { _state.value = null }
}
