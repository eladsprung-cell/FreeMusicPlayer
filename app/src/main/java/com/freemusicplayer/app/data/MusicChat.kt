package com.freemusicplayer.app.data

import android.util.Base64
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException

data class ChatMessage(val fromUser: Boolean, val text: String, val audio: Boolean = false, val song: String? = null)

/**
 * "Ask about music" chat: facts about songs and artists, and "which song is this?" from a sung or
 * hummed recording. Uses Gemini with the user's free key (with Google Search when the free tier
 * allows it); the phone's built-in AI answers text questions when there is no key.
 */
class MusicChat(private val settings: SettingsStore, private val maker: AiPlaylistMaker) {
    private val system = """
        You are the music expert inside a music player app. Answer questions about songs, albums, artists, bands,
        singers, songwriters, producers, release dates, lyrics meaning, genres and music history. Be concise and friendly,
        and answer in the same language the user writes in. If you are not sure about a fact, say so instead of guessing.
        Do not reproduce full song lyrics (a short line is fine).
        When the user sends a recording of someone singing or humming, identify the most likely song, say how confident
        you are, and give up to two alternatives if unsure.
        Whenever your answer is about one specific song, end with a separate last line exactly like:
        SONG: <title> - <artist>
    """.trimIndent()

    suspend fun canHearAudio() = settings.current().geminiKey.isNotBlank()

    suspend fun ask(history: List<ChatMessage>, newText: String, audio: ByteArray? = null, audioMime: String = "audio/aac"): ChatMessage {
        val key = settings.current().geminiKey
        val answer = if (key.isNotBlank()) {
            val body = request(history, newText, audio, audioMime, search = true)
            try { maker.post(key, body) } catch (e: AiPlaylistMaker.GeminiRefused) {
                // Google Search grounding may not be in the free quota: retry without it.
                maker.post(key, request(history, newText, audio, audioMime, search = false))
            }
        } else {
            if (audio != null) throw IOException("Recognising singing needs a free Gemini key (Settings → AI). The phone's built-in AI can't listen to audio.")
            if (maker.onDevice.status() != OnDeviceAi.Status.READY)
                throw IOException("Add a free Gemini key in Settings → AI (or download your phone's built-in AI there).")
            val transcript = (history.takeLast(8).map { (if (it.fromUser) "User: " else "Assistant: ") + it.text } + "User: $newText")
                .joinToString("\n")
            maker.onDevice.generate("$system\n\n$transcript\nAssistant:")
        }
        return parse(answer)
    }

    private fun request(history: List<ChatMessage>, newText: String, audio: ByteArray?, mime: String, search: Boolean): JsonObject = buildJsonObject {
        putJsonObject("system_instruction") { putJsonArray("parts") { add(buildJsonObject { put("text", system) }) } }
        putJsonArray("contents") {
            history.takeLast(16).filter { !it.audio }.forEach { m ->
                add(buildJsonObject {
                    put("role", if (m.fromUser) "user" else "model")
                    putJsonArray("parts") { add(buildJsonObject { put("text", m.text + (m.song?.let { "\nSONG: $it" } ?: "")) }) }
                })
            }
            add(buildJsonObject {
                put("role", "user")
                putJsonArray("parts") {
                    if (audio != null) add(buildJsonObject {
                        putJsonObject("inline_data") {
                            put("mime_type", mime)
                            put("data", Base64.encodeToString(audio, Base64.NO_WRAP))
                        }
                    })
                    add(buildJsonObject { put("text", newText) })
                }
            })
        }
        if (search) putJsonArray("tools") { add(buildJsonObject { putJsonObject("google_search") {} }) }
        putJsonObject("generationConfig") { put("temperature", 0.4) }
    }

    companion object {
        /** Splits off the trailing "SONG: title - artist" line. */
        fun parse(answer: String): ChatMessage {
            val lines = answer.trim().lines()
            val songLine = lines.lastOrNull { it.trim().startsWith("SONG:", ignoreCase = true) }
            val song = songLine?.substringAfter(":")?.trim()?.trim('*', ' ')?.takeIf { it.isNotBlank() }
            val text = lines.filter { it !== songLine }.joinToString("\n").trim()
            return ChatMessage(false, text.ifBlank { song.orEmpty() }, song = song)
        }
    }
}
