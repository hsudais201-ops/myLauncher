package dev.mclauncher.launch

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

/** Frames per second over the last minute, one bar a second, scaled to the best of them. */
internal class FrameChart(context: Context) : View(context) {
    private val values = IntArray(SECONDS)
    private val paint = Paint().apply { color = Color.argb(150, 120, 255, 120) }

    fun add(frames: Int) {
        values.copyInto(values, 0, 1)
        values[SECONDS - 1] = frames.coerceAtLeast(0)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val top = maxOf(30, values.max())
        val bar = width.toFloat() / SECONDS
        values.forEachIndexed { index, value ->
            canvas.drawRect(index * bar, height - height * value.toFloat() / top, (index + 1) * bar, height.toFloat(), paint)
        }
    }

    private companion object {
        const val SECONDS = 60
    }
}
