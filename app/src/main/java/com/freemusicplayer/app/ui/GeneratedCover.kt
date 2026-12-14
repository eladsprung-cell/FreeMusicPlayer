package com.freemusicplayer.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

private val PALETTES = listOf(
    0xFFFF6B4A to 0xFF8B3DFF, 0xFF00B4D8 to 0xFF3A0CA3, 0xFFFFB703 to 0xFFFB5607, 0xFF06D6A0 to 0xFF118AB2,
    0xFFEF476F to 0xFF7209B7, 0xFF8338EC to 0xFF3A86FF, 0xFFF72585 to 0xFF4361EE, 0xFF2EC4B6 to 0xFF011627,
    0xFFE76F51 to 0xFF264653, 0xFF9D4EDD to 0xFF10002B, 0xFFFF9F1C to 0xFFCB4154, 0xFF43AA8B to 0xFF277DA1,
    0xFFB5179E to 0xFF480CA8, 0xFFF94144 to 0xFF577590, 0xFF52B788 to 0xFF081C15, 0xFFFFCB77 to 0xFF17C3B2,
)

/**
 * A cover for items that have no picture: colours, pattern and title are derived from the
 * title, so every song or playlist gets its own recognisable "art".
 */
@Composable
fun GeneratedCover(seed: String, icon: ImageVector, modifier: Modifier = Modifier) {
    val h = remember(seed) { abs(seed.hashCode()) }
    val (a, b) = PALETTES[h % PALETTES.size]
    val pattern = (h / 7) % 4
    val words = remember(seed) {
        seed.replace(Regex("[^\\p{L}\\p{N} ]"), " ").split(" ").filter { it.isNotBlank() }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val big = maxWidth >= 96.dp
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.linearGradient(listOf(Color(a), Color(b)), Offset.Zero, Offset(size.width, size.height)))
            val w = size.width
            val light = Color.White.copy(alpha = 0.16f)
            when (pattern) {
                0 -> for (i in 1..4) drawCircle(light, radius = w * 0.18f * i, center = Offset(w * 0.85f, w * 0.15f), style = Stroke(w * 0.025f))
                1 -> { drawCircle(light, w * 0.45f, Offset(w * 0.9f, w * 0.95f)); drawCircle(light, w * 0.25f, Offset(w * 0.1f, w * 0.1f)) }
                2 -> for (i in 0..6) drawLine(light, Offset(w * (i * 0.25f - 0.5f), w), Offset(w * (i * 0.25f + 0.2f), 0f), strokeWidth = w * 0.05f)
                else -> for (i in 0..5) {
                    val bar = w * (0.15f + ((h shr i) % 5) * 0.12f)
                    drawRect(light, Offset(w * (0.1f + i * 0.14f), w - bar), androidx.compose.ui.geometry.Size(w * 0.08f, bar))
                }
            }
        }
        if (big && words.isNotEmpty()) {
            Text(
                words.take(4).joinToString(" "),
                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
                color = Color.White, fontWeight = FontWeight.Black, maxLines = 3, overflow = TextOverflow.Ellipsis,
                fontSize = (maxWidth.value / 8).coerceIn(14f, 30f).sp, lineHeight = (maxWidth.value / 7).coerceIn(16f, 34f).sp,
            )
        } else if (words.isNotEmpty()) {
            Text(words.take(2).joinToString("") { it.take(1).uppercase() }, Modifier.align(Alignment.Center),
                color = Color.White, fontWeight = FontWeight.Black, fontSize = (maxWidth.value / 2.6f).sp)
        } else Icon(icon, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.align(Alignment.Center).padding(maxWidth / 4))
    }
}
