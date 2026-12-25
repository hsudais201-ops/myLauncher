package dev.mclauncher.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class UnpackTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun home(): File = folder.newFolder("home").also {
        File(it, "lib").mkdirs()
        File(it, "lib/rt.jar.pack").writeText("packed")
    }

    /** A shell script standing in for unpack200; the real one is tested by tools/lwjgl/test.sh. */
    private fun program(body: String): File = folder.newFile().also {
        it.writeText("#!/bin/sh\n$body\n")
        it.setExecutable(true)
    }

    @Test
    fun replacesEachPackWithItsJar() {
        val home = home()
        unpackPacks(home, program("cp \"\$2\" \"\$3\"")) {}
        assertEquals("packed", File(home, "lib/rt.jar").readText())
        assertFalse(File(home, "lib/rt.jar.pack").exists())
    }

    @Test
    fun reportsAFailingProgram() {
        val home = home()
        val error = assertThrows(IOException::class.java) {
            unpackPacks(home, program("echo broken; exit 1")) {}
        }
        assertTrue(error.message!!.contains("broken"))
    }

    @Test
    fun needsTheProgramOnlyWhenSomethingIsPacked() {
        assertThrows(IOException::class.java) { unpackPacks(home(), null) {} }
        unpackPacks(folder.newFolder("plain"), null) {}
    }
}
