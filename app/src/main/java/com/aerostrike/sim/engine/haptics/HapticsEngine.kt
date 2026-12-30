package com.aerostrike.sim.engine.haptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.aerostrike.sim.core.engine.HapticEvent
import com.aerostrike.sim.core.engine.SimulationEngine

/**
 * Tactile hardware vibration manager using Android VibrationEffect waveforms.
 * Honors Settings -> Haptic Feedback toggle cleanly.
 */
class HapticsEngine(
    context: Context,
    private val engine: SimulationEngine
) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private var lastBuffetMs = 0L

    fun pollEvents() {
        val v = vibrator ?: return
        if (!v.hasVibrator() || !engine.settings.hapticFeedback) {
            engine.hapticEvents.clear()
            return
        }
        while (true) {
            val ev = engine.hapticEvents.poll() ?: break
            when (ev) {
                HapticEvent.GunTick -> pulse(v, 14L, 95)
                HapticEvent.CannonKick -> waveform(v, longArrayOf(0, 48, 22, 26), intArrayOf(0, 235, 0, 120))
                HapticEvent.BombRelease -> pulse(v, 36L, 155)
                is HapticEvent.ExplosionRumble -> {
                    val amp = (60 + ev.intensity * 195f).toInt().coerceIn(40, 255)
                    val dur = (70 + ev.intensity * 190f).toLong().coerceIn(60L, 280L)
                    waveform(v, longArrayOf(0, dur, 20, dur / 2), intArrayOf(0, amp, 0, amp / 2))
                }
                HapticEvent.HitImpact -> waveform(v, longArrayOf(0, 35, 18, 45), intArrayOf(0, 220, 0, 175))
                HapticEvent.ArmDoubleClick -> waveform(v, longArrayOf(0, 18, 36, 20), intArrayOf(0, 150, 0, 190))
                HapticEvent.KillPulse -> pulse(v, 44L, 185)
            }
        }

        // Subtle continuous airframe buffet on stall or Vortex Ring State
        val snap = engine.latestSnapshot
        val now = System.currentTimeMillis()
        if (snap != null && !engine.paused && !engine.hangarPreview && (snap.stalling || snap.vortexRingActive)) {
            if (now - lastBuffetMs > 180L) {
                pulse(v, 22L, 72)
                lastBuffetMs = now
            }
        }
    }

    private fun pulse(v: Vibrator, ms: Long, amplitude: Int) {
        try {
            v.vibrate(VibrationEffect.createOneShot(ms, amplitude.coerceIn(1, 255)))
        } catch (_: Throwable) {}
    }

    private fun waveform(v: Vibrator, timings: LongArray, amps: IntArray) {
        try {
            v.vibrate(VibrationEffect.createWaveform(timings, amps, -1))
        } catch (_: Throwable) {}
    }
}
