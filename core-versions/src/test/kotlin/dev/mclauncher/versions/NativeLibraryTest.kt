package dev.mclauncher.versions

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeLibraryTest {
    private fun header(machine: Int, type: Int = 3) = ByteArray(20).also {
        byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1).copyInto(it)
        it[16] = type.toByte()
        it[18] = machine.toByte()
    }

    @Test fun acceptsOnlyArm64SharedLibraries() {
        assertTrue(isArm64Library(header(183)))
        assertFalse(isArm64Library(header(62))) // x86-64
        assertFalse(isArm64Library(header(183, type = 2))) // a program
        assertFalse(isArm64Library("PK".toByteArray()))
    }
}
