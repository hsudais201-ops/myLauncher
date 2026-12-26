package dev.mclauncher.download

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Replaces the file's contents all at once: if the app is killed partway, the old contents
 * stay. For settings that cannot be downloaded again.
 */
fun File.replaceWith(bytes: ByteArray) {
    val temp = File(absolutePath + ".new")
    try {
        FileOutputStream(temp).use {
            it.write(bytes)
            it.fd.sync()
        }
        if (!temp.renameTo(this)) throw IOException("Cannot save $name")
    } finally {
        temp.delete() // already gone after a successful rename
    }
}
