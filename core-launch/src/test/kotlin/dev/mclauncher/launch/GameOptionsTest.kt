package dev.mclauncher.launch

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameOptionsTest {
    @Test fun findsHotbarSlots() {
        // 1920 by 1080 is drawn at GUI scale 4: the hotbar is 728 pixels wide, starting at 596.
        assertEquals(0, hotbarSlot(600f, 1070f, 1920, 1080, 0))
        assertEquals(4, hotbarSlot(960f, 1070f, 1920, 1080, 0))
        assertEquals(8, hotbarSlot(1320f, 1000f, 1920, 1080, 0))
        assertNull(hotbarSlot(590f, 1070f, 1920, 1080, 0))
        assertNull(hotbarSlot(960f, 980f, 1920, 1080, 0))
        // A chosen scale of 2 makes it half the size.
        assertNull(hotbarSlot(600f, 1070f, 1920, 1080, 2))
        assertEquals(0, hotbarSlot(780f, 1070f, 1920, 1080, 2))
    }

    @Test fun joystickWalksInEightDirections() {
        assertEquals(emptySet<Direction>(), joystickDirections(5f, 5f, 100f))
        assertEquals(setOf(Direction.FORWARD), joystickDirections(0f, -80f, 100f))
        assertEquals(setOf(Direction.BACK), joystickDirections(0f, 80f, 100f))
        assertEquals(setOf(Direction.LEFT), joystickDirections(-80f, 0f, 100f))
        assertEquals(setOf(Direction.RIGHT), joystickDirections(80f, 0f, 100f))
        assertEquals(setOf(Direction.FORWARD, Direction.RIGHT), joystickDirections(60f, -60f, 100f))
        assertEquals(setOf(Direction.BACK, Direction.LEFT), joystickDirections(-60f, 60f, 100f))
    }

    @Test fun addsUpPlayTime() {
        val dir = Files.createTempDirectory("mcl").toFile()
        assertEquals(0, PlayTime.seconds(dir))
        PlayTime.add(dir, 30)
        PlayTime.add(dir, 45)
        assertEquals(75, PlayTime.seconds(dir))
    }
}
