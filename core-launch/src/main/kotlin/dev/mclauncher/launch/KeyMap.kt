package dev.mclauncher.launch

import android.view.KeyEvent

/** Android key codes to GLFW key codes, for physical keyboards. */
object KeyMap {
    private val special = mapOf(
        KeyEvent.KEYCODE_SPACE to 32, KeyEvent.KEYCODE_APOSTROPHE to 39, KeyEvent.KEYCODE_COMMA to 44,
        KeyEvent.KEYCODE_MINUS to 45, KeyEvent.KEYCODE_PERIOD to 46, KeyEvent.KEYCODE_SLASH to 47,
        KeyEvent.KEYCODE_SEMICOLON to 59, KeyEvent.KEYCODE_EQUALS to 61, KeyEvent.KEYCODE_LEFT_BRACKET to 91,
        KeyEvent.KEYCODE_BACKSLASH to 92, KeyEvent.KEYCODE_RIGHT_BRACKET to 93, KeyEvent.KEYCODE_GRAVE to 96,
        KeyEvent.KEYCODE_ESCAPE to 256, KeyEvent.KEYCODE_BACK to 256, KeyEvent.KEYCODE_ENTER to 257,
        KeyEvent.KEYCODE_TAB to 258, KeyEvent.KEYCODE_DEL to 259, KeyEvent.KEYCODE_INSERT to 260,
        KeyEvent.KEYCODE_FORWARD_DEL to 261, KeyEvent.KEYCODE_DPAD_RIGHT to 262,
        KeyEvent.KEYCODE_DPAD_LEFT to 263, KeyEvent.KEYCODE_DPAD_DOWN to 264, KeyEvent.KEYCODE_DPAD_UP to 265,
        KeyEvent.KEYCODE_PAGE_UP to 266, KeyEvent.KEYCODE_PAGE_DOWN to 267, KeyEvent.KEYCODE_MOVE_HOME to 268,
        KeyEvent.KEYCODE_MOVE_END to 269, KeyEvent.KEYCODE_CAPS_LOCK to 280,
        KeyEvent.KEYCODE_NUMPAD_ENTER to 335, KeyEvent.KEYCODE_SHIFT_LEFT to 340,
        KeyEvent.KEYCODE_CTRL_LEFT to 341, KeyEvent.KEYCODE_ALT_LEFT to 342,
        KeyEvent.KEYCODE_SHIFT_RIGHT to 344, KeyEvent.KEYCODE_CTRL_RIGHT to 345,
        KeyEvent.KEYCODE_ALT_RIGHT to 346,
    )

    /** Null for keys the game has no use for, such as volume. */
    fun glfw(keyCode: Int): Int? = when (keyCode) {
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> 65 + (keyCode - KeyEvent.KEYCODE_A)
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> 48 + (keyCode - KeyEvent.KEYCODE_0)
        in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> 290 + (keyCode - KeyEvent.KEYCODE_F1)
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> 320 + (keyCode - KeyEvent.KEYCODE_NUMPAD_0)
        else -> special[keyCode]
    }
}
