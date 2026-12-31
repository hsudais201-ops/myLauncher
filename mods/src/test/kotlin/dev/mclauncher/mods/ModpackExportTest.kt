package dev.mclauncher.mods

import dev.mclauncher.download.Downloader
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModpackExportTest {
    private val root = Files.createTempDirectory("mcl").toFile()

    private fun file(path: String) = File(root, path).apply {
        parentFile!!.mkdirs()
        writeText(path)
    }

    @Test fun exportsWhatItCanImportAgain() {
        file("game/mods/a.jar")
        file("game/config/a/b.toml")
        file("game/options.txt")
        file("game/saves/world/level.dat")
        val archive = File(root, "pack.mrpack")
        val mrpack = Mrpack(Downloader())
        val pack = Pack("Mine", "1.21.1", Loader.FABRIC, "0.16.9")
        archive.outputStream().use { mrpack.export(File(root, "game"), pack, it) }

        assertEquals(pack, mrpack.read(archive))
        ZipFile(archive).use { assertNull(it.getEntry("overrides/saves/world/level.dat")) }
        val target = File(root, "other")
        runBlocking { mrpack.install(archive, target) {} }
        assertEquals("game/config/a/b.toml", File(target, "config/a/b.toml").readText())
        assertEquals("game/mods/a.jar", File(target, "mods/a.jar").readText())
    }

    @Test fun readsLoaderVersionsFromVersionNames() {
        assertEquals("0.16.9", Loader.FABRIC.loaderVersion("fabric-loader-0.16.9-1.21.1", "1.21.1"))
        assertEquals("47.2.0", Loader.FORGE.loaderVersion("1.20.1-forge-47.2.0", "1.20.1"))
        assertEquals("21.1.65", Loader.NEOFORGE.loaderVersion("neoforge-21.1.65", "1.21.1"))
    }
}
