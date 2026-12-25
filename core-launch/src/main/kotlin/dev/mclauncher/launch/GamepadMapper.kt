package dev.mclauncher.launch

import kotlin.math.hypot
import kotlin.math.min

/**
 * Turns a gamepad into keyboard and mouse input, which is all Minecraft Java understands.
 * In the world (cursor captured) the left stick walks and the right stick looks. In menus the
 * left stick moves a pointer and the right stick scrolls.
 */
class GamepadMapper(private val output: Output) {
    interface Output {
        fun grabbed(): Boolean
        fun key(key: Int, down: Boolean)
        fun mouse(button: Int, down: Boolean)
        fun look(dx: Float, dy: Float)
        fun pointer(x: Float, y: Float)
        fun scroll(dy: Float)
    }

    enum class Button { A, B, X, Y, L1, R1, L2, R2, L3, START, SELECT, UP, DOWN, LEFT, RIGHT }

    private sealed interface Action
    private data class Press(val key: Int) : Action
    private data class Click(val button: Int) : Action
    private data class Wheel(val dy: Float) : Action

    // What each held button did when pressed, so its release matches even if a menu opened since.
    private val held = mutableMapOf<Button, Action>()
    private val walking = mutableSetOf<Int>()
    private var leftX = 0f
    private var leftY = 0f
    private var rightX = 0f
    private var rightY = 0f
    private var width = 0f
    private var height = 0f
    private var x = 0f
    private var y = 0f
    private var scrolled = 0f

    /** True while a stick is pushed, so [tick] has work to do. */
    val moving: Boolean get() = listOf(leftX, leftY, rightX, rightY).any { it != 0f }

    fun resize(newWidth: Int, newHeight: Int) {
        width = newWidth.toFloat()
        height = newHeight.toFloat()
        x = width / 2
        y = height / 2
    }

    /** The pointer was moved by something else, such as a finger. */
    fun pointerAt(newX: Float, newY: Float) {
        x = newX
        y = newY
    }

    fun button(button: Button, down: Boolean) {
        if (down) {
            if (button in held) return
            val action = action(button, output.grabbed()) ?: return
            held[button] = action
            // Clicks land where the pointer is, even if the game has not seen it move yet.
            if (action is Click && !output.grabbed()) output.pointer(x, y)
            send(action, true)
        } else {
            send(held.remove(button) ?: return, false)
        }
    }

    fun sticks(lx: Float, ly: Float, rx: Float, ry: Float) {
        val left = deadzone(lx, ly)
        val right = deadzone(rx, ry)
        leftX = left.first
        leftY = left.second
        rightX = right.first
        rightY = right.second
        walk()
    }

    /** Call once per frame while [moving]. */
    fun tick(seconds: Float) {
        walk()
        if (output.grabbed()) {
            val speed = height * LOOK_HEIGHTS_PER_SECOND * seconds * hypot(rightX, rightY)
            if (speed > 0f) output.look(rightX * speed, rightY * speed)
            return
        }
        val speed = width * POINTER_WIDTHS_PER_SECOND * seconds * hypot(leftX, leftY)
        if (speed > 0f) {
            x = (x + leftX * speed).coerceIn(0f, width)
            y = (y + leftY * speed).coerceIn(0f, height)
            output.pointer(x, y)
        }
        scrolled -= rightY * SCROLL_PER_SECOND * seconds
        val steps = scrolled.toInt()
        if (steps != 0) {
            scrolled -= steps
            output.scroll(steps.toFloat())
        }
    }

    fun releaseAll() {
        held.values.toList().forEach { send(it, false) }
        held.clear()
        sticks(0f, 0f, 0f, 0f)
    }

    private fun walk() {
        val wanted = mutableSetOf<Int>()
        if (output.grabbed()) {
            if (leftY < -WALK) wanted += 87 // W
            if (leftY > WALK) wanted += 83 // S
            if (leftX < -WALK) wanted += 65 // A
            if (leftX > WALK) wanted += 68 // D
        }
        (walking - wanted).forEach { output.key(it, false) }
        (wanted - walking).forEach { output.key(it, true) }
        walking.clear()
        walking.addAll(wanted)
    }

    private fun action(button: Button, grabbed: Boolean): Action? = when (button) {
        Button.A -> if (grabbed) Press(32) else Click(0) // jump
        Button.B -> Press(if (grabbed) 340 else 256) // sneak, or Escape
        Button.X -> if (grabbed) Press(70) else Click(1) // swap hands
        Button.Y -> Press(69) // inventory
        Button.L1 -> Wheel(1f) // previous hotbar slot
        Button.R1 -> Wheel(-1f)
        Button.L2 -> Click(1) // use
        Button.R2 -> Click(0) // attack
        Button.L3 -> Press(341) // sprint
        Button.START -> Press(256)
        Button.SELECT -> Press(258) // player list
        Button.UP -> Press(294) // F5, camera
        Button.DOWN -> Press(81) // drop
        Button.LEFT -> Press(292) // F3
        Button.RIGHT -> Press(84) // chat
    }

    private fun send(action: Action, down: Boolean) {
        when (action) {
            is Press -> output.key(action.key, down)
            is Click -> output.mouse(action.button, down)
            is Wheel -> if (down) output.scroll(action.dy)
        }
    }

    /** Ignores stick drift, and starts from zero just outside it. */
    private fun deadzone(x: Float, y: Float): Pair<Float, Float> {
        val length = hypot(x, y)
        if (length <= DEADZONE) return 0f to 0f
        val scale = min(1f, (length - DEADZONE) / (1 - DEADZONE)) / length
        return x * scale to y * scale
    }

    private companion object {
        const val DEADZONE = 0.18f
        const val WALK = 0.3f
        const val LOOK_HEIGHTS_PER_SECOND = 1.4f
        const val POINTER_WIDTHS_PER_SECOND = 0.6f
        const val SCROLL_PER_SECOND = 8f
    }
}
