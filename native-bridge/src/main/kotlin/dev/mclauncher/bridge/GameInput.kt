package dev.mclauncher.bridge

import android.view.Surface

/** Feeds the surface and input into libglfw.so. Use only in the :game process. */
object GameInput {
    init { System.loadLibrary("glfw") }

    external fun setSurface(surface: Surface?, width: Int, height: Int)
    external fun key(key: Int, down: Boolean)
    external fun text(codepoint: Int)
    external fun mouseButton(button: Int, down: Boolean)
    external fun cursorPos(x: Float, y: Float)
    external fun cursorDelta(dx: Float, dy: Float)
    external fun scroll(dx: Float, dy: Float)
    external fun requestClose()
    external fun cursorGrabbed(): Boolean

    /** Pictures the game has shown since it started. */
    external fun frames(): Int

    /** Blocks until Escape is pressed. 0 means the graphics layer works. */
    external fun runSelfTest(): Int
}
