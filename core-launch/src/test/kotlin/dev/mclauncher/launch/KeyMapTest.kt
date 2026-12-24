package dev.mclauncher.launch

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyMapTest {
    @Test
    fun mapsToGlfwCodes() {
        assertEquals(87, KeyMap.glfw(KeyEvent.KEYCODE_W))
        assertEquals(49, KeyMap.glfw(KeyEvent.KEYCODE_1))
        assertEquals(294, KeyMap.glfw(KeyEvent.KEYCODE_F5))
        assertEquals(256, KeyMap.glfw(KeyEvent.KEYCODE_BACK))
        assertNull(KeyMap.glfw(KeyEvent.KEYCODE_VOLUME_UP))
    }
}
