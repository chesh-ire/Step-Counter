package com.example.stepcounter.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.stepcounter.MainActivity
import com.example.stepcounter.R
import com.example.stepcounter.StepCounterApp
import com.example.stepcounter.cat.CatMoods
import com.example.stepcounter.cat.CatProfile
import com.example.stepcounter.data.preferences.FriendIdentity
import com.example.stepcounter.data.local.entities.CalorieType
import com.example.stepcounter.widget.StepWidgetProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.Calendar

class StepCounterService : Service(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var stepSensor: Sensor? = null
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private var initialStepCount = -1
    private var currentDaySteps = 0
    private var stepsAtStartOfHour = -1
    private var lastUpdateDate = -1L
    private var currentHour = -1

    private var caloriesAccumulator = 0.0

    /** Today's step count, mirrored here so the Firebase sync can observe it. */
    private val daySteps = MutableStateFlow<Int?>(null)

    private val midnightReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_DATE_CHANGED || intent?.action == Intent.ACTION_TIME_CHANGED) {
                checkAndResetSteps()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        // Prefer the wake-up step counter: a non-wake-up sensor buffers steps while the
        // screen is off and only delivers them when the CPU next wakes, which leaves
        // lastActivityTimestamp stale and makes the idle nudge fire while the user is
        // actually walking. Fall back to the standard sensor if no wake-up variant exists.
        stepSensor = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER, true)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)

        if (stepSensor != null) {
            // Allow batching for up to 5 minutes so screen-off walking is still reported
            // promptly enough for the idle check, without waking the CPU on every step.
            val maxReportLatencyUs = 5 * 60 * 1_000_000
            sensorManager.registerListener(
                this,
                stepSensor,
                SensorManager.SENSOR_DELAY_NORMAL,
                maxReportLatencyUs
            )
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
        }
        registerReceiver(midnightReceiver, filter)

        startForeground(NOTIFICATION_ID, createNotification())
        
        serviceScope.launch {
            val repository = (application as StepCounterApp).repository
            val todayEntry = repository.getStepsForToday().first()
            currentDaySteps = todayEntry?.steps ?: 0
            lastUpdateDate = getStartOfDay()
            currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            daySteps.value = currentDaySteps
        }

        startFriendsSync()
        startWidgetSync()
    }

    /** Keep the home-screen widget in step with the live count, the goal, and the cat. */
    private fun startWidgetSync() {
        val app = application as StepCounterApp
        serviceScope.launch {
            combine(
                daySteps.filterNotNull(),
                app.goalPreferences.userGoalsFlow.map { it.stepGoal },
                app.goalPreferences.catProfileFlow
            ) { steps, goal, cat -> Triple(steps, goal, cat) }
                .distinctUntilChanged()
                .conflate()
                .collect { (steps, goal, cat) ->
                    val sinceWake = app.repository.getStepsSince(CatMoods.wakeWindowStart())
                    val mood = CatMoods.moodNow(steps, goal, sinceWake)
                    StepWidgetProvider.update(this@StepCounterService, steps, goal, cat, mood)
                    delay(WIDGET_UPDATE_INTERVAL_MS)
                }
        }
    }

    /**
     * Keep my steps published to Firebase while the app is in the background. Without
     * this, friends only saw my steps when I opened the UI (MainViewModel was the only
     * publisher), so I showed 0 on their leaderboard all day.
     *
     * Throttled: publish the latest value, then wait [PUBLISH_INTERVAL_MS]; anything that
     * arrives during the wait is conflated into a single publish afterwards.
     */
    private fun startFriendsSync() {
        val app = application as StepCounterApp
        val friends = app.friendsRepository
        if (!friends.isAvailable) return
        serviceScope.launch {
            // Make sure an identity exists even if the UI has never been opened.
            app.goalPreferences.ensureFriendIdentity()
            combine(
                app.goalPreferences.friendIdentityFlow.filterNotNull(),
                daySteps.filterNotNull(),
                app.goalPreferences.userGoalsFlow.map { it.stepGoal },
                app.goalPreferences.catProfileFlow
            ) { identity, steps, goal, cat -> FriendsSnapshot(identity, steps, goal, cat) }
                .distinctUntilChanged()
                .conflate()
                .collect { (identity, steps, goal, cat) ->
                    val mood = cat?.let {
                        val sinceWake = app.repository.getStepsSince(CatMoods.wakeWindowStart())
                        CatMoods.moodNow(steps, goal, sinceWake)
                    }
                    friends.publishProfile(
                        id = identity.userId,
                        name = identity.displayName,
                        code = identity.friendCode,
                        steps = steps,
                        goal = goal,
                        cat = cat,
                        catMood = mood
                    )
                    delay(PUBLISH_INTERVAL_MS)
                }
        }
    }

    private fun getStartOfDay(): Long {
        val calendar = Calendar.getInstance()
        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }

    private fun checkAndResetSteps() {
        val now = Calendar.getInstance()
        val today = getStartOfDay()
        val hour = now.get(Calendar.HOUR_OF_DAY)

        if (lastUpdateDate != -1L && today > lastUpdateDate) {
            currentDaySteps = 0
            daySteps.value = 0
            initialStepCount = -1
            stepsAtStartOfHour = -1
            lastUpdateDate = today
            currentHour = hour
        } else if (hour != currentHour) {
            // New hour started, reset hourly baseline
            stepsAtStartOfHour = -1
            currentHour = hour
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type == Sensor.TYPE_STEP_COUNTER) {
            checkAndResetSteps()
            val totalStepsSinceBoot = event.values[0].toInt()

            if (initialStepCount == -1) {
                initialStepCount = totalStepsSinceBoot
            }
            
            if (stepsAtStartOfHour == -1) {
                stepsAtStartOfHour = totalStepsSinceBoot
            }

            val stepsSinceLastChange = totalStepsSinceBoot - initialStepCount
            val stepsInCurrentHour = totalStepsSinceBoot - stepsAtStartOfHour
            
            initialStepCount = totalStepsSinceBoot
            
            if (stepsSinceLastChange > 0) {
                currentDaySteps += stepsSinceLastChange
                daySteps.value = currentDaySteps
                updateDatabase(currentDaySteps, stepsSinceLastChange, stepsInCurrentHour)
                
                serviceScope.launch {
                    val app = application as StepCounterApp
                    app.goalPreferences.updateLastActivityTimestamp(System.currentTimeMillis())
                }
            }
        }
    }

    private fun updateDatabase(totalSteps: Int, deltaSteps: Int, stepsInHour: Int) {
        serviceScope.launch {
            val repository = (application as StepCounterApp).repository
            repository.updateSteps(totalSteps)
            repository.updateHourlySteps(stepsInHour)

            // Accumulate fractional calories and only commit whole numbers, carrying
            // the remainder forward. Avoids truncating every small step delta to 0.
            caloriesAccumulator += deltaSteps * CALORIES_PER_STEP
            val caloriesBurned = caloriesAccumulator.toInt()
            if (caloriesBurned > 0) {
                repository.addCalorie(caloriesBurned, CalorieType.BURNED)
                caloriesAccumulator -= caloriesBurned
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotification(): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, StepCounterApp.CHANNEL_ID)
            .setContentTitle("Step Counter Active")
            .setContentText("Counting your steps in real-time...")
            .setSmallIcon(R.drawable.placeholder)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(midnightReceiver)
        sensorManager.unregisterListener(this)
        serviceScope.cancel()
    }

    private data class FriendsSnapshot(
        val identity: FriendIdentity,
        val steps: Int,
        val goal: Int,
        val cat: CatProfile?
    )

    companion object {
        private const val NOTIFICATION_ID = 1
        private const val CALORIES_PER_STEP = 0.04
        private const val PUBLISH_INTERVAL_MS = 30_000L
        private const val WIDGET_UPDATE_INTERVAL_MS = 5_000L
    }
}
