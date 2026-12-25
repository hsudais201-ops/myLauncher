package dev.mclauncher.launch

import org.junit.Assert.assertEquals
import org.junit.Test

class TouchGesturesTest {
    private val events = mutableListOf<String>()
    private val gestures = TouchGestures(object : TouchGestures.Mouse {
        override fun move(x: Float, y: Float) { events += "move ${x.toInt()},${y.toInt()}" }
        override fun look(dx: Float, dy: Float) { events += "look ${dx.toInt()},${dy.toInt()}" }
        override fun button(button: Int, down: Boolean) { events += "button $button $down" }
    }, slop = 10f)

    @Test fun clicksInMenus() {
        gestures.down(5f, 6f, 0, cursorCaptured = false)
        gestures.up(1000)
        assertEquals(listOf("move 5,6", "button 0 true", "button 0 false"), events)
    }

    @Test fun tapUsesInTheWorld() {
        gestures.down(5f, 5f, 0, cursorCaptured = true)
        gestures.up(100)
        assertEquals(listOf("button 1 true", "button 1 false"), events)
    }

    @Test fun holdingAttacksUntilReleased() {
        gestures.down(5f, 5f, 0, cursorCaptured = true)
        gestures.hold()
        gestures.move(50f, 5f) // looking around while mining
        gestures.up(2000)
        assertEquals(listOf("button 0 true", "look 45,0", "button 0 false"), events)
    }

    @Test fun draggingOnlyLooks() {
        gestures.down(0f, 0f, 0, cursorCaptured = true)
        gestures.move(30f, 0f)
        gestures.hold()
        gestures.up(100)
        assertEquals(listOf("look 30,0"), events)
    }

    @Test fun cancelDoesNotClick() {
        gestures.down(0f, 0f, 0, cursorCaptured = true)
        gestures.cancel()
        gestures.up(10)
        assertEquals(emptyList<String>(), events)
    }
}
