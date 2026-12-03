package com.example.stepcounter.cat

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.example.stepcounter.R

/**
 * Sound + haptics for tapping the cat. The purr sound only plays when the phone's ringer
 * is in normal mode (respects silent / vibrate); the vibration always plays.
 */
class CatPurrFeedback(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(1)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()
    private val purrSoundId = soundPool.load(appContext, R.raw.cat_purr, 1)
    private var purrStreamId = 0

    /** Full purr: rumbling vibration + purr sound. */
    fun purr() {
        vibrate(PURR_TIMINGS, PURR_AMPLITUDES)
        if (audioManager.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            if (purrStreamId != 0) soundPool.stop(purrStreamId)
            purrStreamId = soundPool.play(purrSoundId, 0.9f, 0.9f, 1, 0, 1f)
        }
    }

    /** Tiny tick for poking a sleeping cat — no sound, so it stays asleep. */
    fun sleepyTwitch() {
        vibrate(longArrayOf(0, 18), intArrayOf(0, 60))
    }

    fun release() {
        soundPool.release()
    }

    private fun vibrate(timings: LongArray, amplitudes: IntArray) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val effect = if (v.hasAmplitudeControl()) VibrationEffect.createWaveform(timings, amplitudes, -1)
            else VibrationEffect.createWaveform(timings, -1)
            v.vibrate(effect)
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(timings, -1)
        }
    }

    private companion object {
        // ~12 soft pulses that swell and fade, like a purr.
        val PURR_TIMINGS: LongArray
        val PURR_AMPLITUDES: IntArray

        init {
            val pulses = 12
            val t = ArrayList<Long>()
            val a = ArrayList<Int>()
            t += 0L; a += 0
            for (i in 0 until pulses) {
                val swell = kotlin.math.sin(Math.PI * (i + 0.5) / pulses)
                t += 35L; a += (50 + 110 * swell).toInt()
                t += 45L; a += 0
            }
            PURR_TIMINGS = t.toLongArray()
            PURR_AMPLITUDES = a.toIntArray()
        }
    }
}
