package com.example.stepcounter.notification

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.example.stepcounter.MainActivity
import com.example.stepcounter.R
import com.example.stepcounter.StepCounterApp

/**
 * Posts a playful "someone just overtook you" notification so the live leaderboard
 * feels like a real race even when the app is in the background.
 */
class OvertakeNotifier(private val context: Context) {

    @SuppressLint("MissingPermission")
    fun notifyOvertaken(rivalName: String) {
        if (QuietHours.isActive()) return

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            rivalName.hashCode(),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, StepCounterApp.ALERT_CHANNEL_ID)
            .setContentTitle("$rivalName overtook you")
            .setContentText("Get up and walk")
            .setSmallIcon(R.drawable.placeholder)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .build()

        // One slot per rival so simultaneous overtakes don't clobber each other,
        // but repeated overtakes by the same rival just refresh their notification.
        notificationManager.notify(BASE_NOTIFICATION_ID + (rivalName.hashCode() and 0xFFFF), notification)
    }

    companion object {
        private const val BASE_NOTIFICATION_ID = 2000
    }
}
