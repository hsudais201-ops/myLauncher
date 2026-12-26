package dev.mclauncher.download

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

class FilesTest {
    @Test fun replacesContentsAndLeavesNoTempFile() {
        val dir = Files.createTempDirectory("replace").toFile()
        try {
            val file = File(dir, "settings")
            file.replaceWith("old".toByteArray())
            file.replaceWith("new".toByteArray())
            assertEquals("new", file.readText())
            assertEquals(listOf("settings"), dir.list()!!.toList())
        } finally {
            dir.deleteRecursively()
        }
    }
}
