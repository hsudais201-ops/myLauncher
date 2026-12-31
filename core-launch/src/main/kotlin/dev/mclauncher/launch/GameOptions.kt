package dev.mclauncher.launch

import java.io.File
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Settings of the game screen, the same for every instance. */
data class GameOptions(
    val resolution: Int = 100, // percent of the screen's pixels
    val sensitivity: Int = 100, // percent, for looking around by dragging
    val joystick: Boolean = false, // instead of the W, A, S and D buttons
    val hotbarTap: Boolean = true,
    val showFps: Boolean = false,
    val useCutout: Boolean = false, // draw beside the camera notch
    val sustainedPerformance: Boolean = false,
    val vibrate: Boolean = false, // when a touch button is pressed
    val holdMillis: Int = 350, // how long a finger rests before it mines or attacks
    val controllerSpeed: Int = 100, // percent, for a gamepad's pointer and aiming
    val invertY: Boolean = false, // aiming up and down reversed: finger, gamepad and gyroscope
) {
    fun clamped() = copy(resolution = resolution.coerceIn(25, 100), sensitivity = sensitivity.coerceIn(25, 300),
        holdMillis = holdMillis.coerceIn(250, 1000),
        controllerSpeed = controllerSpeed.coerceIn(25, 300))
}

/**
 * The hotbar slot (0 to 8) under a touch at [x], [y] on a picture of [width] by [height] pixels,
 * or null. [guiScale] is the game's own option, 0 for automatic; the sizes follow how the game
 * lays out its interface.
 */
fun hotbarSlot(x: Float, y: Float, width: Int, height: Int, guiScale: Int): Int? {
    var scale = 1
    while (scale != guiScale && scale < width && scale < height &&
        width / (scale + 1) >= 320 && height / (scale + 1) >= 240
    ) scale++
    val left = (width / scale / 2 - 91) * scale
    if (y < height - 22 * scale || y > height || x < left || x >= left + 182 * scale) return null
    return ((x - left - scale) / (20 * scale)).toInt().coerceIn(0, 8)
}

/** The game's GUI scale from its options file; 0 (automatic) if it has not saved one. */
fun guiScale(gameDir: File): Int = runCatching {
    File(gameDir, "options.txt").useLines { lines ->
        lines.firstOrNull { it.startsWith("guiScale:") }?.substringAfter(':')?.trim()?.toInt()
    }
}.getOrNull() ?: 0

enum class Direction { FORWARD, LEFT, BACK, RIGHT }

/** What a stick pushed by [dx], [dy] (down is positive) walks towards, in eight directions. */
fun joystickDirections(dx: Float, dy: Float, radius: Float): Set<Direction> {
    if (hypot(dx, dy) < radius * 0.25f) return emptySet()
    // 0 is right, counted anticlockwise in eighths of a turn.
    val eighth = (atan2(-dy, dx) / (Math.PI / 4)).roundToInt().mod(8)
    return buildSet {
        if (eighth in 1..3) add(Direction.FORWARD)
        if (eighth in 3..5) add(Direction.LEFT)
        if (eighth in 5..7) add(Direction.BACK)
        if (eighth == 7 || eighth <= 1) add(Direction.RIGHT)
    }
}

/** Seconds an instance has been on screen, kept beside its game folder. */
object PlayTime {
    private fun file(instanceDir: File) = File(instanceDir, "playtime")

    fun seconds(instanceDir: File): Long =
        runCatching { file(instanceDir).readText().trim().toLong() }.getOrDefault(0L).coerceAtLeast(0)

    fun add(instanceDir: File, seconds: Long) {
        if (seconds > 0 && instanceDir.isDirectory) {
            file(instanceDir).writeText((seconds(instanceDir) + seconds).toString())
        }
    }
}
