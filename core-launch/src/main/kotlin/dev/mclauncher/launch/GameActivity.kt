package dev.mclauncher.launch

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.util.Log
import android.widget.TextView
import dev.mclauncher.bridge.NativeJvm
import java.io.File
import kotlin.concurrent.thread

class GameActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply { text = "JVM running..." })
        if (started) return
        // Restored after the process died (System.exit or crash): do not run again.
        if (savedInstanceState != null) return finish()
        started = true

        val javaHome = intent.getStringExtra(EXTRA_JAVA_HOME) ?: return finish()
        val appArgs = intent.getStringArrayExtra(EXTRA_APP_ARGS) ?: emptyArray()
        val files = LaunchFiles(this)
        val userJar = intent.getStringExtra(EXTRA_JAR)
        val mainClass = intent.getStringExtra(EXTRA_MAIN_CLASS) ?: "dev.mclauncher.probe.Probe"
        val heapMb = intent.getIntExtra(EXTRA_HEAP_MB, 256)
        val jar = if (userJar != null) File(userJar) else File(codeCacheDir, "probe.jar")

        thread(name = "jvm-launcher") {
            try {
                if (userJar == null) {
                    assets.open("probe.jar").use { input -> jar.outputStream().use { input.copyTo(it) } }
                }
                val jvmArgs = arrayOf(
                    "-Xms32m",
                    "-Xmx${heapMb}m",
                    "-Djava.awt.headless=true", // there is no AWT display on Android
                    "-Xrs",
                    "-Djava.io.tmpdir=${cacheDir.absolutePath}", // Android has no /tmp
                    "-Duser.home=${filesDir.absolutePath}",
                    "-XX:ErrorFile=${files.dir.absolutePath}/hs_err_pid%p.log",
                )
                NativeJvm.run(
                    javaHome, jvmArgs, jar.absolutePath, mainClass,
                    appArgs, files.log.absolutePath, files.status.absolutePath,
                )
            } catch (t: Throwable) {
                Log.e("MCJVM", "launch failed", t)
                files.log.appendText("launch failed: $t\n")
                files.status.writeText("exit:-1")
            }
            runOnUiThread {
                finish()
                // A JVM cannot be created twice in one process.
                Process.killProcess(Process.myPid())
            }
        }
    }

    companion object {
        private const val EXTRA_JAVA_HOME = "javaHome"
        private const val EXTRA_APP_ARGS = "appArgs"
        private const val EXTRA_JAR = "jar"
        private const val EXTRA_MAIN_CLASS = "mainClass"
        private const val EXTRA_HEAP_MB = "heapMb"
        private var started = false

        fun jarIntent(
            context: Context,
            javaHome: File,
            jar: File,
            mainClass: String,
            appArgs: List<String> = emptyList(),
            heapMb: Int = 256,
        ): Intent =
            intent(context, javaHome, appArgs)
                .putExtra(EXTRA_HEAP_MB, heapMb)
                .putExtra(EXTRA_JAR, jar.absolutePath)
                .putExtra(EXTRA_MAIN_CLASS, mainClass)

        fun intent(context: Context, javaHome: File, appArgs: List<String>): Intent =
            Intent(context, GameActivity::class.java)
                .putExtra(EXTRA_JAVA_HOME, javaHome.absolutePath)
                .putExtra(EXTRA_APP_ARGS, appArgs.toTypedArray())
    }
}
