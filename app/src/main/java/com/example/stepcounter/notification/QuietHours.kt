package com.example.stepcounter.notification

import java.util.Calendar

/** No alert notifications between 11pm and 7am (device local time). */
object QuietHours {
    private const val START_HOUR = 23
    private const val END_HOUR = 7

    fun isActive(now: Calendar = Calendar.getInstance()): Boolean {
        val hour = now.get(Calendar.HOUR_OF_DAY)
        return hour >= START_HOUR || hour < END_HOUR
    }
}
