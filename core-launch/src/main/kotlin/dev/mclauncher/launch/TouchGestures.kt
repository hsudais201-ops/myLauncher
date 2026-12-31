package dev.mclauncher.launch

/**
 * Turns one finger on the game picture into mouse input. In menus the finger is the pointer.
 * In the world (cursor captured) dragging looks around, a tap uses or places, and holding
 * still attacks or mines.
 */
class TouchGestures(private val mouse: Mouse, private val slop: Float) {
    interface Mouse {
        fun move(x: Float, y: Float)
        fun look(dx: Float, dy: Float)
        fun button(button: Int, down: Boolean)
    }

    private var active = false
    private var looking = false
    private var moved = false
    private var holding = false
    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var startTime = 0L

    fun down(x: Float, y: Float, time: Long, cursorCaptured: Boolean) {
        active = true
        looking = cursorCaptured
        moved = false
        holding = false
        startX = x
        startY = y
        lastX = x
        lastY = y
        startTime = time
        if (!looking) {
            mouse.move(x, y)
            mouse.button(LEFT, true)
        }
    }

    fun move(x: Float, y: Float) {
        if (!active) return
        if (looking) {
            mouse.look(x - lastX, y - lastY)
            if (kotlin.math.hypot(x - startX, y - startY) > slop) moved = true
        } else {
            mouse.move(x, y)
        }
        lastX = x
        lastY = y
    }

    /** Call a moment after [down]; the game screen lets the player choose how long. */
    fun hold() {
        if (active && looking && !moved && !holding) {
            holding = true
            mouse.button(LEFT, true)
        }
    }

    fun up(time: Long) {
        if (!active) return
        if (!looking || holding) {
            mouse.button(LEFT, false)
        } else if (!moved && time - startTime < TAP_MILLIS) {
            mouse.button(RIGHT, true)
            mouse.button(RIGHT, false)
        }
        active = false
    }

    /** The system took the touch away: release what is held and do not count a tap. */
    fun cancel() {
        if (active && (!looking || holding)) mouse.button(LEFT, false)
        active = false
    }

    companion object {
        const val TAP_MILLIS = 250L
        const val LEFT = 0
        const val RIGHT = 1
    }
}
