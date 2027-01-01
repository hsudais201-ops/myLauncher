package dev.mclauncher.launch

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Choreographer
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import dev.mclauncher.bridge.GameInput
import dev.mclauncher.launch.GamepadMapper.Button
import java.io.File
import kotlin.math.roundToInt

/**
 * Reads gamepad events for a [GamepadMapper] and draws the menu pointer: Android has no mouse
 * pointer of its own to show.
 */
internal class Gamepad(context: Context) : Choreographer.FrameCallback {
    private val dot = (14 * context.resources.displayMetrics.density).roundToInt()

    /** Add this over the game picture. */
    private val picture = File(context.filesDir, "pointer").takeIf { it.isFile }
        ?.let { BitmapFactory.decodeFile(it.path) }

    // The dot points with its middle, a chosen picture with its top-left corner, like a mouse arrow.
    private val size = if (picture == null) dot else dot * 2
    private val hotspot = if (picture == null) dot / 2f else 0f

    val pointer = ImageView(context).apply {
        layoutParams = FrameLayout.LayoutParams(size, size)
        if (picture != null) setImageBitmap(picture)
        else background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
            setStroke(3, Color.BLACK)
        }
        visibility = View.GONE
    }

    /** Screen pixels to picture pixels, when the game draws below the screen's resolution. */
    var scale = 1f

    private val mapper = GamepadMapper(object : GamepadMapper.Output {
        override fun grabbed() = GameInput.cursorGrabbed()
        override fun key(key: Int, down: Boolean) = GameInput.key(key, down)
        override fun mouse(button: Int, down: Boolean) = GameInput.mouseButton(button, down)
        override fun look(dx: Float, dy: Float) = GameInput.cursorDelta(dx, dy)
        override fun scroll(dy: Float) = GameInput.scroll(0f, dy)
        override fun pointer(x: Float, y: Float) {
            GameInput.cursorPos(x, y)
            pointer.translationX = x / scale - hotspot
            pointer.translationY = y / scale - hotspot
            pointer.visibility = View.VISIBLE
            schedule() // to hide it again once the menu closes
        }
    })
    private val preferences = context.getSharedPreferences("gamepad", Context.MODE_PRIVATE)
    private var scheduled = false
    private var lastFrame = 0L
    private var hatX = 0f
    private var hatY = 0f

    init {
        mapper.bindings = GamepadBindings.load(preferences.getString("bindings", "").orEmpty())
    }

    fun aiming(speedPercent: Int, invertY: Boolean) {
        mapper.speedFactor = speedPercent / 100f
        mapper.invertY = invertY
    }

    var bindings: GamepadBindings
        get() = mapper.bindings
        set(value) {
            mapper.releaseAll()
            mapper.bindings = value
            preferences.edit().putString("bindings", value.save()).apply()
        }

    fun resize(width: Int, height: Int) = mapper.resize(width, height)

    /** A finger took over. */
    fun touched(x: Float, y: Float) {
        mapper.pointerAt(x, y)
        pointer.visibility = View.GONE
    }

    fun key(event: KeyEvent): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_GAMEPAD) && !event.isFromSource(InputDevice.SOURCE_JOYSTICK)) {
            return false
        }
        val button = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> Button.A
            KeyEvent.KEYCODE_BUTTON_B -> Button.B
            KeyEvent.KEYCODE_BUTTON_X -> Button.X
            KeyEvent.KEYCODE_BUTTON_Y -> Button.Y
            KeyEvent.KEYCODE_BUTTON_L1 -> Button.L1
            KeyEvent.KEYCODE_BUTTON_R1 -> Button.R1
            KeyEvent.KEYCODE_BUTTON_L2 -> Button.L2
            KeyEvent.KEYCODE_BUTTON_R2 -> Button.R2
            KeyEvent.KEYCODE_BUTTON_THUMBL -> Button.L3
            KeyEvent.KEYCODE_BUTTON_START -> Button.START
            KeyEvent.KEYCODE_BUTTON_SELECT -> Button.SELECT
            KeyEvent.KEYCODE_DPAD_UP -> Button.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> Button.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> Button.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> Button.RIGHT
            else -> return false
        }
        mapper.button(button, event.action == KeyEvent.ACTION_DOWN)
        return true
    }

    fun motion(event: MotionEvent): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK) || event.actionMasked != MotionEvent.ACTION_MOVE) {
            return false
        }
        mapper.sticks(
            event.getAxisValue(MotionEvent.AXIS_X), event.getAxisValue(MotionEvent.AXIS_Y),
            event.getAxisValue(MotionEvent.AXIS_Z), event.getAxisValue(MotionEvent.AXIS_RZ),
        )
        // Triggers and the direction pad are axes on many gamepads.
        trigger(Button.L2, event, MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE)
        trigger(Button.R2, event, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS)
        val newX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val newY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        if (newX != hatX) {
            mapper.button(Button.LEFT, newX < -0.5f)
            mapper.button(Button.RIGHT, newX > 0.5f)
            hatX = newX
        }
        if (newY != hatY) {
            mapper.button(Button.UP, newY < -0.5f)
            mapper.button(Button.DOWN, newY > 0.5f)
            hatY = newY
        }
        if (mapper.moving) schedule()
        return true
    }

    fun releaseAll() = mapper.releaseAll()

    private fun trigger(button: Button, event: MotionEvent, axis: Int, other: Int) {
        mapper.button(button, maxOf(event.getAxisValue(axis), event.getAxisValue(other)) > 0.4f)
    }

    private fun schedule() {
        if (scheduled) return
        scheduled = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        scheduled = false
        // The first frame after a pause counts as one 60 Hz frame.
        val seconds = if (lastFrame == 0L) 1f / 60 else ((frameTimeNanos - lastFrame) / 1e9f).coerceAtMost(0.1f)
        mapper.tick(seconds)
        if (GameInput.cursorGrabbed()) pointer.visibility = View.GONE
        if (mapper.moving || pointer.visibility == View.VISIBLE) {
            lastFrame = frameTimeNanos
            schedule()
        } else {
            lastFrame = 0L
        }
    }
}
