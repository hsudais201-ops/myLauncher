package dev.mclauncher.launch

import android.app.ActivityManager
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.system.Os
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.mclauncher.auth.LocalSkinServer
import dev.mclauncher.auth.SkinStore
import dev.mclauncher.bridge.GameInput
import dev.mclauncher.bridge.NativeJvm
import dev.mclauncher.input.ControlButton
import dev.mclauncher.input.Key
import dev.mclauncher.input.LayoutStore
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/** Everything the :game process needs to start the game. */
class GameStart(
    val javaHome: File,
    val jvmArgs: List<String>,
    val classpath: String,
    val mainClass: String,
    val gameArgs: List<String>,
    val gameDir: File,
    /**
     * The desktop OpenGL library to use: a file name among the app's native libraries, or the
     * full path of an imported one.
     */
    val glLibrary: String,
    /** Set for an offline account that has its own skin or cape. */
    val skin: OfflineSkin? = null,
    val options: GameOptions = GameOptions(),
)

class OfflineSkin(val name: String, val uuid: String, val store: File, val authlibInjector: File)

/** The game screen: the surface Minecraft draws on, with the touch controls on top. */
class MinecraftActivity : Activity(), SurfaceHolder.Callback {
    private val gestures by lazy {
        TouchGestures(object : TouchGestures.Mouse {
            // Touches are in screen pixels; the game counts the pixels it draws.
            override fun move(x: Float, y: Float) {
                GameInput.cursorPos(x * scale, y * scale)
                gamepad.touched(x * scale, y * scale)
            }
            override fun look(dx: Float, dy: Float) {
                val factor = options.sensitivity / 100f
                GameInput.cursorDelta(dx * factor, dy * factor * if (options.invertY) -1 else 1)
            }
            override fun button(button: Int, down: Boolean) = GameInput.mouseButton(button, down)
        }, ViewConfiguration.get(this).scaledTouchSlop.toFloat())
    }
    private var pointer = MotionEvent.INVALID_POINTER_ID
    private val gamepad by lazy { Gamepad(this) }
    private val gyro by lazy { Gyro(this) }
    private var options = GameOptions()
    private val scale get() = options.resolution / 100f
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var guiScale = 0
    private var shownSince = 0L
    private var fps: TextView? = null
    private var fpsChart: FrameChart? = null
    private var lastFrames = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Restored after the game's process ended: do not start it again. If the game is still
        // running (only the screen was destroyed), fall through and give it a new surface.
        if (savedInstanceState != null && !started) return finish()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        options = readOptions()
        gamepad.aiming(options.controllerSpeed, options.invertY)
        gyro.invertY = options.invertY
        applyWindowOptions()
        gamepad.scale = scale
        PhysicalInput.scale = scale

        val root = FrameLayout(this)
        root.isMotionEventSplittingEnabled = true // look with one thumb while walking with the other
        val surface = SurfaceView(this)
        surface.holder.addCallback(this)
        @SuppressLint("ClickableViewAccessibility")
        surface.setOnTouchListener { view, event -> touch(view, event) }
        if (options.resolution < 100) {
            // Drawn smaller and stretched over the screen by Android.
            surface.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                surface.holder.setFixedSize((view.width * scale).roundToInt(), (view.height * scale).roundToInt())
            }
        }
        root.addView(surface)
        addControls(root)
        addTopBar(root)
        root.addView(gamepad.pointer)
        if (options.showFps) addFpsCounter(root)
        setContentView(root)
        hideSystemBars()
    }

    private fun readOptions(): GameOptions {
        val values = intent.getIntArrayExtra(EXTRA_OPTIONS) ?: return GameOptions()
        return GameOptions(values[0], values[1], values[2] != 0, values[3] != 0, values[4] != 0,
            values[5] != 0, values[6] != 0, values[7] != 0, values[8], values[9], values[10] != 0).clamped()
    }

    private fun applyWindowOptions() {
        if (options.useCutout && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (options.sustainedPerformance && power.isSustainedPerformanceModeSupported) {
            window.setSustainedPerformanceMode(true)
        }
    }

    private fun addFpsCounter(root: FrameLayout) {
        val view = TextView(this)
        view.setTextColor(Color.WHITE)
        view.setShadowLayer(3f, 0f, 0f, Color.BLACK)
        root.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.RIGHT))
        fps = view
        val density = resources.displayMetrics.density
        val chart = FrameChart(this)
        val place = FrameLayout.LayoutParams((120 * density).roundToInt(), (40 * density).roundToInt(),
            Gravity.TOP or Gravity.RIGHT)
        place.topMargin = (20 * density).roundToInt()
        root.addView(chart, place)
        fpsChart = chart
    }

    private val countFrames = object : Runnable {
        override fun run() {
            val view = fps ?: return
            val frames = GameInput.frames()
            view.text = getString(R.string.game_fps, frames - lastFrames)
            fpsChart?.add((frames - lastFrames).toInt())
            lastFrames = frames
            view.postDelayed(this, 1000)
        }
    }

    /** Adds the time on screen since the last call; [still] keeps counting. */
    private fun recordPlayTime(still: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val gameDir = intent.getStringExtra(EXTRA_GAME_DIR)
        if (shownSince != 0L && gameDir != null) {
            File(gameDir).parentFile?.let { PlayTime.add(it, (now - shownSince) / 1000) }
        }
        shownSince = if (still) now else 0L
    }

    // Saved as it goes, because the game ends this process.
    private val saveTime = object : Runnable {
        override fun run() {
            recordPlayTime(true)
            window.decorView.postDelayed(this, 30_000)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars() // the keyboard can bring them back
        else gamepad.releaseAll() // releases are not delivered to a window without focus
    }

    @Suppress("DEPRECATION") // the replacement needs API 30
    private fun hideSystemBars() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
    }

    /**
     * Buttons at the top: the on-screen keyboard (opening the chat first if in the world) and, on
     * phones with a gyroscope, gyroscope aiming.
     */
    private fun addTopBar(root: FrameLayout) {
        val density = resources.displayMetrics.density
        val keyboard = KeyboardView(this)
        root.addView(keyboard, FrameLayout.LayoutParams(1, 1))
        val bar = LinearLayout(this)
        fun add(title: String, onClick: (TextView) -> Unit) {
            val button = TextView(this)
            button.text = title
            button.gravity = Gravity.CENTER
            button.setTextColor(Color.WHITE)
            button.alpha = 0.6f
            button.setBackgroundColor(Color.DKGRAY)
            button.setOnClickListener { onClick(button) }
            val size = LinearLayout.LayoutParams((96 * density).roundToInt(), (36 * density).roundToInt())
            size.marginStart = (4 * density).roundToInt()
            bar.addView(button, size)
        }
        add(getString(R.string.game_keyboard)) {
            // A grabbed cursor means no menu is open. T opens the chat without typing a "t".
            if (GameInput.cursorGrabbed()) {
                GameInput.key(Key.T.code, true)
                GameInput.key(Key.T.code, false)
            }
            keyboard.show()
        }
        add(getString(R.string.game_gamepad)) { showButtonList() }
        add(getString(R.string.game_hide_buttons), ::toggleControls)
        if (gyro.available) add(gyro.label) { button ->
            gyro.next()
            button.text = gyro.label
        }
        root.addView(bar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
    }

    /** Lists the gamepad buttons; picking one offers what it can do instead. */
    private fun showButtonList() {
        val buttons = GamepadMapper.Button.values()
        val rows = buttons.map { "${it.name}: ${getString(gamepad.bindings[it].label)}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.game_gamepad_title)
            .setItems(rows) { _, index -> showFunctionList(buttons[index]) }
            .setNeutralButton(R.string.game_reset_all) { _, _ -> gamepad.bindings = GamepadBindings() }
            .setPositiveButton(R.string.game_done, null)
            .show()
    }

    private fun showFunctionList(button: GamepadMapper.Button) {
        val functions = GameFunction.values()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.game_button_title, button.name))
            .setSingleChoiceItems(functions.map { getString(it.label) }.toTypedArray(), gamepad.bindings[button].ordinal) {
                    dialog, index ->
                gamepad.bindings = gamepad.bindings.with(button, functions[index])
                dialog.dismiss()
                showButtonList()
            }
            .setNegativeButton(R.string.game_back) { _, _ -> showButtonList() }
            .show()
    }

    private val GameFunction.label: Int get() = when (this) {
        GameFunction.NOTHING -> R.string.game_function_nothing
        GameFunction.JUMP -> R.string.game_function_jump
        GameFunction.SNEAK -> R.string.game_function_sneak
        GameFunction.SPRINT -> R.string.game_function_sprint
        GameFunction.ATTACK -> R.string.game_function_attack
        GameFunction.USE -> R.string.game_function_use
        GameFunction.INVENTORY -> R.string.game_function_inventory
        GameFunction.DROP -> R.string.game_function_drop
        GameFunction.SWAP_HANDS -> R.string.game_function_swap_hands
        GameFunction.CHAT -> R.string.game_function_chat
        GameFunction.PLAYER_LIST -> R.string.game_function_player_list
        GameFunction.PAUSE -> R.string.game_function_pause
        GameFunction.CAMERA -> R.string.game_function_camera
        GameFunction.DEBUG -> R.string.game_function_debug
        GameFunction.PREVIOUS_SLOT -> R.string.game_function_previous_slot
        GameFunction.NEXT_SLOT -> R.string.game_function_next_slot
    }

    override fun onResume() {
        super.onResume()
        gyro.resume()
        shownSince = SystemClock.elapsedRealtime()
        window.decorView.postDelayed(saveTime, 30_000)
        fps?.post(countFrames)
    }

    override fun onPause() {
        gyro.pause()
        window.decorView.removeCallbacks(saveTime)
        recordPlayTime(false)
        fps?.removeCallbacks(countFrames)
        super.onPause()
    }

    private val touchControls = mutableListOf<View>()
    private val releaseSticky = mutableListOf<() -> Unit>()
    private var controlsHidden = false

    private fun toggleControls(button: TextView) {
        controlsHidden = !controlsHidden
        if (controlsHidden) releaseSticky.forEach { it() }
        touchControls.forEach { it.visibility = if (controlsHidden) View.GONE else View.VISIBLE }
        button.text = getString(if (controlsHidden) R.string.game_show_buttons else R.string.game_hide_buttons)
    }

    private fun addControls(root: FrameLayout) {
        val density = resources.displayMetrics.density
        val walking = setOf(Key.W, Key.A, Key.S, Key.D)
        if (options.joystick) {
            val size = (150 * density).roundToInt()
            val margin = (24 * density).roundToInt()
            val place = FrameLayout.LayoutParams(size, size, Gravity.BOTTOM or Gravity.LEFT)
            place.setMargins(margin, 0, 0, margin)
            root.addView(Joystick(this).also(touchControls::add), place)
        }
        // The instance's own layout, beside its game folder, or the one all instances share.
        val own = intent.getStringExtra(EXTRA_GAME_DIR)?.let { File(File(it).parentFile, "controls.json") }
        val shown = LayoutStore(own?.takeIf { it.isFile } ?: File(filesDir, "controls.json")).load().buttons
            .filterNot { options.joystick && it.key in walking }
        val buttons = shown.map { button ->
            val size = (button.size * density).roundToInt()
            val view = control(button)
            touchControls.add(view)
            root.addView(view, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.LEFT))
            Triple(view, button, size)
        }
        // Positions are fractions of the free space, which is known only after layout.
        root.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            buttons.forEach { (view, button, size) ->
                view.translationX = button.x * (right - left - size)
                view.translationY = button.y * (bottom - top - size)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun control(button: ControlButton): View {
        fun send(down: Boolean) {
            val code = button.key.code
            if (code < 0) GameInput.mouseButton(-code - 1, down) else GameInput.key(code, down)
        }
        val view = TextView(this)
        view.text = button.key.title
        view.gravity = Gravity.CENTER
        view.setTextColor(Color.WHITE)
        view.alpha = button.opacity
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.DKGRAY)
            setStroke(2, Color.WHITE)
        }
        var latched = false
        // A held sticky button must not stay held once it cannot be seen.
        releaseSticky.add {
            if (latched) {
                latched = false
                send(false)
            }
        }
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (button.sticky) latched = !latched
                    send(!button.sticky || latched)
                    view.isPressed = true
                    // Uses the phone's own touch feedback, which needs no permission.
                    if (options.vibrate) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!button.sticky) send(false)
                    view.isPressed = false
                }
            }
            true
        }
        return view
    }

    private fun touch(view: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val slot = if (options.hotbarTap && GameInput.cursorGrabbed()) {
                    hotbarSlot(event.x * scale, event.y * scale, surfaceWidth, surfaceHeight, guiScale)
                } else null
                if (slot != null) {
                    // The number keys, 1 to 9.
                    GameInput.key('1'.code + slot, true)
                    GameInput.key('1'.code + slot, false)
                    return true
                }
                pointer = event.getPointerId(0)
                gestures.down(event.x, event.y, event.eventTime, GameInput.cursorGrabbed())
                view.postDelayed(hold, options.holdMillis.toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(pointer)
                if (index >= 0) gestures.move(event.getX(index), event.getY(index))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == pointer) {
                    view.removeCallbacks(hold)
                    gestures.up(event.eventTime)
                    pointer = MotionEvent.INVALID_POINTER_ID
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                view.removeCallbacks(hold)
                gestures.cancel()
                pointer = MotionEvent.INVALID_POINTER_ID
            }
        }
        return true
    }

    private val hold = Runnable { gestures.hold() }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        GameInput.setSurface(holder.surface, width, height)
        gamepad.resize(width, height)
        surfaceWidth = width
        surfaceHeight = height
        if (!started) {
            started = true
            startGame()
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) = GameInput.setSurface(null, 0, 0)

    private fun startGame() {
        val javaHome = File(intent.getStringExtra(EXTRA_JAVA_HOME) ?: return finish())
        val gameDir = File(intent.getStringExtra(EXTRA_GAME_DIR) ?: return finish())
        val jvmArgs = intent.getStringArrayExtra(EXTRA_JVM_ARGS) ?: return finish()
        val classpath = intent.getStringExtra(EXTRA_CLASSPATH) ?: return finish()
        val mainClass = intent.getStringExtra(EXTRA_MAIN_CLASS) ?: return finish()
        val gameArgs = intent.getStringArrayExtra(EXTRA_GAME_ARGS) ?: return finish()
        val files = LaunchFiles(this)
        guiScale = guiScale(gameDir)

        val glLibrary = intent.getStringExtra(EXTRA_GL_LIBRARY) ?: return finish()
        val skin = intent.getStringArrayExtra(EXTRA_SKIN) // name, UUID, skin folder, authlib-injector

        // Read by our native code, GL4ES and MobileGlues. See glfwInit for why the library is named here.
        val glPath = if (glLibrary.startsWith("/")) glLibrary else "${applicationInfo.nativeLibraryDir}/$glLibrary"
        Os.setenv("MCL_GL_LIBRARY", glPath, true)
        Os.setenv("MG_DIR_PATH", "${filesDir.absolutePath}/mobileglues", true)
        Os.setenv("LIBGL_ES", "2", true)
        Os.setenv("LIBGL_GL", "21", true)
        Os.setenv("MCL_GAME_DIR", gameDir.absolutePath, true)
        Os.setenv("HOME", filesDir.absolutePath, true)

        writeDeviceInfo(files, gameArgs, glLibrary)

        thread(name = "jvm-launcher") {
            try {
                val args = arrayOf(
                    "-Xrs",
                    "-Djava.awt.headless=true", // there is no AWT display on Android
                    "-Djava.io.tmpdir=${cacheDir.absolutePath}",
                    "-Duser.home=${filesDir.absolutePath}",
                    "-Duser.dir=${gameDir.absolutePath}",
                    "-XX:ErrorFile=${files.dir.absolutePath}/hs_err_pid%p.log",
                ) + skinArgs(skin, files) + jvmArgs
                NativeJvm.run(javaHome.absolutePath, args, classpath, mainClass, gameArgs,
                    files.log.absolutePath, files.status.absolutePath)
            } catch (t: Throwable) {
                Log.e("MCJVM", "launch failed", t)
                files.log.appendText("launch failed: $t\n")
                files.status.writeText("exit:-1")
            }
            runOnUiThread {
                finish()
                Process.killProcess(Process.myPid()) // a JVM cannot be created twice in one process
            }
        }
    }

    /** What someone helping with a crash asks first. The log viewer shows it above the game log. */
    private fun writeDeviceInfo(files: LaunchFiles, gameArgs: Array<String>, glLibrary: String) {
        val version = gameArgs.indexOf("--version").let { if (it >= 0) gameArgs.getOrNull(it + 1) else null }
        val memory = ActivityManager.MemoryInfo().also {
            (getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it)
        }
        runCatching {
            files.device.writeText(
                "Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} " +
                    "(API ${Build.VERSION.SDK_INT}), ${Build.SUPPORTED_ABIS.firstOrNull()}\n" +
                    "Memory: ${memory.totalMem / (1024 * 1024)} MB\n" +
                    "Minecraft: ${version ?: "unknown"}, graphics library ${File(glLibrary).name}\n")
        }
    }

    /**
     * Serves the offline skin from this process, which lives exactly as long as the game. A skin
     * that cannot be served must not stop the game.
     */
    private fun skinArgs(skin: Array<String>?, files: LaunchFiles): Array<String> {
        if (skin == null) return emptyArray()
        return try {
            val (name, uuid, folder, agent) = skin
            val store = SkinStore(File(folder))
            val server = LocalSkinServer(name, uuid, store.skin(uuid)?.readBytes(),
                store.cape(uuid)?.readBytes(), store.slim(uuid))
            arrayOf("-javaagent:$agent=${server.url}")
        } catch (e: Exception) {
            files.log.appendText("offline skin not shown: $e\n")
            emptyArray()
        }
    }

    override fun onGenericMotionEvent(event: MotionEvent) =
        gamepad.motion(event) || PhysicalInput.motion(event) || super.onGenericMotionEvent(event)

    override fun dispatchKeyEvent(event: KeyEvent) =
        gamepad.key(event) || PhysicalInput.key(event) || super.dispatchKeyEvent(event)

    companion object {
        private const val EXTRA_JAVA_HOME = "javaHome"
        private const val EXTRA_GAME_DIR = "gameDir"
        private const val EXTRA_JVM_ARGS = "jvmArgs"
        private const val EXTRA_CLASSPATH = "classpath"
        private const val EXTRA_MAIN_CLASS = "mainClass"
        private const val EXTRA_GAME_ARGS = "gameArgs"
        private const val EXTRA_GL_LIBRARY = "glLibrary"
        private const val EXTRA_SKIN = "skin"
        private const val EXTRA_OPTIONS = "options"
        private var started = false

        fun intent(context: Context, start: GameStart): Intent = Intent(context, MinecraftActivity::class.java)
            .putExtra(EXTRA_JAVA_HOME, start.javaHome.absolutePath)
            .putExtra(EXTRA_GAME_DIR, start.gameDir.absolutePath)
            .putExtra(EXTRA_JVM_ARGS, start.jvmArgs.toTypedArray())
            .putExtra(EXTRA_CLASSPATH, start.classpath)
            .putExtra(EXTRA_MAIN_CLASS, start.mainClass)
            .putExtra(EXTRA_GAME_ARGS, start.gameArgs.toTypedArray())
            .putExtra(EXTRA_GL_LIBRARY, start.glLibrary)
            .putExtra(EXTRA_OPTIONS, start.options.run {
                fun flag(on: Boolean) = if (on) 1 else 0
                intArrayOf(resolution, sensitivity, flag(joystick), flag(hotbarTap), flag(showFps),
                    flag(useCutout), flag(sustainedPerformance), flag(vibrate), holdMillis, controllerSpeed,
                    flag(invertY))
            })
            .putExtra(EXTRA_SKIN, start.skin?.let {
                arrayOf(it.name, it.uuid, it.store.path, it.authlibInjector.path)
            })
    }
}
