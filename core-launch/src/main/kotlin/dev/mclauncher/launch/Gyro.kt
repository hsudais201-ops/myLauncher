package dev.mclauncher.launch

import android.app.Activity
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import dev.mclauncher.bridge.GameInput

/** Aiming by turning the phone. Off until the player turns it on. */
internal class Gyro(private val activity: Activity) : SensorEventListener {
    private val sensors = activity.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val preferences = activity.getSharedPreferences("game", Context.MODE_PRIVATE)
    private val levels = listOf(
        R.string.game_gyro_off to 0f, R.string.game_gyro_low to 0.5f,
        R.string.game_gyro_medium to 1f, R.string.game_gyro_high to 2f,
    )
    private var level = preferences.getInt("gyro", 0).coerceIn(levels.indices)
    private var lastTime = 0L
    private var resumed = false

    var invertY = false

    val available get() = sensor != null
    val label get() = activity.getString(R.string.game_gyro, activity.getString(levels[level].first))

    /** Off, low, medium, high, and off again. */
    fun next() {
        level = (level + 1) % levels.size
        preferences.edit().putInt("gyro", level).apply()
        update()
    }

    fun resume() {
        resumed = true
        update()
    }

    fun pause() {
        resumed = false
        update()
    }

    private fun update() {
        sensors.unregisterListener(this)
        lastTime = 0L
        if (resumed && level > 0 && sensor != null) {
            sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val seconds = if (lastTime == 0L) 0f else ((event.timestamp - lastTime) / 1e9f).coerceAtMost(0.1f)
        lastTime = event.timestamp
        // Only while playing: a menu pointer that follows the phone would be a nuisance.
        if (!GameInput.cursorGrabbed()) return
        @Suppress("DEPRECATION") // the replacement needs API 30
        val rotation = activity.windowManager.defaultDisplay.rotation
        val (dx, dy) = gyroLook(event.values[0], event.values[1], rotation, seconds, levels[level].second)
        if (dx != 0f || dy != 0f) GameInput.cursorDelta(dx, if (invertY) -dy else dy)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
