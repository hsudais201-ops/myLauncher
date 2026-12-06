package com.mflegend.flamelauncher.runtime

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ElfDynamicMetadataInspectorTest {
    @Test
    fun reportsNeededLibrariesSonameAndLoaderSensitiveTags() {
        val report = ElfDynamicMetadataInspector.inspect(validFixture().bytes)

        assertEquals("libjvm.so", report?.soname)
        assertEquals(listOf("libc.so", "liblog.so"), report?.neededLibraries)
        assertEquals(emptyList<String>(), report?.rPath)
        assertEquals(listOf("\$ORIGIN/lib"), report?.runPath)
        assertTrue(report?.hasRunPath == true)
        assertFalse(report?.hasRPath == true)
        assertTrue(report?.hasTextRelocations == true)
    }

    @Test
    fun reportsRPathAndRunPathIndependently() {
        val report = ElfDynamicMetadataInspector.inspect(validFixture(includeRPath = true).bytes)

        assertEquals(listOf("/vendor/lib"), report?.rPath)
        assertEquals(listOf("\$ORIGIN/lib"), report?.runPath)
    }

    @Test
    fun rejectsDynamicTableWithoutTerminator() {
        assertNull(ElfDynamicMetadataInspector.inspect(validFixture(includeTerminator = false).bytes))
    }

    @Test
    fun rejectsStringTableAddressOutsideFileBackedLoadMapping() {
        val bytes = validFixture().bytes.copyOf()
        bytes.putU64(192 + 2 * 16 + 8, 0x7fff)
        assertNull(ElfDynamicMetadataInspector.inspect(bytes))
    }

    @Test
    fun rejectsNeededStringOffsetOutsideStringTable() {
        val bytes = validFixture().bytes.copyOf()
        bytes.putU64(192 + 8, 0x7fff)
        assertNull(ElfDynamicMetadataInspector.inspect(bytes))
    }

    @Test
    fun rejectsDynamicTableWithConflictingStringTableDeclarations() {
        val bytes = validFixture().bytes.copyOf()
        bytes.putU64(192 + 4 * 16, 5)
        bytes.putU64(192 + 4 * 16 + 8, 0x7fff)
        assertNull(ElfDynamicMetadataInspector.inspect(bytes))
    }

    @Test
    fun rejectsSearchPathStringOffsetOutsideStringTable() {
        val bytes = validFixture().bytes.copyOf()
        bytes.putU64(192 + 5 * 16 + 8, 0x7fff)
        assertNull(ElfDynamicMetadataInspector.inspect(bytes))
    }

    @Test
    fun fileInspectorReadsTheSameMetadataWithoutLoadingTheWholeFileIntoMemory() {
        val directory = Files.createTempDirectory("flame-elf-dynamic").toFile()
        val candidate = File(directory, "libjvm.so")
        try {
            candidate.writeBytes(validFixture().bytes)
            val report = ElfDynamicMetadataInspector.inspect(candidate)
            assertEquals("libjvm.so", report?.soname)
            assertEquals(listOf("libc.so", "liblog.so"), report?.neededLibraries)
            assertEquals(listOf("\$ORIGIN/lib"), report?.runPath)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun rejectsNonArm64OrNonSharedObjectInputs() {
        val valid = validFixture().bytes
        val wrongArchitecture = valid.copyOf().apply { putU16(18, 62) }
        val relocatableObject = valid.copyOf().apply { putU16(16, 1) }
        assertNull(ElfDynamicMetadataInspector.inspect(wrongArchitecture))
        assertNull(ElfDynamicMetadataInspector.inspect(relocatableObject))
    }

    @Test
    fun inspectsX86_64DependenciesWhenArchitectureIsExplicitlySelected() {
        val x86_64 = validFixture().bytes.copyOf().apply { putU16(18, 62) }

        val report = ElfDynamicMetadataInspector.inspect(
            x86_64,
            ElfDynamicMetadataInspector.Architecture.X86_64
        )
        assertEquals("libjvm.so", report?.soname)
        assertEquals(listOf("libc.so", "liblog.so"), report?.neededLibraries)
        assertEquals(listOf("\$ORIGIN/lib"), report?.runPath)

        // Default remains ARM64, and explicit architecture mismatches fail closed.
        assertNull(ElfDynamicMetadataInspector.inspect(x86_64))
        assertNull(
            ElfDynamicMetadataInspector.inspect(
                x86_64,
                ElfDynamicMetadataInspector.Architecture.ARM64
            )
        )
    }

    @Test
    fun fileInspectorSupportsExplicitX86_64Architecture() {
        val directory = Files.createTempDirectory("flame-elf-x86-dynamic").toFile()
        val candidate = File(directory, "libjvm.so")
        val x86_64 = validFixture().bytes.copyOf().apply { putU16(18, 62) }
        try {
            candidate.writeBytes(x86_64)
            val report = ElfDynamicMetadataInspector.inspect(
                candidate,
                ElfDynamicMetadataInspector.Architecture.X86_64
            )
            assertEquals("libjvm.so", report?.soname)
            assertEquals(listOf("libc.so", "liblog.so"), report?.neededLibraries)
            assertNull(ElfDynamicMetadataInspector.inspect(candidate))
        } finally {
            directory.deleteRecursively()
        }
    }

    private data class Fixture(val bytes: ByteArray)

    private fun validFixture(
        includeTerminator: Boolean = true,
        includeRPath: Boolean = false
    ): Fixture {
        val strings = ByteArrayOutputStream().apply { write(0) }
        fun addString(value: String): Long {
            val offset = strings.size().toLong()
            strings.write(value.toByteArray(Charsets.US_ASCII))
            strings.write(0)
            return offset
        }

        val libcOffset = addString("libc.so")
        val logOffset = addString("liblog.so")
        val sonameOffset = addString("libjvm.so")
        val runPathOffset = addString("\$ORIGIN/lib")
        val rPathOffset = addString("/vendor/lib")
        val entries = mutableListOf(
            1L to libcOffset,
            1L to logOffset,
            5L to 384L,
            10L to 0L,
            14L to sonameOffset,
            29L to runPathOffset,
            22L to 0L
        )
        if (includeRPath) entries += 15L to rPathOffset
        if (includeTerminator) entries += 0L to 0L
        entries[3] = 10L to strings.size().toLong()

        val bytes = ByteArray(512)
        bytes[0] = 0x7f
        bytes[1] = 'E'.code.toByte()
        bytes[2] = 'L'.code.toByte()
        bytes[3] = 'F'.code.toByte()
        bytes[4] = 2
        bytes[5] = 1
        bytes[6] = 1
        bytes.putU16(16, 3)
        bytes.putU16(18, 183)
        bytes.putU32(20, 1)
        bytes.putU64(32, 64)
        bytes.putU16(52, 64)
        bytes.putU16(54, 56)
        bytes.putU16(56, 2)
        bytes.writeProgramHeader(64, 1, 0, 0, bytes.size.toLong(), bytes.size.toLong(), 4096)
        val dynamicSize = entries.size * 16
        bytes.writeProgramHeader(120, 2, 192, 192, dynamicSize.toLong(), dynamicSize.toLong(), 8)
        entries.forEachIndexed { index, entry ->
            bytes.putU64(192 + index * 16, entry.first)
            bytes.putU64(192 + index * 16 + 8, entry.second)
        }
        strings.toByteArray().copyInto(bytes, 384)
        return Fixture(bytes)
    }

    private fun ByteArray.writeProgramHeader(
        offset: Int, type: Long, fileOffset: Long, virtualAddress: Long,
        fileSize: Long, memorySize: Long, alignment: Long
    ) {
        putU32(offset, type)
        putU64(offset + 8, fileOffset)
        putU64(offset + 16, virtualAddress)
        putU64(offset + 32, fileSize)
        putU64(offset + 40, memorySize)
        putU64(offset + 48, alignment)
    }

    private fun ByteArray.putU16(offset: Int, value: Int) {
        this[offset] = (value and 0xff).toByte()
        this[offset + 1] = ((value ushr 8) and 0xff).toByte()
    }

    private fun ByteArray.putU32(offset: Int, value: Long) {
        for (index in 0 until 4) this[offset + index] = ((value ushr (index * 8)) and 0xffL).toByte()
    }

    private fun ByteArray.putU64(offset: Int, value: Long) {
        for (index in 0 until 8) this[offset + index] = ((value ushr (index * 8)) and 0xffL).toByte()
    }
}
