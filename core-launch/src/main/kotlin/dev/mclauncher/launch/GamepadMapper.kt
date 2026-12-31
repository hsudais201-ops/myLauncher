package dev.mclauncher.launch

import kotlin.math.hypot
import kotlin.math.min

/**
 * Turns a gamepad into keyboard and mouse input, which is all Minecraft Java understands.
 * In the world (cursor captured) the left stick walks and the right stick looks. In menus the
 * left stick moves a pointer and the right stick scrolls.
 */
class GamepadMapper(private val output: Output) {
    /** What the buttons do in the world. Change it only while nothing is held. */
    var bindings = GamepadBindings()

    /** 1 is normal; for both the menu pointer and aiming. */
    var speedFactor = 1f
    var invertY = false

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
            val speed = height * LOOK_HEIGHTS_PER_SECOND * seconds * hypot(rightX, rightY) * speedFactor
            if (speed > 0f) output.look(rightX * speed, rightY * speed * if (invertY) -1 else 1)
            return
        }
        val speed = width * POINTER_WIDTHS_PER_SECOND * seconds * hypot(leftX, leftY) * speedFactor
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

    private fun action(button: Button, grabbed: Boolean): Action? {
        // In menus A, B and X always click and go back, so no remapping can lock the player out.
        if (!grabbed) when (button) {
            Button.A -> return Click(0)
            Button.B -> return Press(256) // Escape
            Button.X -> return Click(1)
            else -> Unit
        }
        return when (val function = bindings[button]) {
            GameFunction.NOTHING -> null
            GameFunction.ATTACK -> Click(0)
            GameFunction.USE -> Click(1)
            GameFunction.PREVIOUS_SLOT -> Wheel(1f)
            GameFunction.NEXT_SLOT -> Wheel(-1f)
            else -> Press(function.key)
        }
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
