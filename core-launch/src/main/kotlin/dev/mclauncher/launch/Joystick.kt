package dev.mclauncher.launch

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import dev.mclauncher.bridge.GameInput
import dev.mclauncher.input.Key
import kotlin.math.hypot

/** A round stick that holds W, A, S and D. */
@SuppressLint("ViewConstructor")
internal class Joystick(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var knobX = 0f
    private var knobY = 0f
    private var held = emptySet<Direction>()

    override fun onDraw(canvas: Canvas) {
        val radius = width / 2f
        paint.color = Color.DKGRAY
        paint.alpha = 110
        canvas.drawCircle(radius, radius, radius, paint)
        paint.color = Color.WHITE
        paint.alpha = 160
        canvas.drawCircle(radius + knobX, radius + knobY, radius / 3, paint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val radius = width / 2f
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                val dx = event.x - radius
                val dy = event.y - radius
                val length = hypot(dx, dy)
                val limit = if (length > radius) radius / length else 1f
                knobX = dx * limit
                knobY = dy * limit
                hold(joystickDirections(dx, dy, radius))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                knobX = 0f
                knobY = 0f
                hold(emptySet())
            }
        }
        invalidate()
        return true
    }

    private fun hold(directions: Set<Direction>) {
        (held - directions).forEach { GameInput.key(it.key.code, false) }
        (directions - held).forEach { GameInput.key(it.key.code, true) }
        held = directions
    }

    private val Direction.key get() = when (this) {
        Direction.FORWARD -> Key.W
        Direction.LEFT -> Key.A
        Direction.BACK -> Key.S
        Direction.RIGHT -> Key.D
    }
}
