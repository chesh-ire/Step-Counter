package com.example.stepcounter.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import com.example.stepcounter.MainActivity
import com.example.stepcounter.R
import com.example.stepcounter.StepCounterApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.NumberFormat

/**
 * Home-screen widget showing today's steps against the daily goal.
 *
 * Live updates are pushed by [com.example.stepcounter.service.StepCounterService] via
 * [update]. [onUpdate] (placement, reboot, and the periodic fallback) reads the latest
 * values straight from the database so the widget is correct even if the service is down.
 */
class StepWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pending = goAsync()
        val app = context.applicationContext as StepCounterApp
        scope.launch {
            try {
                val steps = app.repository.getStepsForToday().first()?.steps ?: 0
                val goal = app.goalPreferences.userGoalsFlow.first().stepGoal
                render(context, appWidgetManager, appWidgetIds, steps, goal)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Pushes fresh values to every placed instance of the widget. No-op if none are placed. */
        fun update(context: Context, steps: Int, goal: Int) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, StepWidgetProvider::class.java))
            if (ids.isEmpty()) return
            render(context, manager, ids, steps, goal)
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

        private fun render(
            context: Context,
            manager: AppWidgetManager,
            ids: IntArray,
            steps: Int,
            goal: Int
        ) {
            val format = NumberFormat.getIntegerInstance()

            val views = RemoteViews(context.packageName, R.layout.widget_steps).apply {
                setTextViewText(R.id.widget_steps, format.format(steps))
                setTextViewText(
                    R.id.widget_subtitle,
                    if (steps >= goal) context.getString(R.string.widget_goal_reached)
                    else context.getString(R.string.widget_subtitle, format.format(goal))
                )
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
