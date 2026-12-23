package dev.mclauncher.mods

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentStoreTest {
    private val root = Files.createTempDirectory("mcl").toFile()
    private val store = ContentStore(File(root, "game"))

    private fun zip(vararg names: String): ByteArrayInputStream {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            names.forEach { zip.putNextEntry(ZipEntry(it)); zip.write(1); zip.closeEntry() }
        }
        return ByteArrayInputStream(bytes.toByteArray())
    }

    @Test fun togglesMods() {
        store.import(ContentType.MODS, "a.jar", zip("x"), root)
        store.toggle(store.list(ContentType.MODS).single())
        assertEquals("a.jar.disabled", store.list(ContentType.MODS).single().name)
        store.toggle(store.list(ContentType.MODS).single())
        assertEquals("a.jar", store.list(ContentType.MODS).single().name)
    }

    @Test fun importsNestedWorld() {
        store.import(ContentType.WORLDS, "My World.zip", zip("top/level.dat", "top/region/r.mca"), root)
        assertTrue(File(root, "game/saves/My World/region/r.mca").isFile)
    }

    @Test fun rejectsWorldThatEscapes() {
        assertThrows(IOException::class.java) {
            store.import(ContentType.WORLDS, "bad.zip", zip("level.dat", "../../evil"), root)
        }
        assertFalse(File(root, "game/evil").exists())
        assertFalse(File(root, "game/saves/bad").exists())
    }
}
