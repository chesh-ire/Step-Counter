package com.example.stepcounter.cat

import java.util.Calendar

/** The five cats a user can adopt. Colours are ARGB ints so both Compose and the widget can use them. */
enum class CatBreed(
    val label: String,
    val suggestedName: String,
    val fur: Int,
    val outline: Int,
    val innerEar: Int,
    val eye: Int,
    val pattern: Pattern,
    val accent: Int = fur,
    val accent2: Int = fur
) {
    GINGER(
        label = "Ginger Tabby", suggestedName = "Biscuit",
        fur = 0xFFF4A340.toInt(), outline = 0xFF7A3E12.toInt(), innerEar = 0xFFF7B7A3.toInt(),
        eye = 0xFF6BBF59.toInt(), pattern = Pattern.STRIPES, accent = 0xFFD9772B.toInt()
    ),
    MIDNIGHT(
        label = "Midnight", suggestedName = "Shadow",
        fur = 0xFF2B2D42.toInt(), outline = 0xFF9CA3C7.toInt(), innerEar = 0xFF8A5A7A.toInt(),
        eye = 0xFFF6C945.toInt(), pattern = Pattern.NONE
    ),
    SNOWBALL(
        label = "Snowball", suggestedName = "Mochi",
        fur = 0xFFF5F3EF.toInt(), outline = 0xFF8C96A8.toInt(), innerEar = 0xFFF7B7C3.toInt(),
        eye = 0xFF5DA9E9.toInt(), pattern = Pattern.NONE
    ),
    SIAMESE(
        label = "Siamese", suggestedName = "Miso",
        fur = 0xFFF1E4CF.toInt(), outline = 0xFF6E5442.toInt(), innerEar = 0xFFD9A79A.toInt(),
        eye = 0xFF4A90E2.toInt(), pattern = Pattern.POINTS, accent = 0xFF5B4235.toInt()
    ),
    CALICO(
        label = "Calico", suggestedName = "Pumpkin",
        fur = 0xFFFBF7F0.toInt(), outline = 0xFF6E5A48.toInt(), innerEar = 0xFFF7B7A3.toInt(),
        eye = 0xFF7CB65A.toInt(), pattern = Pattern.PATCHES,
        accent = 0xFFE8913A.toInt(), accent2 = 0xFF3A3A3A.toInt()
    );

    enum class Pattern { NONE, STRIPES, POINTS, PATCHES }

    companion object {
        fun fromId(id: String?): CatBreed? = entries.firstOrNull { it.name == id }
    }
}

enum class CatMood { ASLEEP, BORED, CONTENT, HAPPY, ECSTATIC }

data class CatProfile(val breed: CatBreed, val name: String)

/**
 * Single source of truth for how the cat feels. Shared by the dashboard gauge and the
 * home-screen widget so they can never disagree.
 *
 * - Bedtime is [BEDTIME_HOUR]:00. The cat stays asleep overnight no matter what.
 * - From [WAKE_WINDOW_START_HOUR]:00 it wakes once the user has walked [WAKE_STEPS] steps
 *   (steps before that hour are ignored, so a 2am bathroom trip doesn't wake it).
 * - Once awake, its mood follows progress towards the daily step goal.
 */
object CatMoods {
    const val BEDTIME_HOUR = 23
    const val WAKE_WINDOW_START_HOUR = 5
    const val WAKE_STEPS = 30

    fun moodFor(steps: Int, goal: Int, stepsSinceWakeWindow: Int, hourOfDay: Int): CatMood {
        if (hourOfDay >= BEDTIME_HOUR || hourOfDay < WAKE_WINDOW_START_HOUR) return CatMood.ASLEEP
        if (stepsSinceWakeWindow < WAKE_STEPS) return CatMood.ASLEEP
        val progress = if (goal > 0) steps.toFloat() / goal else 0f
        return when {
            progress < 0.25f -> CatMood.BORED
            progress < 0.60f -> CatMood.CONTENT
            progress < 1.00f -> CatMood.HAPPY
            else -> CatMood.ECSTATIC
        }
    }

    fun moodNow(steps: Int, goal: Int, stepsSinceWakeWindow: Int, now: Long = System.currentTimeMillis()): CatMood {
        val hour = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
        return moodFor(steps, goal, stepsSinceWakeWindow, hour)
    }

    fun caption(name: String, mood: CatMood, hourOfDay: Int): String = when (mood) {
        CatMood.ASLEEP ->
            if (hourOfDay >= BEDTIME_HOUR || hourOfDay < WAKE_WINDOW_START_HOUR) "$name is fast asleep 💤"
            else "$name is still asleep. Walk to wake $name up!"
        CatMood.BORED -> "$name is bored… let's go for a walk?"
        CatMood.CONTENT -> "$name is feeling content"
        CatMood.HAPPY -> "$name is happy! Almost there"
        CatMood.ECSTATIC -> "$name is over the moon! 🎉"
    }

    /** Start of today's wake window ([WAKE_WINDOW_START_HOUR]:00) in epoch millis. */
    fun wakeWindowStart(now: Long = System.currentTimeMillis()): Long =
        Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, WAKE_WINDOW_START_HOUR)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    /** Next [BEDTIME_HOUR]:00 strictly after [now]. */
    fun nextBedtime(now: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, BEDTIME_HOUR)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }
}
