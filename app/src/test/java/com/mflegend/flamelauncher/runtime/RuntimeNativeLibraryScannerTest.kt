package com.mflegend.flamelauncher.runtime

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeNativeLibraryScannerTest {
    @Test
    fun countsInvalidSharedObjectsWithoutExecutingThem() {
        val root = Files.createTempDirectory("flame-native-scan").toFile()
        try {
            File(root, "lib").mkdir()
            File(root, "lib/libbad.so").writeBytes(byteArrayOf(0x7f, 0x45, 0x4c, 0x46))
            File(root, "lib/not-a-library.txt").writeText("ignored")
            val report = RuntimeNativeLibraryScanner.scan(root)

            assertEquals(1, report.sharedObjectsFound)
            assertEquals(0, report.inspectedSharedObjects)
            assertEquals(1, report.rejectedSharedObjects)
            assertTrue(report.dependencies.isEmpty())
            assertFalse(report.truncated)
            assertTrue(report.warnings.any { it.contains("not valid ARM64 ELF64") })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun reportsExplicitX86_64ScanArchitectureWithoutChangingDefault() {
        val root = Files.createTempDirectory("flame-native-x86-scan").toFile()
        try {
            File(root, "lib").mkdir()
            File(root, "lib/libbad.so").writeBytes(byteArrayOf(0x7f, 0x45, 0x4c, 0x46))

            val defaultReport = RuntimeNativeLibraryScanner.scan(root)
            val x86Report = RuntimeNativeLibraryScanner.scan(
                root,
                ElfDynamicMetadataInspector.Architecture.X86_64
            )

            assertEquals(ElfDynamicMetadataInspector.Architecture.ARM64, defaultReport.architecture)
            assertEquals(ElfDynamicMetadataInspector.Architecture.X86_64, x86Report.architecture)
            assertTrue(x86Report.warnings.any { it.contains("X86_64 ELF64") })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun doesNotFollowSymbolicLinks() {
        val root = Files.createTempDirectory("flame-native-scan-root").toFile()
        val outside = Files.createTempDirectory("flame-native-scan-outside").toFile()
        try {
            File(outside, "liboutside.so").writeBytes(byteArrayOf(0x7f, 0x45, 0x4c, 0x46))
            val link = File(root, "linked")
            try {
                Files.createSymbolicLink(link.toPath(), outside.toPath())
            } catch (_: Exception) {
                return
            }

            val report = RuntimeNativeLibraryScanner.scan(root)
            assertEquals(0, report.sharedObjectsFound)
            assertEquals(0, report.rejectedSharedObjects)
        } finally {
            root.deleteRecursively()
            outside.deleteRecursively()
        }
    }

    @Test
    fun rejectsSymbolicLinkAsRuntimeRoot() {
        val outside = Files.createTempDirectory("flame-native-scan-target").toFile()
        val parent = Files.createTempDirectory("flame-native-scan-parent").toFile()
        try {
            val link = File(parent, "runtime")
            try {
                Files.createSymbolicLink(link.toPath(), outside.toPath())
            } catch (_: Exception) {
                return
            }
            val report = RuntimeNativeLibraryScanner.scan(link)
            assertEquals(0, report.sharedObjectsFound)
            assertTrue(report.warnings.single().contains("symbolic link"))
        } finally {
            parent.deleteRecursively()
            outside.deleteRecursively()
        }
    }

    @Test
    fun scansMatchingX86_64ElfAndKeepsAndroidSystemNamesUnresolved() {
        val root = Files.createTempDirectory("flame-native-x86-valid").toFile()
        try {
            val libraryDirectory = File(root, "lib").apply { mkdir() }
            File(libraryDirectory, "libsample.so").writeBytes(validElfFixture(machine = 62))

            val x86Report = RuntimeNativeLibraryScanner.scan(
                root,
                ElfDynamicMetadataInspector.Architecture.X86_64
            )
            val defaultArm64Report = RuntimeNativeLibraryScanner.scan(root)

            assertEquals(1, x86Report.sharedObjectsFound)
            assertEquals(1, x86Report.inspectedSharedObjects)
            assertEquals(0, x86Report.rejectedSharedObjects)
            assertEquals(
                listOf("libc.so", "liblog.so"),
                x86Report.dependencies.map { it.name }
            )
            assertTrue(x86Report.dependencies.all {
                it.source == NativeDependencyAssessment.Source.THIRD_PARTY_OR_UNKNOWN
            })
            assertTrue(x86Report.warnings.any { it.contains("not ABI/API verified") })
            assertEquals(0, defaultArm64Report.inspectedSharedObjects)
            assertEquals(1, defaultArm64Report.rejectedSharedObjects)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun validElfFixture(machine: Int): ByteArray {
        val strings = byteArrayOf(
            0, *"libc.so".toByteArray(), 0, *"liblog.so".toByteArray(), 0,
            *"libsample.so".toByteArray(), 0
        )
        val bytes = ByteArray(512)
        bytes[0] = 0x7f
        bytes[1] = 'E'.code.toByte()
        bytes[2] = 'L'.code.toByte()
        bytes[3] = 'F'.code.toByte()
        bytes[4] = 2
        bytes[5] = 1
        bytes[6] = 1
        bytes.putU16(16, 3)
        bytes.putU16(18, machine)
        bytes.putU32(20, 1)
        bytes.putU64(32, 64)
        bytes.putU16(52, 64)
        bytes.putU16(54, 56)
        bytes.putU16(56, 2)
        bytes.writeProgramHeader(64, 1, 0, 0, bytes.size.toLong(), bytes.size.toLong(), 4096)
        val dynamicOffset = 192
        val entries = listOf(
            1L to 1L,
            1L to 9L,
            5L to 384L,
            10L to strings.size.toLong(),
            14L to 17L,
            0L to 0L
        )
        val dynamicSize = entries.size * 16
        bytes.writeProgramHeader(120, 2, dynamicOffset.toLong(), dynamicOffset.toLong(),
            dynamicSize.toLong(), dynamicSize.toLong(), 8)
        entries.forEachIndexed { index, entry ->
            bytes.putU64(dynamicOffset + index * 16, entry.first)
            bytes.putU64(dynamicOffset + index * 16 + 8, entry.second)
        }
        strings.copyInto(bytes, 384)
        return bytes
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
