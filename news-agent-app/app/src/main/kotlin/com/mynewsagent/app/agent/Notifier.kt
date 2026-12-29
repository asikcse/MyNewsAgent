package com.mynewsagent.app.agent

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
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
import com.mynewsagent.app.MainActivity
import com.mynewsagent.app.R
import com.mynewsagent.app.data.NewsDao
import com.mynewsagent.app.data.SettingsState

class Notifier(private val context: Context, private val dao: NewsDao) {
    init {
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(MATCHES, "New matches", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Articles that match your interests" },
                NotificationChannel(DOWNLOADS, "Model download", NotificationManager.IMPORTANCE_LOW),
            ),
        )
    }

    fun allowed(): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    /** One notification per check. During quiet hours matches wait for the next check after they end. */
    @SuppressLint("MissingPermission")
    suspend fun newMatches(settings: SettingsState, hour: Int) {
        if (settings.isQuiet(hour)) return
        val items = if (settings.notify) dao.toNotify(settings.notifyMinPriority) else emptyList()
        dao.markNotified()
        if (items.isEmpty() || !allowed()) return
        val top = items.first()
        val builder = NotificationCompat.Builder(context, MATCHES)
            .setSmallIcon(R.drawable.ic_notification)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(open(top.url.takeIf { items.size == 1 }))
        if (items.size == 1) {
            builder.setContentTitle(top.title).setContentText(top.why ?: top.publisher)
                .setStyle(NotificationCompat.BigTextStyle().bigText("${top.publisher}\n${top.why.orEmpty()}".trim()))
        } else {
            val style = NotificationCompat.InboxStyle()
            items.take(5).forEach { style.addLine("${it.publisher}: ${it.title}") }
            if (items.size > 5) style.setSummaryText("and ${items.size - 5} more")
            builder.setContentTitle("${items.size} new articles match your interests").setContentText(top.title).setStyle(style).setNumber(items.size)
        }
        NotificationManagerCompat.from(context).notify(MATCHES_ID, builder.build())
    }

    fun download(percent: Int): Notification = NotificationCompat.Builder(context, DOWNLOADS)
        .setSmallIcon(R.drawable.ic_notification).setContentTitle("Downloading the summary model")
        .setProgress(100, percent, percent == 0).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open(null)).build()

    private fun open(url: String?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (url != null) intent.putExtra(MainActivity.ARTICLE, url)
        return PendingIntent.getActivity(context, url?.hashCode() ?: 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    companion object { const val MATCHES = "matches"; const val DOWNLOADS = "downloads"; const val MATCHES_ID = 1; const val DOWNLOAD_ID = 2 }
}
