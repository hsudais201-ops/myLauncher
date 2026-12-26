package dev.mclauncher.launch

import dev.mclauncher.launch.GamepadMapper.Button
import org.junit.Assert.assertEquals
import org.junit.Test

class GamepadMapperTest {
    private val log = mutableListOf<String>()
    private var grabbed = true
    private val mapper = GamepadMapper(object : GamepadMapper.Output {
        override fun grabbed() = grabbed
        override fun key(key: Int, down: Boolean) { log += "key $key $down" }
        override fun mouse(button: Int, down: Boolean) { log += "mouse $button $down" }
        override fun look(dx: Float, dy: Float) { log += "look ${dx.toInt()} ${dy.toInt()}" }
        override fun pointer(x: Float, y: Float) { log += "pointer ${x.toInt()} ${y.toInt()}" }
        override fun scroll(dy: Float) { log += "scroll ${dy.toInt()}" }
    }).apply { resize(1000, 500) }

    private fun takeLog() = log.toList().also { log.clear() }

    @Test
    fun releaseMatchesThePressEvenIfAMenuOpened() {
        mapper.button(Button.A, true)
        grabbed = false
        mapper.button(Button.A, false)
        assertEquals(listOf("key 32 true", "key 32 false"), takeLog())
    }

    @Test
    fun aButtonHeldTwiceIsPressedOnce() {
        mapper.button(Button.R2, true)
        mapper.button(Button.R2, true)
        mapper.button(Button.R2, false)
        assertEquals(listOf("mouse 0 true", "mouse 0 false"), takeLog())
    }

    @Test
    fun leftStickWalksAndStopsWhenAMenuOpens() {
        mapper.sticks(0f, -1f, 0f, 0f)
        assertEquals(listOf("key 87 true"), takeLog())
        grabbed = false
        mapper.tick(0f)
        assertEquals(listOf("key 87 false"), takeLog())
    }

    @Test
    fun driftIsIgnored() {
        mapper.sticks(0.1f, 0.1f, -0.1f, 0f)
        mapper.tick(1f)
        assertEquals(emptyList<String>(), takeLog())
    }

    @Test
    fun rightStickLooks() {
        mapper.sticks(0f, 0f, 1f, 0f)
        mapper.tick(0.5f)
        assertEquals(listOf("look 350 0"), takeLog())
    }

    @Test
    fun inMenusTheStickMovesAPointerThatStaysOnScreen() {
        grabbed = false
        mapper.sticks(1f, 0f, 0f, 0f)
        mapper.tick(10f)
        mapper.sticks(0f, 0f, 0f, 0f)
        mapper.button(Button.A, true)
        assertEquals(listOf("pointer 1000 250", "pointer 1000 250", "mouse 0 true"), takeLog())
    }

    @Test
    fun releaseAllLetsGo() {
        mapper.button(Button.B, true)
        mapper.sticks(1f, 0f, 0f, 0f)
        takeLog()
        mapper.releaseAll()
        assertEquals(listOf("key 340 false", "key 68 false"), takeLog())
    }

    @Test
    fun aRemappedButtonDoesItsNewFunction() {
        mapper.bindings = GamepadBindings().with(Button.A, GameFunction.ATTACK).with(Button.Y, GameFunction.NOTHING)
        mapper.button(Button.A, true)
        mapper.button(Button.A, false)
        mapper.button(Button.Y, true)
        mapper.button(Button.Y, false)
        assertEquals(listOf("mouse 0 true", "mouse 0 false"), takeLog())
    }

    @Test
    fun menusStillClickAndGoBackAfterRemapping() {
        grabbed = false
        mapper.bindings = GamepadBindings().with(Button.A, GameFunction.NOTHING).with(Button.B, GameFunction.JUMP)
        mapper.button(Button.A, true)
        mapper.button(Button.B, true)
        assertEquals(listOf("pointer 500 250", "mouse 0 true", "key 256 true"), takeLog())
    }

    @Test
    fun bindingsSurviveSavingAndUnknownTextIsSkipped() {
        val changed = GamepadBindings().with(Button.L3, GameFunction.CHAT)
        assertEquals("L3=CHAT", changed.save())
        assertEquals(changed, GamepadBindings.load(changed.save() + ",junk,Z=CHAT,A=FLY"))
        assertEquals("", changed.with(Button.L3, GameFunction.SPRINT).save())
        assertEquals(GamepadBindings(), GamepadBindings.load(""))
    }
}
