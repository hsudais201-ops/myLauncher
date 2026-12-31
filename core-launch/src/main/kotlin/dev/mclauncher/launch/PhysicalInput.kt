package dev.mclauncher.launch

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import dev.mclauncher.bridge.GameInput

/** Physical keyboard and mouse. */
internal object PhysicalInput {
    /** See [Gamepad.scale]. */
    var scale = 1f

    /** True if the event was a mouse movement, wheel or side button. */
    fun motion(event: MotionEvent): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_MOUSE)) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_MOVE -> GameInput.cursorPos(event.x * scale, event.y * scale)
            MotionEvent.ACTION_SCROLL -> GameInput.scroll(
                event.getAxisValue(MotionEvent.AXIS_HSCROLL), event.getAxisValue(MotionEvent.AXIS_VSCROLL))
            MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE -> {
                val button = when (event.actionButton) {
                    MotionEvent.BUTTON_SECONDARY -> 1
                    MotionEvent.BUTTON_TERTIARY -> 2
                    else -> return true // the primary button also arrives as a touch
                }
                GameInput.mouseButton(button, event.actionMasked == MotionEvent.ACTION_BUTTON_PRESS)
            }
        }
        return true
    }

    /** True if the game took the key. */
    fun key(event: KeyEvent): Boolean {
        // Some devices report a right click as Back as well.
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.isFromSource(InputDevice.SOURCE_MOUSE)) return true
        val key = KeyMap.glfw(event.keyCode) ?: return false
        val down = event.action == KeyEvent.ACTION_DOWN
        GameInput.key(key, down)
        if (down && !event.isCtrlPressed && event.unicodeChar >= 32) GameInput.text(event.unicodeChar)
        return true
    }
}
