package com.example.stepcounter.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.widget.RemoteViews
import com.example.stepcounter.MainActivity
import com.example.stepcounter.R
import com.example.stepcounter.StepCounterApp
import com.example.stepcounter.cat.CatBreed
import com.example.stepcounter.cat.CatMood
import com.example.stepcounter.cat.CatMoods
import com.example.stepcounter.cat.CatPainter
import com.example.stepcounter.cat.CatProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Calendar

/**
 * Home-screen widget showing today's steps against the daily goal, plus the user's cat
 * in its current mood.
 *
 * Live updates are pushed by [com.example.stepcounter.service.StepCounterService] via
 * [update]. [onUpdate] (placement, reboot, and the periodic fallback) reads the latest
 * values straight from the database so the widget is correct even if the service is down.
 * Nobody walks at bedtime, so a daily alarm at [CatMoods.BEDTIME_HOUR] refreshes the widget
 * to put the cat to sleep on time.
 */
class StepWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        scheduleBedtimeRefresh(context)
        refreshFromDatabase(context, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_BEDTIME_REFRESH) {
            scheduleBedtimeRefresh(context)
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, StepWidgetProvider::class.java))
            if (ids.isNotEmpty()) refreshFromDatabase(context, ids)
            return
        }
        super.onReceive(context, intent)
    }

    override fun onDisabled(context: Context) {
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarms.cancel(bedtimeIntent(context))
    }

    private fun refreshFromDatabase(context: Context, appWidgetIds: IntArray) {
        val pending = goAsync()
        val app = context.applicationContext as StepCounterApp
        scope.launch {
            try {
                val steps = app.repository.getStepsForToday().first()?.steps ?: 0
                val goal = app.goalPreferences.userGoalsFlow.first().stepGoal
                val cat = app.goalPreferences.catProfileFlow.first()
                val sinceWake = app.repository.getStepsSince(CatMoods.wakeWindowStart())
                val mood = CatMoods.moodNow(steps, goal, sinceWake)
                render(context, AppWidgetManager.getInstance(context), appWidgetIds, steps, goal, cat, mood)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val ACTION_BEDTIME_REFRESH = "com.example.stepcounter.widget.BEDTIME_REFRESH"
        private const val BEDTIME_WINDOW_MS = 5 * 60 * 1000L
        private const val CAT_BITMAP_PX = 168

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Re-rendering is cheap, but don't churn bitmaps when only the step count changed. */
        private var cachedCat: Pair<CatBreed, CatMood>? = null
        private var cachedBitmap: Bitmap? = null

        /** Pushes fresh values to every placed instance of the widget. No-op if none are placed. */
        fun update(context: Context, steps: Int, goal: Int, cat: CatProfile?, mood: CatMood) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, StepWidgetProvider::class.java))
            if (ids.isEmpty()) return
            render(context, manager, ids, steps, goal, cat, mood)
        }

        /**
         * Asks the launcher to pin the widget to the home screen (shows the system
         * "Add widget" prompt). Returns false when the device/launcher can't do this
         * (API < 26 or unsupported launcher), so the caller can show manual instructions.
         */
        fun requestPin(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
            val manager = AppWidgetManager.getInstance(context)
            if (!manager.isRequestPinAppWidgetSupported) return false
            return manager.requestPinAppWidget(
                ComponentName(context, StepWidgetProvider::class.java),
                null,
                null
            )
        }

        /** Inexact alarm (no exact-alarm permission needed) a few minutes after bedtime. */
        private fun scheduleBedtimeRefresh(context: Context) {
            val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarms.setWindow(
                AlarmManager.RTC,
                CatMoods.nextBedtime(),
                BEDTIME_WINDOW_MS,
                bedtimeIntent(context)
            )
        }

        private fun bedtimeIntent(context: Context): PendingIntent {
            val intent = Intent(context, StepWidgetProvider::class.java).setAction(ACTION_BEDTIME_REFRESH)
            return PendingIntent.getBroadcast(
                context,
                1,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        @Synchronized
        private fun catBitmap(breed: CatBreed, mood: CatMood): Bitmap {
            val key = breed to mood
            cachedBitmap?.let { if (cachedCat == key) return it }
            return CatPainter.renderBitmap(breed, mood, CAT_BITMAP_PX).also {
                cachedCat = key
                cachedBitmap = it
            }
        }

        private fun render(
            context: Context,
            manager: AppWidgetManager,
            ids: IntArray,
            steps: Int,
            goal: Int,
            cat: CatProfile?,
            mood: CatMood
        ) {
            val format = NumberFormat.getIntegerInstance()

            val views = RemoteViews(context.packageName, R.layout.widget_steps).apply {
                setTextViewText(R.id.widget_steps, format.format(steps))
                setTextViewText(
                    R.id.widget_subtitle,
                    when {
                        cat != null && mood == CatMood.ASLEEP ->
                            context.getString(R.string.widget_cat_asleep, cat.name)
                        steps >= goal -> context.getString(R.string.widget_goal_reached)
                        else -> context.getString(R.string.widget_subtitle, format.format(goal))
                    }
                )
                if (cat != null) {
                    setImageViewBitmap(R.id.widget_cat, catBitmap(cat.breed, mood))
                    setViewPadding(R.id.widget_cat, 0, 0, 0, 0)
                    setInt(R.id.widget_cat, "setBackgroundResource", 0)
                    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                    setContentDescription(R.id.widget_cat, CatMoods.caption(cat.name, mood, hour))
                } else {
                    setImageViewResource(R.id.widget_cat, R.drawable.ic_widget_walk)
                }
                setOnClickPendingIntent(R.id.widget_root, openAppIntent(context))
            }
            manager.updateAppWidget(ids, views)
        }

        private fun openAppIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
