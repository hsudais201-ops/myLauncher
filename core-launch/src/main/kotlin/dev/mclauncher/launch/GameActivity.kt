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
        val jar = File(codeCacheDir, "probe.jar")

        thread(name = "jvm-launcher") {
            try {
                assets.open("probe.jar").use { input -> jar.outputStream().use { input.copyTo(it) } }
                val jvmArgs = arrayOf(
                    "-Xms32m",
                    "-Xmx256m",
                    "-Xrs",
                    "-Djava.io.tmpdir=${cacheDir.absolutePath}", // Android has no /tmp
                    "-Duser.home=${filesDir.absolutePath}",
                    "-XX:ErrorFile=${files.dir.absolutePath}/hs_err_pid%p.log",
                )
                NativeJvm.run(
                    javaHome, jvmArgs, jar.absolutePath, "dev.mclauncher.probe.Probe",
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
        private var started = false

        fun intent(context: Context, javaHome: File, appArgs: List<String>): Intent =
            Intent(context, GameActivity::class.java)
                .putExtra(EXTRA_JAVA_HOME, javaHome.absolutePath)
                .putExtra(EXTRA_APP_ARGS, appArgs.toTypedArray())
    }
}
