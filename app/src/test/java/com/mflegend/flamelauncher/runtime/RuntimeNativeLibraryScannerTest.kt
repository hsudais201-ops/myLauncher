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
}
