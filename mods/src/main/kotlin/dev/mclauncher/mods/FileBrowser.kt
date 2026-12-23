package dev.mclauncher.mods

import java.io.File
import java.io.IOException
import java.io.InputStream

/** File operations that cannot leave [root]. Paths are relative; "" is the root. */
class FileBrowser(private val root: File) {
    fun resolve(path: String): File {
        val file = File(root, path).canonicalFile
        val base = root.canonicalFile
        require(file == base || file.path.startsWith(base.path + File.separator)) { "Outside the game folder" }
        return file
    }

    fun list(path: String): List<File> = resolve(path).listFiles().orEmpty()
        .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })

    private fun child(path: String, name: String): File {
        require(name.isNotBlank() && !name.contains('/') && name != "." && name != "..") { "Bad name" }
        val target = File(resolve(path), name)
        if (target.exists()) throw IOException("$name already exists")
        return target
    }

    fun newFolder(path: String, name: String) {
        if (!child(path, name).mkdirs()) throw IOException("Cannot create $name")
    }

    fun import(path: String, name: String, input: InputStream) {
        child(path, name).outputStream().use { input.copyTo(it) }
    }

    fun delete(path: String) {
        val target = resolve(path)
        require(target != root.canonicalFile) { "Cannot delete the game folder" }
        if (!target.deleteRecursively()) throw IOException("Cannot delete ${target.name}")
    }
}
