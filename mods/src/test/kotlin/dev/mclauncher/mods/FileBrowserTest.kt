package dev.mclauncher.mods

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FileBrowserTest {
    private val root = File(Files.createTempDirectory("mcl").toFile(), "game").apply { mkdirs() }
    private val browser = FileBrowser(root)

    @Test fun createsAndDeletes() {
        browser.newFolder("", "config")
        browser.import("config", "a.txt", "x".byteInputStream())
        assertEquals(listOf("a.txt"), browser.list("config").map { it.name })
        browser.delete("config")
        assertTrue(browser.list("").isEmpty())
    }

    @Test fun staysInsideRoot() {
        assertThrows(IllegalArgumentException::class.java) { browser.resolve("../x") }
        assertThrows(IllegalArgumentException::class.java) { browser.delete("") }
        assertThrows(IllegalArgumentException::class.java) { browser.newFolder("", "..") }
    }
}
