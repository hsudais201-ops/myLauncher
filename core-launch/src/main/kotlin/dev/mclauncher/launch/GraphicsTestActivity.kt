package dev.mclauncher.launch

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.os.Process
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import dev.mclauncher.bridge.GameInput
import kotlin.concurrent.thread

/** Checks the surface, OpenGL ES and input path on a device, without Java or the game. */
class GraphicsTestActivity : Activity(), SurfaceHolder.Callback {

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val view = SurfaceView(this)
        view.holder.addCallback(this)
        view.setOnTouchListener { _, event -> touch(event) }
        setContentView(view)
        @Suppress("DEPRECATION") // the replacement needs API 30
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        Toast.makeText(this, "Touch to move the square. Back ends the test.", Toast.LENGTH_LONG).show()
        if (running) return
        running = true
        thread(name = "graphics-test") {
            val result = GameInput.runSelfTest()
            Log.i("MCJVM", "graphics self test returned $result")
            runOnUiThread {
                if (result != 0) {
                    Toast.makeText(applicationContext, "Graphics test failed: $result", Toast.LENGTH_LONG).show()
                }
                finish()
                Process.killProcess(Process.myPid())
            }
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        GameInput.setSurface(holder.surface, width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) = GameInput.setSurface(null, 0, 0)

    private fun touch(event: MotionEvent): Boolean {
        GameInput.cursorPos(event.x, event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> GameInput.mouseButton(0, true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> GameInput.mouseButton(0, false)
        }
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_MOUSE)) return super.onGenericMotionEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_MOVE -> GameInput.cursorPos(event.x, event.y)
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

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Some devices report a right click as Back as well.
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.isFromSource(InputDevice.SOURCE_MOUSE)) return true
        val key = KeyMap.glfw(event.keyCode) ?: return super.dispatchKeyEvent(event)
        val down = event.action == KeyEvent.ACTION_DOWN
        GameInput.key(key, down)
        if (down && !event.isCtrlPressed && event.unicodeChar >= 32) GameInput.text(event.unicodeChar)
        return true
    }

    override fun onDestroy() {
        if (isFinishing) GameInput.requestClose()
        super.onDestroy()
    }

    private companion object {
        var running = false
    }
}
