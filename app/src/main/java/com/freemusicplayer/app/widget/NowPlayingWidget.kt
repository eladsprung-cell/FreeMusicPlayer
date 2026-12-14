package com.freemusicplayer.app.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionSendBroadcast
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.media3.session.MediaButtonReceiver
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.freemusicplayer.app.MainActivity
import com.freemusicplayer.app.R
import com.freemusicplayer.app.data.model.Track
import java.io.File

/** Home-screen widget: cover, title, artist and previous / play-pause / next buttons. */
class NowPlayingWidget : GlanceAppWidget() {
    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { Content(context, currentState()) }
    }

    @Composable
    private fun Content(context: Context, state: Preferences) {
        val title = state[TITLE] ?: "FreeMusicPlayer"
        val artist = state[ARTIST] ?: "Tap to start listening"
        val playing = state[PLAYING] ?: false
        val artFile = File(context.filesDir, ART_FILE)
        val art: Bitmap? = state[ART_KEY]?.let { if (artFile.exists()) BitmapFactory.decodeFile(artFile.path) else null }
        val white = ColorProvider(Color.White)
        Row(
            GlanceModifier.fillMaxSize().background(Color(0xFF1A1426)).cornerRadius(20.dp).padding(10.dp)
                .clickable(actionStartActivity(Intent(context, MainActivity::class.java).putExtra("open", "now_playing"))),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(GlanceModifier.size(56.dp).cornerRadius(10.dp).background(Color(0xFF2A2140)), contentAlignment = Alignment.Center) {
                if (art != null) Image(ImageProvider(art), contentDescription = null, modifier = GlanceModifier.size(56.dp).cornerRadius(10.dp))
                else Image(ImageProvider(R.drawable.ic_notification), contentDescription = null,
                    modifier = GlanceModifier.size(28.dp), colorFilter = ColorFilter.tint(ColorProvider(Color(0xFFFF6B4A))))
            }
            Spacer(GlanceModifier.width(10.dp))
            Column(GlanceModifier.defaultWeight()) {
                Text(title, maxLines = 1, style = TextStyle(color = white, fontSize = 14.sp, fontWeight = FontWeight.Bold))
                Text(artist, maxLines = 1, style = TextStyle(color = ColorProvider(Color(0xFFB9B0CC)), fontSize = 12.sp))
            }
            Button(context, R.drawable.ic_widget_prev, KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Previous")
            Button(context, if (playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
                if (playing) KeyEvent.KEYCODE_MEDIA_PAUSE else KeyEvent.KEYCODE_MEDIA_PLAY, if (playing) "Pause" else "Play")
            Button(context, R.drawable.ic_widget_next, KeyEvent.KEYCODE_MEDIA_NEXT, "Next")
        }
    }

    @Composable
    private fun Button(context: Context, icon: Int, keyCode: Int, label: String) {
        // Media buttons go through Media3's MediaButtonReceiver, which also starts playback if the app was closed.
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON)
            .setClass(context, MediaButtonReceiver::class.java)
            .setData(Uri.parse("fmp://widget/$keyCode"))
            .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        Image(ImageProvider(icon), contentDescription = label,
            modifier = GlanceModifier.size(40.dp).padding(8.dp).clickable(actionSendBroadcast(intent)),
            colorFilter = ColorFilter.tint(ColorProvider(Color.White)))
    }

    companion object {
        private val TITLE = stringPreferencesKey("title")
        private val ARTIST = stringPreferencesKey("artist")
        private val PLAYING = booleanPreferencesKey("playing")
        private val ART_KEY = stringPreferencesKey("art")
        private const val ART_FILE = "widget_art.png"
        private var lastArt: String? = null

        /** Called by PlaybackService whenever the song or play state changes. */
        suspend fun update(context: Context, track: Track?, playing: Boolean) {
            val ids = runCatching { GlanceAppWidgetManager(context).getGlanceIds(NowPlayingWidget::class.java) }.getOrDefault(emptyList())
            if (ids.isEmpty()) return
            val artUrl = track?.artworkUrl
            if (artUrl != lastArt) {
                lastArt = artUrl
                val file = File(context.filesDir, ART_FILE)
                val bmp = artUrl?.let {
                    runCatching {
                        SingletonImageLoader.get(context).execute(
                            ImageRequest.Builder(context).data(it).size(256).allowHardware(false).build()
                        ).image?.toBitmap()
                    }.getOrNull()
                }
                if (bmp != null) file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) } else file.delete()
            }
            ids.forEach { id ->
                updateAppWidgetState(context, id) { p ->
                    if (track != null) { p[TITLE] = track.title; p[ARTIST] = track.artist.ifBlank { track.source.label } }
                    p[PLAYING] = playing
                    if (artUrl != null) p[ART_KEY] = artUrl else p.remove(ART_KEY)
                }
                NowPlayingWidget().update(context, id)
            }
        }
    }
}

class NowPlayingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NowPlayingWidget()
}
