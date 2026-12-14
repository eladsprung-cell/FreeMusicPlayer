package com.freemusicplayer.app.data

import com.freemusicplayer.app.data.model.GENRES
import com.freemusicplayer.app.data.model.Track
import com.freemusicplayer.app.data.remote.Http
import com.freemusicplayer.app.data.remote.get
import com.freemusicplayer.app.data.remote.list
import com.freemusicplayer.app.data.remote.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

enum class AiEngine { ON_DEVICE, GEMINI_KEY, NONE }

data class AiResult(val title: String, val description: String, val tracks: List<Track>)

/**
 * "Make me a playlist for …" using Google's Gemini API (free tier, no card) with the USER'S OWN
 * key, stored only on their phone. Gemini turns the request into genres, moods and search
 * phrases; the songs themselves always come from the free legal catalogs.
 */
class AiPlaylistMaker(private val settings: SettingsStore, private val catalog: CatalogRepository) {
    private val base = "https://generativelanguage.googleapis.com/v1beta"
    val onDevice = OnDeviceAi()

    suspend fun hasKey() = settings.current().geminiKey.isNotBlank()

    /** Which engine [make] will use right now. */
    suspend fun engine(): AiEngine = when {
        onDevice.status() == OnDeviceAi.Status.READY -> AiEngine.ON_DEVICE
        hasKey() -> AiEngine.GEMINI_KEY
        else -> AiEngine.NONE
    }

    /** Model names change often, so ask Google which Flash models this key can use. */
    private suspend fun model(key: String): String {
        settings.current().geminiModel.takeIf { it.isNotBlank() }?.let { return it }
        val root = Http.getJson("$base/models?pageSize=200", mapOf("x-goog-api-key" to key))
        val usable = root["models"].list().filter { m ->
            m["supportedGenerationMethods"].list().any { it.str() == "generateContent" }
        }.mapNotNull { it["name"].str() }
        val bad = listOf("image", "tts", "audio", "live", "embedding", "vision", "thinking", "exp")
        val pick = usable.filter { n -> "flash" in n && bad.none { it in n } }
            .sortedWith(compareBy<String>({ "preview" in it }, { "lite" in it }).thenByDescending { it })
            .firstOrNull() ?: usable.firstOrNull { "gemini" in it } ?: throw IOException("No Gemini model available for this key")
        settings.setGeminiModel(pick)
        return pick
    }

    private suspend fun ask(key: String, prompt: String): String {
        val body = buildJsonObject {
            putJsonArray("contents") {
                add(buildJsonObject { putJsonArray("parts") { add(buildJsonObject { put("text", prompt) }) } })
            }
            putJsonObject("generationConfig") { put("temperature", 0.9) }
        }
        return post(key, body)
    }

    private val slowClient by lazy {
        Http.client.newBuilder().readTimeout(90, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(120, java.util.concurrent.TimeUnit.SECONDS).build()
    }

    /** Sends a generateContent request with the user's key and returns the answer text. */
    suspend fun post(key: String, body: kotlinx.serialization.json.JsonObject): String = withContext(Dispatchers.IO) {
        val m = model(key)
        val req = Request.Builder().url("$base/$m:generateContent")
            .header("x-goog-api-key", key)
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        slowClient.newCall(req).execute().use { r ->
            val text = r.body.string()
            when (r.code) {
                200 -> {}
                400, 401, 403 -> {
                    if ("API_KEY" in text || "API key" in text) throw IOException("Your Gemini key isn't valid. Check it in Settings → AI.")
                    if ("location" in text.lowercase()) throw IOException("Gemini's free tier isn't available in your country.")
                    throw GeminiRefused(r.code, "Gemini refused the request (HTTP ${r.code}).")
                }
                404 -> { settings.setGeminiModel(""); throw IOException("That AI model was retired — please try again.") }
                429 -> throw GeminiRefused(429, "You've used today's free AI requests. Try again later (the limit resets daily).")
                else -> throw IOException("Gemini error (HTTP ${r.code}).")
            }
            val root = Http.json.parseToJsonElement(text)
            val answer = root["candidates"].list().firstOrNull()["content"]["parts"].list().joinToString("") { it["text"].str().orEmpty() }
            if (answer.isBlank()) throw IOException("Gemini gave no answer. Try rephrasing.")
            answer
        }
    }

    class GeminiRefused(val code: Int, msg: String) : IOException(msg)

    suspend fun make(request: String): AiResult {
        val genres = GENRES.joinToString { it.jamendoTag }
        val audiusGenres = GENRES.mapNotNull { it.audiusGenre }.distinct().joinToString()
        val prompt = """
            You are the DJ of a free music app. Its catalog is independent, Creative-Commons and artist-uploaded
            music (Jamendo, Audius). Famous mainstream / major-label songs are NOT available, so never list them.
            Turn the listener's request into a search plan. Reply with ONLY this JSON, nothing else:
            {"title": "short playlist name", "description": "one friendly sentence",
             "tags": ["up to 5 lowercase genre or mood tags, e.g. $genres"],
             "audius_genres": ["up to 3 of: $audiusGenres"],
             "searches": ["up to 6 short phrases describing sound, mood, instruments or style; independent artist names only if the listener named them"]}
            Listener's request: "${request.replace("\"", "'")}"
        """.trimIndent()
        val answer = when (engine()) {
            AiEngine.ON_DEVICE -> try { onDevice.generate(prompt) } catch (e: Exception) {
                // Fall back to the online key if the phone's AI is busy or fails.
                if (hasKey()) ask(settings.current().geminiKey, prompt) else throw e
            }
            AiEngine.GEMINI_KEY -> ask(settings.current().geminiKey, prompt)
            AiEngine.NONE -> throw IOException(
                if (onDevice.status() == OnDeviceAi.Status.DOWNLOADABLE) "Download your phone's built-in AI in Settings → AI, or add a free Gemini key there."
                else "Your phone has no built-in AI. Add a free Gemini key in Settings → AI.")
        }
        val plan = parsePlan(answer) ?: throw IOException("The AI answer couldn't be read. Please try again.")
        return AiResult(plan.title.ifBlank { request.take(40) }, plan.description, fetch(plan))
    }

    data class Plan(val title: String, val description: String, val tags: List<String>, val audiusGenres: List<String>, val searches: List<String>)

    companion object {
        fun parsePlan(answer: String): Plan? {
            val start = answer.indexOf('{'); val end = answer.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            val o: JsonElement = runCatching { Http.json.parseToJsonElement(answer.substring(start, end + 1)) }.getOrNull() ?: return null
            fun strings(k: String) = o[k].list().mapNotNull { it.str()?.trim() }.filter { it.isNotBlank() }
            return Plan(o["title"].str().orEmpty(), o["description"].str().orEmpty(),
                strings("tags").take(5), strings("audius_genres").take(3), strings("searches").take(6))
        }
    }

    private suspend fun fetch(plan: Plan): List<Track> = supervisorScope {
        val j = catalog.jamendo; val a = catalog.audius
        val jobs = mutableListOf<kotlinx.coroutines.Deferred<List<Track>>>()
        plan.tags.forEach { t -> if (j.configured) jobs += async { runCatching { j.byTag(t.lowercase().replace(" ", ""), 15) }.getOrDefault(emptyList()) } }
        plan.audiusGenres.forEach { g -> jobs += async { runCatching { a.byGenre(g, 15) }.getOrDefault(emptyList()).shuffled().take(10) } }
        plan.searches.forEach { s ->
            jobs += async { runCatching { a.searchTracks(s, 8) }.getOrDefault(emptyList()) }
            if (j.configured) jobs += async { runCatching { j.searchTracks(s, 8) }.getOrDefault(emptyList()) }
        }
        val lists = jobs.awaitAll()
        val out = ArrayList<Track>()
        val max = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until max) for (l in lists) if (i < l.size) out += l[i]
        val result = out.distinctBy { it.mediaId }.filter { !it.isLive }.take(50)
        if (result.isEmpty()) throw IOException("Couldn't find songs for that — try describing a mood or genre.")
        result
    }
}
