package dev.mclauncher.launch

import android.view.Surface
import org.junit.Assert.assertEquals
import org.junit.Test

class GyroLookTest {
    @Test
    fun turningLeftOrUpMovesTheViewThatWay() {
        // Landscape with the top of the phone to the left: the device's x axis points up.
        val (left, _) = gyroLook(1f, 0f, Surface.ROTATION_90, 1f, 1f)
        assertEquals(-382f, left, 0.01f)
        val (_, up) = gyroLook(0f, -1f, Surface.ROTATION_90, 1f, 1f)
        assertEquals(-382f, up, 0.01f)
    }

    @Test
    fun theOtherLandscapeGivesTheSameResultForTheSameMovement() {
        assertEquals(
            gyroLook(1f, -0.5f, Surface.ROTATION_90, 0.5f, 2f),
            gyroLook(-1f, 0.5f, Surface.ROTATION_270, 0.5f, 2f),
        )
    }

    @Test
    fun noiseIsIgnored() {
        val (dx, dy) = gyroLook(0.01f, -0.01f, Surface.ROTATION_90, 1f, 1f)
        assertEquals(0f, dx, 0f)
        assertEquals(0f, dy, 0f)
    }
}
