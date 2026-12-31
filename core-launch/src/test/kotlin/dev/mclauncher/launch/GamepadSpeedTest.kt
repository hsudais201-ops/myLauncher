package dev.mclauncher.launch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GamepadSpeedTest {
    private fun aim(speed: Float, invert: Boolean): Float {
        var down = 0f
        val mapper = GamepadMapper(object : GamepadMapper.Output {
            override fun grabbed() = true
            override fun key(key: Int, down: Boolean) = Unit
            override fun mouse(button: Int, down: Boolean) = Unit
            override fun look(dx: Float, dy: Float) { down += dy }
            override fun pointer(x: Float, y: Float) = Unit
            override fun scroll(dy: Float) = Unit
        })
        mapper.speedFactor = speed
        mapper.invertY = invert
        mapper.resize(1000, 500)
        mapper.sticks(0f, 0f, 0f, 1f)
        mapper.tick(0.1f)
        return down
    }

    @Test fun speedScalesAimingAndInvertReversesIt() {
        val normal = aim(1f, false)
        assertTrue(normal > 0f)
        assertEquals(normal * 2, aim(2f, false), 0.01f)
        assertEquals(-normal, aim(1f, true), 0.01f)
    }
}
