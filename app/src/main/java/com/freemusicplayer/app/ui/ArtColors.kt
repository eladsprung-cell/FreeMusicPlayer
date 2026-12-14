package com.freemusicplayer.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val cache = object : LinkedHashMap<String, Color>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Color>?) = size > 64
}

/** The dominant, slightly darkened colour of a cover image (animated when the song changes). */
@Composable
fun rememberArtColor(url: String?, fallback: Color): State<Color> {
    val context = LocalContext.current
    var target by remember { mutableStateOf(url?.let { synchronized(cache) { cache[it] } } ?: fallback) }
    LaunchedEffect(url) {
        if (url.isNullOrBlank()) { target = fallback; return@LaunchedEffect }
        synchronized(cache) { cache[url] }?.let { target = it; return@LaunchedEffect }
        val color = withContext(Dispatchers.IO) {
            runCatching {
                val bmp = SingletonImageLoader.get(context).execute(
                    ImageRequest.Builder(context).data(url).size(128).allowHardware(false).build()
                ).image?.toBitmap() ?: return@runCatching null
                val p = Palette.from(bmp).maximumColorCount(16).generate()
                val rgb = (p.vibrantSwatch ?: p.darkVibrantSwatch ?: p.dominantSwatch ?: p.mutedSwatch)?.rgb ?: return@runCatching null
                darken(Color(rgb))
            }.getOrNull()
        }
        if (color != null) { synchronized(cache) { cache[url] = color }; target = color }
    }
    return animateColorAsState(target, tween(700), label = "artColor")
}

/** Keep white text readable on top of the colour. */
private fun darken(c: Color): Color {
    val max = maxOf(c.red, c.green, c.blue)
    val f = if (max > 0.55f) 0.55f / max else 1f
    return Color(c.red * f, c.green * f, c.blue * f, 1f)
}
