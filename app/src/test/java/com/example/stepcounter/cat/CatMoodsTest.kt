package com.example.stepcounter.cat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class CatMoodsTest {

    private val goal = 10_000

    @Test
    fun asleepAtAndAfterBedtimeRegardlessOfSteps() {
        assertEquals(CatMood.ASLEEP, CatMoods.moodFor(20_000, goal, 20_000, hourOfDay = 23))
    }

    @Test
    fun asleepBeforeFiveAmEvenWhenWalking() {
        assertEquals(CatMood.ASLEEP, CatMoods.moodFor(500, goal, 500, hourOfDay = 2))
        assertEquals(CatMood.ASLEEP, CatMoods.moodFor(500, goal, 500, hourOfDay = 4))
    }

    @Test
    fun staysAsleepAfterFiveUntilUserWalks() {
        assertEquals(CatMood.ASLEEP, CatMoods.moodFor(0, goal, 0, hourOfDay = 9))
        // Steps taken at 2am count toward the day but don't wake the cat.
        assertEquals(CatMood.ASLEEP, CatMoods.moodFor(400, goal, CatMoods.WAKE_STEPS - 1, hourOfDay = 9))
    }

    @Test
    fun wakesOnceThresholdWalkedAfterFive() {
        assertEquals(CatMood.BORED, CatMoods.moodFor(CatMoods.WAKE_STEPS, goal, CatMoods.WAKE_STEPS, hourOfDay = 5))
    }

    @Test
    fun moodFollowsGoalProgress() {
        fun mood(steps: Int) = CatMoods.moodFor(steps, goal, steps, hourOfDay = 14)
        assertEquals(CatMood.BORED, mood(2_499))
        assertEquals(CatMood.CONTENT, mood(2_500))
        assertEquals(CatMood.CONTENT, mood(5_999))
        assertEquals(CatMood.HAPPY, mood(6_000))
        assertEquals(CatMood.HAPPY, mood(9_999))
        assertEquals(CatMood.ECSTATIC, mood(10_000))
        assertEquals(CatMood.ECSTATIC, mood(25_000))
    }

    @Test
    fun zeroGoalDoesNotCrash() {
        assertEquals(CatMood.BORED, CatMoods.moodFor(100, 0, 100, hourOfDay = 12))
    }

    @Test
    fun nextBedtimeIsLaterTodayOrTomorrowAt23() {
        val noon = Calendar.getInstance().apply {
            set(2026, Calendar.JUNE, 1, 12, 0, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val bed = Calendar.getInstance().apply { timeInMillis = CatMoods.nextBedtime(noon) }
        assertEquals(23, bed.get(Calendar.HOUR_OF_DAY))
        assertEquals(1, bed.get(Calendar.DAY_OF_MONTH))

        val lateNight = noon + 11 * 60 * 60 * 1000L + 30 * 60 * 1000L // 23:30
        val nextBed = CatMoods.nextBedtime(lateNight)
        assertTrue(nextBed > lateNight)
        assertEquals(2, Calendar.getInstance().apply { timeInMillis = nextBed }.get(Calendar.DAY_OF_MONTH))
    }
}
