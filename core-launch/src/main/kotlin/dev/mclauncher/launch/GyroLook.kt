package dev.mclauncher.launch

import android.view.Surface
import kotlin.math.abs

/** Mouse pixels per radian that turn the view as far as the phone, at Minecraft's default sensitivity. */
private const val PIXELS_PER_RADIAN = 382f

/** Slower than this (radians per second) is sensor noise. */
private const val NOISE = 0.02f

/**
 * Mouse movement for a gyroscope reading. [rateX] and [rateY] are about the device's own axes, so
 * [rotation] (a Surface.ROTATION_ value) says which way they point on screen.
 */
internal fun gyroLook(rateX: Float, rateY: Float, rotation: Int, seconds: Float, sensitivity: Float): Pair<Float, Float> {
    // Turning rates about the screen's "right" and "up" directions.
    val (right, up) = when (rotation) {
        Surface.ROTATION_90 -> -rateY to rateX
        Surface.ROTATION_180 -> -rateX to -rateY
        Surface.ROTATION_270 -> rateY to -rateX
        else -> rateX to rateY
    }
    val scale = PIXELS_PER_RADIAN * sensitivity * seconds
    fun pixels(rate: Float) = if (abs(rate) < NOISE) 0f else -rate * scale
    return pixels(up) to pixels(right)
}
