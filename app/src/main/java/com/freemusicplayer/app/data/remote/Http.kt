package com.freemusicplayer.app.data.remote

import android.content.Context
import com.freemusicplayer.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET
import retrofit2.http.HeaderMap
import retrofit2.http.Url
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Shared HTTP stack. One OkHttp client (with disk cache) is used for APIs, images and audio. */
object Http {
    val userAgent = "FreeMusicPlayer/${BuildConfig.VERSION_NAME} (Android)"

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    @Volatile private var _client: OkHttpClient? = null
    val client: OkHttpClient get() = _client ?: error("Http.init not called")

    /** Retrofit service with dynamic URLs: every source builds its own URL and reads a JSON tree. */
    interface JsonApi {
        @GET suspend fun get(@Url url: String, @HeaderMap headers: Map<String, String>): JsonElement
    }

    @Volatile private var _api: JsonApi? = null

    fun init(context: Context) {
        if (_client != null) return
        _client = OkHttpClient.Builder()
            .cache(Cache(File(context.cacheDir, "http"), 30L * 1024 * 1024))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .addInterceptor { chain ->
                val req = chain.request()
                val b = req.newBuilder()
                if (req.header("User-Agent") == null) b.header("User-Agent", userAgent)
                chain.proceed(b.build())
            }
            .build()
        _api = Retrofit.Builder()
            .baseUrl("https://localhost/")
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(JsonApi::class.java)
    }

    /** GET a URL and parse it as a JSON tree. Throws IOException with a readable message. */
    suspend fun getJson(url: String, headers: Map<String, String> = emptyMap()): JsonElement =
        try {
            _api!!.get(url, headers)
        } catch (e: retrofit2.HttpException) {
            throw IOException("HTTP ${e.code()}")
        }

    suspend fun getText(url: String, headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                resp.body.string()
            }
        }
}

// ---- Tiny helpers for defensive JSON reading (APIs change; never crash on a missing field) ----
fun JsonElement?.obj(): JsonObject? = this as? JsonObject
fun JsonElement?.arr(): JsonArray? = this as? JsonArray
operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)
fun JsonElement?.str(): String? = when (this) {
    null, is JsonNull -> null
    is JsonPrimitive -> contentOrNull?.takeIf { it.isNotBlank() }
    else -> null
}
fun JsonElement?.long(): Long? = (this as? JsonPrimitive)?.let {
    it.contentOrNull?.toDoubleOrNull()?.toLong()
}
fun JsonElement?.bool(): Boolean = (this as? JsonPrimitive)?.let {
    when (it.contentOrNull?.lowercase()) { "true", "1" -> true; else -> false }
} ?: false
fun JsonElement?.list(): List<JsonElement> = (this as? JsonArray)?.toList() ?: emptyList()
