package dev.mclauncher.app

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupReaderTest {
    private fun zip(vararg entries: Pair<String, String>): ByteArrayInputStream {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, text) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return ByteArrayInputStream(bytes.toByteArray())
    }

    private val large = "x".repeat(200_000)

    @Test
    fun readsSettingsAndInstances() {
        val backup = readBackup(zip("settings.json" to "s", "instances/My World.json" to "i"))
        assertEquals("s", backup.settings)
        assertEquals(mapOf("My World" to "i"), backup.instances)
    }

    @Test
    fun ignoresOtherEntries() {
        val backup = readBackup(zip("big.bin" to large, "instances/a/b.json" to "no", "settings.json" to "s"))
        assertEquals(emptyMap<String, String>(), backup.instances)
    }

    @Test
    fun rejectsZipWithoutSettings() {
        assertThrows(IOException::class.java) { readBackup(zip("level.dat" to "w")) }
    }

    @Test
    fun rejectsOversizedEntry() {
        assertThrows(IOException::class.java) { readBackup(zip("settings.json" to large)) }
    }
}
