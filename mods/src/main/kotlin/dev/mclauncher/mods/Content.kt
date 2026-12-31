package dev.mclauncher.mods

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.zip.ZipFile

enum class ContentType(val title: String, val folder: String, val extension: String) {
    MODS("Mods", "mods", ".jar"),
    RESOURCE_PACKS("Resource packs", "resourcepacks", ".zip"),
    SHADERS("Shaders", "shaderpacks", ".zip"),
    WORLDS("Worlds", "saves", ".zip"),
    SCREENSHOTS("Screenshots", "screenshots", ".png"),
}

/** Files inside one instance's game directory. */
class ContentStore(private val gameDir: File) {
    private fun folder(type: ContentType) = File(gameDir, type.folder)

    fun list(type: ContentType): List<File> =
        folder(type).listFiles().orEmpty().sortedBy { it.name.lowercase() }

    fun delete(file: File) {
        file.deleteRecursively()
    }

    /** A zip that [import] accepts again. */
    fun exportWorld(world: File, out: OutputStream) {
        if (!File(world, "level.dat").isFile) throw IOException("Not a world: level.dat is missing")
        ZipOutputStream(out).use { zip ->
            // session.lock belongs to the running game and means nothing in a copy.
            world.walkTopDown().filter { it.isFile && it.name != "session.lock" }.forEach { file ->
                zip.putNextEntry(ZipEntry(world.name + "/" + file.relativeTo(world).invariantSeparatorsPath))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /** Mods only: the game ignores files ending in .disabled. */
    fun toggle(file: File) {
        val target = if (file.name.endsWith(".disabled")) File(file.path.removeSuffix(".disabled"))
        else File(file.path + ".disabled")
        if (target.exists() || !file.renameTo(target)) throw IOException("Cannot rename ${file.name}")
    }

    /** [scratch] is only used to unpack world archives. */
    fun import(type: ContentType, fileName: String, input: InputStream, scratch: File) {
        val name = fileName.substringAfterLast('/')
        require(name.lowercase().endsWith(type.extension) && !name.startsWith(".")) {
            "Expected a ${type.extension} file"
        }
        val destination = folder(type).apply { mkdirs() }
        if (type != ContentType.WORLDS) {
            val target = File(destination, name)
            if (target.exists()) throw IOException("$name already exists")
            target.outputStream().use { input.copyTo(it) }
            return
        }
        val temp = File.createTempFile("world", ".zip", scratch)
        try {
            temp.outputStream().use { input.copyTo(it) }
            unpackWorld(temp, File(destination, name.dropLast(4)))
        } finally {
            temp.delete()
        }
    }

    private fun unpackWorld(archive: File, target: File) {
        if (target.exists()) throw IOException("World ${target.name} already exists")
        ZipFile(archive).use { zip ->
            val entries = zip.entries().toList()
            val level = entries.filter { it.name.substringAfterLast('/') == "level.dat" }
                .minByOrNull { it.name.length } ?: throw IOException("Not a world: level.dat is missing")
            val prefix = level.name.removeSuffix("level.dat")
            val base = target.canonicalPath + File.separator
            try {
                for (entry in entries) {
                    if (entry.isDirectory || !entry.name.startsWith(prefix)) continue
                    val out = File(target, entry.name.removePrefix(prefix))
                    if (!out.canonicalPath.startsWith(base)) throw IOException("Unsafe path in archive")
                    out.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { source -> out.outputStream().use { source.copyTo(it) } }
                }
            } catch (e: IOException) {
                target.deleteRecursively()
                throw e
            }
        }
    }
}
