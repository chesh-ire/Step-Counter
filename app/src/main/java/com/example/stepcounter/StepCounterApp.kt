package com.example.stepcounter

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.stepcounter.data.local.AppDatabase
import com.example.stepcounter.data.preferences.GoalPreferences
import com.example.stepcounter.data.repository.FriendsRepository
import com.example.stepcounter.data.repository.HealthRepository
import com.example.stepcounter.notification.OvertakeNotifier
import com.example.stepcounter.worker.NudgeWorker
import java.util.concurrent.TimeUnit

class StepCounterApp : Application() {

    private val database by lazy { AppDatabase.getDatabase(this) }
    val repository by lazy {
        HealthRepository(
            database.stepDao(),
            database.waterDao(),
            database.calorieDao(),
            database.weightDao(),
            database.foodDao(),
            database.workoutDao()
        )
    }
    val goalPreferences by lazy { GoalPreferences(this) }
    val friendsRepository by lazy { FriendsRepository() }
    val overtakeNotifier by lazy { OvertakeNotifier(this) }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        scheduleNudges()
    }

    private fun scheduleNudges() {
        val nudgeRequest = PeriodicWorkRequestBuilder<NudgeWorker>(1, TimeUnit.HOURS)
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "hourly_nudge",
            ExistingPeriodicWorkPolicy.KEEP,
            nudgeRequest
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager: NotificationManager =
                getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            // Default channel: ongoing step-counting service notification (quiet).
            val mainChannel = NotificationChannel(
                CHANNEL_ID,
                "Step Counter Notifications",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifications for step counting and nudges"
            }

            // High-importance channel: time-sensitive leaderboard alerts that should
            // pop up as a heads-up. Importance is fixed at creation time, so these alerts
            // live on their own channel instead of trying (and failing) to raise CHANNEL_ID.
            val alertChannel = NotificationChannel(
                ALERT_CHANNEL_ID,
                "Leaderboard Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Heads-up alerts when a friend overtakes you"
                enableVibration(true)
            }

            notificationManager.createNotificationChannel(mainChannel)
            notificationManager.createNotificationChannel(alertChannel)
        }
    }

    companion object {
        const val CHANNEL_ID = "step_counter_channel"
        const val ALERT_CHANNEL_ID = "step_alerts_channel"
    }
}
