package com.aerostrike.sim.engine.input

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * Optional smoothed accelerometer/gravity tilt provider for Gyro control schemes.
 */
class GyroInputProvider(context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accel = sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    @Volatile var tiltPitch: Float = 0f
        private set
    @Volatile var tiltRoll: Float = 0f
        private set

    private var active = false
    private var baseX = 0f
    private var baseY = 0f
    private var calibrated = false

    fun start() {
        if (active || accel == null) return
        active = true
        calibrated = false
        sensorManager?.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        if (!active) return
        active = false
        sensorManager?.unregisterListener(this)
    }

    fun recenter() {
        calibrated = false
    }

    override fun onSensorChanged(event: SensorEvent?) {
        val ev = event ?: return
        // Landscape sensor mapping: values[0] ~ pitch forward/back, values[1] ~ roll left/right
        if (!calibrated) {
            baseX = ev.values[0]
            baseY = ev.values[1]
            calibrated = true
        }
        val rawPitch = ((ev.values[0] - baseX) / 4.2f).coerceIn(-1f, 1f)
        val rawRoll = ((ev.values[1] - baseY) / 4.2f).coerceIn(-1f, 1f)
        tiltPitch += (rawPitch - tiltPitch) * 0.22f
        tiltRoll += (rawRoll - tiltRoll) * 0.22f
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
