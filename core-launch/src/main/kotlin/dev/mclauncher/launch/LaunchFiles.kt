package dev.mclauncher.launch

import android.content.Context
import java.io.File

/** Files shared between the launcher process and :game. */
class LaunchFiles(context: Context) {
    val dir = File(context.filesDir, "logs").apply { mkdirs() }
    val log = File(dir, "latest.log")
    val status = File(dir, "status.txt")
    val device = File(dir, "device.txt") // about the phone and the last game started
}
