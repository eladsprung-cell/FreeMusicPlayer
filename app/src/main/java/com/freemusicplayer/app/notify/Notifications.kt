package com.freemusicplayer.app.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.freemusicplayer.app.MainActivity
import com.freemusicplayer.app.R

object Notifications {
    const val CH_DOWNLOADS = "downloads"
    const val CH_EPISODES = "episodes"
    const val CH_UPDATES = "updates"
    const val CH_ANNOUNCEMENTS = "announcements"
    const val CH_RELEASES = "releases"

    const val EXTRA_OPEN = "open"   // deep-link target inside the app

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(listOf(
            NotificationChannel(CH_DOWNLOADS, "Downloads", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(CH_EPISODES, "New podcast episodes", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_UPDATES, "App updates", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_ANNOUNCEMENTS, "Announcements", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_RELEASES, "New releases from artists you follow", NotificationManager.IMPORTANCE_DEFAULT),
        ))
    }

    fun canPost(context: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun openAppIntent(context: Context, open: String?): PendingIntent {
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            open?.let { putExtra(EXTRA_OPEN, it) }
        }
        return PendingIntent.getActivity(context, (open ?: "").hashCode(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun post(context: Context, channel: String, id: Int, title: String, text: String, open: String? = null) {
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context, open))
            .build()
        try { NotificationManagerCompat.from(context).notify(id, n) } catch (_: SecurityException) {}
    }
}
