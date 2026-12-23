package dev.mclauncher.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ControlLayoutTest {
    @Test fun roundTrip() {
        val layout = ControlLayout.DEFAULT
        val copy = ControlLayout.fromJson(layout.toJson())
        assertEquals(layout.buttons.map { it.key }, copy.buttons.map { it.key })
        assertEquals(layout.buttons[0].x, copy.buttons[0].x, 0.001f)
    }

    @Test fun clampsAndRejects() {
        val out = ControlLayout.fromJson(
            """{"format":1,"buttons":[{"key":"W","x":5,"y":-1,"size":999,"opacity":0,"sticky":false}]}""")
        assertEquals(ControlButton(Key.W, 1f, 0f, 128, 0.1f), out.buttons.single())
        assertThrows(Exception::class.java) { ControlLayout.fromJson("""{"format":2,"buttons":[]}""") }
    }
}
