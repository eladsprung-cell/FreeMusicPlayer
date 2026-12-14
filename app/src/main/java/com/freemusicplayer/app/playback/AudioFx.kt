package com.freemusicplayer.app.playback

import android.media.audiofx.Equalizer
import android.util.Log
import com.freemusicplayer.app.data.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the equalizer on this phone supports, plus the levels currently applied. */
data class EqInfo(
    val bandCenterHz: List<Int>,
    val minLevel: Int,          // millibels
    val maxLevel: Int,
    val presets: List<String>,
    val levels: List<Int>,
)

/** Owns the system Equalizer attached to the player's audio session (created by PlaybackService). */
object AudioFx {
    private val _info = MutableStateFlow<EqInfo?>(null)
    /** null until something has played once (the equalizer needs an audio session). */
    val info: StateFlow<EqInfo?> = _info
    private var eq: Equalizer? = null

    fun attach(sessionId: Int, settings: AppSettings) {
        release()
        try {
            val e = Equalizer(0, sessionId)
            eq = e
            apply(settings)
        } catch (t: Throwable) {
            Log.w("AudioFx", "Equalizer not available", t)
            eq = null
        }
    }

    fun apply(s: AppSettings) {
        val e = eq ?: return
        try {
            val bands = e.numberOfBands.toInt()
            if (s.eqPreset in 0 until e.numberOfPresets) e.usePreset(s.eqPreset.toShort())
            else if (s.eqLevels.size == bands) s.eqLevels.forEachIndexed { i, l -> e.setBandLevel(i.toShort(), l.toShort()) }
            else (0 until bands).forEach { e.setBandLevel(it.toShort(), 0) }
            e.enabled = s.eqEnabled
            val range = e.bandLevelRange
            _info.value = EqInfo(
                bandCenterHz = (0 until bands).map { e.getCenterFreq(it.toShort()) / 1000 },
                minLevel = range[0].toInt(), maxLevel = range[1].toInt(),
                presets = (0 until e.numberOfPresets).map { e.getPresetName(it.toShort()) },
                levels = (0 until bands).map { e.getBandLevel(it.toShort()).toInt() },
            )
        } catch (t: Throwable) { Log.w("AudioFx", "apply failed", t) }
    }

    fun release() { runCatching { eq?.release() }; eq = null }
}
