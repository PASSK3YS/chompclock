
package net.colfer.chompclock

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat

internal object FastNotification {
    const val END_FAST = "net.colfer.chompclock.END_FAST_NOTIFICATION"
    private const val CHANNEL = "active_fast"
    private const val ID = 45

    fun permitted(context: Context): Boolean = Build.VERSION.SDK_INT < 33 ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun show(context: Context, end: Long) {
        if (!permitted(context)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Active fasting timer", NotificationManager.IMPORTANCE_LOW))
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        fun open(action: String?) = Intent(context, MainActivity::class.java)
            .setAction(action)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val openApp = PendingIntent.getActivity(context, 1, open(null), flags)
        val endFast = PendingIntent.getActivity(context, 2, open(END_FAST), flags)
        val counting = end > System.currentTimeMillis()
        val notice = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(if (counting) "Fast in progress" else "Fasting target reached")
            .setContentText(if (counting) "Tap to see your fasting timer" else "Open Chomp Clock to save your fast")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(openApp)
            .addAction(0, "End fast", endFast)
        if (counting) notice.setWhen(end).setUsesChronometer(true).setChronometerCountDown(true).setShowWhen(true)
        else notice.setShowWhen(false)
        manager.notify(ID, notice.build())
    }

    fun cancel(context: Context) { context.getSystemService(NotificationManager::class.java).cancel(ID) }
}
