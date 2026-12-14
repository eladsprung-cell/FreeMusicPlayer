package com.freemusicplayer.app.data

import android.util.Log
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.IOException

/**
 * Google's built-in phone AI (Gemini Nano through ML Kit GenAI / AICore). Free, private and
 * offline, but only available on supported phones and only while the app is on screen.
 */
class OnDeviceAi {
    enum class Status { READY, DOWNLOADABLE, DOWNLOADING, UNAVAILABLE }

    private val model: GenerativeModel? by lazy {
        runCatching { Generation.getClient() }.onFailure { Log.w("OnDeviceAi", "no client", it) }.getOrNull()
    }

    suspend fun status(): Status {
        val m = model ?: return Status.UNAVAILABLE
        return try {
            when (m.checkStatus()) {
                FeatureStatus.AVAILABLE -> Status.READY
                FeatureStatus.DOWNLOADABLE -> Status.DOWNLOADABLE
                FeatureStatus.DOWNLOADING -> Status.DOWNLOADING
                else -> Status.UNAVAILABLE
            }
        } catch (t: Throwable) {
            Log.w("OnDeviceAi", "status failed", t); Status.UNAVAILABLE
        }
    }

    /** Downloads the model. Emits progress text; completes when ready, throws on failure. */
    fun download(): Flow<String> = flow {
        val m = model ?: throw IOException("This phone doesn't support built-in AI.")
        emit("Starting download…")
        var total = 0L
        m.download().collect { st ->
            when (st) {
                is DownloadStatus.DownloadStarted -> { total = st.bytesToDownload; emit("Downloading…") }
                is DownloadStatus.DownloadProgress -> emit(
                    if (total > 0) "Downloading… ${(st.totalBytesDownloaded * 100 / total).coerceIn(0, 100)}%"
                    else "Downloading… ${st.totalBytesDownloaded / 1_000_000} MB")
                is DownloadStatus.DownloadCompleted -> emit("Ready")
                is DownloadStatus.DownloadFailed -> throw IOException("Download failed: ${st.e.message}")
                else -> emit("Downloading…")
            }
        }
    }

    suspend fun generate(prompt: String): String {
        val m = model ?: throw IOException("This phone doesn't support built-in AI.")
        val text = m.generateContent(prompt).candidates.firstOrNull()?.text.orEmpty()
        if (text.isBlank()) throw IOException("The phone's AI gave an empty answer. Try again.")
        return text
    }
}
